package com.project.backend_api.ax.model;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.project.backend_api.ax.model.ModelProfiles.*;
import static com.project.backend_api.ax.model.ResponsesMock.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;

final class AxModelFixture {
    static final LocalDate DAY = LocalDate.of(2026, 1, 2);
    static final Goal GOAL = new Goal(Source.DEMO, DAY, DAY.plusDays(1));
    static final ModelBudget UPPER = new ModelBudget(1, 4096, 90, 100);
    static final ModelBudget USED = new ModelBudget(1, 600, 50, 20);
    static final ModelBudget CAP = new ModelBudget(3, 20_000, 300, 400);
    static final Qualification EXECUTOR = new Qualification(Role.EXECUTOR, Difficulty.LOW, Risk.READ);
    static final String REGION = "synthetic-region";
    static final ModelExperiment.Fixture SALES = new ModelExperiment.Fixture(List.of(
            new ModelExperiment.Line(Source.DEMO, DAY, 2, 4_000_000_000L),
            new ModelExperiment.Line(Source.DEMO, DAY.plusDays(1), 3, 17),
            new ModelExperiment.Line(Source.LIVE, DAY, 111, 9),
            new ModelExperiment.Line(Source.DEMO, DAY.minusDays(1), 100, 9),
            new ModelExperiment.Line(Source.DEMO, DAY.plusDays(2), 100, 9)), false);

    private AxModelFixture() {}

    static Measurement measured(boolean warm, long cost, long p95, Memory memory) {
        return new Measurement(1, 4096, 1, 90, 1, 2, 1, warm, p95, cost, UPPER, memory);
    }

    static Profile profile(String id, Location location, Data data, String region, Instant now, Instant expires,
                           String fixture, Qualification qualification, Quality quality, Measurement... measurements) {
        return new Profile(id, "synthetic-provider", "responses-mock", "synthetic-artifact", "profile.v1",
                "price.v1", ModelExperiment.policyVersion(), location, data, region, SCHEMA_VERSION, TOOL_VERSION,
                fixture, now.minusSeconds(1), expires, expires, "synthetic-gpu", Map.of(qualification, quality),
                List.of(measurements), true);
    }

    static Profile profile(String id, Instant now, long cost, long p95, String fixture) {
        return profile(id, Location.REMOTE, Data.SYNTHETIC, REGION, now, now.plusSeconds(300), fixture, EXECUTOR,
                new Quality(3, 3, true), measured(true, cost, p95, null));
    }

    static Map<String, Availability> live(Instant now, Profile... profiles) {
        return List.of(profiles).stream().collect(Collectors.toUnmodifiableMap(Profile::id,
                item -> new Availability(now.plusSeconds(300), true, true, 0L, null)));
    }

    static String args(Goal goal) {
        return json(Map.of("source", goal.source().name(), "from", goal.from().toString(), "to", goal.to().toString()));
    }

    static String validCall(Request request) {
        return call(request.callId(), TOOL_NAME, args(request.input().goal()));
    }
}
