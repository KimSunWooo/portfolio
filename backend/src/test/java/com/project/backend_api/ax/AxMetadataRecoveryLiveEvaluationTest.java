package com.project.backend_api.ax;

import com.project.backend_api.ax.model.AxMetadataRecoveryTest;
import com.project.backend_api.ax.model.AxMetadataRecovery;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Budget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static org.junit.jupiter.api.Assertions.*;

class AxMetadataRecoveryLiveEvaluationTest {
    private static final Path ROOT = Path.of("..").toAbsolutePath().normalize();
    private static final Path EVIDENCE = ROOT.resolve("tmp/work-comparisons/2026-12-13-ax-metadata-recovery");
    private static final JsonMapper JSON = JsonMapper.builder().findAndAddModules().build();

    @Test
    @DisabledIfEnvironmentVariable(named = "AX_M2_RECOVERY_MODE", matches = "prepare|start|run")
    void localM1SmokeAndSixHoldoutCasesUseOnlyFrozenSales(@TempDir Path evidence) throws IOException {
        var run = localEvaluation(evidence, ignored -> {}, ignored -> {});
        var result = run.result();
        assertEquals("PASS", result.summary().status(), result.stopReason());
        assertEquals(7, run.wire());
        assertEquals(7, result.summary().toolResults());
        assertEquals(0, result.summary().additionalPurchaseAggregates());
        assertEquals(1, result.rows().getFirst().baseline().projection().quantity());
        assertEquals("700", result.rows().getFirst().baseline().projection().salesAmount());
        var raw = Files.readAllLines(evidence.resolve("holdout-cases.jsonl"));
        assertEquals(8, raw.size());
        for (int index = 0; index < 7; index++) {
            assertEquals(raw.get(index) + "\n", Files.readString(evidence.resolve("progress")
                    .resolve(result.rows().get(index).caseId() + ".row.json")));
        }
        assertEquals("NOT_TESTED", result.rows().getLast().status());
        System.out.println("recovery M1 baseline=1/700 wire=7 tool=7 extra-purchase-aggregate=0 rows=8");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisabledIfEnvironmentVariable(named = "AX_M2_RECOVERY_MODE", matches = "prepare|start|run")
    void localM1StopsBeforeRewritingMissingOrChangedRawRow(boolean delete, @TempDir Path evidence) throws IOException {
        String damage = "raw evidence was changed between cases";
        var run = localEvaluation(evidence, path -> {
            try {
                if (delete) Files.delete(path);
                else Files.writeString(path, damage);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }, ignored -> {});
        assertRawEvidenceStop(run, evidence);
        if (delete) assertFalse(Files.exists(evidence.resolve("holdout-cases.jsonl")));
        else assertEquals(damage, Files.readString(evidence.resolve("holdout-cases.jsonl")));
        System.out.println("recovery M1 inter-case raw " + (delete ? "deletion" : "damage") + " preserved, wire=1 next-wire=0");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisabledIfEnvironmentVariable(named = "AX_M2_RECOVERY_MODE", matches = "prepare|start|run")
    void localM1PreservesRawDeletionOrReplacementAfterInterCaseCheck(boolean delete, @TempDir Path evidence) throws IOException {
        String replacement = "replacement after the inter-case check";
        String[] completed = new String[1];
        var run = localEvaluation(evidence, ignored -> {}, path -> {
            try {
                completed[0] = Files.readString(path);
                if (delete) Files.delete(path);
                else Files.move(Files.writeString(path.resolveSibling("replacement"), replacement, CREATE_NEW),
                        path, REPLACE_EXISTING);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
        assertRawEvidenceStop(run, evidence);
        assertNotNull(completed[0]);
        assertEquals(completed[0], Files.readString(evidence.resolve("progress/holdout-01.row.json")));
        if (delete) assertFalse(Files.exists(evidence.resolve("holdout-cases.jsonl")));
        else assertEquals(replacement, Files.readString(evidence.resolve("holdout-cases.jsonl")));
        System.out.println("recovery M1 post-check raw " + (delete ? "deletion" : "replacement") + " preserved, wire=1 next-wire=0");
    }

    private static void assertRawEvidenceStop(LocalRun run, Path evidence) {
        assertEquals("BLOCKED", run.result().summary().status());
        assertEquals("MODEL_RECOVERY_RAW_EVIDENCE", run.result().stopReason());
        assertEquals(1, run.wire());
        assertEquals(1, run.result().summary().toolResults());
        assertTrue(run.result().rows().subList(1, 8).stream().allMatch(row -> "NOT_TESTED".equals(row.status())));
        assertTrue(Files.isRegularFile(evidence.resolve("progress/holdout-01.settled.json")));
        assertTrue(Files.isRegularFile(evidence.resolve("progress/holdout-01.row.json")));
        assertFalse(Files.exists(evidence.resolve("progress/holdout-02.row.json")));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AX_M2_RECOVERY_MODE", matches = "prepare")
    void prepareSingleIssuanceWithoutCredentialsOrTransport() throws IOException {
        var issued = recovery(selected(AxContinuationManifest.load())).prepare();
        assertEquals(0, issued.generation());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AX_M2_RECOVERY_MODE", matches = "start")
    void consumeStartWithoutCredentialsOrTransport() throws IOException {
        var recovery = recovery(selected(AxContinuationManifest.load()));
        recovery.consumeStart(System.getenv("AX_M2_RECOVERY_HANDOFF"));
        System.out.println("recovery-fixture-output-sha256=" + recovery.fixtureOutputSha256());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AX_M2_RECOVERY_MODE", matches = "run")
    void runOrderedSyntheticEvaluation() throws IOException {
        var original = AxContinuationManifest.load();
        var recovery = recovery(selected(original));
        recovery.requireFixtureOutput(System.getenv("AX_M2_RECOVERY_FIXTURE_OUTPUT_SHA256"));
        try (var mysql = new MySQLContainer("mysql:8.4").withLabel("portfolio.ax.fixture", "m2-metadata-recovery-opt-in")) {
            mysql.start();
            var result = evaluate(mysql, recovery, original, EVIDENCE, System.getenv("AX_M2_RECOVERY_HANDOFF"),
                    () -> System.getenv("OPENAI_API_KEY"), ignored -> {}, ignored -> {});
            assertEquals("PASS", result.summary().status(), result.stopReason());
        }
    }

    private record LocalRun(AxContinuationEvaluation.Result result, int wire) {}

    private static LocalRun localEvaluation(Path evidence, Consumer<Path> afterSmoke,
                                            Consumer<Path> afterInterCaseCheck) throws IOException {
        var original = AxContinuationManifest.load();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var wire = new AtomicInteger();
        var fixture = new AxMetadataRecoveryTest.Fixture(evidence, server.getAddress().getPort());
        server.createContext("/v1/responses", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                byte[] response = fixture.response(wire.getAndIncrement()).getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        try (var mysql = new MySQLContainer("mysql:8.4").withLabel("portfolio.ax.fixture", "m2-metadata-recovery-m1-local")) {
            mysql.start();
            var recovery = fixture.recovery();
            recovery.prepare();
            var result = evaluate(mysql, recovery, original, evidence, null, () -> "fixture", afterSmoke, afterInterCaseCheck);
            return new LocalRun(result, wire.get());
        } finally {
            server.stop(0);
        }
    }

    private static AxContinuationEvaluation.Result evaluate(MySQLContainer mysql, AxMetadataRecovery recovery,
                            AxContinuationManifest fixture, Path evidence, String handoff,
                            Supplier<String> credential, Consumer<Path> afterSmoke,
                            Consumer<Path> afterInterCaseCheck) throws IOException {
        var db = new AxPairedSalesDatabase(mysql, fixture.paired());
        var admin = db.admin();
        assertEquals(1, admin.id());
        var read = new AxContinuationEvaluation.CountedBridge(db.bridge);
        var session = handoff == null ? recovery.start(db.dataSource, read, credential)
                : recovery.joinStart(handoff, db.dataSource, read, credential);
        var cumulative = new ArrayList<Budget>();
        int selectedCases = selected(fixture).cases().size();
        var result = AxContinuationEvaluation.evaluateRecovery(db, fixture, admin, recovery.runId(), evidence,
                "LIVE_METADATA_RECOVERY", session::run, read, session::httpAttempts, selectedCases, row -> {
                    cumulative.add(session.acceptRow());
                    if (row.smoke()) afterSmoke.accept(evidence.resolve("holdout-cases.jsonl"));
                }, afterInterCaseCheck);
        var accounting = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < result.rows().size(); i++) {
            var row = result.rows().get(i);
            accounting.add(Map.of("caseId", row.caseId(), "oldUnknownHeldMicros", 230_884,
                    "oldExposurePlusAcceptedActual", i < cumulative.size() ? cumulative.get(i) : Map.of(),
                    "newAccounting", row.model().accounting() == null ? Map.of() : row.model().accounting()));
        }
        Files.writeString(evidence.resolve("recovery-result.json"), JSON.writeValueAsString(Map.of(
                "status", result.summary().status(), "reason", result.stopReason() == null ? "" : result.stopReason(), "oldProviderRequests", 17,
                "newProviderRequests", session.httpAttempts(), "selectedCases", selectedCases, "originalRows", fixture.cases().size(),
                "rowAccounting", accounting)) + "\n", CREATE_NEW);
        return result;
    }

    private static AxContinuationManifest selected(AxContinuationManifest fixture) {
        assertEquals("holdout-08", fixture.cases().getLast().id());
        return new AxContinuationManifest(fixture.paired(), fixture.cases().subList(0, 7));
    }

    private static AxMetadataRecovery recovery(AxContinuationManifest fixture) {
        return new AxMetadataRecovery(ROOT, AxContinuationManifest.FROZEN_SHA256, fixture.goals(),
                System.getenv("AX_M2_RECOVERY_SPEC_SHA256"), System.getenv("AX_M2_RECOVERY_BUNDLE_SHA256"),
                System.getenv("AX_M2_RECOVERY_GATE_SHA256"));
    }
}
