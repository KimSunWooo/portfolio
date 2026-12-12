package com.project.backend_api.ax;

import com.project.backend_api.ax.model.LiveSalesEvaluation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static com.project.backend_api.ax.AxPairedSalesEvaluation.*;
import static com.project.backend_api.ax.AxPairedSalesManifest.*;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@EnabledIfEnvironmentVariable(named = "AX_M2_LIVE_MODE", matches = "prepare|run")
@Testcontainers
class AxPairedSalesLiveEvaluationTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withLabel("portfolio.ax.fixture", "m2-live-opt-in");
    private static final int APPROVED_CALLS = 24;
    private static final int APPROVED_MICROS = 500_000;

    @Test
    @EnabledIfEnvironmentVariable(named = "AX_M2_LIVE_MODE", matches = "prepare")
    void issuesApprovalOnceWithoutSending() throws IOException {
        UUID runId = UUID.fromString(required("AX_M2_LIVE_RUN_ID"));
        Path approval = Path.of(required("AX_M2_LIVE_APPROVAL"));
        Path journal = Path.of(required("AX_M2_LIVE_JOURNAL"));
        var fixture = AxPairedSalesManifest.load();
        var admin = new AxPairedSalesDatabase(MYSQL, fixture).admin();
        String digest = LiveSalesEvaluation.initializeLive(approval, journal,
                UUID.fromString(required("AX_M2_LIVE_APPROVAL_ID")), runId, admin.id(), 0,
                Instant.parse(required("AX_M2_LIVE_EXPIRES_AT")),
                Instant.parse(required("AX_M2_LIVE_PRICE_EXPIRES_AT")), FROZEN_SHA256,
                fixture.goals(), Set.of("gpt-6-luna"), APPROVED_CALLS, APPROVED_CALLS * 922_000L,
                APPROVED_CALLS * (long) OUTPUT_CAP, APPROVED_MICROS);
        Files.writeString(evidenceDirectory("live-approval", runId).resolve("approval.sha256"),
                digest + "\n", CREATE_NEW);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "AX_M2_LIVE_MODE", matches = "run")
    void runsApprovedPairsAndPreservesEveryOutcome() throws IOException {
        UUID runId = UUID.fromString(required("AX_M2_LIVE_RUN_ID"));
        Path evidence = evidenceDirectory("live", runId);
        Path approval = Path.of(required("AX_M2_LIVE_APPROVAL"));
        Path journal = Path.of(required("AX_M2_LIVE_JOURNAL"));
        String digest = required("AX_M2_LIVE_APPROVAL_SHA256");
        String credential = System.getenv("OPENAI_API_KEY");
        boolean configured = Files.isRegularFile(approval) && Files.isRegularFile(journal)
                && digest.matches("[0-9a-f]{64}") && credential != null && !credential.isBlank();
        if (!configured) {
            Files.writeString(evidence.resolve("execution-status.txt"),
                    "BLOCKED: missing approval, journal, digest, or process credential\n"
                            + "NOT_TESTED: provider quality, latency, cost\n", CREATE_NEW);
        }
        assumeTrue(configured, "BLOCKED: live approval prerequisites");
        var fixture = AxPairedSalesManifest.load();
        var db = new AxPairedSalesDatabase(MYSQL, fixture);
        var admin = db.admin();
        var read = new CountedBridge(db.bridge);
        var model = LiveSalesEvaluation.live(db.dataSource, read, approval, journal, digest, () -> credential);
        var result = evaluate(db, fixture, admin, runId, evidence, "LIVE_UNVERIFIED", model::run, read,
                () -> Math.toIntExact(model.httpAttempts()));
        var summary = result.summary();
        boolean attempted = model.httpAttempts() > 0;
        String status = attempted ? "EXECUTED" : "BLOCKED: no live request attempted";
        boolean fixturePassed = summary.fixtureFailures() == 0;
        String quality = !attempted ? "NOT_TESTED" : summary.modelPass() == CASES && fixturePassed ? "PASS" : "FAIL";
        Files.writeString(evidence.resolve("execution-status.txt"),
                status + "\nFIXTURE_STATUS: " + (fixturePassed ? "PASS" : "FAIL") + "\nMODEL_QUALITY: " + quality + "\n",
                CREATE_NEW);
        assertEquals(CASES, summary.caseCount());
        assertTrue(fixturePassed, "Paired fixture failure recorded in summary.json");
        assertEquals(CASES, summary.baselinePass());
        assertEquals(0, summary.additionalPurchaseAggregates());
        assertTrue(model.httpAttempts() <= OPPORTUNITIES);
        assertTrue(summary.toolResults() <= model.httpAttempts());
        assertTrue(result.pairs().stream().filter(pair -> pair.group() == Group.BLOCKED)
                .allMatch(pair -> pair.requests() == 0 && pair.toolReadAttempts() == 0 && pair.toolResults() == 0));
        assumeTrue(attempted, "BLOCKED: live dispatch");
    }

    private static String required(String variable) {
        String value = System.getenv(variable);
        assumeTrue(value != null && !value.isBlank(), "BLOCKED: missing " + variable);
        return value;
    }
}
