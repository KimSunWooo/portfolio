package com.project.backend_api.ax.model;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.project.backend_api.ax.model.AxModelFixture.*;
import static com.project.backend_api.ax.model.ModelProfiles.*;
import static com.project.backend_api.ax.model.ResponsesMock.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;
import static org.junit.jupiter.api.Assertions.*;

class AxModelContractTest {
    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private static final Request REQUEST = new Request("call_server", "mock",
            input(GOAL, CAP, NOW.plusSeconds(10).toEpochMilli(), 80));

    @Test
    void strictArgumentsBindToTheOnlyServerAllowedToolAndGoal() {
        assertEquals(new Proposal("call_server", GOAL), validate(REQUEST, validCall(REQUEST)));
        assertEquals(true, REQUEST.input().tool().get("strict"));
        assertEquals(Set.of("type", "strict", "parameters", "name"), REQUEST.input().tool().keySet());
        String same = "{\"from\":\"2026-01-02\",\"source\":\"DEMO\",\"to\":\"2026-01-03\"}";
        assertEquals(validate(REQUEST, validCall(REQUEST)), validate(REQUEST, call("call_server", TOOL_NAME, same)));
        rejects("CALL_ID_MISMATCH", call("call_forged", TOOL_NAME, args(GOAL)));
        rejects("TOOL_NOT_ALLOWED", call("call_server", "write_status", args(GOAL)));
        rejects("SOURCE_MISMATCH", call("call_server", TOOL_NAME, args(new Goal(Source.LIVE, GOAL.from(), GOAL.to()))));
        rejects("PERIOD_MISMATCH", call("call_server", TOOL_NAME, args(new Goal(Source.DEMO, GOAL.from(), GOAL.from()))));
        rejects("ARGUMENT_FORMAT", call("call_server", TOOL_NAME, same.replace("2026-01-02", "2026-02-30")));
        rejects("ARGUMENT_FORMAT", call("call_server", TOOL_NAME, same.replace("DEMO", "demo")));
        rejects("OBJECT_FIELDS", call("call_server", TOOL_NAME, same.replaceFirst("}", ",\"sql\":\"ignored\"}")));
        rejects("OBJECT_FIELDS", call("call_server", TOOL_NAME, "{\"source\":\"DEMO\"}"));
        rejects("INVALID_JSON", call("call_server", TOOL_NAME, same.replaceFirst("}", ",\"source\":\"DEMO\"}")));
        rejects("INVALID_JSON", validCall(REQUEST) + " {}");
    }

    @Test
    void refusalsTruncationAndUnsupportedOrMultipleOutputsFailClosed() {
        rejects("TRUNCATED", "{\"status\":\"incomplete\",\"output\":[]}");
        rejects("REFUSAL", """
                {"status":"completed","output":[{"type":"message","content":[{"type":"refusal"}]}]}
                """);
        rejects("FUNCTION_CALL_COUNT", """
                {"status":"completed","output":[{"type":"function_call"},{"type":"function_call"}]}
                """);
        rejects("UNSUPPORTED_OUTPUT", "{\"status\":\"completed\",\"output\":[{\"type\":\"message\"}]}");
        rejects("OBJECT_FIELDS", validCall(REQUEST).replaceFirst("\\{", "{\"modelCanFinish\":true,"));
        rejects("INVALID_JSON", "{\"status\":\"completed\"");
        rejects("RESPONSE_SIZE", "한".repeat(3000));
        rejects("RESPONSE_SIZE", null);
    }

    @Test
    void selectionIsDeterministicWithCostLatencyAndIdTies() {
        Profile beta = profile("b", NOW, 5, 20, SALES.hash());
        Profile alpha = profile("a", NOW, 5, 20, SALES.hash());
        Profile fast = profile("fast", NOW, 10, 10, SALES.hash());
        Map<String, Availability> capacity = live(NOW, beta, fast, alpha);
        FrozenProfiles frozen = new FrozenProfiles(List.of(beta, fast, alpha));
        assertEquals(List.of("a", "b", "fast"), ids(select(requirements(Data.SYNTHETIC, Objective.COST, 80, 1),
                frozen, new LiveCapacity(NOW, CAP, 1, capacity), null)));
        assertEquals(List.of("fast", "a", "b"), ids(select(requirements(Data.SYNTHETIC, Objective.LATENCY, 80, 1),
                frozen, new LiveCapacity(NOW, CAP, 1, capacity), null)));
        Selection afterFallback = select(requirements(Data.SYNTHETIC, Objective.COST, 80, 1),
                new FrozenProfiles(List.of(alpha, beta)), new LiveCapacity(NOW, CAP, 1, capacity), "a");
        assertEquals(List.of("b"), ids(afterFallback));
        assertEquals(List.of(new Exclusion("a", "PREVIOUS_PROFILE")), afterFallback.exclusions());
        assertEquals(List.of(), FrozenProfiles.verifiedProduction());
        assertFalse(ModelExperiment.externalTransmissionEnabled());
    }

    @Test
    void unknownAndOutOfPolicyProfilesDependOnExplicitMeasuredContext() {
        var good = profile("good", NOW, 5, 20, SALES.hash());
        var wrongRegion = profile("region", Location.REMOTE, Data.SYNTHETIC, "prohibited", NOW,
                NOW.plusSeconds(300), SALES.hash(), EXECUTOR, new Quality(3, 3, true), measured(true, 5, 20, null));
        var expired = profile("expired", Location.REMOTE, Data.SYNTHETIC, REGION, NOW, NOW, SALES.hash(),
                EXECUTOR, new Quality(3, 3, true), measured(true, 5, 20, null));
        var badQuality = profile("quality", Location.REMOTE, Data.SYNTHETIC, REGION, NOW, NOW.plusSeconds(60),
                SALES.hash(), new Qualification(Role.EXECUTOR, Difficulty.MEDIUM, Risk.READ),
                new Quality(3, 3, true), measured(true, 5, 20, null));
        assertEquals(List.of(new Exclusion("expired", "VERIFICATION_OR_PRICE"),
                        new Exclusion("good", "MEASUREMENT_UNKNOWN"), new Exclusion("quality", "QUALITY_UNKNOWN"),
                        new Exclusion("region", "DATA_REGION")),
                select(requirements(Data.SYNTHETIC, Objective.COST, 91, 3),
                        new FrozenProfiles(List.of(good, wrongRegion, expired, badQuality)),
                        new LiveCapacity(NOW, CAP, 1, live(NOW, good, wrongRegion, expired, badQuality)),
                        null).exclusions());
        List<Profile> profiles = List.of(good);
        assertEquals("BUDGET", select(requirements(Data.SYNTHETIC, Objective.COST, 80, 1),
                new FrozenProfiles(profiles), new LiveCapacity(NOW, ModelBudget.ZERO, 1, live(NOW, good)),
                null).exclusions().getFirst().code());
        var late = new Availability(NOW.plusSeconds(60), true, true, 990L, null);
        assertEquals("DEADLINE", select(requirements(Data.SYNTHETIC, Objective.COST, 80, 1),
                new FrozenProfiles(profiles), new LiveCapacity(NOW, CAP, 1, Map.of(good.id(), late)),
                null).exclusions().getFirst().code());
        var stale = new Availability(NOW, true, true, 0L, null);
        assertEquals("CAPACITY_UNKNOWN", select(requirements(Data.SYNTHETIC, Objective.COST, 80, 1),
                new FrozenProfiles(profiles), new LiveCapacity(NOW, CAP, 1, Map.of(good.id(), stale)),
                null).exclusions().getFirst().code());
    }

    @Test
    void missingRegionExcludesOnlyThatProfile() {
        var known = profile("known", NOW, 5, 20, SALES.hash());
        var missing = profile("missing", Location.REMOTE, Data.SYNTHETIC, null, NOW, NOW.plusSeconds(300),
                SALES.hash(), EXECUTOR, new Quality(3, 3, true), measured(true, 1, 10, null));
        var req = requirements(Data.SYNTHETIC, Objective.COST, 80, 1);
        var capacity = new LiveCapacity(NOW, CAP, 1, live(NOW, known, missing));
        var mixed = select(req, new FrozenProfiles(List.of(missing, known)), capacity, null);
        assertEquals(List.of("known"), ids(mixed));
        assertEquals(List.of(new Exclusion("missing", "DATA_REGION")), mixed.exclusions());
        assertTrue(select(req, new FrozenProfiles(List.of(missing)), capacity, null).eligible().isEmpty());
    }

    @Test
    void localOnlyCannotFallBackToRemoteAndColdWarmVramIsMeasuredIndependently() {
        Memory warm = new Memory(300, 80, 20, 500, 100, 10);
        Memory cold = new Memory(300, 80, 20, 600, 600, 10);
        var local = profile("local", Location.LOCAL, Data.LOCAL_ONLY, REGION, NOW, NOW.plusSeconds(300),
                SALES.hash(), EXECUTOR, new Quality(3, 3, true), measured(true, 5, 10, warm),
                measured(false, 5, 20, cold));
        var remote = profile("remote", Location.REMOTE, Data.LOCAL_ONLY, REGION, NOW, NOW.plusSeconds(300),
                SALES.hash(), EXECUTOR, new Quality(3, 3, true), measured(true, 1, 1, null));
        var req = requirements(Data.LOCAL_ONLY, Objective.COST, 80, 1);
        var profiles = new FrozenProfiles(List.of(remote, local));
        var device = new Device("synthetic-gpu", 1000, 300, 70, 110, true);
        var warmCapacity = new Availability(NOW.plusSeconds(30), true, true, 0L, device);
        assertEquals(List.of("local"), ids(select(req, profiles, new LiveCapacity(NOW, CAP, 1,
                Map.of("local", warmCapacity)), null)));
        var coldCapacity = new Availability(NOW.plusSeconds(30), true, false, 0L, device);
        assertEquals(List.of(new Exclusion("local", "VRAM_UNKNOWN_OR_LIMIT"), new Exclusion("remote", "LOCAL_ONLY")),
                select(req, profiles, new LiveCapacity(NOW, CAP, 1, Map.of("local", coldCapacity)), null).exclusions());
        var unknown = new Availability(NOW.plusSeconds(30), true, true, 0L, null);
        assertEquals("VRAM_UNKNOWN_OR_LIMIT", select(req, profiles,
                new LiveCapacity(NOW, CAP, 1, Map.of("local", unknown)), null).exclusions().getFirst().code());
    }

    private TaskRequirements requirements(Data data, Objective objective, int output, int concurrency) {
        return new TaskRequirements(ModelExperiment.policyVersion(), EXECUTOR, data, Set.of(REGION),
                SCHEMA_VERSION, TOOL_VERSION, SALES.hash(), 3, 100, 600, output, concurrency, 1,
                NOW.plusSeconds(1), Duration.ofMillis(10), objective);
    }

    private List<String> ids(Selection selection) {
        return selection.eligible().stream().map(item -> item.profile().id()).toList();
    }

    private void rejects(String code, String body) {
        assertEquals(code, assertThrows(InvalidProposal.class, () -> validate(REQUEST, body)).getMessage());
    }
}
