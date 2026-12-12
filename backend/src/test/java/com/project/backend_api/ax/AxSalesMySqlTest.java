package com.project.backend_api.ax;

import com.project.backend_api.purchase.PurchaseAnalyticsService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static com.project.backend_api.ax.AxTypes.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.ax.enabled=true", "app.ax.worker-enabled=false"
})
class AxSalesMySqlTest extends AxTestFixture {
    private final HttpClient http = HttpClient.newHttpClient();
    private static final String GOALS = "/api/admin/ax/goals";
    private static final String NOW = "UTC_TIMESTAMP(6)";
    private static final LocalDate DAY = LocalDate.now(AxSalesWorkflow.SEOUL).minusDays(5);

    @Autowired AxRuntime runtime;
    @Autowired AxSalesWorkflow workflow;
    @Autowired AxStore store;
    @Autowired AxJson json;

    @Test
    void httpCreatesReportsAndPreservesAmountsBoundariesAndSource() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        order("ax-money", DAY, "00:00:00.000000", "DEMO");
        line("ax-money", 2_000_000_000, 1, "PAID");
        line("ax-money", 2_000_000_000, 1, "PAID");
        line("ax-money", 200, 1, "CANCELLED");
        line("ax-money", 300, 1, "REFUNDED");
        order("ax-live", DAY, "23:59:59.999999", "LIVE");
        line("ax-live", 1250, 2, "PAID");
        order("ax-late", DAY.plusDays(1), "00:00:00", "DEMO");
        line("ax-late", 9000, 1, "PAID");
        order("ax-early", DAY.minusDays(1), "23:59:59.999999", "DEMO");
        line("ax-early", 9000, 1, "PAID");

        String demo = create(admin, "money-demo", DAY, DAY, "DEMO", 90);
        String live = create(admin, "money-live", DAY, DAY, "LIVE", 90);
        String empty = create(admin, "money-empty", DAY.minusDays(2), DAY.minusDays(2), "DEMO", 90);
        var worker = new AxWorker(store, runtime, workflow);
        try {
            for (int i = 0; i < 40 && status(admin, empty) != Status.SUCCEEDED; i++) {
                worker.poll();
                Thread.sleep(100);
            }
            assertEquals(Status.SUCCEEDED, status(admin, demo));
            assertEquals(Status.SUCCEEDED, status(admin, live));
            assertEquals(Status.SUCCEEDED, status(admin, empty));
        } finally {
            worker.shutdown();
        }

        JsonNode report = report(admin, demo);
        JsonNode payload = report.get("payload");
        JsonNode summary = payload.get("summary");
        assertEquals("SALES_REPORT", report.get("type").asString());
        assertEquals("4000000000", summary.get("salesAmount").asString());
        assertTrue(summary.get("salesAmount").isString());
        assertEquals(1, summary.get("orderCount").asInt());
        assertEquals(2, summary.get("quantity").asInt());
        assertEquals("200", summary.get("cancelledAmount").asString());
        assertEquals("300", summary.get("refundedAmount").asString());
        assertEquals(DAY.toString(), payload.get("from").asString());
        assertEquals(DAY.plusDays(1).toString(), payload.get("rangeEndExclusive").asString());
        assertEquals("Asia/Seoul", payload.get("timezone").asString());
        assertEquals("KRW", payload.get("currency").asString());
        assertEquals(0, payload.get("minorUnit").asInt());
        assertTrue(payload.get("asOf").asString().endsWith("+09:00"));
        assertFalse(payload.get("empty").asBoolean());
        JsonNode evidence = payload.get("evidence");
        JsonNode snapshot = response(admin, "GET", GOALS + "/" + demo + "/artifacts/"
                + evidence.get("artifactId").asString(), null, null, 200);
        assertEquals(evidence.get("hash").asString(), snapshot.get("hash").asString());
        assertEquals(summary, snapshot.get("payload").get("summary"));
        assertEquals("1250", report(admin, live).get("payload").get("summary").get("salesAmount").asString());
        assertTrue(report(admin, empty).get("payload").get("empty").asBoolean());
        assertEquals("0", report(admin, empty).get("payload").get("summary").get("salesAmount").asString());
        assertEquals(1, count(demo, "ax_attempt"));
        assertEquals(2, count(demo, "ax_invocation"));
        assertEquals(2, count(demo, "ax_checkpoint"));
        JsonNode task = response(admin, "GET", GOALS + "/" + demo + "/tasks", null, null, 200)
                .get("items").get(0);
        assertEquals("SUCCEEDED", task.get("status").asString());
        assertEquals(2, response(admin, "GET", GOALS + "/" + demo + "/tasks/" + task.get("taskId").asString()
                + "/invocations", null, null, 200).get("items").size());
        JsonNode events = response(admin, "GET", GOALS + "/" + demo + "/events?limit=2", null, null, 200);
        long after = events.get("nextAfter").asLong();
        assertEquals("REPORT_VERIFIED", response(admin, "GET", GOALS + "/" + demo + "/events?after=" + after,
                null, null, 200).get("items").get(1).get("type").asString());
        JsonNode page = response(admin, "GET", GOALS + "?status=SUCCEEDED&limit=2", null, null, 200);
        assertEquals(2, page.get("items").size());
        assertEquals(1, response(admin, "GET", GOALS + "?status=SUCCEEDED&limit=2&cursor="
                + page.get("nextCursor").asString(), null, null, 200).get("items").size());
        assertEquals(12, jdbc.queryForObject("SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history",
                Integer.class));
        assertEquals(0, usedSlots());
    }

    @Test
    void httpRejectsScopeRoleOwnerAndRevokedGeneration() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        FixtureUser other = user("ROLE_ADMIN");
        FixtureUser demo = user("ROLE_DEMO");
        String payload = body(DAY, DAY, "DEMO", 90);
        response(demo, "POST", GOALS, "demo-denied", payload, 403);
        response(admin, "POST", GOALS, "all-denied", body(DAY, DAY, "ALL", 90), 400);
        response(admin, "POST", GOALS, "future-denied", body(DAY, DAY.plusDays(10), "LIVE", 90), 422);
        response(admin, "POST", GOALS, "length-denied", body(DAY.minusDays(31), DAY, "LIVE", 90), 422);
        response(admin, "POST", GOALS, "unknown-denied",
                payload.replace("\"from\":", "\"prompt\":\"test\",\"from\":"), 400);

        String id = create(admin, "private-goal", DAY.minusDays(30), DAY, "LIVE", 90);
        response(other, "GET", GOALS + "/" + id, null, null, 404);
        response(other, "GET", GOALS + "/" + id + "/results", null, null, 404);
        response(other, "GET", GOALS + "/" + id + "/events", null, null, 404);
        response(other, "GET", GOALS + "/" + id + "/tasks", null, null, 404);

        AxRuntime.Claim claim = runtime.claim(id, AxStore.id());
        assertNotNull(claim);
        AxRuntime.Operation op = runtime.begin(claim);
        SalesSnapshot beforeRevocation = workflow.capture(op.goal(), op.timeoutSeconds());
        jdbc.update("UPDATE users SET role='ROLE_USER',session_epoch=session_epoch+1 WHERE id=?", admin.id());
        response(admin, "GET", GOALS, null, null, 403);
        assertFalse(runtime.complete(op, beforeRevocation));
        assertEquals(Status.FAILED, store.task(id, false).status());
        assertEquals("PERMISSION_REVOKED", store.task(id, false).error());
        assertEquals(0, count(id, "ax_artifact"));
        assertEquals(0, usedSlots());
        jdbc.update("UPDATE users SET role='ROLE_ADMIN',session_epoch=session_epoch+1 WHERE id=?", admin.id());
        response(admin, "GET", GOALS + "/" + id, null, null, 403);
        assertTrue(response(admin, "GET", GOALS, null, null, 200).get("items").isEmpty());
    }

    @Test
    void fiveParallelRequestsCreateOneGoalAndFourRacesRespectSlotAndFenceLimits() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        var duplicateCalls = new ArrayList<Callable<String>>();
        for (int i = 0; i < 5; i++) {
            duplicateCalls.add(() -> create(admin, "concurrent", DAY, DAY, "LIVE", 90));
        }
        var ids = parallel(duplicateCalls);
        String id = ids.getFirst();
        assertEquals(1, ids.stream().distinct().count());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM ax_goal WHERE owner_id=?", Integer.class, admin.id()));
        response(admin, "POST", GOALS, "concurrent", body(DAY, DAY, "DEMO", 90), 409);
        var doubleClaims = parallel(List.of(
                () -> runtime.claim(id, AxStore.id()), () -> runtime.claim(id, AxStore.id())));
        assertEquals(1, doubleClaims.stream().filter(java.util.Objects::nonNull).count());
        assertEquals(1, count(id, "ax_attempt"));
        var otherIds = List.of(create(admin, "slot-other-1", DAY, DAY, "LIVE", 90),
                create(admin, "slot-other-2", DAY, DAY, "LIVE", 90),
                create(admin, "slot-other-3", DAY, DAY, "LIVE", 90),
                create(admin, "slot-other-4", DAY, DAY, "LIVE", 90));
        var extraClaims = parallel(otherIds.stream().<Callable<AxRuntime.Claim>>map(
                goalId -> () -> freshRuntime().claim(goalId, AxStore.id())).toList());
        assertEquals(1, extraClaims.stream().filter(java.util.Objects::nonNull).count());
        assertEquals(2, usedSlots());
        for (String owned : otherIds) {
            command(admin, owned, "CANCEL", "cancel-" + owned, 202);
        }
        command(admin, id, "CANCEL", "cancel-first", 202);
        assertEquals(0, usedSlots());
    }

    @Test
    void restartReusesCommittedCheckpointAndRejectsLateCompletion() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        String id = create(admin, "checkpoint", DAY.minusDays(2), DAY.minusDays(2), "LIVE", 90);
        AxRuntime.Claim first = runtime.claim(id, AxStore.id());
        AxRuntime.Operation read = runtime.begin(first);
        SalesSnapshot snapshot = workflow.capture(read.goal(), read.timeoutSeconds());
        assertTrue(runtime.complete(read, snapshot));
        assertEquals(1, count(id, "ax_checkpoint"));

        // Delivery acknowledgement is lost; the row exists but the first worker cannot proceed.
        jdbc.update("UPDATE ax_task SET lease_until=" + NOW + " - INTERVAL 1 SECOND WHERE goal_id=?", id);
        AxRuntime replacement = freshRuntime();
        assertNull(replacement.claim(id, AxStore.id()));
        assertEquals(Status.BACKOFF, status(admin, id));
        assertFalse(runtime.complete(read, snapshot));
        assertEquals(0, usedSlots());
        makeReady(id);
        AxRuntime.Claim second = replacement.claim(id, AxStore.id());
        assertNotNull(second);
        assertTrue(second.fence() > first.fence());
        AxRuntime.Operation render = replacement.begin(second);
        assertEquals(Kind.REPORT_RENDER, render.kind());
        assertEquals(snapshot.summary(), workflow.render(render.goal(), render.snapshot()).summary());
        SalesReport output = workflow.render(render.goal(), render.snapshot());
        assertTrue(replacement.complete(render, output));
        assertFalse(replacement.complete(render, output));
        assertNull(freshRuntime().claim(id, AxStore.id()));
        assertEquals(Status.SUCCEEDED, status(admin, id));
        assertEquals(2, count(id, "ax_invocation"));
        assertEquals(2, count(id, "ax_artifact"));
        assertEquals(2, count(id, "ax_checkpoint"));
        assertEquals(0, usedSlots());
    }

    @Test
    void threeFailedClaimsAndTwoActualReadAttemptsEnforceSeparateLimits() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        String id = create(admin, "attempt-cap", DAY, DAY, "LIVE", 90);
        var failure = new TransientDataAccessResourceException("synthetic injection");
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            AxRuntime.Claim claim = runtime.claim(id, AxStore.id());
            assertEquals(attempt, claim.attemptNo());
            runtime.failed(claim, failure);
            if (attempt < MAX_ATTEMPTS) {
                assertEquals(Status.BACKOFF, status(admin, id));
                assertNull(runtime.claim(id, AxStore.id()));
                makeReady(id);
            }
        }
        assertEquals(Status.FAILED, status(admin, id));
        assertEquals("ATTEMPT_LIMIT", store.task(id, false).error());
        assertEquals(3, count(id, "ax_attempt"));
        String reads = create(admin, "read-cap", DAY, DAY, "LIVE", 90);
        for (int attempt = 1; attempt <= MAX_READS; attempt++) {
            AxRuntime.Claim claim = runtime.claim(reads, AxStore.id());
            assertEquals(Kind.SALES_SUMMARY, runtime.begin(claim).kind());
            runtime.failed(claim, failure);
            makeReady(reads);
        }
        assertEquals("TOOL_LIMIT", store.task(reads, false).error());
        assertEquals(2, count(reads, "ax_invocation"));
        assertEquals(0, count(reads, "ax_artifact"));
        assertEquals(0, usedSlots());
    }

    @Test
    void pauseResumeCancelAndDeadlineFenceBothWorkerAndReplays() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        String id = create(admin, "controls", DAY, DAY, "DEMO", 90);
        AxRuntime.Claim first = runtime.claim(id, AxStore.id());
        AxRuntime.Operation op = runtime.begin(first);
        SalesSnapshot output = workflow.capture(op.goal(), op.timeoutSeconds());
        long version = detail(admin, id).get("version").asLong();
        JsonNode paused = commandAt(admin, id, "PAUSE", "pause-once", version, 202);
        assertEquals("PAUSED", paused.get("control").asString());
        assertEquals(paused, commandAt(admin, id, "PAUSE", "pause-once", version, 202));
        commandAt(admin, id, "CANCEL", "stale", version, 409);
        assertFalse(runtime.complete(op, output));
        assertNull(runtime.claim(id, AxStore.id()));
        command(admin, id, "RESUME", "resume-once", 202);
        AxRuntime.Claim second = runtime.claim(id, AxStore.id());
        assertNotNull(second);
        assertTrue(second.fence() > first.fence());
        command(admin, id, "CANCEL", "cancel-once", 202);
        command(admin, id, "RESUME", "resume-terminal", 409);
        assertNull(runtime.claim(id, AxStore.id()));
        assertEquals(0, count(id, "ax_artifact"));
        String deadline = create(admin, "deadline", DAY, DAY, "LIVE", 1);
        Thread.sleep(1100);
        assertNull(runtime.claim(deadline, AxStore.id()));
        assertEquals(Status.EXPIRED, status(admin, deadline));
        assertEquals(0, usedSlots());
    }

    @Test
    void tamperedCheckpointFailsWithoutReissuingPurchaseRead() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        String id = create(admin, "tamper", DAY, DAY, "LIVE", 90);
        AxRuntime.Claim claim = runtime.claim(id, AxStore.id());
        AxRuntime.Operation read = runtime.begin(claim);
        assertTrue(runtime.complete(read, workflow.capture(read.goal(), read.timeoutSeconds())));
        jdbc.update("UPDATE ax_artifact SET payload='{}' WHERE task_id=?", claim.taskId());
        AxRuntime.Operation render = runtime.begin(claim);
        var error = assertThrows(AxSalesWorkflow.IntegrityFailure.class,
                () -> workflow.render(render.goal(), render.snapshot()));
        runtime.failed(claim, error);
        assertEquals("ARTIFACT_INTEGRITY", store.task(id, false).error());
        assertEquals(1, count(id, "ax_artifact"));
        assertEquals(2, count(id, "ax_invocation"));
        assertEquals(0, usedSlots());
    }

    @Test
    void reportAndCheckpointRollBackWhenAuditAppendFails() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        String id = create(admin, "atomic-report", DAY, DAY, "LIVE", 90);
        AxRuntime.Claim claim = runtime.claim(id, AxStore.id());
        AxRuntime.Operation read = runtime.begin(claim);
        assertTrue(runtime.complete(read, workflow.capture(read.goal(), read.timeoutSeconds())));
        AxRuntime.Operation render = runtime.begin(claim);
        SalesReport payload = workflow.render(render.goal(), render.snapshot());

        // A collision on the final statement forces a real SQL rollback of all earlier report effects.
        jdbc.update("UPDATE ax_goal SET audit_seq = audit_seq - 1 WHERE id=?", id);
        assertThrows(DuplicateKeyException.class, () -> runtime.complete(render, payload));
        assertEquals(1, count(id, "ax_artifact"));
        assertEquals(1, count(id, "ax_checkpoint"));
        assertEquals(Status.RUNNING, status(admin, id));
        assertEquals(1, usedSlots());
        assertEquals("RUNNING", jdbc.queryForObject("SELECT status FROM ax_invocation WHERE id=?",
                String.class, render.invocationId()));

        jdbc.update("UPDATE ax_goal SET audit_seq = audit_seq + 1 WHERE id=?", id);
        assertTrue(runtime.complete(render, payload));
        assertEquals(Status.SUCCEEDED, status(admin, id));
        assertEquals(2, count(id, "ax_artifact"));
        assertEquals(2, count(id, "ax_checkpoint"));
        assertEquals(0, usedSlots());
    }

    private AxRuntime freshRuntime() {
        var dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        var connection = new JdbcTemplate(dataSource);
        var transactions = new DataSourceTransactionManager(dataSource);
        var replacementStore = new AxStore(connection, transactions);
        var access = new AxAccess(connection);
        var purchase = new PurchaseAnalyticsService(connection, PurchaseAnalyticsService.snapshotOperations(transactions));
        var sales = new AxSalesWorkflow(purchase, transactions, access, replacementStore, json);
        return new AxRuntime(replacementStore, access, sales, json);
    }

    private void makeReady(String goalId) {
        jdbc.update("UPDATE ax_task SET next_run_at=" + NOW + " WHERE goal_id=? AND status='BACKOFF'", goalId);
    }

    private int count(String goalId, String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table
                + " WHERE task_id=(SELECT id FROM ax_task WHERE goal_id=?)", Integer.class, goalId);
    }

    private int usedSlots() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ax_worker_slot WHERE task_id IS NOT NULL", Integer.class);
    }

    private String create(FixtureUser admin, String key, LocalDate from, LocalDate to, String source, int deadline)
            throws Exception {
        return response(admin, "POST", GOALS, key, body(from, to, source, deadline), 202).get("goalId").asString();
    }

    private static String body(LocalDate from, LocalDate to, String source, int deadline) {
        return """
                {"template":"SALES_REPORT_V1","parameters":{"from":"%s","to":"%s","source":"%s"},
                 "limits":{"deadlineSeconds":%d,"maxModelCalls":0}}
                """.formatted(from, to, source, deadline);
    }

    private Status status(FixtureUser admin, String id) throws Exception {
        return Status.valueOf(detail(admin, id).get("status").asString());
    }

    private JsonNode detail(FixtureUser admin, String id) throws Exception {
        return response(admin, "GET", GOALS + "/" + id, null, null, 200);
    }

    private JsonNode report(FixtureUser admin, String id) throws Exception {
        return response(admin, "GET", GOALS + "/" + id + "/results", null, null, 200).get("items").get(0);
    }

    private JsonNode command(FixtureUser admin, String id, String action, String key, int status) throws Exception {
        return commandAt(admin, id, action, key, detail(admin, id).get("version").asLong(), status);
    }

    private JsonNode commandAt(FixtureUser admin, String id, String action, String key, long version, int status)
            throws Exception {
        return response(admin, "POST", GOALS + "/" + id + "/commands", key,
                "{\"action\":\"%s\",\"expectedVersion\":%d}".formatted(action, version), status);
    }

    private JsonNode response(FixtureUser user, String method, String path, String key, String body, int status)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .header("Authorization", "Bearer " + user.bearer()).header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(status, response.statusCode(), response.body());
        return response.body().isBlank() ? mapper.createObjectNode() : mapper.readTree(response.body());
    }

    private static <T> List<T> parallel(List<Callable<T>> calls) throws Exception {
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(calls.size())) {
            var futures = calls.stream().map(call -> executor.submit(() -> {
                start.await();
                return call.call();
            })).toList();
            start.countDown();
            var results = new ArrayList<T>();
            for (var future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }
}
