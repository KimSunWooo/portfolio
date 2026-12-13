package com.project.backend_api.ax.model;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static com.project.backend_api.ax.model.AxLiveResponsesContractTest.GOAL;
import static com.project.backend_api.ax.model.AxLiveResponsesContractTest.response;
import static com.project.backend_api.ax.model.LiveSalesEvaluation.*;
import static com.project.backend_api.ax.model.ModelLedger.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;
import static org.junit.jupiter.api.Assertions.*;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

@Testcontainers
class AxLiveModelMySqlTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withLabel("portfolio.ax.fixture", "m2-live-adapter");
    private static final AtomicLong OWNERS = new AtomicLong(7000);
    private static final String FIXTURE = hash("synthetic-live-mysql");
    private static final Projection PROJECTION = new Projection(17, "98765432101234567890");
    private static DriverManagerDataSource dataSource;
    private static JdbcTemplate jdbc;

    @TempDir Path folder;

    @BeforeAll
    static void start() {
        dataSource = migrate(MYSQL);
        jdbc = new JdbcTemplate(dataSource);
    }

    @Test
    void replayReadsNoProjectionAndRevokedAuthorityBlocksBothPaths() throws Exception {
        try (var fixture = new Fixture(folder, 2)) {
            RunContext context = fixture.context("one");
            Binding binding = fixture.binding();
            var run = fixture.evaluation(dataSource);
            Outcome original = run.run(context, GOAL, binding);
            assertEquals("TOOL_RESULT", original.code());
            assertEquals(PROJECTION, original.projection());
            assertEquals("SETTLED", original.accounting().state());
            assertEquals(29L, original.accounting().estimatedMicros());
            assertEquals(1, fixture.calls.get());
            assertEquals(1, run.httpAttempts());
            assertEquals(1, fixture.reads.get());
            assertEquals(tree(new String(ResponsesHttp.body(GOAL), StandardCharsets.UTF_8)),
                    tree(fixture.body.get()));
            assertFalse(fixture.body.get().contains(binding.artifactId().toString()));
            assertFalse(fixture.body.get().contains(FIXTURE));
            assertFalse(fixture.body.get().contains(PROJECTION.salesAmount()));
            assertFalse(Files.readString(fixture.journal).contains(PROJECTION.salesAmount()));
            String routing = jdbc.queryForObject("SELECT routing_reasons FROM ax_model_dispatch WHERE owner_id=?",
                    String.class, fixture.owner);
            assertNotNull(routing);
            assertFalse(routing.contains("private_"));
            assertFalse(routing.contains("resp_fixed"));
            assertEquals(original, fixture.evaluation(dataSource).run(context, GOAL, binding));
            assertEquals(1, fixture.calls.get());
            assertEquals(1, fixture.reads.get());

            fixture.allowed.set(false);
            assertEquals("FROZEN_REJECTED", run.run(context, GOAL, binding).code());
            assertEquals("FROZEN_REJECTED", run.run(fixture.context("two"), GOAL, fixture.binding()).code());
            assertEquals(1, fixture.calls.get());
            assertEquals(1, fixture.reads.get());
        }
    }

    @Test
    void providerCallReuseAcrossDispatchesIsRejectedBeforeAnotherProjection() throws Exception {
        try (var fixture = new Fixture(folder, 3)) {
            var run = fixture.evaluation(dataSource);
            assertEquals("TOOL_RESULT", run.run(fixture.context("one"), GOAL, fixture.binding()).code());
            fixture.reply.set(response("resp_other", "call_fixed", GOAL).toString());
            assertEquals("MODEL_RECEIPT_CONFLICT", run.run(fixture.context("two"), GOAL, fixture.binding()).code());
            assertTrue(Set.of("MODEL_SLOT", "MODEL_APPROVAL_UNKNOWN", "MODEL_BUDGET").contains(
                    run.run(fixture.context("third"), GOAL, fixture.binding()).code()));
            assertEquals(2, fixture.calls.get());
            assertEquals(1, fixture.reads.get());
            assertEquals(ResponsesHttp.UPPER.micros(), held(fixture.owner));
        }
    }

    @Test
    void databaseReceiptLookupRejectsResponseOrCallCollisionUnderSharedOwnerLock() throws Exception {
        try (var fixture = new Fixture(folder, 3)) {
            var ledger = new ModelLedger(jdbc, new DataSourceTransactionManager(dataSource));
            var approved = LiveApproval.load(fixture.approval, fixture.journal, loopbackEndpoint(fixture.port()),
                    LiveApproval.LOOPBACK, null);
            var first = new Key(new Root(fixture.owner, UUID.randomUUID(), 0, fixture.deadline), hash("one"));
            var second = new Key(new Root(fixture.owner, UUID.randomUUID(), 0, fixture.deadline), hash("two"));
            var usage = new ResponsesHttp.Usage(100, 40, 0, 0, 0, 30);
            var receipt = new LiveEvidence(approved.digest(), hash("vendor-response"), List.of(hash("vendor-call")), hash("args"),
                    ResponsesHttp.MODEL, "default", usage);
            ledger.reserveLive(first, hash("first"), approved);
            assertTrue(ledger.beginSend(first, ignored -> true));
            assertEquals(State.SETTLED, ledger.completeLive(first, receipt, hash("action"), () ->
                    new ToolOutcome("TOOL_RESULT", json(PROJECTION))).state());
            assertEquals(State.SETTLED, ledger.completeLive(first, receipt, hash("action"),
                    () -> fail("receipt must replay")).state());
            var changed = new LiveEvidence(approved.digest(), receipt.proof(), receipt.calls(), hash("changed-args"),
                    ResponsesHttp.MODEL, "default", usage);
            assertEquals("MODEL_RECEIPT_CONFLICT", assertThrows(Rejected.class, () ->
                    ledger.completeLive(first, changed, hash("action"), () -> fail("must not read"))).getMessage());

            ledger.reserveLive(second, hash("second"), approved);
            assertTrue(ledger.beginSend(second, ignored -> true));
            assertEquals("MODEL_RECEIPT_CONFLICT", assertThrows(Rejected.class, () ->
                    ledger.completeLive(second, receipt, hash("new-action"), () -> fail("must not read"))).getMessage());
            var newResponse = new LiveEvidence(approved.digest(), hash("other-response"), receipt.calls(), hash("args"),
                    ResponsesHttp.MODEL, "default", usage);
            assertEquals("MODEL_RECEIPT_CONFLICT", assertThrows(Rejected.class, () ->
                    ledger.completeLive(second, newResponse, hash("other-action"), () -> fail("must not read"))).getMessage());
            assertEquals(State.SENDING, ledger.lookup(second).state());
        }
    }

    @Test
    void lateReceiptReconcilesBothLedgersWithoutReadingTheTool() throws Exception {
        try (var fixture = new Fixture(folder, 2)) {
            var ledger = new ModelLedger(jdbc, new DataSourceTransactionManager(dataSource));
            var approved = LiveApproval.load(fixture.approval, fixture.journal, loopbackEndpoint(fixture.port()),
                    LiveApproval.LOOPBACK, null);
            var context = fixture.context("one");
            var binding = fixture.binding();
            var key = new Key(new Root(fixture.owner, binding.goalId(), 0, fixture.deadline),
                    LiveModelRun.requestKey(approved.digest(), context));
            String fingerprint = LiveModelRun.fingerprint(approved.digest(), context, GOAL, binding);
            var journal = new ApprovalJournal(fixture.journal, approved);
            ledger.reserveLive(key, fingerprint, approved);
            assertTrue(journal.reserve(key.request(), fingerprint, hash("live-root|" + binding.goalId())));
            assertTrue(ledger.beginSend(key, ignored -> true));
            assertEquals(State.UNKNOWN, ledger.reconcile(key, Receipt.uncertain()).state());
            var usage = new ResponsesHttp.Usage(100, 40, 0, 0, 0, 30);
            var evidence = new LiveEvidence(approved.digest(), hash("provider-response"), List.of(hash("provider-call")),
                    hash("args"), ResponsesHttp.MODEL, "default", usage);
            var unpriced = new LiveEvidence(evidence.approval(), evidence.proof(), evidence.calls(), evidence.argumentBinding(),
                    evidence.servedModel(), evidence.servedTier(), null);
            journal.stage(key.request(), fingerprint, unpriced);
            journal.stage(key.request(), fingerprint, evidence);
            for (int times = 0; times < 2; times++) {
                Dispatch settled = ledger.completeLive(key, evidence, hash("action"), () -> fail("late tool execution"));
                assertEquals(State.SETTLED, settled.state());
                assertEquals("RESULT_UNCONFIRMED", settled.actionCode());
                assertEquals(usage.actual(), settled.actual());
                assertNull(settled.projection());
            }
            assertNull(journal.prior(key.request(), fingerprint).actual());
            var evaluation = fixture.evaluation(dataSource);
            jdbc.update("UPDATE ax_model_dispatch SET actual_micros=31 WHERE owner_id=?", fixture.owner);
            Reconciliation inconsistent = evaluation.reconcileCosts(context, GOAL, binding);
            assertEquals("MODEL_LEDGER_DIVERGED", inconsistent.code());
            assertNull(inconsistent.accounting().estimatedMicros());
            assertEquals(ResponsesHttp.UPPER.micros(), inconsistent.accounting().heldMicros());
            assertNull(journal.prior(key.request(), fingerprint).actual());
            jdbc.update("UPDATE ax_model_dispatch SET actual_micros=30 WHERE owner_id=?", fixture.owner);
            for (int times = 0; times < 2; times++) {
                Reconciliation replay = evaluation.reconcileCosts(context, GOAL, binding);
                assertEquals("RESULT_UNCONFIRMED", replay.code());
                assertEquals(30L, replay.accounting().estimatedMicros());
            }
            assertEquals(usage.actual(), journal.prior(key.request(), fingerprint).actual());
            assertEquals(0, fixture.reads.get());
            assertEquals(0, held(fixture.owner));
            assertEquals(30L, jdbc.queryForObject("SELECT spent_micros FROM ax_model_account WHERE owner_id=? AND root_key=''",
                    Long.class, fixture.owner));
            assertEquals(0, fixture.calls.get());
        }
    }

    @Test
    void fileSettlementInterruptionAfterDatabaseCommitRecoversTheOriginalReceiptOnce() throws Exception {
        try (var fixture = new Fixture(folder, 2);
             var channel = FileChannel.open(fixture.journal.resolveSibling("journal.json.lock"), READ, WRITE)) {
            var lock = new AtomicReference<FileLock>();
            fixture.onRead.set(() -> {
                try {
                    lock.set(channel.lock());
                } catch (IOException failure) {
                    throw new IllegalStateException(failure);
                }
            });
            var context = fixture.context("one");
            var binding = fixture.binding();
            Outcome interrupted;
            try {
                interrupted = fixture.evaluation(dataSource).run(context, GOAL, binding);
            } finally {
                if (lock.get() != null) lock.get().release();
            }
            assertEquals("MODEL_JOURNAL_FILE", interrupted.code());
            assertNull(interrupted.projection());
            assertNull(interrupted.accounting().estimatedMicros());
            assertEquals(ResponsesHttp.UPPER.micros(), interrupted.accounting().heldMicros());
            assertEquals(0L, held(fixture.owner));
            assertEquals(1, fixture.calls.get());
            assertEquals(1, fixture.reads.get());

            var restarted = fixture.evaluation(dataSource);
            Outcome recovered = restarted.run(context, GOAL, binding);
            assertEquals("TOOL_RESULT", recovered.code());
            assertEquals(PROJECTION, recovered.projection());
            assertEquals(29L, recovered.accounting().estimatedMicros());
            assertEquals(0L, recovered.accounting().heldMicros());
            assertEquals(recovered, restarted.run(context, GOAL, binding));
            assertEquals(29L, jdbc.queryForObject("SELECT spent_micros FROM ax_model_account WHERE owner_id=? AND root_key=''",
                    Long.class, fixture.owner));
            assertEquals(0, restarted.httpAttempts());
            assertEquals(1, fixture.calls.get());
            assertEquals(1, fixture.reads.get());
        }
    }

    @Test
    void expiryRevocationAndApprovalRemovalWhileHttpPreparationWaitsPreventAnyPost() throws Exception {
        for (String scenario : List.of("expiry", "revoke", "approval")) {
            Path directory = Files.createDirectory(folder.resolve(scenario));
            try (var fixture = new Fixture(directory, 2); var pool = Executors.newSingleThreadExecutor()) {
                var started = new CountDownLatch(1);
                var proceed = new CountDownLatch(1);
                var runner = LiveModelRun.loopback(dataSource, fixture.guard(), fixture.port(),
                        fixture.approval, fixture.journal, () -> {
                            started.countDown();
                            try {
                                if (!proceed.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("fixture timeout");
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                                throw new IllegalStateException("fixture interrupted");
                            }
                            return "fixture-only";
                        });
                RunContext context = fixture.context("one");
                if ("expiry".equals(scenario)) {
                    context = new RunContext(context.runId(), context.caseId(), context.repetition(), context.ownerId(),
                            context.epoch(), Instant.now().plusSeconds(3), context.fixtureHash());
                }
                RunContext fixed = context;
                var future = pool.submit(() -> runner.run(fixed, GOAL, fixture.binding()));
                try {
                    assertTrue(started.await(5, TimeUnit.SECONDS));
                    switch (scenario) {
                        case "expiry" -> Thread.sleep(Math.max(1L, Duration.between(Instant.now(),
                                context.deadline()).toMillis() + 50L));
                        case "revoke" -> fixture.allowed.set(false);
                        case "approval" -> Files.delete(fixture.approval);
                        default -> fail("unknown fixture scenario");
                    }
                } finally {
                    proceed.countDown();
                }
                var outcome = future.get(10, TimeUnit.SECONDS);
                assertTrue(Set.of("MODEL_APPROVAL_SCOPE", "FROZEN_REJECTED", "MODEL_JOURNAL_FILE", "MODEL_SEND_BLOCKED")
                        .contains(outcome.code()));
                assertEquals(0, fixture.calls.get());
                assertEquals(0, fixture.reads.get());
                assertEquals(0, runner.httpAttempts());
            }
        }
    }

    @Test
    void changesWhileFrozenVerificationWaitsOnMySqlBlockThePostAndUnwindProvenUnsentReservations() throws Exception {
        for (String scenario : List.of("approval", "revoke", "expiry", "witness")) {
            Path directory = Files.createDirectory(folder.resolve("gate-" + scenario));
            try (var fixture = new Fixture(directory, 2); var pool = Executors.newSingleThreadExecutor();
                 Connection blocker = dataSource.getConnection()) {
                String name = "ax-live-gate-" + UUID.randomUUID();
                assertEquals(1, namedLock(blocker, "SELECT GET_LOCK(?, 10)", name));
                var waiting = new CountDownLatch(1);
                var verifyCount = new AtomicInteger();
                var run = loopback(dataSource, new FrozenSalesRead() {
                    public void verify(RunContext context, Goal goal, Binding binding) {
                        boolean allowedBeforeWait = fixture.allowed.get();
                        if (verifyCount.incrementAndGet() == 2) {
                            try (Connection connection = dataSource.getConnection()) {
                                waiting.countDown();
                                if (namedLock(connection, "SELECT GET_LOCK(?, 10)", name) != 1) {
                                    throw new IllegalStateException("test synchronization timeout");
                                }
                            } catch (SQLException failed) {
                                throw new IllegalStateException(failed);
                            }
                        }
                        if (!allowedBeforeWait) throw new IllegalStateException("fixture guard");
                    }

                    public Projection read(RunContext context, Goal goal, Binding binding) {
                        return fail("pre-transport rejection must perform no business read");
                    }
                }, fixture.port(), fixture.approval, fixture.journal);
                RunContext base = fixture.context("one");
                RunContext context = "expiry".equals(scenario)
                        ? new RunContext(base.runId(), base.caseId(), base.repetition(), base.ownerId(), base.epoch(),
                            Instant.now().plusSeconds(3), base.fixtureHash())
                        : base;
                var binding = fixture.binding();
                var future = pool.submit(() -> run.run(context, GOAL, binding));
                try {
                    assertTrue(waiting.await(5, TimeUnit.SECONDS));
                    switch (scenario) {
                        case "approval" -> Files.delete(fixture.approval);
                        case "revoke" -> fixture.allowed.set(false);
                        case "expiry" -> Thread.sleep(Math.max(1L,
                                Duration.between(Instant.now(), context.deadline()).toMillis() + 50L));
                        case "witness" -> Files.write(fixture.journal.resolveSibling("journal.json.lock"), new byte[0]);
                        default -> fail("unknown fixture scenario");
                    }
                } finally {
                    namedLock(blocker, "SELECT RELEASE_LOCK(?)", name);
                }
                Outcome denied = future.get(12, TimeUnit.SECONDS);
                assertEquals(switch (scenario) {
                    case "approval" -> "MODEL_JOURNAL_FILE";
                    case "revoke" -> "FROZEN_REJECTED";
                    case "expiry" -> "MODEL_APPROVAL_SCOPE";
                    case "witness" -> "MODEL_JOURNAL_WITNESS";
                    default -> throw new AssertionError(scenario);
                }, denied.code());
                assertEquals(0, run.httpAttempts());
                assertEquals(0, fixture.calls.get());
                assertEquals(0, held(fixture.owner));
                assertEquals("VOID", jdbc.queryForObject("SELECT state FROM ax_model_dispatch WHERE owner_id=?",
                        String.class, fixture.owner));
                if ("witness".equals(scenario)) {
                    assertEquals(ResponsesHttp.UPPER.micros(), denied.accounting().heldMicros());
                } else {
                    assertEquals(0L, denied.accounting().heldMicros());
                    Reconciliation voided = run.reconcileCosts(context, GOAL, binding);
                    assertEquals("MODEL_NOT_SENT", voided.code());
                    assertEquals(0L, voided.accounting().heldMicros());
                }
            }
        }
    }

    private static int namedLock(Connection connection, String sql, String name) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, name);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) throw new SQLException("fixture lock status unavailable");
                return rows.getInt(1);
            }
        }
    }

    @Test
    void accountingOnlyRecoveryWorksAfterExpiryRevocationAndApprovalFileRemoval() throws Exception {
        Instant expires = Instant.now().plusSeconds(5);
        try (var fixture = new Fixture(folder, 2, expires);
             var channel = FileChannel.open(fixture.journal.resolveSibling("journal.json.lock"), READ, WRITE)) {
            var lock = new AtomicReference<FileLock>();
            fixture.onRead.set(() -> {
                try {
                    lock.set(channel.lock());
                } catch (IOException failure) {
                    throw new IllegalStateException(failure);
                }
            });
            var context = fixture.context("one");
            var binding = fixture.binding();
            Outcome interrupted;
            try {
                interrupted = fixture.evaluation(dataSource).run(context, GOAL, binding);
            } finally {
                if (lock.get() != null) lock.get().release();
            }
            assertEquals("MODEL_JOURNAL_FILE", interrupted.code());
            assertEquals(ResponsesHttp.UPPER.micros(), interrupted.accounting().heldMicros());
            assertEquals(1, fixture.calls.get());
            assertEquals(1, fixture.reads.get());
            fixture.allowed.set(false);
            Thread.sleep(Math.max(1L, Duration.between(Instant.now(), expires).toMillis() + 50L));

            var restarted = fixture.evaluation(dataSource);
            assertEquals("MODEL_APPROVAL_SCOPE", restarted.run(context, GOAL, binding).code());
            Files.delete(fixture.approval);
            Reconciliation recovered = restarted.reconcileCosts(context, GOAL, binding);
            assertEquals("MODEL_COST_RECONCILED", recovered.code());
            assertEquals(29L, recovered.accounting().estimatedMicros());
            assertEquals(0L, recovered.accounting().heldMicros());
            assertEquals(recovered, restarted.reconcileCosts(context, GOAL, binding));
            assertEquals("MODEL_CASE_CONFLICT", restarted.reconcileCosts(context, GOAL, fixture.binding()).code());
            assertEquals(29L, jdbc.queryForObject("SELECT spent_micros FROM ax_model_account WHERE owner_id=? AND root_key=''",
                    Long.class, fixture.owner));
            assertEquals(0, restarted.httpAttempts());
            assertEquals(1, fixture.calls.get());
            assertEquals(1, fixture.reads.get());
        }
    }

    @Test
    void hostedCostAndContradictoryZeroUsageKeepTheApprovalOnHold() throws Exception {
        for (String scenario : List.of("hosted", "zero")) {
            Path directory = Files.createDirectory(folder.resolve(scenario));
            try (var fixture = new Fixture(directory, 2)) {
                ObjectNode root = response("resp_fixed", "call_fixed", GOAL);
                root.putNull("access_programs");
                if ("hosted".equals(scenario)) {
                    root.set("tool_usage", tree(AxLiveResponsesContractTest.zeroHostedUsage().replace(
                            "\"num_requests\":0", "\"num_requests\":1")));
                } else {
                    root.set("usage", tree("{\"input_tokens\":0,\"output_tokens\":0,\"total_tokens\":0,"
                            + "\"input_tokens_details\":{\"cached_tokens\":0,\"cache_write_tokens\":0},"
                            + "\"output_tokens_details\":{\"reasoning_tokens\":0}}"));
                }
                fixture.reply.set(root.toString());
                var run = fixture.evaluation(dataSource);
                Outcome result = run.run(fixture.context("one"), GOAL, fixture.binding());
                assertEquals("MODEL_USAGE_UNKNOWN", result.code());
                assertNull(result.accounting().inputTokens());
                assertNull(result.accounting().estimatedMicros());
                assertEquals(ResponsesHttp.UPPER.micros(), result.accounting().heldMicros());
                assertEquals("MODEL_APPROVAL_UNKNOWN", run.run(fixture.context("two"), GOAL, fixture.binding()).code());
                assertEquals(1, fixture.calls.get());
                assertEquals(0, fixture.reads.get());
            }
        }
    }

    @Test
    void observedAndAdditiveNullMetadataSettleAndPopulatedUnknownMetadataBlocksFurtherSends() throws Exception {
        try (var fixture = new Fixture(folder, 3)) {
            ObjectNode first = response("resp_fixed", "call_fixed", GOAL);
            first.putNull("synthetic_future_metadata");
            first.put("frequency_penalty", -0.75).put("presence_penalty", 1.25);
            fixture.reply.set(first.toString());
            var run = fixture.evaluation(dataSource);
            Outcome accepted = run.run(fixture.context("one"), GOAL, fixture.binding());
            assertEquals("TOOL_RESULT", accepted.code());
            assertEquals(PROJECTION, accepted.projection());
            assertEquals("SETTLED", accepted.accounting().state());
            assertEquals(29L, accepted.accounting().estimatedMicros());
            assertEquals(0L, held(fixture.owner));

            ObjectNode second = response("resp_other", "call_other", GOAL);
            second.put("frequency_penalty", -0.75).put("presence_penalty", 1.25);
            second.putObject("synthetic_future_metadata");
            fixture.reply.set(second.toString());
            Outcome rejected = run.run(fixture.context("two"), GOAL, fixture.binding());
            assertEquals("MODEL_RESPONSE_FIELDS", rejected.code());
            assertNull(rejected.projection());
            assertEquals("UNKNOWN", rejected.accounting().state());
            assertNull(rejected.accounting().estimatedMicros());
            assertEquals(ResponsesHttp.UPPER.micros(), rejected.accounting().heldMicros());
            assertEquals(ResponsesHttp.UPPER.micros(), held(fixture.owner));
            assertEquals("MODEL_APPROVAL_UNKNOWN", run.run(fixture.context("third"), GOAL, fixture.binding()).code());
            assertEquals(2, fixture.calls.get());
            assertEquals(2, run.httpAttempts());
            assertEquals(1, fixture.reads.get());
        }
    }

    @Test
    void bootstrapKeysAreNeverReadWhenApprovalHasNotBeenPinned() throws Exception {
        try (var fixture = new Fixture(folder, 2)) {
            var requests = new AtomicInteger();
            var attempts = new AtomicInteger();
            var startup = live(dataSource, new FrozenSalesRead() {
                public void verify(RunContext context, Goal goal, Binding binding) { attempts.incrementAndGet(); }
                public Projection read(RunContext context, Goal goal, Binding binding) { return fail("unexpected read"); }
            }, fixture.approval, fixture.journal, hash("wrong-approval"), () -> {
                requests.incrementAndGet();
                return fail("unexpected credential access");
            });
            assertEquals("MODEL_APPROVAL_DIGEST", startup.run(fixture.context("one"), GOAL, fixture.binding()).code());
            assertEquals(0, requests.get());
            assertEquals(0, attempts.get());
            assertEquals(0, startup.httpAttempts());
        }
    }

    @Test
    void missingUsageHoldsFundsAndMissingApprovalTransmitsZero() throws Exception {
        try (var fixture = new Fixture(folder, 3)) {
            ObjectNode malformed = response("resp_fixed", "call_fixed", GOAL);
            malformed.putNull("usage");
            fixture.reply.set(malformed.toString());
            var run = fixture.evaluation(dataSource);
            var context = fixture.context("one");
            Outcome result = run.run(context, GOAL, fixture.binding());
            assertEquals("MODEL_USAGE_UNKNOWN", result.code());
            assertNotNull(result.accounting());
            assertEquals("UNKNOWN", result.accounting().state());
            assertNull(result.accounting().estimatedMicros());
            assertEquals(ResponsesHttp.UPPER.micros(), held(fixture.owner));
            assertEquals("MODEL_APPROVAL_UNKNOWN", run.run(fixture.context("two"), GOAL, fixture.binding()).code());
            assertEquals(0, fixture.reads.get());
            assertEquals(1, fixture.calls.get());

            Files.delete(fixture.approval);
            assertEquals("MODEL_JOURNAL_FILE", run.run(fixture.context("third"), GOAL, fixture.binding()).code());
            assertEquals(1, fixture.calls.get());
        }
    }

    @Test
    void simultaneousLastBudgetSendsOnceAndARecreatedDatabaseCannotReuseCaseOrCap() throws Exception {
        try (var fixture = new Fixture(folder, 1)) {
            byte[] pastJournal = Files.readAllBytes(fixture.journal);
            var run = fixture.evaluation(dataSource);
            RunContext one = fixture.context("one");
            RunContext two = fixture.context("two");
            Binding bindingOne = fixture.binding();
            Binding bindingTwo = fixture.binding();
            var barrier = new CountDownLatch(1);
            Outcome first;
            Outcome second;
            try (var pool = Executors.newFixedThreadPool(2)) {
                var a = pool.submit(() -> {
                    barrier.await();
                    return run.run(one, GOAL, bindingOne);
                });
                var b = pool.submit(() -> {
                    barrier.await();
                    return run.run(two, GOAL, bindingTwo);
                });
                barrier.countDown();
                first = a.get(35, TimeUnit.SECONDS);
                second = b.get(35, TimeUnit.SECONDS);
            }
            boolean oneWon = "TOOL_RESULT".equals(first.code());
            assertNotEquals(oneWon, "TOOL_RESULT".equals(second.code()));
            assertEquals(1, fixture.calls.get());
            assertEquals(1, fixture.reads.get());

            try (var fresh = new MySQLContainer("mysql:8.4").withLabel("portfolio.ax.fixture", "m2-live-fresh")) {
                fresh.start();
                var restarted = fixture.evaluation(migrate(fresh));
                assertEquals("MODEL_CASE_ALREADY_USED", restarted.run(oneWon ? one : two, GOAL,
                        oneWon ? bindingOne : bindingTwo).code());
                assertEquals("MODEL_APPROVAL_BUDGET", restarted.run(oneWon ? two : one, GOAL,
                        oneWon ? bindingTwo : bindingOne).code());
                Files.write(fixture.journal, pastJournal);
                var restored = fixture.evaluation(migrate(fresh));
                assertEquals("MODEL_JOURNAL_ROLLBACK", restored.run(fixture.context("third"), GOAL, fixture.binding()).code());
                assertEquals(0, restarted.httpAttempts());
                assertEquals(0, restored.httpAttempts());
                assertEquals(1, fixture.calls.get());
            }
        }
    }

    @Test
    void halfReceivedBodyAndHttpErrorsAreUnknownWithoutAnotherAttempt() throws Exception {
        for (int mode : List.of(206, 429, 503)) {
            Path path = Files.createDirectory(folder.resolve("http-" + mode));
            try (var fixture = new Fixture(path, 2)) {
                fixture.httpMode.set(mode);
                var run = fixture.evaluation(dataSource);
                Outcome outcome = run.run(fixture.context("one"), GOAL, fixture.binding());
                assertTrue(Set.of("MODEL_TRANSPORT_UNKNOWN", "MODEL_HTTP_STATUS").contains(outcome.code()));
                assertEquals("UNKNOWN", outcome.accounting().state());
                assertEquals(ResponsesHttp.UPPER.micros(), held(fixture.owner));
                assertEquals(1, fixture.calls.get());
                assertEquals(0, fixture.reads.get());
                assertEquals(1, run.httpAttempts());
            }
        }
    }

    private static long held(long owner) {
        return jdbc.queryForObject("SELECT held_micros FROM ax_model_account WHERE owner_id=? AND root_key=''",
                Long.class, owner);
    }

    private static DriverManagerDataSource migrate(MySQLContainer mysql) {
        var data = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        Flyway.configure().dataSource(data).load().migrate();
        return data;
    }

    private static final class Fixture implements AutoCloseable {
        private final HttpServer server;
        private final Path approval;
        private final Path journal;
        private final long owner = OWNERS.incrementAndGet();
        private final UUID run = UUID.randomUUID();
        private final Instant deadline;
        private final AtomicBoolean allowed = new AtomicBoolean(true);
        private final AtomicInteger calls = new AtomicInteger();
        private final AtomicInteger reads = new AtomicInteger();
        private final AtomicInteger httpMode = new AtomicInteger();
        private final AtomicReference<Runnable> onRead = new AtomicReference<>(() -> {});
        private final AtomicReference<String> body = new AtomicReference<>();
        private final AtomicReference<String> reply = new AtomicReference<>(response("resp_fixed", "call_fixed", GOAL).toString());

        Fixture(Path directory, int maxCalls) throws IOException {
            this(directory, maxCalls, Instant.now().plusSeconds(240));
        }

        Fixture(Path directory, int maxCalls, Instant deadline) throws IOException {
            this.deadline = deadline;
            approval = directory.resolve("approval.json");
            journal = directory.resolve("journal.json");
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/responses", this::handle);
            initializeLoopback(approval, journal, port(), owner, 0, deadline, FIXTURE,
                    Map.of("one", GOAL, "two", GOAL, "third", GOAL), maxCalls, 500_000);
            server.start();
        }

        private void handle(HttpExchange exchange) throws IOException {
            try (exchange) {
                calls.incrementAndGet();
                body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] bytes = reply.get().getBytes(StandardCharsets.UTF_8);
                int mode = httpMode.get();
                if (mode == 206) {
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes, 0, bytes.length / 2);
                } else {
                    exchange.sendResponseHeaders(mode == 0 ? 200 : mode, bytes.length);
                    exchange.getResponseBody().write(bytes);
                }
            }
        }

        int port() { return server.getAddress().getPort(); }

        RunContext context(String caseId) { return new RunContext(run, caseId, 1, owner, 0, deadline, FIXTURE); }

        Binding binding() {
            return new Binding(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, hash("artifact"),
                    hash("checkpoint"), Instant.now());
        }

        LiveSalesEvaluation evaluation(DriverManagerDataSource source) {
            return loopback(source, guard(), port(), approval, journal);
        }

        FrozenSalesRead guard() {
            return new FrozenSalesRead() {
                public void verify(RunContext context, Goal goal, Binding binding) {
                    if (!allowed.get()) throw new IllegalStateException("fixture guard");
                }

                public Projection read(RunContext context, Goal goal, Binding binding) {
                    verify(context, goal, binding);
                    reads.incrementAndGet();
                    onRead.get().run();
                    return PROJECTION;
                }
            };
        }

        public void close() { server.stop(0); }
    }
}
