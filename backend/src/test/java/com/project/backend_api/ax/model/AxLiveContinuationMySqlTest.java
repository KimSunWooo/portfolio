package com.project.backend_api.ax.model;

import com.sun.net.httpserver.HttpServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntConsumer;

import static com.project.backend_api.ax.model.AxLiveResponsesContractTest.response;
import static com.project.backend_api.ax.model.AxLiveContinuationTest.SOURCE_FILE;
import static com.project.backend_api.ax.model.LiveSalesEvaluation.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.hash;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class AxLiveContinuationMySqlTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withLabel("portfolio.ax.fixture", "m2-live-continuation");
    private static final AtomicLong OWNERS = new AtomicLong(9900);
    private static DriverManagerDataSource dataSource;
    @TempDir Path folder;

    @BeforeAll
    static void migrate() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        Flyway.configure().dataSource(dataSource).load().migrate();
    }

    @Test
    void eightOrderedCasesProduceEightLocalPostsAndTotalTwentyFour() throws Exception {
        try (var fixture = new Evaluation(folder, false)) {
            var runner = fixture.open(ignored -> {});
            for (int i = 0; i < 8; i++) {
                Outcome outcome = runner.run(fixture.context(i), fixture.goal(i), binding());
                assertEquals("TOOL_RESULT", outcome.code(), "child case " + i);
                assertEquals(i + 1, fixture.posts.get());
                assertEquals(i + 1, fixture.reads.get());
            }
            Outcome ninth = runner.run(fixture.context(0), fixture.goal(0), binding());
            assertEquals("MODEL_CASE_CONFLICT", ninth.code());
            assertEquals(8, runner.httpAttempts());
            assertEquals(8, fixture.posts.get());
            var totals = runner.continuationTotals();
            assertEquals(24, totals.totalActual().calls());
            assertEquals(8, totals.childActual().calls());
            assertEquals(0, totals.held().calls());
            assertEquals(0, totals.debt().calls());
            assertThrows(LiveApproval.Rejected.class, fixture.parent.plan()::open);
            var accounting = LiveModelRun.continuation(dataSource, fixture.guard(ignored -> {}),
                    fixture.parent.plan().accounting(), null, null);
            assertEquals("MODEL_ACCOUNTING_ONLY", accounting.run(fixture.context(0), fixture.goal(0), binding()).code());
            assertEquals(0, accounting.httpAttempts());
        }
    }

    @Test
    void witnessChangeAfterBeginSendCheckPreventsAnyTransport() throws Exception {
        try (var fixture = new Evaluation(folder, false)) {
            Path witness = fixture.parent.artifact("journal.json.lock");
            byte[] initialWitness = Files.readAllBytes(witness);
            var runner = fixture.open(verifyCount -> {
                if (verifyCount == 3) overwrite(witness, initialWitness);
            });
            Outcome denied = runner.run(fixture.context(0), fixture.goal(0), binding());
            assertEquals("MODEL_JOURNAL_ROLLBACK", denied.code());
            assertEquals(0, runner.httpAttempts());
            assertEquals(0, fixture.posts.get());
            assertEquals(0, fixture.reads.get());
        }
    }

    @Test
    void uncertainTransportPreservesTheHoldAndPreventsTheNextPost() throws Exception {
        try (var fixture = new Evaluation(folder, true)) {
            Binding first = binding();
            var runner = fixture.open(ignored -> {});
            Outcome unknown = runner.run(fixture.context(0), fixture.goal(0), first);
            assertEquals("MODEL_HTTP_STATUS", unknown.code());
            assertEquals("UNKNOWN", unknown.accounting().state());
            assertEquals("MODEL_APPROVAL_UNKNOWN", runner.run(fixture.context(1), fixture.goal(1), binding()).code());
            var accounting = LiveModelRun.continuation(dataSource, fixture.guard(ignored -> {}),
                    fixture.parent.plan().accounting(), null, null);
            assertEquals("MODEL_APPROVAL_UNKNOWN", accounting.reconcileCosts(fixture.context(0), fixture.goal(0), first).code());
            assertEquals(ResponsesHttp.UPPER.micros(), runner.continuationTotals().held().micros());
            assertEquals(1, fixture.posts.get());
            assertEquals(0, fixture.reads.get());
            assertEquals(0, accounting.httpAttempts());
        }
    }

    @Test
    void restoringJournalAndWitnessTogetherBlocksSendAndRestartedAccountingAfterSettledOrUnknown() throws Exception {
        for (boolean uncertain : new boolean[] {false, true}) {
            Path path = Files.createDirectory(folder.resolve(uncertain ? "unknown" : "settled"));
            try (var fixture = new Evaluation(path, uncertain)) {
                Path journal = fixture.parent.artifact("journal.json");
                Path witness = fixture.parent.artifact("journal.json.lock");
                byte[] earlierJournal = Files.readAllBytes(journal);
                byte[] earlierWitness = Files.readAllBytes(witness);
                var runner = fixture.open(ignored -> {});
                assertEquals(uncertain ? "MODEL_HTTP_STATUS" : "TOOL_RESULT",
                        runner.run(fixture.context(0), fixture.goal(0), binding()).code());
                overwrite(journal, earlierJournal);
                overwrite(witness, earlierWitness);
                assertEquals("MODEL_CONTINUATION_PROGRESS", runner.run(fixture.context(1), fixture.goal(1), binding()).code());
                assertEquals("MODEL_CONTINUATION_PROGRESS", assertThrows(LiveApproval.Rejected.class,
                        fixture.parent.plan()::accounting).getMessage());
                assertEquals("MODEL_CONTINUATION_PROGRESS", assertThrows(LiveApproval.Rejected.class,
                        runner::continuationTotals).getMessage());
                assertEquals(1, runner.httpAttempts());
                assertEquals(1, fixture.posts.get());
            }
        }
    }

    @Test
    void consentRevocationStopsNextPostAndPreservesSettledAccountingWithoutRead() throws Exception {
        try (var fixture = new Evaluation(folder, false)) {
            var runner = fixture.open(ignored -> {});
            Binding first = binding();
            assertEquals("TOOL_RESULT", runner.run(fixture.context(0), fixture.goal(0), first).code());
            Files.writeString(fixture.parent.execution("consent.json"), "{\"approved\":false}");
            assertEquals("MODEL_CONTINUATION_EVIDENCE", runner.run(fixture.context(1), fixture.goal(1), binding()).code());
            fixture.assertAccountingOnly(first);
            assertEquals(1, runner.httpAttempts());
            assertEquals(1, fixture.posts.get());
            assertEquals(1, fixture.reads.get());
        }
    }

    @Test
    void gateRevocationAfterBeginSendStopsTransportAndLeavesPriorCostVisible() throws Exception {
        try (var fixture = new Evaluation(folder, false)) {
            var revokeAt = new AtomicInteger(-1);
            var runner = fixture.open(verifyCount -> {
                if (verifyCount == revokeAt.get()) overwrite(fixture.parent.execution("evaluation-gate.json"),
                        "{\"status\":\"BLOCKED\"}".getBytes(StandardCharsets.UTF_8));
            });
            Binding first = binding();
            assertEquals("TOOL_RESULT", runner.run(fixture.context(0), fixture.goal(0), first).code());
            revokeAt.set(fixture.verifications.get() + 3);
            Outcome denied = runner.run(fixture.context(1), fixture.goal(1), binding());
            assertEquals("MODEL_CONTINUATION_EVIDENCE", denied.code());
            assertEquals("VOID", denied.accounting().state());
            fixture.assertAccountingOnly(first);
            assertEquals(1, runner.httpAttempts());
            assertEquals(1, fixture.posts.get());
            assertEquals(1, fixture.reads.get());
        }
    }

    @Test
    void changedSourceWithUnchangedManifestBlocksOpenWithoutAnyPost() throws Exception {
        try (var fixture = new Evaluation(folder, false)) {
            String manifest = Files.readString(fixture.parent.execution("source.sha256"));
            Files.write(fixture.parent.execution(SOURCE_FILE), new byte[]{(byte) 0xFF, 0x00, 0x02});
            var denied = assertThrows(LiveApproval.Rejected.class, () -> fixture.open(ignored -> {}));
            assertEquals("MODEL_CONTINUATION_EVIDENCE", denied.getMessage());
            assertFalse(Files.exists(fixture.parent.artifact("started")));
            assertEquals(0, fixture.posts.get());
            assertEquals(manifest, Files.readString(fixture.parent.execution("source.sha256")));
        }
    }

    @Test
    void sourceChangeAfterBeginSendBlocksNextPostAndPreservesPriorAccounting() throws Exception {
        try (var fixture = new Evaluation(folder, false)) {
            String manifest = Files.readString(fixture.parent.execution("source.sha256"));
            var changeAt = new AtomicInteger(-1);
            var runner = fixture.open(verifyCount -> {
                if (verifyCount == changeAt.get()) overwrite(fixture.parent.execution(SOURCE_FILE),
                        new byte[]{(byte) 0xFF, 0x00, 0x02});
            });
            Binding first = binding();
            assertEquals("TOOL_RESULT", runner.run(fixture.context(0), fixture.goal(0), first).code());
            changeAt.set(fixture.verifications.get() + 3);
            Outcome denied = runner.run(fixture.context(1), fixture.goal(1), binding());
            assertEquals("MODEL_CONTINUATION_EVIDENCE", denied.code());
            assertEquals("VOID", denied.accounting().state());
            fixture.assertAccountingOnly(first);
            assertEquals(1, runner.httpAttempts());
            assertEquals(1, fixture.posts.get());
            assertEquals(1, fixture.reads.get());
            assertEquals(manifest, Files.readString(fixture.parent.execution("source.sha256")));
        }
    }

    @Test
    void expiredExecutionRemainsAvailableForReceiptReconciliationWithoutReadOrSend() throws Exception {
        try (var fixture = new Evaluation(folder, false, 4)) {
            var runner = fixture.open(ignored -> {});
            Binding first = binding();
            assertEquals("TOOL_RESULT", runner.run(fixture.context(0), fixture.goal(0), first).code());
            Duration remaining = Duration.between(Instant.now(), fixture.parent.spec().expiresAt()).plusMillis(10);
            if (!remaining.isNegative()) Thread.sleep(remaining);
            assertEquals("MODEL_APPROVAL_SCOPE", runner.run(fixture.context(1), fixture.goal(1), binding()).code());
            fixture.assertAccountingOnly(first);
            assertEquals(1, runner.httpAttempts());
            assertEquals(1, fixture.posts.get());
            assertEquals(1, fixture.reads.get());
        }
    }

    private static void overwrite(Path path, byte[] bytes) {
        try {
            Files.write(path, bytes);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static Binding binding() {
        return new Binding(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1,
                hash("artifact"), hash("checkpoint"), Instant.now());
    }

    private static final class Evaluation implements AutoCloseable {
        final HttpServer server;
        final AxLiveContinuationTest.ParentFixture parent;
        final AtomicInteger posts = new AtomicInteger();
        final AtomicInteger reads = new AtomicInteger();
        final AtomicInteger verifications = new AtomicInteger();

        Evaluation(Path path, boolean uncertain) throws Exception {
            this(path, uncertain, 180);
        }

        Evaluation(Path path, boolean uncertain, long validSeconds) throws Exception {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            try {
                parent = AxLiveContinuationTest.parent(path, server.getAddress().getPort(), OWNERS.incrementAndGet(), validSeconds);
                parent.plan().prepare();
                server.createContext("/v1/responses", exchange -> {
                    try (exchange) {
                        int index = posts.getAndIncrement();
                        exchange.getRequestBody().readAllBytes();
                        if (uncertain) {
                            exchange.sendResponseHeaders(503, -1);
                            return;
                        }
                        byte[] bytes = response("resp_child_" + index, "call_child_" + index, goal(index))
                                .toString().getBytes(StandardCharsets.UTF_8);
                        exchange.sendResponseHeaders(200, bytes.length);
                        exchange.getResponseBody().write(bytes);
                    }
                });
                server.start();
            } catch (Exception failure) {
                server.stop(0);
                throw failure;
            }
        }

        Goal goal(int index) { return parent.spec().allowedCases().get("child" + index); }

        RunContext context(int index) {
            var spec = parent.spec();
            return new RunContext(spec.runId(), "child" + index, 1, spec.ownerId(), spec.epoch(), spec.expiresAt(),
                    spec.fixtureHash());
        }

        FrozenSalesRead guard(IntConsumer onVerify) {
            return new FrozenSalesRead() {
                public void verify(RunContext context, Goal goal, Binding binding) {
                    onVerify.accept(verifications.incrementAndGet());
                }

                public Projection read(RunContext context, Goal goal, Binding binding) {
                    reads.incrementAndGet();
                    return new Projection(17, "1700");
                }
            };
        }

        LiveModelRun open(IntConsumer onVerify) {
            return LiveModelRun.continuation(dataSource, guard(onVerify), parent.plan().open(),
                    null, new ResponsesHttp(parent.port(), null));
        }

        void assertAccountingOnly(Binding first) {
            var accounting = LiveModelRun.continuation(dataSource, guard(ignored -> {}), parent.plan().accounting(), null, null);
            assertEquals("MODEL_COST_RECONCILED", accounting.reconcileCosts(context(0), goal(0), first).code());
            assertEquals(17, accounting.continuationTotals().totalActual().calls());
            assertEquals("MODEL_ACCOUNTING_ONLY", accounting.run(context(1), goal(1), binding()).code());
            assertEquals(0, accounting.httpAttempts());
        }

        public void close() { server.stop(0); }
    }
}
