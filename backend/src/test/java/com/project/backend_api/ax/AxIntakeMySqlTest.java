package com.project.backend_api.ax;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Objects;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.ax.enabled=true", "app.ax.worker-enabled=false", "app.ax.intake-enabled=true",
        "app.ax.intake-signing-key=synthetic-intake-http-and-mysql-v1-only",
        "app.ax.intake-cleanup-delay-ms=3600000"
})
@ExtendWith(OutputCaptureExtension.class)
class AxIntakeMySqlTest extends AxTestFixture {
    private static final String INTAKES = "/api/admin/ax/goal-intakes";
    private static final String M1 = "/api/admin/ax/goals";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    @Autowired AxIntakeCleanup cleanup;

    @Test
    void clarificationPreservesTheOriginalAnchorAndConfirmationReturnsOriginalAck() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        JsonNode first = create(admin, "collect", "지난주 매출을 보고해 줘", 201);
        String id = first.get("intakeId").asString();
        assertEquals("CLARIFY", first.get("state").asString());
        assertEquals(List.of("source"), first.get("missing").values().stream().map(JsonNode::asString).toList());
        LocalDate anchor = LocalDate.parse(first.get("serverAnchorDate").asString());
        var expected = com.project.backend_api.ax.intake.AxIntakeSyntax.parse("지난주 매출", anchor, 3);
        assertEquals(expected.from().toString(), first.get("typedCandidate").get("from").asString());
        assertEquals(expected.to().toString(), first.get("typedCandidate").get("to").asString());
        assertEquals(0, goals(admin));
        assertEquals(0, count("SELECT COUNT(*) FROM ax_invocation v JOIN ax_task t ON v.task_id=t.id "
                + "JOIN ax_goal g ON t.goal_id=g.id WHERE g.owner_id=?", admin.id()));

        JsonNode ready = clarify(admin, id, "clarify", first, Map.of("source", "DEMO"), 200);
        assertEquals("CONFIRMABLE", ready.get("state").asString());
        assertEquals(first.get("expiresAt"), ready.get("expiresAt"));
        assertEquals(first.get("serverAnchorDate"), ready.get("serverAnchorDate"));
        assertEquals(1, ready.get("clarificationCount").asInt());
        assertEquals(2, ready.get("version").asInt());
        assertEquals(0, goals(admin));
        assertEquals(first, create(admin, "collect", "지난주  매출을 보고해 줘", 201));
        assertEquals(ready, clarify(admin, id, "clarify", first, Map.of("source", "DEMO"), 200));

        var ack = confirm(admin, id, "start", ready, 202);
        assertEquals("READY", ack.get("status").asString());
        String goal = ack.get("goalId").asString();
        jdbc.update("UPDATE ax_task SET status='RUNNING' WHERE goal_id=?", goal);
        assertEquals(ack, confirm(admin, id, "start", ready, 202));
        assertEquals(ack, confirm(admin, id, "different-start", ready, 202));
        assertEquals(1, goals(admin));
        assertEquals(1, count("SELECT COUNT(*) FROM ax_task WHERE goal_id=?", goal));
        assertEquals(1, count("SELECT COUNT(*) FROM ax_audit WHERE goal_id=?", goal));
        assertEquals("CONFIRMED", send(admin, "GET", INTAKES + "/" + id, null, null, 200).get("state").asString());
    }

    @Test
    void unknownFieldsInvalidEncodingSensitiveInputAndByteLimitsAreRejected(CapturedOutput logs) throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        send(admin, "POST", INTAKES, "extra", "{\"text\":\"매출\",\"source\":\"LIVE\"}", 400);
        send(admin, "POST", INTAKES, "duplicate", "{\"text\":\"매출\",\"text\":\"DEMO\"}", 400);
        send(admin, "POST", INTAKES, "number", "{\"text\":45}", 400);
        send(admin, "POST", INTAKES, "trailing", "{\"text\":\"매출\"}{}", 400);
        send(admin, "POST", INTAKES, null, "{\"text\":\"매출\"}", 400);
        var malformed = new byte[]{'{', '"', 't', 'e', 'x', 't', '"', ':', '"', (byte) 0xc3, '(', '"', '}'};
        assertEquals(400, request(admin, "POST", INTAKES, "malformed-utf8", malformed).statusCode());
        byte[] oversized = (" ".repeat(2048) + "{\"text\":\"매출\"}").getBytes(StandardCharsets.UTF_8);
        assertEquals(400, request(admin, "POST", INTAKES, "oversized", oversized).statusCode());
        assertEquals("UNSUPPORTED_INTENT", create(admin, "max-length", "😀".repeat(500), 422).get("message").asString());
        assertEquals("INVALID_INTAKE_TEXT", create(admin, "one-over", "😀".repeat(501), 400).get("message").asString());
        var canary = "AX_PRIVATE_CANARY@example.invalid";
        assertEquals("SENSITIVE_INPUT", create(admin, "sensitive", "매출 " + canary, 400).get("message").asString());
        assertEquals("UNSUPPORTED_INTENT", create(admin, "compound", "매출 보고 작성 후 SQL 실행", 422)
                .get("message").asString());
        assertEquals("SCOPE_DENIED", create(admin, "denied-source", "지난주 매출 외부", 403).get("message").asString());
        assertEquals(3, count("SELECT COUNT(*) FROM ax_intake WHERE owner_id=?", admin.id()));
        assertEquals(0, goals(admin));
        var persisted = jdbc.queryForList("""
                SELECT i.*,r.* FROM ax_intake i JOIN ax_intake_receipt r ON i.id=r.intake_id WHERE i.owner_id=?
                """, admin.id()).toString();
        assertFalse(persisted.contains(canary));
        assertFalse(persisted.contains("매출 보고 작성"));
        assertFalse(logs.getAll().contains(canary));
        assertFalse(logs.getAll().contains("매출 보고 작성 후 SQL 실행"));
    }

    @Test
    void ownerRoleAndPolicyAreCheckedBeforeReplay() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        FixtureUser other = user("ROLE_ADMIN");
        FixtureUser demo = user("ROLE_DEMO");
        send(null, "GET", M1, null, null, 403);
        send(null, "POST", INTAKES, "guest", "{\"text\":\"매출\"}", 401);
        send(demo, "POST", INTAKES, "demo", "{\"text\":\"매출\"}", 403);
        JsonNode ready = create(admin, "own", "지난주 매출 DEMO", 201);
        String id = ready.get("intakeId").asString();
        send(other, "GET", INTAKES + "/" + id, null, null, 404);
        confirm(other, id, "other", ready, 404);
        assertEquals(0, count("SELECT COUNT(*) FROM ax_intake_receipt WHERE actor_id=?", other.id()));

        var rejected = mapper.createObjectNode().put("version", ready.get("version").asLong() + 1)
                .put("candidateHash", ready.get("candidateHash").asString());
        assertEquals("STALE_CANDIDATE", confirm(admin, id, "epoch", rejected, 409).get("message").asString());
        jdbc.update("UPDATE users SET session_epoch=session_epoch+1 WHERE id=?", admin.id());
        assertEquals("POLICY_CHANGED", confirm(admin, id, "epoch", ready, 409).get("message").asString());
        assertEquals("POLICY_CHANGED", confirm(admin, id, "epoch", rejected, 409).get("message").asString());
        assertEquals("REJECTED", jdbc.queryForObject("SELECT state FROM ax_intake WHERE id=?", String.class, id));
        assertEquals(1, count("SELECT COUNT(*) FROM ax_intake WHERE id=? AND from_day IS NULL AND candidate_hash IS NULL", id));
        assertEquals("POLICY_CHANGED", create(admin, "own", "지난주 매출 DEMO", 409).get("message").asString());

        JsonNode updated = create(admin, "restore", "지난주 매출 DEMO", 201);
        String updatedId = updated.get("intakeId").asString();
        jdbc.update("UPDATE users SET role='ROLE_USER' WHERE id=?", admin.id());
        confirm(admin, updatedId, "revoked", updated, 403);
        jdbc.update("UPDATE users SET role='ROLE_ADMIN' WHERE id=?", admin.id());
        assertEquals("POLICY_CHANGED", confirm(admin, updatedId, "revoked", updated, 409).get("message").asString());
        assertEquals(0, goals(admin));
    }

    @Test
    void quotaAndCommandConflictUseDatabaseTimeAndAreRaceSafe() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            String key = "quota-" + i;
            calls.add(() -> request(admin, "POST", INTAKES, key,
                    mapper.writeValueAsBytes(Map.of("text", "매출 보고"))).statusCode());
        }
        List<Integer> status = together(calls);
        assertEquals(10, status.stream().filter(value -> value == 201).count());
        assertEquals(1, status.stream().filter(value -> value == 429).count());
        assertEquals(10, count("SELECT COUNT(*) FROM ax_intake WHERE owner_id=?", admin.id()));
        String acceptedKey = "quota-" + status.indexOf(201);
        create(admin, acceptedKey, "매출 보고", 201);
        assertEquals("IDEMPOTENCY_CONFLICT", create(admin, acceptedKey, "매출 보고 DEMO", 409)
                .get("message").asString());
        jdbc.update("UPDATE ax_intake SET created_at=UTC_TIMESTAMP(6)-INTERVAL 61 SECOND WHERE owner_id=?", admin.id());
        create(admin, "later", "매출 보고", 201);

        FixtureUser duplicate = user("ROLE_ADMIN");
        Callable<JsonNode> same = () -> create(duplicate, "same", "매출 보고", 201);
        var responses = together(List.of(same, same));
        assertEquals(responses.getFirst(), responses.getLast());
        assertEquals(1, count("SELECT COUNT(*) FROM ax_intake WHERE owner_id=?", duplicate.id()));
    }

    @Test
    void temporaryDatabaseFailureKeepsTheKeyRetryable() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        try (var blocker = Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            blocker.setAutoCommit(false);
            try (var lock = blocker.prepareStatement("SELECT id FROM users WHERE id=? FOR UPDATE")) {
                lock.setLong(1, admin.id());
                try (var rows = lock.executeQuery()) {
                    assertTrue(rows.next());
                }
                assertEquals("AX_TEMPORARILY_UNAVAILABLE", create(admin, "temporary", "지난주 매출 DEMO", 503)
                        .get("message").asString());
            } finally {
                blocker.rollback();
            }
        }
        var recovered = create(admin, "temporary", "지난주 매출 DEMO", 201);
        assertEquals(recovered, create(admin, "temporary", "지난주 매출 DEMO", 201));
        assertEquals(1, count("SELECT COUNT(*) FROM ax_intake WHERE owner_id=?", admin.id()));
    }

    @Test
    void temporaryDatabaseFailureRollsBackTheMutationReceiptPlaceholder() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        JsonNode pending = create(admin, "locked-intake", "지난주 매출", 201);
        String id = pending.get("intakeId").asString();
        try (var blocker = Objects.requireNonNull(jdbc.getDataSource()).getConnection()) {
            blocker.setAutoCommit(false);
            try (var lock = blocker.prepareStatement("SELECT id FROM ax_intake WHERE id=? FOR UPDATE")) {
                lock.setString(1, id);
                try (var rows = lock.executeQuery()) {
                    assertTrue(rows.next());
                }
                assertEquals("AX_TEMPORARILY_UNAVAILABLE", clarify(admin, id, "retryable", pending,
                        Map.of("source", "LIVE"), 503).get("message").asString());
            } finally {
                blocker.rollback();
            }
        }
        assertEquals(0, count("SELECT COUNT(*) FROM ax_intake_receipt WHERE actor_id=? AND route='CLARIFY'", admin.id()));
        var recovered = clarify(admin, id, "retryable", pending, Map.of("source", "DEMO"), 200);
        assertEquals(recovered, clarify(admin, id, "retryable", pending, Map.of("source", "DEMO"), 200));
        assertEquals(1, recovered.get("clarificationCount").asInt());
        assertEquals(1, count("SELECT COUNT(*) FROM ax_intake WHERE owner_id=?", admin.id()));
    }

    @Test
    void rejectedClarificationReplaysTheOriginalErrorAndBindsTheKey() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        JsonNode pending = create(admin, "clarification-rejection", "매출 보고", 201);
        String id = pending.get("intakeId").asString();
        LocalDate anchor = LocalDate.parse(pending.get("serverAnchorDate").asString());
        var invalid = Map.of("from", anchor.plusDays(1));
        var corrected = Map.of("from", anchor);
        assertEquals("INVALID_SALES_PARAMETERS", clarify(admin, id, "bound", pending, invalid, 422)
                .get("message").asString());
        assertEquals("IDEMPOTENCY_CONFLICT", clarify(admin, id, "bound", pending, corrected, 409)
                .get("message").asString());
        assertEquals(pending, send(admin, "GET", INTAKES + "/" + id, null, null, 200));
        var revised = clarify(admin, id, "corrected", pending, corrected, 200);
        assertEquals(1, revised.get("clarificationCount").asInt());
        assertEquals("INVALID_SALES_PARAMETERS", clarify(admin, id, "bound", pending, invalid, 422)
                .get("message").asString());
        assertEquals(1, count("SELECT COUNT(*) FROM ax_intake WHERE owner_id=?", admin.id()));
        assertEquals(0, goals(admin));
    }

    @Test
    void rejectedConfirmationReplaysTheOriginalErrorAndNeverCreatesAnotherGoal() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        JsonNode ready = create(admin, "confirmation-rejection", "지난주 매출 DEMO", 201);
        String id = ready.get("intakeId").asString();
        String hash = ready.get("candidateHash").asString();
        String wrongHash = (hash.startsWith("0") ? "1" : "0") + hash.substring(1);
        var invalid = mapper.createObjectNode().put("version", ready.get("version").asLong())
                .put("candidateHash", wrongHash);
        assertEquals("STALE_CANDIDATE", confirm(admin, id, "bound", invalid, 409).get("message").asString());
        assertEquals("IDEMPOTENCY_CONFLICT", confirm(admin, id, "bound", ready, 409).get("message").asString());
        assertEquals(0, goals(admin));

        var ack = confirm(admin, id, "corrected", ready, 202);
        assertEquals("STALE_CANDIDATE", confirm(admin, id, "bound", invalid, 409).get("message").asString());
        jdbc.update("""
                UPDATE ax_intake SET created_at=UTC_TIMESTAMP(6)-INTERVAL 16 MINUTE,
                  expires_at=UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE, purge_at=UTC_TIMESTAMP(6)-INTERVAL 1 MINUTE
                WHERE id=?
                """, id);
        cleanup.cleanup();
        assertEquals(1, count("""
                SELECT COUNT(*) FROM ax_intake_receipt WHERE intake_id=? AND route='CONFIRM'
                  AND result_code='STALE_CANDIDATE' AND response_json IS NULL AND replay_until IS NULL
                  AND request_hash<>? AND expires_at>UTC_TIMESTAMP(6)+INTERVAL 29 DAY
                """, id, wrongHash));
        assertEquals("INTAKE_EXPIRED", confirm(admin, id, "bound", invalid, 410).get("message").asString());
        assertEquals("INTAKE_EXPIRED", confirm(admin, id, "bound", ready, 410).get("message").asString());
        assertEquals(ack, confirm(admin, id, "corrected", ready, 202));
        assertEquals(1, goals(admin));
        assertEquals(1, count("SELECT COUNT(*) FROM ax_intake WHERE owner_id=?", admin.id()));
    }

    @Test
    void partiallySpecifiedDatesUseTheOriginalAnchorAndLimitClarifications() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        JsonNode first = create(admin, "clar-start", "매출 보고", 201);
        String id = first.get("intakeId").asString();
        LocalDate anchor = LocalDate.parse(first.get("serverAnchorDate").asString());
        assertEquals(3, first.get("missing").size());
        assertEquals("INVALID_SALES_PARAMETERS", clarify(admin, id, "future", first,
                Map.of("from", anchor.plusDays(1)), 422).get("message").asString());
        JsonNode from = clarify(admin, id, "clar-from", first, Map.of("from", anchor.minusDays(3)), 200);
        clarify(admin, id, "replace-from", from, Map.of("from", anchor.minusDays(2)), 400);
        clarify(admin, id, "stale-clarification", first, Map.of("source", "DEMO"), 409);
        JsonNode to = clarify(admin, id, "clar-to", from, Map.of("to", anchor), 200);
        JsonNode source = clarify(admin, id, "clar-source", to, Map.of("source", "DEMO"), 200);
        assertEquals("CLARIFICATION_LIMIT", clarify(admin, id, "fourth", source, Map.of("source", "DEMO"), 429)
                .get("message").asString());
        assertEquals(3, source.get("clarificationCount").asInt());
        assertEquals(first.get("expiresAt"), source.get("expiresAt"));
    }

    @Test
    void clarificationAfterSeoulMidnightRejectsAThenFutureDate() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        JsonNode first = create(admin, "before-midnight", "매출 보고", 201);
        String id = first.get("intakeId").asString();
        LocalDate today = LocalDate.parse(first.get("serverAnchorDate").asString());
        LocalDate originalAnchor = today.minusDays(1);
        jdbc.update("UPDATE ax_intake SET anchor_day=? WHERE id=?", originalAnchor, id);
        assertEquals("INVALID_SALES_PARAMETERS", clarify(admin, id, "after-midnight", first,
                Map.of("from", today), 422).get("message").asString());
        JsonNode updated = clarify(admin, id, "before-anchor", first, Map.of("from", originalAnchor), 200);
        assertEquals(originalAnchor.toString(), updated.get("serverAnchorDate").asString());
        assertEquals(first.get("expiresAt"), updated.get("expiresAt"));
    }

    @Test
    void sameAndDifferentKeyConcurrentConfirmAndAuditRollbackAreAtomic() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        JsonNode ready = create(admin, "new-intake", "지난주 매출 DEMO", 201);
        String id = ready.get("intakeId").asString();

        jdbc.execute("""
                ALTER TABLE ax_audit ADD CONSTRAINT chk_ax_intake_fixture_break_audit
                  CHECK (actor_id <> %d OR event_type <> 'GOAL_CREATED')
                """.formatted(admin.id()));
        try {
            confirm(admin, id, "atomic", ready, 500);
            assertEquals(0, goals(admin));
            assertEquals(0, count("SELECT COUNT(*) FROM ax_intake_receipt WHERE actor_id=? AND route='CONFIRM'", admin.id()));
            assertEquals("CONFIRMABLE", jdbc.queryForObject("SELECT state FROM ax_intake WHERE id=?", String.class, id));
        } finally {
            jdbc.execute("ALTER TABLE ax_audit DROP CHECK chk_ax_intake_fixture_break_audit");
        }

        List<JsonNode> acks = together(List.of(
                () -> confirm(admin, id, "atomic", ready, 202),
                () -> confirm(admin, id, "atomic", ready, 202),
                () -> confirm(admin, id, "different", ready, 202)));
        assertTrue(acks.stream().allMatch(acks.getFirst()::equals));
        assertEquals(1, goals(admin));
        assertEquals(1, count("SELECT COUNT(*) FROM ax_task WHERE id=?", acks.getFirst().get("rootTaskId").asString()));

        String reversed = new StringBuilder(ready.get("candidateHash").asString()).reverse().toString();
        var incorrect = Map.of("version", ready.get("version").asLong(), "candidateHash", reversed);
        assertEquals("IDEMPOTENCY_CONFLICT", send(admin, "POST", INTAKES + "/" + id + "/confirm", "atomic",
                mapper.writeValueAsString(incorrect), 409).get("message").asString());
        assertEquals("STALE_CANDIDATE", send(admin, "POST", INTAKES + "/" + id + "/confirm", "new",
                mapper.writeValueAsString(incorrect), 409).get("message").asString());
    }

    @Test
    void confirmationRechecksTheHashAgainstTheLockedTypedFields() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        JsonNode ready = create(admin, "bind", "지난주 시연용 구매 기록의 매출을 알려줘", 201);
        assertEquals("DEMO", ready.get("typedCandidate").get("source").asString());
        String id = ready.get("intakeId").asString();
        jdbc.update("UPDATE ax_intake SET from_day=from_day+INTERVAL 1 DAY WHERE id=?", id);
        assertEquals("STALE_CANDIDATE", confirm(admin, id, "altered", ready, 409).get("message").asString());
        assertEquals(0, goals(admin));
    }

    @Test
    void expiryPurgesTypedRowsAndShortReplayWithinTwentyFourHoursButKeepsReceiptsForThirtyDays() throws Exception {
        FixtureUser admin = user("ROLE_ADMIN");
        JsonNode before = create(admin, "expires", "지난주 매출 DEMO", 201);
        String id = before.get("intakeId").asString();
        jdbc.update("""
                UPDATE ax_intake SET created_at=UTC_TIMESTAMP(6)-INTERVAL 15 MINUTE-INTERVAL 1 SECOND,
                  expires_at=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND,
                  purge_at=UTC_TIMESTAMP(6)+INTERVAL 1 DAY-INTERVAL 1 SECOND WHERE id=?
                """, id);
        confirm(admin, id, "after-ttl", before, 410);
        send(admin, "GET", INTAKES + "/" + id, null, null, 410);
        create(admin, "expires", "지난주 매출 DEMO", 410);

        JsonNode complete = create(admin, "successful", "지난주 매출 DEMO", 201);
        String completeId = complete.get("intakeId").asString();
        var ack = confirm(admin, completeId, "receipt-confirm", complete, 202);
        assertEquals(1, count("SELECT COUNT(*) FROM ax_intake WHERE id=? AND purge_at=expires_at", completeId));
        jdbc.update("""
                UPDATE ax_intake SET created_at=UTC_TIMESTAMP(6)-INTERVAL 25 MINUTE,
                  expires_at=UTC_TIMESTAMP(6)-INTERVAL 10 MINUTE, purge_at=UTC_TIMESTAMP(6)-INTERVAL 10 MINUTE
                WHERE id=?
                """, completeId);
        jdbc.update("UPDATE ax_intake_receipt SET replay_until=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND "
                + "WHERE intake_id IN (?,?) AND response_json IS NOT NULL", id, completeId);
        cleanup.cleanup();
        assertEquals(0, count("SELECT COUNT(*) FROM ax_intake WHERE id IN (?,?) "
                + "AND (from_day IS NOT NULL OR source IS NOT NULL OR candidate_hash IS NOT NULL)", id, completeId));
        assertEquals(0, count("SELECT COUNT(*) FROM ax_intake_receipt WHERE actor_id=? AND response_json IS NOT NULL", admin.id()));
        assertEquals(3, count("SELECT COUNT(*) FROM ax_intake_receipt WHERE actor_id=?", admin.id()));
        assertEquals(ack, confirm(admin, completeId, "receipt-confirm", complete, 202));
        jdbc.update("UPDATE ax_intake_receipt SET expires_at=UTC_TIMESTAMP(6)-INTERVAL 1 SECOND WHERE intake_id=?", id);
        cleanup.cleanup();
        assertEquals(0, count("SELECT COUNT(*) FROM ax_intake_receipt WHERE intake_id=?", id));
        assertNotEquals(id, create(admin, "expires", "지난주 매출 DEMO", 201).get("intakeId").asString());
    }

    private JsonNode create(FixtureUser actor, String key, String text, int status) throws Exception {
        return send(actor, "POST", INTAKES, key, mapper.writeValueAsString(Map.of("text", text)), status);
    }

    private JsonNode clarify(FixtureUser actor, String id, String key, JsonNode existing,
                             Map<String, ?> fields, int status) throws Exception {
        return send(actor, "POST", INTAKES + "/" + id + "/clarifications", key, mapper.writeValueAsString(
                Map.of("version", existing.get("version").asLong(), "fields", fields)), status);
    }

    private JsonNode confirm(FixtureUser actor, String id, String key, JsonNode existing, int status) throws Exception {
        return send(actor, "POST", INTAKES + "/" + id + "/confirm", key, mapper.writeValueAsString(
                Map.of("version", existing.get("version").asLong(), "candidateHash", existing.get("candidateHash").asString())),
                status);
    }

    private JsonNode send(FixtureUser actor, String method, String path, String key, String payload, int status) throws Exception {
        var response = request(actor, method, path, key, payload == null ? null : payload.getBytes(StandardCharsets.UTF_8));
        assertEquals(status, response.statusCode(), method + " " + path);
        return response.body().isEmpty() ? mapper.createObjectNode() : mapper.readTree(response.body());
    }

    private HttpResponse<String> request(FixtureUser actor, String method, String path, String key, byte[] payload)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create(baseUrl() + path)).timeout(Duration.ofSeconds(12));
        if (actor != null) request.header("Authorization", "Bearer " + actor.bearer());
        if (key != null) request.header("Idempotency-Key", key);
        if (payload != null) request.header("Content-Type", "application/json");
        request.method(method, payload == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofByteArray(payload));
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private int goals(FixtureUser admin) {
        return count("SELECT COUNT(*) FROM ax_goal WHERE owner_id=?", admin.id());
    }

    private int count(String sql, Object... parameters) {
        return jdbc.queryForObject(sql, Integer.class, parameters);
    }

    private static <T> List<T> together(List<Callable<T>> calls) throws Exception {
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(calls.size())) {
            var futures = calls.stream().map(call -> executor.submit(() -> {
                assertTrue(start.await(5, TimeUnit.SECONDS));
                return call.call();
            })).toList();
            start.countDown();
            var results = new ArrayList<T>();
            for (var future : futures) results.add(future.get(20, TimeUnit.SECONDS));
            return results;
        }
    }
}
