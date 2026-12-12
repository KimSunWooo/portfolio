package com.project.backend_api.ax.model;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import static com.project.backend_api.ax.model.AxModelFixture.*;
import static com.project.backend_api.ax.model.ModelLedger.*;
import static com.project.backend_api.ax.model.ModelProfiles.*;
import static com.project.backend_api.ax.model.ResponsesMock.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class AxModelMySqlTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withLabel("portfolio.ax.fixture", "m2-model");
    private static final AtomicLong OWNERS = new AtomicLong();
    private static final Instant CANDIDATE_TIME = Instant.now();
    private static final JsonMapper JSON = new JsonMapper();
    private static DriverManagerDataSource dataSource;
    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrate() {
        dataSource = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        jdbc = new JdbcTemplate(dataSource);
        var prior = Flyway.configure().dataSource(dataSource).target("13").load();
        prior.migrate();
        Long v13Rows = jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version='13'", Long.class);
        var upgraded = Flyway.configure().dataSource(dataSource).load();
        assertEquals(1, upgraded.migrate().migrationsExecuted);
        assertEquals("14", upgraded.info().current().getVersion().getVersion());
        assertEquals(1L, v13Rows);
        upgraded.validate();
    }

    @Test
    void concurrentRootsCompeteForOneSharedSlotWithoutOverbooking() throws Exception {
        ModelLedger ledger = ledger();
        long owner = owner(ledger, CAP, 1);
        Key first = new Key(root(ledger, owner), "one");
        Key second = new Key(root(ledger, owner), "two");
        var begin = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var firstResult = pool.submit(() -> {
                begin.await();
                return reserveResult(first);
            });
            var secondResult = pool.submit(() -> {
                begin.await();
                return reserveResult(second);
            });
            begin.countDown();
            assertEquals(Set.of("RESERVED", "MODEL_SLOT"),
                    Set.of(firstResult.get(10, TimeUnit.SECONDS), secondResult.get(10, TimeUnit.SECONDS)));
        }
        assertEquals(1, integer(owner, "", "slots"));
        assertEquals(4096, integer(owner, "", "held_input"));
        Key won = ledger.lookup(first) == null ? second : first;
        assertEquals(State.RESERVED, ledger.reserve(won, "frozen", candidate("a"), null).state());
        rejected("MODEL_DISPATCH_CONFLICT", () -> ledger.reserve(won, "changed", candidate("a"), null));
        assertEquals(1, dispatches(owner));
    }

    @Test
    void lastBudgetAcrossRootsAndEachDimensionRejectsExcess() {
        var ledger = ledger();
        long owner = owner(ledger, UPPER, 3);
        var first = new Key(root(ledger, owner), "one");
        var second = new Key(root(ledger, owner), "two");
        ledger.reserve(first, "frozen", candidate("a"), null);
        rejected("MODEL_BUDGET", () -> ledger.reserve(second, "frozen", candidate("a"), null));
        ledger.releaseUnsent(first);
        ledger.reserve(second, "frozen", candidate("a"), null);
        assertEquals(1, integer(owner, "", "held_calls"));
        assertEquals(90, integer(owner, "", "held_output"));
        assertEquals(100, integer(owner, "", "held_micros"));
        assertEquals(0, integer(owner, "", "spent_calls"));
        assertEquals(State.VOID, ledger.lookup(first).state());
    }

    @Test
    void cancellationEpochAndDeadlineInvalidateReservationBeforeSending() {
        var ledger = ledger();
        long owner = owner(ledger, CAP, 2);
        Root cancelled = root(ledger, owner);
        Root revoked = root(ledger, owner);
        var cancelledKey = new Key(cancelled, "cancel");
        var revokedKey = new Key(revoked, "revoke");
        ledger.reserve(cancelledKey, "frozen", candidate("a"), null);
        ledger.reserve(revokedKey, "frozen", candidate("a"), null);
        ledger.cancel(cancelled);
        assertFalse(ledger.beginSend(cancelledKey, ignored -> fail("cancelled")));
        ledger.revoke(owner, 1);
        assertFalse(ledger.beginSend(revokedKey, ignored -> fail("revoked")));
        assertEquals(0, integer(owner, "", "slots"));
        assertEquals(0, integer(owner, "", "held_micros"));
        assertEquals(State.VOID, ledger.lookup(revokedKey).state());

        long expiredOwner = owner(ledger, CAP, 1);
        Root expired = new Root(expiredOwner, UUID.randomUUID(), 0, Instant.now().minusSeconds(1));
        ledger.openRoot(expired, CAP, 1);
        rejected("MODEL_AUTHORITY", () -> ledger.reserve(new Key(expired, "expired"), "frozen", candidate("a"), null));
    }

    @Test
    void scopedTimeoutAndLateUsageAreDurableAcrossNewLedgerAndRuntimeInstances() {
        ModelLedger firstLedger = ledger();
        long owner = owner(firstLedger, CAP, 1);
        Root root = root(firstLedger, owner);
        var staged = experiment(root, false);
        var key = new Key(root, staged.requestKey());
        var calls = new AtomicInteger();
        ModelExperiment first = runtime(firstLedger, SALES, request -> {
            calls.incrementAndGet();
            throw new IllegalStateException("simulated-transport-timeout");
        }, "a", "b");
        assertEquals("UNKNOWN", first.run(staged).code());
        assertEquals(1, calls.get());
        assertEquals(1, integer(owner, "", "slots"));
        assertEquals(100, integer(owner, root.key(), "held_micros"));
        assertEquals(1, dispatches(owner));

        ModelLedger restartedLedger = ledger();
        ModelExperiment restarted = runtime(restartedLedger, SALES, request -> fail("unexpected resend"), "a", "b");
        assertEquals("UNKNOWN", restarted.run(staged).code());
        var nullUsage = new Receipt(Resolution.COMPLETED, "late-proof", null);
        assertEquals(State.UNKNOWN, restartedLedger.reconcile(key, nullUsage).state());
        assertEquals(0, integer(owner, "", "slots"));
        assertEquals(100, integer(owner, "", "held_micros"));
        var receipt = new Receipt(Resolution.COMPLETED, "late-proof", new ModelBudget(1, 600, 100, 130));
        assertEquals(State.SETTLED, restartedLedger.reconcile(key, receipt).state());
        assertEquals(State.SETTLED, restartedLedger.reconcile(key, receipt).state());
        assertEquals(State.SETTLED, restartedLedger.reconcile(key, nullUsage).state());
        rejected("MODEL_USAGE_CONFLICT", () -> restartedLedger.reconcile(key,
                new Receipt(Resolution.COMPLETED, "late-proof", USED)));
        var outcome = restarted.run(staged);
        assertEquals("RESULT_UNCONFIRMED", outcome.code());
        assertNull(outcome.projection());
        assertEquals(outcome, restarted.run(staged));
        assertEquals("RESULT_UNCONFIRMED", restartedLedger.lookup(key).actionCode());
        rejected("MODEL_TOOL_STATE", () -> restarted.redeliver(staged, "{}"));
        assertEquals(0, integer(owner, "", "held_micros"));
        assertEquals(100, integer(owner, "", "spent_micros"));
        assertEquals(30, integer(owner, "", "debt_micros"));
        assertEquals(10, integer(owner, root.key(), "debt_output"));
        Root another = root(restartedLedger, owner);
        rejected("MODEL_BUDGET", () -> restartedLedger.reserve(new Key(another, "again"), "frozen",
                candidate("a"), null));
        assertEquals(1, calls.get());
    }

    @Test
    void crashAfterSendingHoldsSlotAndOnlyProvedNotSentReturnsIt() {
        var ledger = ledger();
        var root = root(ledger, owner(ledger, CAP, 1));
        var key = new Key(root, "crash");
        ledger.reserve(key, "frozen", candidate("a"), null);
        assertTrue(ledger.beginSend(key, cap -> cap.remaining().covers(UPPER) && cap.slots() == 1));
        assertFalse(ledger().beginSend(key, ignored -> fail("unexpected resend")));
        ledger().releaseUnsent(key);
        assertEquals(State.SENDING, ledger().lookup(key).state());
        assertEquals(1, integer(root.owner(), "", "slots"));
        assertEquals(100, integer(root.owner(), "", "held_micros"));
        assertEquals(State.VOID, ledger().reconcile(key, new Receipt(Resolution.PROVED_NOT_SENT, "proof", null)).state());
        assertEquals(0, integer(root.owner(), "", "slots"));
        assertEquals(0, integer(root.owner(), "", "held_micros"));
        assertEquals(1, integer(root.owner(), "", "spent_calls"));
    }

    @Test
    void strictToolResultMatchesIndependentFixtureOracleAndReusesCallId() {
        var ledger = ledger();
        var root = root(ledger, owner(ledger, CAP, 1));
        var staged = experiment(root, false);
        var calls = new AtomicInteger();
        var experiment = runtime(ledger, SALES, request -> {
            calls.incrementAndGet();
            assertEquals(GOAL, request.input().goal());
            return Reply.completed("receipt", USED, validCall(request));
        }, "a");
        var result = experiment.run(staged);
        assertEquals("TOOL_RESULT", result.code());
        var projection = JSON.readTree(result.projection());
        assertEquals(Set.of("type", "call_id", "output"), Set.copyOf(projection.propertyNames()));
        assertEquals("function_call_output", projection.path("type").asString());
        assertEquals(Set.of("quantity", "salesAmount"), Set.copyOf(projection.path("output").propertyNames()));
        // Frozen oracle values include both endpoints and exclude adjacent days and the LIVE source.
        assertEquals(5, projection.path("output").path("quantity").asInt());
        assertEquals("4000000017", projection.path("output").path("salesAmount").asString());
        String callId = projection.path("call_id").asString();
        String reordered = "{\"to\":\"2026-01-03\",\"source\":\"DEMO\",\"from\":\"2026-01-02\"}";
        assertEquals(projection, JSON.readTree(experiment.redeliver(staged, call(callId, TOOL_NAME, reordered)).projection()));
        rejected("MODEL_ACTION_CONFLICT", () -> experiment.redeliver(staged,
                call(callId, TOOL_NAME, reordered.replace("DEMO", "LIVE"))));
        rejected("MODEL_ACTION_CONFLICT", () -> experiment.redeliver(staged,
                call("call_forged", TOOL_NAME, args(GOAL))));
        assertEquals(projection, JSON.readTree(experiment.run(staged).projection()));
        assertEquals(1, calls.get());
        assertEquals(1, integer(root.owner(), "", "spent_calls"));
        assertEquals(1, dispatches(root.owner()));
        assertEquals("SELECTED", JSON.readTree(jdbc.queryForObject(
                "SELECT routing_reasons FROM ax_model_dispatch WHERE owner_id=?", String.class, root.owner()))
                .get(0).path("reason").asString());
    }

    @Test
    void invalidToolAndToolFailureRecordReasonsAndEmitNoProjectionOrFallback() {
        ModelLedger ledger = ledger();
        var wrongSource = root(ledger, owner(ledger, CAP, 1));
        var calls = new AtomicInteger();
        var invalid = runtime(ledger, SALES, request -> {
            calls.incrementAndGet();
            return Reply.completed("receipt", USED, call(request.callId(), TOOL_NAME,
                    args(new Goal(Source.LIVE, GOAL.from(), GOAL.to()))));
        }, "a", "b");
        var invalidResult = invalid.run(experiment(wrongSource, false));
        assertEquals("SOURCE_MISMATCH", invalidResult.code());
        assertNull(invalidResult.projection());
        assertEquals("SOURCE_MISMATCH", ledger.lookup(new Key(wrongSource, "request")).actionCode());

        var failing = root(ledger, owner(ledger, CAP, 1));
        var failureFixture = new ModelExperiment.Fixture(SALES.lines(), true);
        var failed = runtime(ledger, failureFixture, request -> {
            calls.incrementAndGet();
            return Reply.completed("receipt", USED, validCall(request));
        }, "a", "b");
        assertEquals("TOOL_FAILED", failed.run(experiment(failing, false)).code());
        assertNull(ledger.lookup(new Key(failing, "request")).projection());
        assertEquals(2, calls.get());
        assertEquals(1, dispatches(wrongSource.owner()));
        assertEquals(1, dispatches(failing.owner()));
    }

    @Test
    void effectFreeFallbackUsesOneNewFullReservationAndRetainsUnknownCost() {
        var ledger = ledger();
        var root = root(ledger, owner(ledger, CAP, 1));
        var calls = new AtomicInteger();
        var runtime = runtime(ledger, SALES, request -> {
            assertEquals(calls.incrementAndGet() == 1 ? "a" : "b", request.profileId());
            if (request.profileId().equals("a")) {
                return new Reply(new Receipt(Resolution.EFFECT_FREE_RETRYABLE, "retryable-a", null), null);
            }
            assertEquals(200, integer(root.owner(), "", "held_micros"));
            return new Reply(new Receipt(Resolution.EFFECT_FREE_RETRYABLE, "retryable-b", USED), null);
        }, "a", "b", "c");
        var experiment = experiment(root, false);
        assertEquals(2, runtime.run(experiment).dispatchNo());
        assertEquals(2, runtime.run(experiment).dispatchNo());
        assertEquals(2, calls.get());
        assertEquals(2, dispatches(root.owner()));
        assertEquals(100, integer(root.owner(), "", "held_micros"));
        assertEquals(20, integer(root.owner(), "", "spent_micros"));
        assertEquals(0, integer(root.owner(), "", "slots"));

        var single = root(ledger, owner(ledger, CAP, 1));
        var only = runtime(ledger, SALES, request -> {
            calls.incrementAndGet();
            return new Reply(new Receipt(Resolution.EFFECT_FREE_RETRYABLE, "single", null), null);
        }, "a");
        assertEquals(1, only.run(experiment(single, false)).dispatchNo());
        assertEquals(1, dispatches(single.owner()));
        assertEquals(3, calls.get());
    }

    @Test
    void noProfileOnlyAllowsFixedSyntheticWorkflowAndSendsNothing() {
        var ledger = ledger();
        var root = root(ledger, owner(ledger, CAP, 1));
        var runtime = runtime(ledger, SALES, request -> fail("unexpected transport"));
        var fixed = runtime.run(experiment(root, true));
        assertEquals("FIXED_RESULT", fixed.code());
        assertEquals("4000000017", JSON.readTree(fixed.projection()).path("salesAmount").asString());
        assertEquals(fixed, runtime.run(experiment(root, true)));
        rejected("MODEL_DISPATCH_CONFLICT", () -> runtime.run(experiment(root, false)));
        assertEquals(0, dispatches(root.owner()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM ax_model_no_profile WHERE owner_id=?",
                Integer.class, root.owner()));
    }

    @Test
    void terminalSelectionSurvivesCapacityRecoveryAndCompetingReruns() throws Exception {
        var ledger = ledger();
        long owner = owner(ledger, CAP, 1);
        var occupied = new Key(root(ledger, owner), "slot");
        ledger.reserve(occupied, "slot", candidate("a"), null);
        var root = root(ledger, owner);
        var staged = experiment(root, false);
        var runtime = runtime(ledger, SALES, request -> fail("terminal root was sent"), "a");
        var terminal = runtime.run(staged);
        assertEquals("NO_ELIGIBLE_PROFILE", terminal.code());
        assertEquals(List.of(new Exclusion("a", "SLOTS")), terminal.exclusions());
        ledger.releaseUnsent(occupied);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> runtime.run(staged));
            var two = pool.submit(() -> runtime.run(staged));
            assertEquals(terminal, one.get(10, TimeUnit.SECONDS));
            assertEquals(terminal, two.get(10, TimeUnit.SECONDS));
        }
        var changed = new ModelExperiment.Experiment(root, staged.requestKey(), GOAL, CAP, Data.SYNTHETIC,
                Set.of(REGION), Objective.LATENCY, 80, false);
        rejected("MODEL_DISPATCH_CONFLICT", () -> runtime.run(changed));
        var freshKey = new ModelExperiment.Experiment(root, "new-key", GOAL, CAP, Data.SYNTHETIC,
                Set.of(REGION), Objective.COST, 80, false);
        rejected("MODEL_ROOT_ALREADY_DISPATCHED", () -> runtime.run(freshKey));
        assertEquals(1, dispatches(owner));
    }

    @Test
    void experimentBudgetAppliesToEveryDimensionAndAcrossFallback() {
        var ledger = ledger();
        for (ModelBudget limit : List.of(new ModelBudget(0, 4096, 90, 100), new ModelBudget(1, 4095, 90, 100),
                new ModelBudget(1, 4096, 89, 100), new ModelBudget(1, 4096, 90, 99))) {
            var root = root(ledger, owner(ledger, CAP, 1));
            var runtime = runtime(ledger, SALES, request -> fail("experiment limit bypassed"), "a");
            var result = runtime.run(experiment(root, limit));
            assertEquals("NO_ELIGIBLE_PROFILE", result.code());
            assertEquals(List.of(new Exclusion("a", "BUDGET")), result.exclusions());
            assertEquals(0, dispatches(root.owner()));
        }
        var root = root(ledger, owner(ledger, CAP, 1));
        var calls = new AtomicInteger();
        var runtime = runtime(ledger, SALES, request -> {
            calls.incrementAndGet();
            return new Reply(new Receipt(Resolution.EFFECT_FREE_RETRYABLE, "retry", USED), null);
        }, "a", "b");
        var result = runtime.run(experiment(root, UPPER));
        assertEquals("NO_ELIGIBLE_PROFILE", result.code());
        assertEquals(List.of(new Exclusion("a", "PREVIOUS_PROFILE"), new Exclusion("b", "BUDGET")),
                result.exclusions());
        assertEquals(1, calls.get());
        assertEquals(1, dispatches(root.owner()));
    }

    @Test
    void reservedProfileCanResumeOnlyWithUnchangedVerificationAndPriceBinding() {
        var ledger = ledger();
        var now = Instant.now();
        var initial = profile("a", now, 5, 10, SALES.hash());
        var differentPrice = new Profile(initial.id(), initial.provider(), initial.adapter(), initial.artifact(),
                initial.profileVersion(), "price.v2", initial.policyVersion(), initial.location(), initial.data(),
                initial.region(), initial.schemaVersion(), initial.toolVersion(), initial.fixtureHash(),
                initial.verifiedAt(), initial.verificationExpires(), initial.priceExpires(), initial.deviceConfiguration(),
                initial.quality(), initial.measurements(), true);
        var differentProfile = new Profile(initial.id(), initial.provider(), initial.adapter(), initial.artifact(),
                "profile.v2", initial.priceVersion(), initial.policyVersion(), initial.location(), initial.data(),
                initial.region(), initial.schemaVersion(), initial.toolVersion(), initial.fixtureHash(),
                initial.verifiedAt(), initial.verificationExpires(), initial.priceExpires(), initial.deviceConfiguration(),
                initial.quality(), initial.measurements(), true);
        for (var resumedProfile : List.of(initial, differentPrice, differentProfile)) {
            var root = root(ledger, owner(ledger, CAP, 1));
            var staged = experiment(root, false);
            var key = new Key(root, staged.requestKey());
            var snapshots = new AtomicInteger();
            var interrupted = new ModelExperiment(ledger, new ResponsesMock(request -> fail("unexpected transport")),
                    new FrozenProfiles(List.of(initial)), () -> {
                        if (snapshots.incrementAndGet() == 2) throw new IllegalStateException("simulated restart");
                        return live(now, initial);
                    }, SALES);
            assertThrows(IllegalStateException.class, () -> interrupted.run(staged));
            assertEquals(State.RESERVED, ledger.lookup(key).state());

            var calls = new AtomicInteger();
            var resumed = new ModelExperiment(ledger(), new ResponsesMock(request -> {
                calls.incrementAndGet();
                return Reply.completed("proof", USED, validCall(request));
            }), new FrozenProfiles(List.of(resumedProfile)), () -> live(now, resumedProfile), SALES);
            String expected = resumedProfile == initial ? "TOOL_RESULT" : "VOID";
            assertEquals(expected, resumed.run(staged).code());
            assertEquals(expected, resumed.run(staged).code());
            assertEquals(resumedProfile == initial ? 1 : 0, calls.get());
            assertEquals(0, integer(root.owner(), "", "held_micros"));
            assertEquals(0, integer(root.owner(), "", "slots"));
        }
    }

    @Test
    void settlementAndActionCheckpointCommitTogetherAndLateReceiptDoesNotRunTool() {
        var ledger = ledger();
        var root = root(ledger, owner(ledger, CAP, 1));
        var key = new Key(root, "interrupted");
        ledger.reserve(key, "frozen", candidate("a"), null);
        assertTrue(ledger.beginSend(key, ignored -> true));
        var completed = new Receipt(Resolution.COMPLETED, "proof", USED);
        assertThrows(AssertionError.class, () -> ledger.complete(key, completed, hash("action"),
                () -> { throw new AssertionError("interruption at action checkpoint"); }));
        var restarted = ledger();
        assertEquals(State.SENDING, restarted.lookup(key).state());
        assertEquals(0, integer(root.owner(), "", "spent_micros"));
        assertEquals(100, integer(root.owner(), "", "held_micros"));
        assertEquals(1, integer(root.owner(), "", "slots"));
        assertFalse(restarted.beginSend(key, ignored -> fail("resend")));
        assertEquals(State.SETTLED, restarted.reconcile(key, completed).state());
        restarted.complete(key, completed, hash("action"), () -> fail("late action was executed"));
        assertNull(restarted.lookup(key).actionHash());
        assertEquals("RESULT_UNCONFIRMED", restarted.lookup(key).actionCode());
        assertNull(restarted.lookup(key).projection());
        assertEquals("RESULT_UNCONFIRMED", restarted.reconcile(key, completed).actionCode());
        assertEquals(20, integer(root.owner(), "", "spent_micros"));

        var successful = root(restarted, owner(restarted, CAP, 1));
        var staged = experiment(successful, false);
        var first = runtime(restarted, SALES, request -> Reply.completed("proof", USED, validCall(request)), "a");
        var originally = first.run(staged);
        var recovered = runtime(ledger(), SALES, request -> fail("duplicate transport"), "a").run(staged);
        assertEquals("TOOL_RESULT", recovered.code());
        assertEquals(JSON.readTree(originally.projection()), JSON.readTree(recovered.projection()));
        assertEquals(20, integer(successful.owner(), "", "spent_micros"));
    }

    @Test
    void proofOfNoSendNeedsExplicitTransientClassificationToFallback() {
        var ledger = ledger();
        for (Resolution resolution : List.of(Resolution.PROVED_NOT_SENT, Resolution.PROVED_NOT_SENT_RETRYABLE)) {
            var root = root(ledger, owner(ledger, CAP, 1));
            var calls = new AtomicInteger();
            var runtime = runtime(ledger, SALES, request -> {
                calls.incrementAndGet();
                return new Reply(new Receipt(resolution, "proof-" + request.profileId(), null), null);
            }, "a", "b", "c");
            int expected = resolution.retryable() ? 2 : 1;
            assertEquals(expected, runtime.run(experiment(root, false)).dispatchNo());
            assertEquals(expected, calls.get());
            assertEquals(expected, dispatches(root.owner()));
            assertEquals(0, integer(root.owner(), "", "held_micros"));
        }
    }

    @Test
    void profileShrinkReplaysCommittedFallbackSuccessAndTerminalNoProfile() {
        var ledger = ledger();
        Instant now = Instant.now();
        Profile alpha = profile("a", now, 5, 10, SALES.hash());
        Profile beta = profile("b", now, 5, 10, SALES.hash());
        for (boolean loseCapacity : List.of(false, true)) {
            var root = root(ledger, owner(ledger, CAP, 1));
            var staged = experiment(root, false);
            var unavailable = new AtomicBoolean(false);
            var calls = new AtomicInteger();
            var first = new ModelExperiment(ledger, new ResponsesMock(request -> {
                calls.incrementAndGet();
                if (request.profileId().equals("a")) {
                    unavailable.set(loseCapacity);
                    return new Reply(new Receipt(Resolution.EFFECT_FREE_RETRYABLE, "retry", USED), null);
                }
                assertEquals("b", request.profileId());
                return Reply.completed("success", USED, validCall(request));
            }), new FrozenProfiles(List.of(alpha, beta)),
                    () -> unavailable.get() ? Map.of() : live(now, alpha, beta), SALES);
            var committed = first.run(staged);
            assertEquals(loseCapacity ? "NO_ELIGIBLE_PROFILE" : "TOOL_RESULT", committed.code());
            for (String[] smaller : List.of(new String[0], new String[]{"a"})) {
                var recovered = runtime(ledger(), SALES, request -> fail("committed fallback was resent"), smaller);
                assertEquals(committed, recovered.run(staged));
            }
            assertEquals(loseCapacity ? 1 : 2, calls.get());
            assertEquals(loseCapacity ? 1 : 2, dispatches(root.owner()));
        }
    }

    @Test
    void growingProfilesCannotAuthorizeFallbackAfterFirstSelectionWithOneEligibleCandidate() throws Exception {
        var ledger = ledger();
        Instant now = Instant.now();
        Profile alpha = profile("a", now, 5, 10, SALES.hash());
        Profile beta = profile("b", now, 5, 10, SALES.hash());
        for (List<Profile> initial : List.of(List.of(alpha), List.of(alpha, beta))) {
            var root = root(ledger, owner(ledger, CAP, 1));
            var staged = experiment(root, false);
            var calls = new AtomicInteger();
            var first = new ModelExperiment(ledger, new ResponsesMock(request -> {
                calls.incrementAndGet();
                return new Reply(new Receipt(Resolution.EFFECT_FREE_RETRYABLE, "retry", USED), null);
            }), new FrozenProfiles(initial), () -> live(now, alpha), SALES);
            var committed = first.run(staged);
            assertEquals("EFFECT_FREE_RETRYABLE", committed.code());
            assertTrue(ledger.lookup(new Key(root, staged.requestKey())).fallbackBindings().isEmpty());
            var expanded = runtime(ledger(), SALES, request -> fail("expanded profile registry dispatched"), "a", "b");
            try (var pool = Executors.newFixedThreadPool(2)) {
                var one = pool.submit(() -> expanded.run(staged));
                var two = pool.submit(() -> expanded.run(staged));
                assertEquals(committed, one.get(10, TimeUnit.SECONDS));
                assertEquals(committed, two.get(10, TimeUnit.SECONDS));
            }
            assertEquals(1, calls.get());
            assertEquals(1, dispatches(root.owner()));
        }
    }

    private static ModelLedger ledger() {
        return new ModelLedger(new JdbcTemplate(dataSource), new DataSourceTransactionManager(dataSource));
    }

    private long owner(ModelLedger ledger, ModelBudget budget, int slots) {
        long owner = OWNERS.incrementAndGet();
        ledger.openUser(owner, 0, budget, slots);
        return owner;
    }

    private Root root(ModelLedger ledger, long owner) {
        Root root = new Root(owner, UUID.randomUUID(), 0, Instant.now().plusSeconds(300));
        ledger.openRoot(root, CAP, 1);
        return root;
    }

    private Candidate candidate(String id) {
        Profile profile = profile(id, CANDIDATE_TIME, 5, 10, SALES.hash());
        return new Candidate(profile, profile.measurements().getFirst(), 10);
    }

    private String reserveResult(Key key) {
        try {
            return ledger().reserve(key, "frozen", candidate("a"), null).state().name();
        } catch (ModelLedger.Rejected rejected) {
            return rejected.getMessage();
        }
    }

    private int integer(long owner, String root, String field) {
        return jdbc.queryForObject("SELECT " + field + " FROM ax_model_account WHERE owner_id=? AND root_key=?",
                Integer.class, owner, root);
    }

    private int dispatches(long owner) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ax_model_dispatch WHERE owner_id=?", Integer.class, owner);
    }

    private ModelExperiment.Experiment experiment(Root root, boolean fixed) {
        return new ModelExperiment.Experiment(root, "request", GOAL, CAP, Data.SYNTHETIC, Set.of(REGION),
                Objective.COST, 80, fixed);
    }

    private ModelExperiment.Experiment experiment(Root root, ModelBudget cap) {
        return new ModelExperiment.Experiment(root, "request", GOAL, cap, Data.SYNTHETIC, Set.of(REGION),
                Objective.COST, 80, false);
    }

    private ModelExperiment runtime(ModelLedger ledger, ModelExperiment.Fixture fixture,
                                    Function<Request, Reply> transport, String... profileIds) {
        Instant now = Instant.now();
        var profiles = List.of(profileIds).stream().map(id -> profile(id, now, 5, 10, fixture.hash())).toList();
        return new ModelExperiment(ledger, new ResponsesMock(transport), new FrozenProfiles(profiles),
                () -> live(now, profiles.toArray(Profile[]::new)), fixture);
    }

    private void rejected(String code, Runnable action) {
        assertEquals(code, assertThrows(ModelLedger.Rejected.class, action::run).getMessage());
    }
}
