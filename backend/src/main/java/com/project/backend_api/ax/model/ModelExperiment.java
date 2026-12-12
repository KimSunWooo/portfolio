package com.project.backend_api.ax.model;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import static com.project.backend_api.ax.model.ModelLedger.*;
import static com.project.backend_api.ax.model.ModelProfiles.*;
import static com.project.backend_api.ax.model.ResponsesMock.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;

final class ModelExperiment {
    private static final String POLICY = "synthetic-sales.v1";
    private static final String NO_PROFILE = "NO_ELIGIBLE_PROFILE";
    private final ModelLedger ledger;
    private final ModelPort<Request, Reply> model;
    private final FrozenProfiles frozen;
    private final Supplier<Map<String, Availability>> availability;
    private final Fixture fixture;

    ModelExperiment(ModelLedger ledger, ModelPort<Request, Reply> model, FrozenProfiles frozen,
                    Supplier<Map<String, Availability>> availability, Fixture fixture) {
        this.ledger = ledger;
        this.model = model;
        this.frozen = frozen;
        this.availability = availability;
        this.fixture = fixture;
    }

    static boolean externalTransmissionEnabled() {
        return false;
    }

    record Line(Source source, LocalDate date, long quantity, long amount) {
        Line {
            if (source == null || date == null || quantity < 0 || amount < 0) {
                throw new IllegalArgumentException("SYNTHETIC_LINE");
            }
        }
    }

    record Summary(long quantity, String salesAmount) {}
    record Fixture(List<Line> lines, boolean readFailure) {
        Fixture {
            lines = List.copyOf(lines);
        }

        String hash() {
            // Plain values keep the fixture fingerprint independent of mapper date modules.
            return SalesModelProtocol.hash(lines.toString() + "|" + readFailure);
        }

        Summary summarize(Goal goal) {
            if (readFailure) throw new IllegalStateException("MOCK_READ_FAILURE");
            long quantity = 0;
            BigInteger amount = BigInteger.ZERO;
            for (Line line : lines) {
                if (line.source() == goal.source() && !line.date().isBefore(goal.from())
                        && !line.date().isAfter(goal.to())) {
                    quantity = Math.addExact(quantity, line.quantity());
                    amount = amount.add(BigInteger.valueOf(line.amount()));
                }
            }
            return new Summary(quantity, amount.toString());
        }
    }

    record Experiment(Root root, String requestKey, Goal goal, ModelBudget budget, Data data,
                      Set<String> regions, Objective objective, int maxOutput, boolean fixedTemplate) {
        Experiment {
            regions = Set.copyOf(regions);
            if (maxOutput <= 0 || maxOutput > 4096) throw new IllegalArgumentException("MODEL_OUTPUT_LIMIT");
        }
    }

    record Result(String code, String projection, String profileId, int dispatchNo, List<Exclusion> exclusions) {}
    private record RoutingReason(String profileId, String profileVersion, String priceVersion, String reason) {}
    private record Action(String hash, Supplier<ToolOutcome> run) {}

    static String policyVersion() { return POLICY; }

    Result run(Experiment experiment) {
        Input input = inputFor(experiment);
        String hash = fingerprint(experiment);
        TaskRequirements requirements = new TaskRequirements(POLICY,
                new Qualification(Role.EXECUTOR, Difficulty.LOW, Risk.READ), experiment.data(), experiment.regions(),
                SCHEMA_VERSION, TOOL_VERSION, fixture.hash(), 3, 100,
                json(input).getBytes(StandardCharsets.UTF_8).length, experiment.maxOutput(), 1, 1,
                experiment.root().deadline(), Duration.ofMillis(10), experiment.objective());

        Key first = new Key(experiment.root(), experiment.requestKey());
        Result result = dispatch(first, input, hash, requirements, null, null, null, experiment.fixedTemplate());
        Dispatch previous = ledger.lookup(first);
        if (previous != null && previous.ordinal() == 1 && !previous.slotHeld()
                && !previous.fallbackBindings().isEmpty()
                && previous.resolution() != null && previous.resolution().retryable()) {
            String fallbackKey = hash("fallback|" + first.request());
            return dispatch(new Key(first.root(), fallbackKey), input, hash, requirements, first.request(),
                    previous.profileId(), previous.fallbackBindings(), false);
        }
        return result;
    }

    private Result dispatch(Key key, Input input, String hash, TaskRequirements requirements, String fallbackOf,
                            String excludedProfile, List<String> allowedFallbackBindings, boolean fixedTemplate) {
        Preparation preparation = ledger.prepare(key, hash, fallbackOf, requirements, input.budget(), capacity -> {
            Selection selection = select(requirements, capacity, excludedProfile, allowedFallbackBindings);
            Candidate candidate = selection.eligible().isEmpty() ? null : selection.eligible().getFirst();
            List<String> bindings = fallbackOf == null
                    ? selection.eligible().stream().skip(1).map(item -> item.profile().binding()).toList()
                    : List.of();
            return new Routing(candidate, bindings, routing(selection));
        }, () -> fixedResult(input, fixedTemplate));
        List<Exclusion> exclusions = exclusions(preparation.routing());
        if (preparation.terminal() != null) {
            ToolOutcome terminal = preparation.terminal();
            return new Result(terminal.code(), terminal.projection(), null, 0, exclusions);
        }

        Dispatch dispatch = preparation.dispatch();
        if (dispatch.state() != State.RESERVED || !ledger.beginSend(key, input.budget(), capacity ->
                select(requirements, capacity, excludedProfile, allowedFallbackBindings).eligible().stream()
                .anyMatch(candidate ->
                        candidate.profile().binding().equals(dispatch.profileBinding())
                        && candidate.measurement().upper().equals(dispatch.upper())))) {
            return existing(key, exclusions);
        }

        Request request = request(key, input, dispatch.profileId());
        Reply reply;
        try {
            reply = model.propose(request);
        } catch (RuntimeException transportFailure) {
            reply = new Reply(Receipt.uncertain(), null);
        }
        Receipt receipt = reply == null ? Receipt.uncertain() : reply.receipt();
        if (receipt.resolution() == Resolution.COMPLETED) {
            Action action = prepareAction(request, reply.body());
            ledger.complete(key, receipt, action.hash(), action.run());
        } else {
            ledger.reconcile(key, receipt);
        }
        return existing(key, exclusions);
    }

    private String routing(Selection selection) {
        Map<String, String> codes = new HashMap<>();
        for (Exclusion exclusion : selection.exclusions()) codes.put(exclusion.profileId(), exclusion.code());
        for (Candidate candidate : selection.eligible()) codes.put(candidate.profile().id(), "ELIGIBLE");
        if (!selection.eligible().isEmpty()) codes.put(selection.eligible().getFirst().profile().id(), "SELECTED");
        return json(frozen.synthetic().stream().sorted(Comparator.comparing(Profile::id))
                .map(profile -> new RoutingReason(profile.id(), profile.profileVersion(), profile.priceVersion(),
                        codes.get(profile.id())))
                .toList());
    }

    private static List<Exclusion> exclusions(String routing) {
        List<Exclusion> exclusions = new ArrayList<>();
        for (var item : SalesModelProtocol.tree(routing)) {
            String reason = item.path("reason").asString();
            if (!reason.equals("SELECTED") && !reason.equals("ELIGIBLE")) {
                exclusions.add(new Exclusion(item.path("profileId").asString(), reason));
            }
        }
        return List.copyOf(exclusions);
    }

    private ToolOutcome fixedResult(Input input, boolean fixedTemplate) {
        if (!fixedTemplate) return new ToolOutcome(NO_PROFILE, null);
        try {
            return new ToolOutcome("FIXED_RESULT", json(fixture.summarize(input.goal())));
        } catch (RuntimeException failure) {
            return new ToolOutcome("TOOL_FAILED", null);
        }
    }

    private Selection select(TaskRequirements requirements, Capacity capacity, String excludedProfile,
                             List<String> allowedFallbackBindings) {
        return ModelProfiles.select(requirements, frozen,
                new LiveCapacity(capacity.now(), capacity.remaining(), capacity.slots(), availability.get()),
                excludedProfile, allowedFallbackBindings);
    }

    private static Request request(Key key, Input input, String profileId) {
        return new Request("call_" + hash(key.root().key() + "|" + key.request()).substring(0, 32), profileId, input);
    }

    ToolOutcome redeliver(Experiment experiment, String body) {
        Key key = new Key(experiment.root(), experiment.requestKey());
        Dispatch dispatch = ledger.lookup(key);
        if (dispatch == null || dispatch.actionHash() == null || !dispatch.hash().equals(fingerprint(experiment))) {
            throw new ModelLedger.Rejected("MODEL_TOOL_STATE");
        }
        Action redelivery = prepareAction(request(key, inputFor(experiment), dispatch.profileId()), body);
        return ledger.replayAction(key, redelivery.hash());
    }

    private static Input inputFor(Experiment experiment) {
        return input(experiment.goal(), experiment.budget(), experiment.root().deadline().toEpochMilli(),
                experiment.maxOutput());
    }

    private String fingerprint(Experiment experiment) {
        return hash(experiment.goal() + "|" + experiment.budget() + "|" + experiment.root().epoch() + "|"
                + experiment.root().deadline().toEpochMilli() + "|" + experiment.data() + "|"
                + experiment.regions().stream().sorted().toList() + "|" + experiment.objective() + "|"
                + experiment.maxOutput() + "|" + experiment.fixedTemplate() + "|" + POLICY + "|"
                + SCHEMA_VERSION + "|" + TOOL_VERSION + "|" + fixture.hash());
    }

    private Action prepareAction(Request request, String body) {
        Proposal proposal;
        try {
            proposal = validate(request, body);
        } catch (InvalidProposal invalid) {
            String fingerprint = boundedRejectionFingerprint(body, invalid.getMessage());
            return new Action(fingerprint, () -> new ToolOutcome(invalid.getMessage(), null));
        }
        return new Action(hash(proposal.toString()), () -> {
            try {
                Summary summary = fixture.summarize(proposal.goal());
                return new ToolOutcome("TOOL_RESULT", json(Map.of(
                        "type", "function_call_output", "call_id", proposal.callId(),
                        "output", Map.of("quantity", summary.quantity(), "salesAmount", summary.salesAmount()))));
            } catch (RuntimeException failure) {
                return new ToolOutcome("TOOL_FAILED", null);
            }
        });
    }

    private static String boundedRejectionFingerprint(String body, String code) {
        return hash("INVALID|" + code + "|" + (body == null || body.length() > MAX_RESPONSE_BYTES ? "" : body));
    }

    private Result existing(Key key, List<Exclusion> exclusions) {
        Dispatch dispatch = ledger.lookup(key);
        if (dispatch.projection() != null) ledger.capacity(key.root());
        String code = dispatch.actionCode();
        if (code == null) {
            Resolution resolution = dispatch.resolution();
            code = resolution == null || resolution == Resolution.RESERVE_VOID
                    ? dispatch.state().name() : resolution.name();
        }
        return new Result(code, dispatch.projection(), dispatch.profileId(), dispatch.ordinal(), exclusions);
    }
}
