package com.project.backend_api.ax;

import com.project.backend_api.ax.model.LiveSalesEvaluation;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Binding;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Goal;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Projection;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Source;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.project.backend_api.ax.AxPairedSalesDatabase.*;
import static com.project.backend_api.ax.AxPairedSalesEvaluation.*;
import static com.project.backend_api.ax.AxPairedSalesManifest.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class AxPairedSalesMySqlTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withLabel("portfolio.ax.fixture", "m2-live-bridge");
    private static AxPairedSalesManifest manifest;
    private static AxPairedSalesDatabase db;
    private static final String REGRESSION_DEMO = "regression-demo";
    private static final String REGRESSION_LIVE = "regression-live";
    private static final Map<String, Goal> REGRESSION_GOALS = Map.of(
            REGRESSION_DEMO, new Goal(Source.DEMO, LocalDate.of(2025, 5, 10), LocalDate.of(2025, 5, 12)),
            REGRESSION_LIVE, new Goal(Source.LIVE, LocalDate.of(2025, 5, 11), LocalDate.of(2025, 5, 12)));

    @BeforeAll
    static void database() throws IOException {
        manifest = AxPairedSalesManifest.load();
        db = new AxPairedSalesDatabase(MYSQL, manifest);
    }

    @Test
    void runsTheTwentyFrozenPairsThroughHttpAndTheActualMySqlCheckpoint(@TempDir Path approvalDirectory)
            throws IOException {
        var admin = db.admin();
        var read = new CountedBridge(db.bridge);
        UUID run = UUID.randomUUID();
        Path evidence = evidenceDirectory("loopback", run);
        int queries = db.aggregateSqlCount();
        try (MockResponses mock = new MockResponses()) {
            var model = loopback(mock, admin, approvalDirectory, read, 24, manifest.goals());
            var result = evaluate(db, manifest, admin, run, evidence, "LOOPBACK_HTTP", (context, goal, binding) -> {
                mock.checkpoint.set(binding);
                return model.run(context, goal, binding);
            }, read, mock.requests::get);
            var summary = result.summary();
            assertEquals(20, summary.caseCount());
            assertEquals(20, summary.baselinePass(), () -> unmatched(result.pairs(), true));
            assertEquals(20, summary.modelPass(), () -> unmatched(result.pairs(), false));
            assertEquals(16, summary.exactToolProjection());
            assertEquals(16, summary.modelRequests());
            assertEquals(16, model.httpAttempts());
            assertEquals(16, summary.toolReadAttempts());
            assertEquals(16, summary.toolResults());
            assertEquals(0, summary.modelNotTested());
            assertEquals(0, summary.fixtureFailures());
            assertEquals(0, summary.additionalPurchaseAggregates());
            assertEquals(10, result.pairs().stream().filter(Pair::baselineFirst).count());
            assertEquals(20, db.aggregateSqlCount() - queries);
            assertEquals(16, summary.usage().receipts());
            assertEquals(16, summary.usage().estimatedCount());
            assertEquals(List.of("gpt-6-luna"), summary.usage().servedModels());
            assertEquals(16 * 150L, summary.usage().inputTokens());
            assertEquals(16 * 30L, summary.usage().outputTokens());
            assertTrue(summary.usage().estimatedMicros() > 0);
            assertEquals(16, db.jdbc.queryForObject("""
                    SELECT COUNT(*) FROM ax_model_dispatch WHERE owner_id=? AND state='SETTLED'
                      AND proof_key IS NOT NULL AND action_hash IS NOT NULL AND projected_result IS NOT NULL
                    """, Integer.class, admin.id()));
            assertEquals(16L, account(admin.id(), "spent_calls"));
            assertEquals(16 * 150L, account(admin.id(), "spent_input"));
            assertEquals(16 * 30L, account(admin.id(), "spent_output"));
            assertEquals(0L, account(admin.id(), "held_calls"));
            assertEquals(0L, account(admin.id(), "debt_calls"));
            assertEquals(0L, account(admin.id(), "slots"));
            assertNull(mock.violation.get());
        }
    }

    @Test
    void bothArmsRetainTheOriginalSalesAfterSourceMutationAndRevokedReplayReturnsNothing(@TempDir Path dir)
            throws IOException {
        var admin = db.admin();
        var frozen = db.freeze(admin, UUID.randomUUID(), REGRESSION_DEMO, REGRESSION_GOALS.get(REGRESSION_DEMO));
        int queries = db.aggregateSqlCount();
        var read = new CountedBridge(db.bridge);
        try (MockResponses mock = new MockResponses()) {
            var model = loopback(mock, admin, dir, read, 1, REGRESSION_GOALS);
            mock.checkpoint.set(frozen.binding());
            db.jdbc.update("""
                    UPDATE purchase_lines SET line_amount=7,quantity=7
                    WHERE order_key='demo-begin' AND line_status='PAID'
                    """);
            try {
                var baseline = db.bridge.baseline(frozen.context(), frozen.goal(), frozen.binding());
                assertEquals("4000007150", baseline.summary().salesAmount());
                assertEquals(9, baseline.summary().quantity());
                assertEquals(frozen.binding().artifactHash(), baseline.evidence().hash());
                var first = model.run(frozen.context(), frozen.goal(), frozen.binding());
                assertEquals("TOOL_RESULT", first.code());
                assertEquals(new Projection(9, "4000007150"), first.projection());
                assertEquals(first.projection(), model.run(frozen.context(), frozen.goal(), frozen.binding()).projection());
                assertEquals(1, mock.requests.get());
                assertEquals(1, read.attempts());
                db.finishFixedWorkflow(frozen);
                db.jdbc.update("UPDATE users SET session_epoch=session_epoch+1 WHERE id=?", admin.id());
                var replay = model.run(frozen.context(), frozen.goal(), frozen.binding());
                assertEquals("FROZEN_REJECTED", replay.code());
                assertNull(replay.projection());
                assertEquals(1, mock.requests.get());
                assertEquals(1, read.attempts());
                assertEquals(queries, db.aggregateSqlCount());
                assertNull(mock.violation.get());
            } finally {
                db.jdbc.update("""
                        UPDATE purchase_lines SET line_amount=2000000000,quantity=1
                        WHERE order_key='demo-begin' AND line_status='PAID'
                        """);
            }
        }
    }

    @Test
    void rejectsSwappedArtifactAndChangedCheckpointHashBeforeTheHttpRequest(@TempDir Path dir) throws IOException {
        var admin = db.admin();
        UUID run = UUID.randomUUID();
        var frozen = db.freeze(admin, run, REGRESSION_DEMO, REGRESSION_GOALS.get(REGRESSION_DEMO));
        var other = db.freeze(admin, run, REGRESSION_LIVE, REGRESSION_GOALS.get(REGRESSION_LIVE));
        var read = new CountedBridge(db.bridge);
        try (MockResponses mock = new MockResponses()) {
            var model = loopback(mock, admin, dir, read, 1, REGRESSION_GOALS);
            var b = frozen.binding();
            var swapped = new Binding(b.goalId(), b.taskId(), other.binding().artifactId(), b.artifactVersion(),
                    b.artifactHash(), b.checkpointHash(), b.asOf());
            assertRejected(model, frozen, swapped);
            db.jdbc.update("UPDATE ax_checkpoint SET sha256=? WHERE artifact_id=?",
                    "1".repeat(64), b.artifactId().toString());
            try {
                assertRejected(model, frozen, b);
            } finally {
                db.jdbc.update("UPDATE ax_checkpoint SET sha256=? WHERE artifact_id=?",
                        b.checkpointHash(), b.artifactId().toString());
            }
            assertEquals(0, mock.requests.get());
            assertEquals(0, read.attempts());
            assertEquals(0L, account(admin.id(), "spent_calls"));
        } finally {
            db.releaseFixtureSlot(admin, frozen);
            db.releaseFixtureSlot(admin, other);
        }
    }

    @Test
    void wrongModelArgumentsDoNotExecuteTheToolOrUseBaselineAsFallback(@TempDir Path dir) throws IOException {
        var admin = db.admin();
        var frozen = db.freeze(admin, UUID.randomUUID(), REGRESSION_DEMO, REGRESSION_GOALS.get(REGRESSION_DEMO));
        var read = new CountedBridge(db.bridge);
        int queries = db.aggregateSqlCount();
        try (MockResponses mock = new MockResponses()) {
            var model = loopback(mock, admin, dir, read, 1, REGRESSION_GOALS);
            mock.checkpoint.set(frozen.binding());
            mock.wrongSource = true;
            var outcome = model.run(frozen.context(), frozen.goal(), frozen.binding());
            assertEquals("SOURCE_MISMATCH", outcome.code());
            assertNull(outcome.projection());
            assertEquals(1, mock.requests.get());
            assertEquals(0, read.attempts());
            assertEquals(queries, db.aggregateSqlCount());
            assertEquals("4000007150", db.bridge.baseline(frozen.context(), frozen.goal(), frozen.binding())
                    .summary().salesAmount());
            assertNull(mock.violation.get());
        } finally {
            db.releaseFixtureSlot(admin, frozen);
        }
    }

    @Test
    void uncertainHttpResultLeavesLaterModelCasesUntestedAndKeepsAllBaselines(@TempDir Path dir) throws IOException {
        var admin = db.admin();
        var read = new CountedBridge(db.bridge);
        UUID run = UUID.randomUUID();
        int firstOpportunity = 0;
        for (var sample : manifest.schedule()) {
            if (!sample.testCase().blocked()) {
                break;
            }
            firstOpportunity++;
        }
        try (MockResponses mock = new MockResponses()) {
            var model = loopback(mock, admin, dir, read, 24, manifest.goals());
            mock.unconfirmed = true;
            var result = evaluate(db, manifest, admin, run, evidenceDirectory("loopback-unknown-contract", run),
                    "LOOPBACK_UNKNOWN_CONTRACT", (context, goal, binding) -> {
                        mock.checkpoint.set(binding);
                        return model.run(context, goal, binding);
                    }, read, mock.requests::get);
            var summary = result.summary();
            assertEquals(20, summary.caseCount());
            assertEquals(20, summary.baselinePass());
            assertEquals(20 - firstOpportunity - 1, summary.modelNotTested());
            assertEquals("MODEL_HTTP_STATUS", result.pairs().get(firstOpportunity).model().code());
            assertEquals(1, model.httpAttempts());
            assertEquals(1, mock.requests.get());
            assertEquals(0, read.attempts());
            assertEquals(0, summary.additionalPurchaseAggregates());
            assertEquals(1, summary.usage().unknown());
            assertNull(summary.usage().estimatedMicros());
            assertTrue(summary.usage().heldMicros() > 0);
            assertEquals(1L, account(admin.id(), "held_calls"));
            assertEquals(1L, account(admin.id(), "slots"));
            assertNull(mock.violation.get());
        }
    }

    @Test
    void checkpointRejectionKeepsAllScheduledCasesWithoutSending() throws IOException {
        var admin = db.admin();
        UUID run = UUID.randomUUID();
        Path evidence = evidenceDirectory("fixture-preparation-rejection", run);
        var read = new CountedBridge(db.bridge);
        var rejected = new AtomicReference<AxRuntime.Operation>();
        var hooks = new FixtureHooks(op -> {
            rejected.set(op);
            db.jdbc.update("UPDATE ax_goal SET control='PAUSED' WHERE id=?", op.claim().goalId());
        }, frozen -> {});
        try {
            var result = evaluate(db, manifest, admin, run, evidence, "PREPARATION_FAILURE_CONTRACT",
                    (context, goal, binding) -> fail("Fixture rejected the checkpoint before HTTP"), read, () -> 0, hooks);
            assertCompleteEvidence(evidence, result);
            Pair first = result.pairs().getFirst();
            assertEquals("FAIL", first.preparation().status());
            assertEquals("CHECKPOINT_REJECTED", first.preparation().reason());
            assertNotNull(first.preparation().latencyNanos());
            assertEquals(1, first.preparationPurchaseAggregates());
            assertEquals(0, first.additionalPurchaseAggregates());
            assertUntestedArms(first, "CHECKPOINT_REJECTED");
            assertTrue(result.pairs().subList(1, CASES).stream().allMatch(pair ->
                    "NOT_TESTED".equals(pair.preparation().status()) && pair.preparation().latencyNanos() == null));
            for (Pair pair : result.pairs()) {
                assertUntestedArms(pair, "CHECKPOINT_REJECTED");
            }
            assertEquals(1, result.summary().fixtureFailures());
            assertEquals(20, result.summary().modelNotTested());
            assertEquals(0, result.summary().modelRequests());
            assertEquals(0, read.attempts());
            assertNull(result.summary().usage().estimatedMicros());
        } finally {
            var op = rejected.get();
            if (op != null) {
                db.jdbc.update("UPDATE ax_goal SET control='RUN' WHERE id=?", op.claim().goalId());
                db.releaseFixtureSlot(admin, op.claim().goalId(), op.claim().taskId());
            }
        }
    }

    @Test
    void slotCleanupFailurePreservesObservedArmsAndStopsLaterDispatch(@TempDir Path dir) throws IOException {
        var admin = db.admin();
        UUID run = UUID.randomUUID();
        Path evidence = evidenceDirectory("fixture-cleanup-rejection", run);
        var read = new CountedBridge(db.bridge);
        var abandoned = new AtomicReference<Frozen>();
        var hooks = new FixtureHooks(op -> {}, frozen -> {
            abandoned.set(frozen);
            db.jdbc.update("UPDATE ax_goal SET control='CANCELLING' WHERE id=?", frozen.binding().goalId().toString());
        });
        try (MockResponses mock = new MockResponses()) {
            var model = loopback(mock, admin, dir, read, 24, manifest.goals());
            var result = evaluate(db, manifest, admin, run, evidence, "CLEANUP_FAILURE_CONTRACT",
                    (context, goal, binding) -> {
                        mock.checkpoint.set(binding);
                        return model.run(context, goal, binding);
                    }, read, mock.requests::get, hooks);
            assertCompleteEvidence(evidence, result);
            Pair first = result.pairs().getFirst();
            assertEquals("FAIL", first.cleanup().status());
            assertEquals("SLOT_RELEASE_FAILED", first.cleanup().reason());
            assertEquals("COMPLETE", first.baseline().code());
            assertEquals("TOOL_RESULT", first.model().code());
            assertTrue(first.baselinePassed() && first.modelPassed());
            assertEquals(first.baseline().projection(), first.model().projection());
            assertNotNull(first.model().accounting().estimatedMicros());
            assertNotNull(first.model().latencyNanos());
            assertEquals(1, first.requests());
            for (Pair pair : result.pairs().subList(1, CASES)) {
                assertUntestedArms(pair, "SLOT_RELEASE_FAILED");
            }
            assertEquals(1, result.summary().fixtureFailures());
            assertEquals(19, result.summary().modelNotTested());
            assertEquals(1, result.summary().modelRequests());
            assertEquals(1, mock.requests.get());
            assertEquals(1, read.attempts());
            assertNull(mock.violation.get());
        } finally {
            var frozen = abandoned.get();
            if (frozen != null) {
                db.jdbc.update("UPDATE ax_goal SET control='RUN' WHERE id=?", frozen.binding().goalId().toString());
                db.releaseFixtureSlot(admin, frozen);
            }
        }
    }

    private static void assertCompleteEvidence(Path evidence, Result result) throws IOException {
        var json = new JsonMapper();
        var rows = Files.readAllLines(evidence.resolve("paired-cases.jsonl")).stream().map(json::readTree).toList();
        assertEquals(CASES, rows.size());
        assertEquals(manifest.goals().keySet(), Set.copyOf(rows.stream().map(row -> row.get("caseId").asString()).toList()));
        var summary = json.readTree(Files.readString(evidence.resolve("summary.json")));
        assertEquals(result.pairs().size(), summary.get("caseCount").asInt());
        assertEquals(result.summary().fixtureFailures(), summary.get("fixtureFailures").asLong());
        assertEquals(result.summary().modelNotTested(), summary.get("modelNotTested").asInt());
    }

    private static void assertUntestedArms(Pair pair, String reason) {
        assertFalse(pair.baselinePassed());
        assertFalse(pair.modelPassed());
        for (Arm arm : List.of(pair.baseline(), pair.model())) {
            assertEquals("NOT_TESTED", arm.code());
            assertEquals(reason, arm.untestedReason());
            assertNull(arm.accounting());
            assertNull(arm.latencyNanos());
            assertNull(arm.projection());
        }
        assertEquals(0, pair.requests());
        assertEquals(0, pair.toolReadAttempts());
        assertEquals(0, pair.toolResults());
    }

    private static void assertRejected(LiveSalesEvaluation model, Frozen frozen, Binding binding) {
        var rejected = model.run(frozen.context(), frozen.goal(), binding);
        assertEquals("FROZEN_REJECTED", rejected.code());
        assertNull(rejected.projection());
    }

    private static long account(long owner, String field) {
        return db.jdbc.queryForObject("SELECT COALESCE(MAX(" + field + "),0) FROM ax_model_account "
                + "WHERE owner_id=? AND root_key=''", Long.class, owner);
    }

    private static LiveSalesEvaluation loopback(MockResponses mock, Admin admin, Path dir,
                                                CountedBridge bridge, int maxCalls, Map<String, Goal> allowedGoals) {
        Path approval = dir.resolve("approval.json");
        Path journal = dir.resolve("journal.json");
        LiveSalesEvaluation.initializeLoopback(approval, journal, mock.port(), admin.id(), 0,
                Instant.now().plusSeconds(600), FROZEN_SHA256, allowedGoals, maxCalls, 500_000);
        return LiveSalesEvaluation.loopback(db.dataSource, bridge, mock.port(), approval, journal);
    }

    private static String unmatched(List<Pair> pairs, boolean baseline) {
        return pairs.stream().filter(p -> baseline ? !p.baselinePassed() : !p.modelPassed())
                .map(p -> {
                    Arm arm = baseline ? p.baseline() : p.model();
                    return p.caseId() + "=" + (arm == null ? "PREPARATION_FAILED" : arm.code());
                }).toList().toString();
    }

    private static final class MockResponses implements AutoCloseable {
        private static final JsonMapper JSON = new JsonMapper();
        private static final Set<String> HTTP_FIELDS = Set.of("model", "reasoning", "store", "parallel_tool_calls",
                "max_output_tokens", "service_tier", "prompt_cache_options", "tool_choice", "tools", "instructions", "input");
        private final HttpServer server;
        final AtomicInteger requests = new AtomicInteger();
        final AtomicReference<String> violation = new AtomicReference<>();
        final AtomicReference<Binding> checkpoint = new AtomicReference<>();
        volatile boolean wrongSource;
        volatile boolean unconfirmed;

        MockResponses() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/responses", this::respond);
            server.start();
        }

        int port() {
            return server.getAddress().getPort();
        }

        private void respond(HttpExchange exchange) throws IOException {
            requests.incrementAndGet();
            try (exchange) {
                byte[] response;
                try {
                    var b = checkpoint.get();
                    assertNotNull(b);
                    assertNull(exchange.getRequestHeaders().getFirst("Authorization"));
                    assertEquals("/v1/responses", exchange.getRequestURI().getPath());
                    assertEquals("POST", exchange.getRequestMethod());
                    String raw = new String(exchange.getRequestBody().readNBytes(16_384), UTF_8);
                    for (String local : List.of(ROW_CANARY, b.goalId().toString(), b.taskId().toString(),
                            b.artifactId().toString(), b.artifactHash(), FROZEN_SHA256,
                            "4000002400", "4000007150", "salesAmount")) {
                        assertFalse(raw.contains(local), "Loopback request included a local-only field");
                    }
                    var request = JSON.readTree(raw);
                    assertEquals(HTTP_FIELDS, new HashSet<>(request.propertyNames()));
                    assertEquals(OUTPUT_CAP, request.get("max_output_tokens").asInt());
                    assertFalse(request.get("store").asBoolean());
                    assertFalse(request.get("parallel_tool_calls").asBoolean());
                    assertEquals("read_sales_summary", request.get("tool_choice").get("name").asString());
                    String typed = request.get("input").asString();
                    var input = JSON.readTree(typed);
                    assertEquals(Set.of("source", "from", "to"), new HashSet<>(input.propertyNames()));
                    db.store.tx(() -> db.jdbc.queryForObject("SELECT id FROM ax_goal WHERE id=? FOR UPDATE NOWAIT",
                            String.class, b.goalId().toString()));
                    if (unconfirmed) {
                        exchange.sendResponseHeaders(503, -1);
                        return;
                    }
                    if (wrongSource) {
                        typed = JSON.writeValueAsString(Map.of("source", "LIVE", "from", input.get("from").asString(),
                                "to", input.get("to").asString()));
                    }
                    String id = UUID.randomUUID().toString().replace("-", "");
                    response = JSON.writeValueAsBytes(Map.of(
                            "id", "resp_" + id, "object", "response", "status", "completed",
                            "model", "gpt-6-luna", "service_tier", "default",
                            "output", List.of(Map.of("type", "function_call", "name", "read_sales_summary",
                                    "call_id", "call_" + id, "arguments", typed)),
                            "usage", Map.of("input_tokens", 150, "output_tokens", 30, "total_tokens", 180,
                                    "input_tokens_details", Map.of("cached_tokens", 0, "cache_write_tokens", 0),
                                    "output_tokens_details", Map.of("reasoning_tokens", 14))));
                } catch (RuntimeException | AssertionError failure) {
                    violation.compareAndSet(null, "LOOPBACK_WIRE_OR_LOCK_CONTRACT");
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
