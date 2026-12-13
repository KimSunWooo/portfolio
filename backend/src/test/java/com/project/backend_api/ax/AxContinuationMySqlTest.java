package com.project.backend_api.ax;

import com.project.backend_api.ax.model.LiveSalesEvaluation;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Goal;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.project.backend_api.ax.AxContinuationEvaluation.*;
import static com.project.backend_api.ax.AxContinuationManifest.FROZEN_SHA256;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class AxContinuationMySqlTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withLabel("portfolio.ax.fixture", "m2-continuation-loopback");
    private static final JsonMapper JSON = JsonMapper.builder().findAndAddModules().build();
    private static AxContinuationManifest fixture;
    private static AxPairedSalesDatabase db;

    @BeforeAll
    static void seed() throws IOException {
        fixture = AxContinuationManifest.load();
        db = new AxPairedSalesDatabase(MYSQL, fixture.paired());
    }

    @Test
    void smokePassUnlocksSevenTypedCasesWithOneReadAndNoExtraAggregate(@TempDir Path ledger) throws IOException {
        Result result = run(fixture, ledger, "loopback-pass", Reply.ECHO);
        assertEquals("PASS", result.summary().status());
        assertEquals(8, result.summary().passed());
        assertEquals(8, result.summary().requests());
        assertEquals(8, result.summary().toolReadAttempts());
        assertEquals(8, result.summary().toolResults());
        assertEquals(8, result.summary().preparationPurchaseAggregates());
        assertEquals(0, result.summary().additionalPurchaseAggregates());
        assertTrue(result.rows().stream().allMatch(row -> row.requests() == 1 && row.toolReadAttempts() == 1
                && row.toolResults() == 1 && row.baseline().projection().equals(row.model().projection())));
    }

    @Test
    void unknownSmokeUsageStopsBeforePreparingLaterCases(@TempDir Path ledger) throws IOException {
        Result result = run(fixture, ledger, "loopback-unknown", Reply.UNKNOWN);
        var smoke = result.rows().getFirst();
        assertEquals("MODEL_HTTP_STATUS", smoke.model().code());
        assertEquals("UNKNOWN", smoke.model().accounting().state());
        assertNull(smoke.model().accounting().estimatedMicros());
        assertTrue(smoke.model().accounting().heldMicros() > 0);
        assertStopped(result, "BLOCKED", 1, 1);
    }

    @Test
    void argumentRejectionStopsDespiteSettledSmokeUsage(@TempDir Path ledger) throws IOException {
        Result result = run(fixture, ledger, "loopback-contract-reject", Reply.WRONG_SOURCE);
        var smoke = result.rows().getFirst();
        assertEquals("SOURCE_MISMATCH", smoke.model().code());
        assertEquals("SETTLED", smoke.model().accounting().state());
        assertEquals(0, smoke.model().accounting().heldMicros());
        assertStopped(result, "FAIL", 1, 1);
    }

    @Test
    void fixtureOracleMismatchStopsBeforeAnyPost(@TempDir Path ledger) throws IOException {
        var cases = new java.util.ArrayList<>(fixture.cases());
        var smoke = cases.getFirst();
        cases.set(0, new AxContinuationManifest.Case(smoke.id(), smoke.goal(), cases.get(1).expected()));
        Result result = run(new AxContinuationManifest(fixture.paired(), List.copyOf(cases)),
                ledger, "loopback-fixture-mismatch", Reply.ECHO);
        assertEquals("BASELINE_FAILED", result.stopReason());
        assertEquals("NOT_TESTED", result.rows().getFirst().model().code());
        assertStopped(result, "FAIL", 0, 1);
    }

    private static void assertStopped(Result result, String status, long requests, int captures) {
        assertEquals(status, result.summary().status());
        assertEquals(7, result.summary().notTested());
        assertEquals(requests, result.summary().requests());
        assertEquals(captures, result.summary().preparationPurchaseAggregates());
        assertEquals(0, result.summary().toolReadAttempts());
        assertEquals(0, result.summary().additionalPurchaseAggregates());
        assertTrue(result.rows().subList(1, 8).stream().allMatch(row -> "NOT_TESTED".equals(row.status())
                && row.baseline().latencyNanos() == null && row.model().latencyNanos() == null
                && row.model().accounting() == null && row.requests() == 0));
    }

    private static Result run(AxContinuationManifest manifest, Path ledger, String mode, Reply reply) throws IOException {
        var admin = db.admin();
        var runId = UUID.randomUUID();
        var evidence = evidenceDirectory(mode, runId);
        var read = new CountedBridge(db.bridge);
        try (var mock = new MockResponses(reply, manifest.cases())) {
            var approval = ledger.resolve("approval.json");
            var journal = ledger.resolve("journal.json");
            LiveSalesEvaluation.initializeLoopback(approval, journal, mock.port(), admin.id(), 0,
                    Instant.now().plusSeconds(600), FROZEN_SHA256, manifest.goals(), manifest.cases().size(), 499_400);
            var model = LiveSalesEvaluation.loopback(db.dataSource, read, mock.port(), approval, journal);
            var result = evaluate(db, manifest, admin, runId, evidence, mode, model::run, read, model::httpAttempts);
            assertNull(mock.violation.get());
            assertEquals(mock.requests.get(), model.httpAttempts());
            var pairs = Files.readAllLines(evidence.resolve("holdout-cases.jsonl")).stream().map(JSON::readTree).toList();
            assertEquals(manifest.cases().stream().map(AxContinuationManifest.Case::id).toList(),
                    pairs.stream().map(pair -> pair.get("caseId").asString()).toList());
            assertEquals(result.rows().stream().map(Row::status).toList(),
                    pairs.stream().map(pair -> pair.get("status").asString()).toList());
            return result;
        }
    }

    private enum Reply { ECHO, WRONG_SOURCE, UNKNOWN }

    private static final class MockResponses implements AutoCloseable {
        private static final String TOOL = "read_sales_summary";
        private final HttpServer server;
        private final Reply reply;
        private final List<AxContinuationManifest.Case> schedule;
        private final AtomicInteger requests = new AtomicInteger();
        private final AtomicReference<String> violation = new AtomicReference<>();

        MockResponses(Reply reply, List<AxContinuationManifest.Case> schedule) throws IOException {
            this.reply = reply;
            this.schedule = schedule;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/responses", this::respond);
            server.start();
        }

        int port() {
            return server.getAddress().getPort();
        }

        private void respond(HttpExchange exchange) throws IOException {
            int index = requests.getAndIncrement();
            try (exchange) {
                byte[] response;
                try {
                    assertNull(exchange.getRequestHeaders().getFirst("Authorization"));
                    assertEquals("POST", exchange.getRequestMethod());
                    assertEquals("/v1/responses", exchange.getRequestURI().toString());
                    var goal = schedule.get(index).goal();
                    String raw = new String(exchange.getRequestBody().readNBytes(16_384), StandardCharsets.UTF_8);
                    var request = JSON.readTree(raw);
                    String input = request.get("input").asString();
                    assertEquals(JSON.valueToTree(arguments(goal, goal.source().name())), JSON.readTree(input));
                    assertEquals(JSON.valueToTree(expectedRequest(goal, input)), request);
                    if (reply == Reply.UNKNOWN) {
                        exchange.sendResponseHeaders(503, -1);
                        return;
                    }
                    String typed = reply == Reply.WRONG_SOURCE
                            ? JSON.writeValueAsString(arguments(goal, "LIVE")) : input;
                    String id = UUID.randomUUID().toString().replace("-", "");
                    response = JSON.writeValueAsBytes(Map.of(
                            "id", "resp_" + id, "object", "response", "status", "completed",
                            "model", "gpt-6-luna", "service_tier", "default",
                            "output", List.of(Map.of("type", "function_call", "name", TOOL,
                                    "call_id", "call_" + id, "arguments", typed)),
                            "usage", Map.of("input_tokens", 150, "output_tokens", 30, "total_tokens", 180,
                                    "input_tokens_details", Map.of("cached_tokens", 0, "cache_write_tokens", 0),
                                    "output_tokens_details", Map.of("reasoning_tokens", 14))));
                } catch (RuntimeException | AssertionError failure) {
                    violation.compareAndSet(null, "LOOPBACK_REQUEST_CONTRACT");
                    exchange.sendResponseHeaders(400, -1);
                    return;
                }
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        }

        private static Map<String, String> arguments(Goal goal, String source) {
            return Map.of("source", source, "from", goal.from().toString(), "to", goal.to().toString());
        }

        private static Map<String, Object> expectedRequest(Goal goal, String input) {
            var date = Map.of("type", "string", "format", "date");
            var parameters = Map.of("type", "object", "required", List.of("source", "from", "to"),
                    "additionalProperties", false, "properties", Map.of("from", date, "to", date,
                            "source", Map.of("type", "string", "enum", List.of(goal.source().name()))));
            return Map.ofEntries(
                    Map.entry("model", "gpt-6-luna"), Map.entry("reasoning", Map.of("effort", "low")),
                    Map.entry("max_output_tokens", 512), Map.entry("store", false),
                    Map.entry("service_tier", "default"), Map.entry("parallel_tool_calls", false),
                    Map.entry("prompt_cache_options", Map.of("mode", "explicit", "ttl", "30m")),
                    Map.entry("tool_choice", Map.of("type", "function", "name", TOOL)),
                    Map.entry("tools", List.of(Map.of("type", "function", "name", TOOL, "strict", true,
                            "parameters", parameters))),
                    Map.entry("instructions", "Call read_sales_summary once. Copy source, from and to exactly from the given synthetic goal."),
                    Map.entry("input", input));
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
