package com.project.backend_api.ax.model;

import com.sun.net.httpserver.HttpServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import static com.project.backend_api.ax.model.AxLiveResponsesContractTest.response;
import static com.project.backend_api.ax.model.AxMetadataRecoveryTest.*;
import static com.project.backend_api.ax.model.LiveSalesEvaluation.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.json;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class AxMetadataRecoveryMySqlTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withLabel("portfolio.ax.fixture", "m2-metadata-recovery-local");
    static DriverManagerDataSource dataSource;
    @TempDir Path directory;

    @BeforeAll
    static void migrate() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
    }

    @AfterEach
    void resetTestLedger() {
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM ax_model_dispatch WHERE owner_id=1");
        jdbc.update("DELETE FROM ax_model_account WHERE owner_id=1");
    }

    @Test
    void settlesSevenSuccessiveCasesWithOneWireAndProjectionEach() throws Exception {
        try (var site = new Site(directory)) {
            var session = site.start(() -> "fixture", ignored -> {});
            for (int index = 0; index < 7; index++) {
                var result = site.run(session, index);
                assertEquals("TOOL_RESULT", result.code(), "case " + index);
                assertEquals(new Projection(1, "700"), result.projection());
                assertEquals(index + 1, site.posts.get());
                assertEquals(index + 1, site.projections.get());
                site.record(index, result);
                var accounting = session.acceptRow();
                assertEquals(18 + index, accounting.calls());
                assertEquals(231_484 + (index + 1) * result.accounting().estimatedMicros(), accounting.micros());
            }
            assertNull(site.run(session, 0).projection());
            assertEquals(7, session.httpAttempts());
            System.out.println("recovery normal loopback wire=7 projection=7 oldHeld=230884");
        }
    }

    @Test
    void newUnknownPreservesHoldAndImmediatelyStopsLaterCase() throws Exception {
        try (var site = new Site(directory)) {
            site.status = 503;
            var session = site.start(() -> "fixture", ignored -> {});
            var result = site.run(session, 0);
            var firstBinding = site.lastBinding;
            assertEquals("UNKNOWN", result.accounting().state());
            assertNull(result.accounting().estimatedMicros());
            assertEquals(230_884L, result.accounting().heldMicros());
            assertNull(site.run(session, 1).projection());
            assertEquals(1, site.posts.get());
            assertEquals(0, site.projections.get());
            assertEquals("MODEL_APPROVAL_UNKNOWN", session.costs(site.fixture.context(0), site.goal(0), firstBinding).code());
        }
    }

    @Test
    void restoringJournalAndWitnessAfterSettledCasePreventsNextPost() throws Exception {
        try (var site = new Site(directory)) {
            var session = site.start(() -> "fixture", ignored -> {});
            Path journal = directory.resolve("recovery-journal.json");
            Path witness = directory.resolve("recovery-journal.json.lock");
            var oldJournal = Files.readAllBytes(journal);
            var oldWitness = Files.readAllBytes(witness);
            var result = site.run(session, 0);
            assertEquals("TOOL_RESULT", result.code());
            site.record(0, result);
            session.acceptRow();
            Files.write(journal, oldJournal);
            Files.write(witness, oldWitness);
            assertNull(site.run(session, 1).projection());
            assertEquals(1, site.posts.get());
            assertEquals(1, site.projections.get());
        }
    }

    @Test
    void deletingPassedRawEvidencePreventsNextPost() throws Exception {
        try (var site = new Site(directory)) {
            var session = site.start(() -> "fixture", ignored -> {});
            var result = site.run(session, 0);
            assertEquals("TOOL_RESULT", result.code());
            site.record(0, result);
            session.acceptRow();
            Files.delete(directory.resolve("holdout-cases.jsonl"));
            assertNull(site.run(session, 1).projection());
            assertEquals(1, site.posts.get());
        }
    }

    @Test
    void settledActualOver37632CannotFitAnotherReservation() throws Exception {
        try (var site = new Site(directory)) {
            site.largeUsage = true;
            var session = site.start(() -> "fixture", ignored -> {});
            var result = site.run(session, 0);
            assertEquals("TOOL_RESULT", result.code());
            assertTrue(result.accounting().estimatedMicros() > 37_632);
            site.record(0, result);
            session.acceptRow();
            assertEquals("MODEL_RECOVERY_BUDGET", site.run(session, 1).code());
            assertEquals(1, site.posts.get());
        }
    }

    @Test
    void withdrawalFromCredentialCallbackLeavesConfirmedVoidAndNoPost() throws Exception {
        try (var site = new Site(directory)) {
            var session = site.start(() -> {
                site.withdraw();
                return "fixture";
            }, ignored -> {});
            assertVoid(site, site.run(session, 0));
            System.out.println("recovery credential callback wire=0 projection=0");
        }
    }

    @Test
    void withdrawalWhileBeginSendWaitsOnMysqlLeavesConfirmedVoidAndNoPost() throws Exception {
        try (var site = new Site(directory); Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            var session = site.start(() -> {
                try (var stmt = blocker.prepareStatement("SELECT owner_id FROM ax_model_account WHERE owner_id=1 AND root_key='' FOR UPDATE")) {
                    try (var result = stmt.executeQuery()) {
                        assertTrue(result.next());
                    }
                } catch (java.sql.SQLException failure) {
                    throw new AssertionError(failure);
                }
                return "fixture";
            }, ignored -> {});
            var run = new FutureTask<>(() -> site.run(session, 0));
            Thread worker = Thread.ofPlatform().daemon().start(run);
            try {
                awaitStack(worker, "beginSend", "com.mysql.");
                site.withdraw();
            } finally {
                blocker.rollback();
            }
            assertVoid(site, run.get(15, TimeUnit.SECONDS));
            System.out.println("recovery beginSend MySQL row-lock wait observed, wire=0 projection=0");
        }
    }

    @Test
    void withdrawalWhileLastJournalLockWaitsLeavesConfirmedVoidAndNoPost() throws Exception {
        withdrawWhileLocked("requireCurrentApproval", directory.resolve("recovery-journal.json.lock"), Site::withdraw);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void approvalDeletionOrReplacementAfterFinalGenericCheckLeavesVoid(boolean delete) throws Exception {
        Path approval = directory.resolve("recovery-approval.json");
        withdrawWhileLocked("requireSend", AxRecoveryLocalInputs.path(directory, AxMetadataRecoveryEvidence.ROOT_JOURNAL + ".lock"),
                ignored -> alter(approval, delete));
    }

    private void withdrawWhileLocked(String method, Path witness, java.util.function.Consumer<Site> revoke) throws Exception {
        try (var site = new Site(directory)) {
            Path ready = directory.resolve("lock-ready");
            Path release = directory.resolve("lock-release");
            AtomicReference<Process> holder = new AtomicReference<>();
            var session = site.start(() -> "fixture", count -> {
                if (count != 3) return;
                try {
                    holder.set(new ProcessBuilder("python3", "-c", """
                            import pathlib,sys,fcntl,time
                            with open(sys.argv[1], 'r+b') as f:
                                fcntl.lockf(f, fcntl.LOCK_EX)
                                pathlib.Path(sys.argv[2]).touch()
                                until = time.monotonic() + 15
                                while not pathlib.Path(sys.argv[3]).exists() and time.monotonic() < until:
                                    time.sleep(.01)
                            """, witness.toString(),
                            ready.toString(), release.toString()).start());
                    waitUntil(() -> Files.exists(ready));
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            });
            var run = new FutureTask<>(() -> site.run(session, 0));
            Thread worker = Thread.ofPlatform().daemon().start(run);
            try {
                waitUntil(() -> Files.exists(ready));
                awaitStack(worker, method, "sun.nio.ch.FileChannelImpl");
                revoke.accept(site);
            } finally {
                Files.writeString(release, "release");
                if (holder.get() != null) assertTrue(holder.get().waitFor(5, TimeUnit.SECONDS));
            }
            assertVoid(site, run.get(15, TimeUnit.SECONDS));
            System.out.println("recovery " + method + " fcntl wait observed, wire=0 projection=0");
        }
    }

    @Test
    void withdrawalAfterPostBlocksProjectionButPreservesCostOnlyRead() throws Exception {
        withdrawOnResponse(Site::withdraw);
    }

    @ParameterizedTest
    @ValueSource(strings = {"recovery-approval.json", "local-parent-gate.json"})
    void changedApprovalOrParentGateAfterPostBlocksProjectionAndPreservesCost(String artifact) throws Exception {
        withdrawOnResponse(ignored -> alter(directory.resolve(artifact), artifact.equals("recovery-approval.json")));
    }

    private void withdrawOnResponse(java.util.function.Consumer<Site> revoke) throws Exception {
        try (var site = new Site(directory)) {
            site.beforeReply = () -> revoke.accept(site);
            var session = site.start(() -> "fixture", ignored -> {});
            var first = site.run(session, 0);
            var binding = site.lastBinding;
            assertNull(first.projection());
            assertEquals("SETTLED", first.accounting().state());
            assertEquals("MODEL_COST_RECONCILED", session.costs(site.fixture.context(0), site.goal(0), binding).code());
            assertNull(site.run(session, 1).projection());
            assertEquals(1, site.posts.get());
            assertEquals(0, site.projections.get());
            System.out.println("recovery response withdrawal wire=1 projection=0 cost=SETTLED next-wire=0");
        }
    }

    private static void alter(Path file, boolean delete) {
        try {
            if (delete) Files.delete(file);
            else Files.writeString(file, "{\"withdrawn\":true}");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    @Test
    void guardedDirectReplayAfterWithdrawalNeverExposesSavedProjection() throws Exception {
        try (var site = new Site(directory)) {
            var revoked = new AtomicBoolean();
            var model = site.direct(() -> {}, () -> LiveApproval.require(!revoked.get(), "TEST_REVOKED"));
            var context = site.fixture.context(0);
            var binding = binding();
            assertEquals("TOOL_RESULT", model.run(context, site.goal(0), binding).code());
            revoked.set(true);
            var replay = model.run(context, site.goal(0), binding);
            assertEquals("TEST_REVOKED", replay.code());
            assertNull(replay.projection());
            assertEquals("MODEL_COST_RECONCILED", model.reconcileCosts(context, site.goal(0), binding).code());
            assertEquals(1, site.posts.get());
            assertEquals(1, site.projections.get());
        }
    }

    @Test
    void deadlineIsCheckedAgainAfterFinalGuardReturns() throws Exception {
        try (var site = new Site(directory)) {
            var original = site.fixture.context(0);
            Instant deadline = Instant.now().plusSeconds(3);
            var context = new RunContext(original.runId(), original.caseId(), original.repetition(), original.ownerId(),
                    original.epoch(), deadline, original.fixtureHash());
            var entered = new AtomicBoolean();
            var model = site.direct(() -> {
                entered.set(true);
                waitUntil(() -> !Instant.now().isBefore(deadline));
            }, () -> fail("projection permit must not run"));
            assertVoid(site, model.run(context, site.goal(0), binding()));
            assertTrue(entered.get());
        }
    }

    private static void assertVoid(Site site, Outcome result) {
        assertNull(result.projection());
        assertNotNull(result.accounting(), result.code());
        assertEquals("VOID", result.accounting().state(), result.code());
        assertEquals(0, site.posts.get());
        assertEquals(0, site.projections.get());
    }

    private static void awaitStack(Thread worker, String method, String classPrefix) {
        waitUntil(() -> {
            boolean call = false;
            boolean wait = false;
            for (var frame : worker.getStackTrace()) {
                call |= frame.getMethodName().equals(method);
                wait |= frame.getClassName().startsWith(classPrefix);
            }
            return call && wait;
        });
    }

    private static void waitUntil(Supplier<Boolean> ready) {
        var limit = System.nanoTime() + Duration.ofSeconds(8).toNanos();
        while (!ready.get() && System.nanoTime() < limit) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new AssertionError(failure);
            }
        }
        assertTrue(ready.get(), "expected synchronization point was not observed");
    }

    private static final class Site implements AutoCloseable {
        final AtomicInteger posts = new AtomicInteger();
        final AtomicInteger projections = new AtomicInteger();
        final AtomicInteger verifications = new AtomicInteger();
        final HttpServer server;
        final Fixture fixture;
        final String receipt = java.util.UUID.randomUUID().toString().replace("-", "");
        volatile int status = 200;
        volatile Runnable beforeReply = () -> {};
        volatile boolean largeUsage;
        Binding lastBinding;

        Site(Path directory) throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            fixture = new Fixture(directory, server.getAddress().getPort());
            server.createContext("/v1/responses", exchange -> {
                int index = posts.getAndIncrement();
                try (exchange) {
                    exchange.getRequestBody().readAllBytes();
                    beforeReply.run();
                    var reply = response("resp_" + receipt + index, "call_" + receipt + index, goal(index));
                    reply.put("frequency_penalty", -0.25);
                    reply.put("presence_penalty", 2);
                    if (largeUsage) {
                        var usage = (tools.jackson.databind.node.ObjectNode) reply.get("usage");
                        usage.put("input_tokens", 400_000).put("total_tokens", 400_040);
                        usage.set("input_tokens_details", SalesModelProtocol.tree("{\"cached_tokens\":0,\"cache_write_tokens\":0}"));
                    }
                    byte[] body = reply.toString().getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(status, body.length);
                    exchange.getResponseBody().write(body);
                }
            });
            server.start();
        }

        Goal goal(int index) {
            return fixture.goals.get(fixture.context(index).caseId());
        }

        AxMetadataRecovery.Session start(Supplier<String> credential, IntConsumer verify) {
            var recovery = fixture.recovery();
            recovery.prepare();
            return recovery.start(dataSource, read(verify), credential);
        }

        LiveSalesEvaluation direct(Runnable send, Runnable projection) {
            Path approval = fixture.directory.resolve("direct-approval.json");
            Path journal = fixture.directory.resolve("direct-journal.json");
            var context = fixture.context(0);
            initializeLoopback(approval, journal, fixture.port, context.ownerId(), context.epoch(), fixture.expiry,
                    context.fixtureHash(), fixture.goals, 2, 268_516);
            var permit = new DispatchPermit() {
                @Override public void requireStart(RunContext context, Goal goal, Binding binding) {}
                @Override public void requireSend(RunContext context, Goal goal, Binding binding) { send.run(); }
                @Override public void requireProjection(RunContext context, Goal goal, Binding binding) { projection.run(); }
            };
            return loopbackGuarded(dataSource, read(ignored -> {}), fixture.port, approval, journal, () -> "fixture", permit);
        }

        private FrozenSalesRead read(IntConsumer verify) {
            return new FrozenSalesRead() {
                @Override
                public void verify(RunContext context, Goal goal, Binding binding) {
                    verify.accept(verifications.incrementAndGet());
                }

                @Override
                public Projection read(RunContext context, Goal goal, Binding binding) {
                    projections.incrementAndGet();
                    return new Projection(1, "700");
                }
            };
        }

        Outcome run(AxMetadataRecovery.Session session, int index) {
            lastBinding = binding();
            return session.run(fixture.context(index), goal(index), lastBinding);
        }

        void withdraw() {
            try {
                fixture.withdraw();
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }

        void record(int index, Outcome outcome) throws IOException {
            String line = json(Map.of(
                    "caseId", fixture.context(index).caseId(), "status", "PASS", "model", Map.of(
                            "code", outcome.code(), "accounting", outcome.accounting()), "requests", 1,
                    "toolReadAttempts", 1, "toolResults", 1, "preparationPurchaseAggregates", 1,
                    "additionalPurchaseAggregates", 0)) + "\n";
            Files.writeString(fixture.directory.resolve("progress").resolve(fixture.context(index).caseId() + ".row.json"),
                    line, java.nio.file.StandardOpenOption.CREATE_NEW);
            Files.writeString(fixture.directory.resolve("holdout-cases.jsonl"), line, java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
        }

        @Override public void close() {
            server.stop(0);
            fixture.assertAncestorsUnchanged();
        }
    }
}
