package com.project.backend_api.ax;

import com.project.backend_api.ax.model.LiveSalesEvaluation;
import com.project.backend_api.ax.model.LiveSalesEvaluation.ContinuationParent;
import com.project.backend_api.ax.model.LiveSalesEvaluation.ContinuationSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static com.project.backend_api.ax.AxContinuationEvaluation.*;
import static com.project.backend_api.ax.AxContinuationManifest.FROZEN_SHA256;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AX_M2_CONTINUATION_MODE", matches = "prepare|run")
@Testcontainers
class AxContinuationLiveEvaluationTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withLabel("portfolio.ax.fixture", "m2-continuation-opt-in");
    private static final JsonMapper JSON = JsonMapper.builder().findAndAddModules().build();
    private static final Path WORK = Path.of("..", "tmp", "work-comparisons").toAbsolutePath().normalize();
    private static final Path EVIDENCE = WORK.resolve("2026-12-13-ax-budget-continuation");
    private static final ContinuationParent PARENT = new ContinuationParent(
            WORK.resolve("2026-12-13-autonomous-ax-m2-live-evaluation/live-journal.json"));
    private static final String MODE = "LIVE_CONTINUATION_TYPED_HOLDOUT";

    @Test
    @EnabledIfEnvironmentVariable(named = "AX_M2_CONTINUATION_MODE", matches = "prepare")
    void preparesTheSinglePinnedSuccessorWithoutSending() throws IOException {
        var fixture = AxContinuationManifest.load();
        var spec = spec(fixture, "prepare");
        var evidence = evidenceDirectory("prepare", spec.runId());
        var db = new AxPairedSalesDatabase(MYSQL, fixture.paired());
        assertEquals(spec.ownerId(), db.admin().id());
        var permit = LiveSalesEvaluation.prepareContinuation(PARENT, spec);
        var proof = Map.of("approvalFile", permit.approvalFile().toString(), "journalFile", permit.journalFile().toString(),
                "approvalSha256", permit.approvalSha256(), "alreadyIssued", permit.alreadyIssued());
        Files.writeString(evidence.resolve("permit.json"), JSON.writeValueAsString(proof) + "\n", CREATE_NEW);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AX_M2_CONTINUATION_MODE", matches = "run")
    void runsOnlyWhileEveryPrecedingCaseAndItsAccountingPass() throws IOException {
        var fixture = AxContinuationManifest.load();
        var spec = spec(fixture, "run");
        var evidence = evidenceDirectory("run", spec.runId());
        String credential = System.getenv("OPENAI_API_KEY");
        if (credential == null || credential.isBlank()) {
            blocked(evidence, fixture, MODE, "CREDENTIAL_ABSENT");
            fail("BLOCKED: missing process credential");
        }
        AxPairedSalesDatabase db;
        AxPairedSalesDatabase.Admin admin;
        try {
            db = new AxPairedSalesDatabase(MYSQL, fixture.paired());
            admin = db.admin();
            assertEquals(spec.ownerId(), admin.id());
        } catch (RuntimeException | AssertionError failure) {
            blocked(evidence, fixture, MODE, "FIXTURE_SETUP_FAILED");
            fail("BLOCKED: fixture setup failed");
            return;
        }
        var read = new CountedBridge(db.bridge);
        LiveSalesEvaluation model;
        try {
            model = LiveSalesEvaluation.openContinuation(db.dataSource, read, PARENT, spec, () -> credential);
        } catch (RuntimeException failure) {
            blocked(evidence, fixture, MODE, "CONTINUATION_OPEN_REJECTED");
            fail("BLOCKED: continuation open rejected");
            return;
        }
        var result = evaluate(db, fixture, admin, spec.runId(), evidence, MODE, model::run, read,
                model::httpAttempts, new LedgerAudit(model::continuationTotals));
        assertEquals(AxContinuationManifest.CASES, result.rows().size());
        assertTrue(model.httpAttempts() <= AxContinuationManifest.CASES);
        assertEquals(0, result.summary().additionalPurchaseAggregates());
        assertEquals("PASS", result.summary().status(), () -> "Holdout stopped: " + result.stopReason());
    }

    private static ContinuationSpec spec(AxContinuationManifest fixture, String mode) throws IOException {
        Path identity = EVIDENCE.resolve("continuation-spec.json");
        assertTrue(Files.isRegularFile(identity, NOFOLLOW_LINKS), "BLOCKED: missing frozen identity");
        var raw = Files.readString(identity);
        String digest = AxJson.hash(raw);
        assertEquals(System.getenv("AX_M2_CONTINUATION_SPEC_SHA256"), digest, "BLOCKED: frozen identity changed");
        var gateFile = EVIDENCE.resolve("evaluation-gate.json");
        assertTrue(Files.isRegularFile(gateFile, NOFOLLOW_LINKS), "BLOCKED: missing gate");
        var gateRaw = Files.readString(gateFile);
        var gate = JSON.readTree(gateRaw);
        assertEquals("PASS", gate.path("status").asString(), "BLOCKED: review gate status");
        assertEquals(digest, gate.path("specSha256").asString(), "BLOCKED: review gate identity");
        assertEquals(System.getenv("AX_M2_CONTINUATION_GATE_SHA256"), AxJson.hash(gateRaw), "BLOCKED: gate changed");
        var bundleFile = EVIDENCE.resolve("execution-evidence.json");
        assertTrue(Files.isRegularFile(bundleFile, NOFOLLOW_LINKS), "BLOCKED: missing execution evidence");
        var bundleRaw = Files.readString(bundleFile);
        String bundleDigest = AxJson.hash(bundleRaw);
        assertEquals(System.getenv("AX_M2_CONTINUATION_EVIDENCE_SHA256"), bundleDigest, "BLOCKED: evidence changed");
        var json = JSON.readTree(raw);
        assertEquals(FROZEN_SHA256, json.path("fixtureSha256").asString());
        assertEquals(1, json.path("ownerId").asLong());
        assertEquals(0, json.path("epoch").asInt(-1));
        UUID run = UUID.fromString(json.path("runId").asString());
        UUID issuance = UUID.fromString(json.path("issuanceId").asString());
        if ("run".equals(mode)) {
            Path marker = EVIDENCE.resolve("wrapper-started.json");
            assertTrue(Files.isRegularFile(marker, NOFOLLOW_LINKS), "BLOCKED: missing one-shot wrapper marker");
            var start = JSON.readTree(Files.readString(marker));
            assertEquals(digest, start.path("specSha256").asString(), "BLOCKED: one-shot identity mismatch");
            assertEquals(bundleDigest, start.path("executionEvidenceSha256").asString(), "BLOCKED: one-shot evidence mismatch");
            assertEquals(run.toString(), start.path("runId").asString());
            assertEquals(issuance.toString(), start.path("issuanceId").asString());
        }
        return new ContinuationSpec(run, issuance, json.path("ownerId").asLong(), json.path("epoch").asInt(),
                Instant.parse(json.path("expiresAt").asString()), Instant.parse(json.path("priceExpiresAt").asString()),
                FROZEN_SHA256, fixture.goals(), digest, bundleDigest);
    }
}
