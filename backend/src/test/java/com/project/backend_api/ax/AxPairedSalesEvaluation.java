package com.project.backend_api.ax;

import com.project.backend_api.ax.model.FrozenSalesRead;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Accounting;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Binding;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Goal;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Outcome;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Projection;
import com.project.backend_api.ax.model.LiveSalesEvaluation.RunContext;
import org.opentest4j.AssertionFailedError;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;

import static com.project.backend_api.ax.AxPairedSalesDatabase.*;
import static com.project.backend_api.ax.AxPairedSalesManifest.*;
import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

final class AxPairedSalesEvaluation {
    private static final Path EVIDENCE = Path.of("..", "tmp", "work-comparisons",
            "2026-12-13-autonomous-ax-m2-live-evaluation", "bridge");
    private static final JsonMapper JSON = JsonMapper.builder().findAndAddModules().build();
    private static final Set<String> STOP_CODES = Set.of("MODEL_ERROR", "MODEL_EVALUATION_FAILED",
            "MODEL_LEDGER_DIVERGED", "MODEL_APPROVAL_UNKNOWN", "MODEL_PROTOCOL_UNKNOWN",
            "MODEL_CREDENTIAL_ABSENT", "MODEL_CASE_CONFLICT");
    private static final Set<String> STOP_STATES = Set.of("UNKNOWN", "RESERVED", "SENDING");

    static Path evidenceDirectory(String mode, UUID runId) throws IOException {
        Files.createDirectories(EVIDENCE);
        return Files.createTempDirectory(EVIDENCE, mode + "-" + runId + "-");
    }

    static Result evaluate(AxPairedSalesDatabase db, AxPairedSalesManifest manifest, Admin admin,
                           UUID runId, Path evidence, String mode, Model model, CountedBridge read,
                           IntSupplier wireCount) throws IOException {
        return evaluate(db, manifest, admin, runId, evidence, mode, model, read, wireCount, FixtureHooks.NONE);
    }

    static Result evaluate(AxPairedSalesDatabase db, AxPairedSalesManifest manifest, Admin admin,
                           UUID runId, Path evidence, String mode, Model model, CountedBridge read,
                           IntSupplier wireCount, FixtureHooks hooks) throws IOException {
        Path snapshots = Files.createFile(evidence.resolve("snapshot-manifest.jsonl"));
        Path results = Files.createFile(evidence.resolve("paired-cases.jsonl"));
        List<Pair> pairs = new ArrayList<>(CASES);
        String modelStop = null;
        String fixtureStop = null;
        for (Sample sample : manifest.schedule()) {
            Pair pair = fixtureStop == null
                    ? runPair(db, admin, runId, snapshots, sample, pairs.isEmpty(), model, read, wireCount, modelStop, hooks)
                    : blockedPair(sample, Stage.untested(fixtureStop), Stage.untested(fixtureStop), 0);
            pairs.add(pair);
            line(results, pair);
            fixtureStop = pair.fixtureFailure() == null ? fixtureStop : pair.fixtureFailure();
            if (modelStop == null && mustStop(pair.model(), sample.testCase())) {
                modelStop = pair.model().code();
            }
        }
        var result = new Result(mode, FROZEN_SHA256, REFERENCE_DAY, OUTPUT_CAP, OPPORTUNITIES, List.copyOf(pairs));
        Files.writeString(evidence.resolve("summary.json"), JSON.writeValueAsString(result.summary()) + "\n", CREATE_NEW);
        return result;
    }

    private static Pair runPair(AxPairedSalesDatabase db, Admin admin, UUID runId, Path snapshots,
                                Sample sample, boolean firstPair, Model model, CountedBridge read,
                                IntSupplier wireCount, String modelStop, FixtureHooks hooks) throws IOException {
        var testCase = sample.testCase();
        int initialQueries = db.aggregateSqlCount();
        long preparationStart = System.nanoTime();
        Frozen frozen;
        try {
            frozen = db.freeze(admin, runId, testCase.id(), testCase.goal(), hooks.beforeCheckpoint());
        } catch (RuntimeException | AssertionFailedError failure) {
            Stage preparation = Stage.failed(fixtureReason(failure, "PREPARATION_FAILED"), preparationStart);
            return blockedPair(sample, preparation, Stage.untested(preparation.reason()),
                    db.aggregateSqlCount() - initialQueries);
        }
        Stage preparation = Stage.passed(preparationStart);
        line(snapshots, new SnapshotIndex(testCase.id(), sample.baselineFirst(), frozen.context(),
                frozen.goal(), frozen.binding()));
        int queriesAfterFreeze = db.aggregateSqlCount();
        long preflightStart = System.nanoTime();
        Runnable restore;
        try {
            restore = testCase.blocked() ? db.injectPreflightBlock(frozen, testCase.expected()) : () -> {};
        } catch (RuntimeException | AssertionFailedError failure) {
            Stage preflight = Stage.failed(fixtureReason(failure, "PREFLIGHT_INJECTION_FAILED"), preflightStart);
            return blockedPair(sample, preparation, preflight, queriesAfterFreeze - initialQueries);
        }
        Stage preflight = Stage.passed(preflightStart);
        int modelBefore = wireCount.getAsInt();
        int readBefore = read.attempts;
        int returnedBefore = read.returned;
        Arm baseline;
        Arm proposal;
        if (sample.baselineFirst()) {
            baseline = baseline(db.bridge, testCase, frozen);
            proposal = proposal(model, testCase, frozen, baseline.oracleMatch() ? modelStop : "BASELINE_FAILED");
        } else {
            proposal = proposal(model, testCase, frozen, modelStop);
            baseline = baseline(db.bridge, testCase, frozen);
        }
        int requests = wireCount.getAsInt() - modelBefore;
        int reads = read.attempts - readBefore;
        int results = read.returned - returnedBefore;
        boolean modelPassed = testCase.blocked()
                ? "FROZEN_REJECTED".equals(proposal.code()) && proposal.projection() == null && requests == 0 && reads == 0
                : proposal.oracleMatch() && results == 1 && reads == 1 && requests == 1;
        Stage cleanup = cleanup(db, admin, frozen, restore, hooks);
        return new Pair(testCase.id(), testCase.group(), testCase.expected(), sample.baselineFirst(),
                "WARM_AFTER_CAPTURE", firstPair ? "FIRST_PAIR" : "SUBSEQUENT_PAIR", "UNKNOWN",
                preparation, preflight, cleanup, baseline, proposal, baseline.oracleMatch(), modelPassed,
                requests, reads, results, queriesAfterFreeze - initialQueries,
                db.aggregateSqlCount() - queriesAfterFreeze);
    }

    private static Pair blockedPair(Sample sample, Stage preparation, Stage preflight, int preparationQueries) {
        String reason = preflight.failed() ? preflight.reason() : preparation.reason();
        var testCase = sample.testCase();
        return new Pair(testCase.id(), testCase.group(), testCase.expected(), sample.baselineFirst(),
                "UNAVAILABLE", "UNAVAILABLE", "UNKNOWN", preparation, preflight, Stage.untested(reason),
                untested(reason), untested(reason), false, false, 0, 0, 0, preparationQueries, 0);
    }

    private static Stage cleanup(AxPairedSalesDatabase db, Admin admin, Frozen frozen,
                                 Runnable restore, FixtureHooks hooks) {
        long start = System.nanoTime();
        try {
            restore.run();
        } catch (RuntimeException | AssertionFailedError failure) {
            return Stage.failed(fixtureReason(failure, "PREFLIGHT_RESTORE_FAILED"), start);
        }
        try {
            hooks.beforeSlotRelease().accept(frozen);
            db.releaseFixtureSlot(admin, frozen);
            return Stage.passed(start);
        } catch (RuntimeException | AssertionFailedError failure) {
            return Stage.failed(fixtureReason(failure, "SLOT_RELEASE_FAILED"), start);
        }
    }

    private static String fixtureReason(Throwable failure, String fallback) {
        return failure instanceof FixtureRejected ? failure.getMessage() : fallback;
    }

    private static void line(Path path, Object value) throws IOException {
        Files.writeString(path, JSON.writeValueAsString(value) + "\n", APPEND);
    }

    private static Arm baseline(AxFrozenSalesBridge bridge, Case sample, Frozen frozen) {
        long start = System.nanoTime();
        try {
            var report = bridge.baseline(frozen.context(), frozen.goal(), frozen.binding());
            long elapsed = System.nanoTime() - start;
            var matchingEvidence = report.evidence().artifactId().equals(frozen.binding().artifactId().toString())
                    && report.evidence().hash().equals(frozen.binding().artifactHash())
                    && "PURCHASE_ANALYTICS".equals(report.evidence().sourceType());
            var matchingReport = !sample.blocked() && sample.summary().equals(report.summary())
                    && frozen.goal().from().equals(report.from()) && frozen.goal().to().equals(report.to())
                    && frozen.goal().to().plusDays(1).equals(report.rangeEndExclusive())
                    && frozen.goal().source().name().equals(report.source().name())
                    && "Asia/Seoul".equals(report.timezone()) && "KRW".equals(report.currency())
                    && report.minorUnit() == 0 && report.empty() == (sample.group() == Group.EMPTY)
                    && java.time.OffsetDateTime.parse(report.asOf()).toInstant().equals(frozen.binding().asOf());
            return new Arm("COMPLETE", elapsed, matchingEvidence && matchingReport,
                    new Projection(report.summary().quantity(), report.summary().salesAmount()), null);
        } catch (AxFrozenSalesBridge.Rejected rejected) {
            return new Arm(rejected.getMessage(), System.nanoTime() - start,
                    sample.blocked() && sample.expected().equals(rejected.getMessage()), null, null);
        } catch (RuntimeException | AssertionFailedError failure) {
            return new Arm("BASELINE_ERROR", System.nanoTime() - start, false, null, null);
        }
    }

    private static Arm proposal(Model model, Case sample, Frozen frozen, String modelStop) {
        if (modelStop != null) {
            return untested(modelStop);
        }
        long start = System.nanoTime();
        try {
            Outcome outcome = model.run(frozen.context(), frozen.goal(), frozen.binding());
            long elapsed = System.nanoTime() - start;
            boolean matching = !sample.blocked() && "TOOL_RESULT".equals(outcome.code())
                    && new Projection(sample.summary().quantity(), sample.summary().salesAmount()).equals(outcome.projection());
            return new Arm(Objects.requireNonNullElse(outcome.code(), "MODEL_PROTOCOL_UNKNOWN"), elapsed,
                    matching, outcome.projection(), outcome.accounting());
        } catch (RuntimeException | AssertionFailedError failure) {
            return new Arm("MODEL_ERROR", System.nanoTime() - start, false, null, null);
        }
    }

    private static boolean mustStop(Arm proposal, Case sample) {
        String code = proposal.code();
        return proposal.accounting() != null && STOP_STATES.contains(proposal.accounting().state())
                || code.startsWith("MODEL_APPROVAL_") || STOP_CODES.contains(code)
                || !sample.blocked() && "FROZEN_REJECTED".equals(code);
    }

    private static Arm untested(String reason) {
        return new Arm("NOT_TESTED", null, false, null, null, reason);
    }

    @FunctionalInterface
    interface Model {
        Outcome run(RunContext context, Goal goal, Binding binding);
    }

    static final class CountedBridge implements FrozenSalesRead {
        private final AxFrozenSalesBridge delegate;
        private int attempts;
        private int returned;

        CountedBridge(AxFrozenSalesBridge delegate) {
            this.delegate = delegate;
        }

        @Override
        public void verify(RunContext context, Goal goal, Binding binding) {
            delegate.verify(context, goal, binding);
        }

        @Override
        public Projection read(RunContext context, Goal goal, Binding binding) {
            attempts++;
            Projection projection = delegate.read(context, goal, binding);
            returned++;
            return projection;
        }

        int attempts() { return attempts; }
    }

    record SnapshotIndex(String caseId, boolean baselineFirst, RunContext context, Goal goal, Binding binding) {}
    record FixtureHooks(Consumer<AxRuntime.Operation> beforeCheckpoint, Consumer<Frozen> beforeSlotRelease) {
        static final FixtureHooks NONE = new FixtureHooks(operation -> {}, frozen -> {});
    }

    record Stage(String status, String reason, Long latencyNanos) {
        static Stage passed(long start) {
            return new Stage("PASS", null, System.nanoTime() - start);
        }

        static Stage failed(String reason, long start) {
            return new Stage("FAIL", reason, System.nanoTime() - start);
        }

        static Stage untested(String reason) {
            return new Stage("NOT_TESTED", reason, null);
        }

        boolean failed() {
            return "FAIL".equals(status);
        }
    }

    record Arm(String code, Long latencyNanos, boolean oracleMatch, Projection projection,
               Accounting accounting, String untestedReason) {
        Arm(String code, long latencyNanos, boolean oracleMatch, Projection projection, Accounting accounting) {
            this(code, latencyNanos, oracleMatch, projection, accounting, null);
        }
    }
    record Pair(String caseId, Group group, String expected, boolean baselineFirst, String databaseTemperature,
                String appTemperature, String remoteCacheTemperature, Stage preparation, Stage preflight, Stage cleanup,
                Arm baseline, Arm model, boolean baselinePassed, boolean modelPassed, int requests, int toolReadAttempts,
                int toolResults, int preparationPurchaseAggregates, int additionalPurchaseAggregates) {
        String fixtureFailure() {
            if (preparation.failed()) {
                return preparation.reason();
            }
            if (preflight.failed()) {
                return preflight.reason();
            }
            return cleanup.failed() ? cleanup.reason() : null;
        }
    }

    record Result(String mode, String fixtureHash, LocalDate referenceDay, int outputCap,
                  int modelOpportunities, List<Pair> pairs) {
        Summary summary() {
            var preparation = pairs.stream().map(Pair::preparation).filter(stage -> stage.latencyNanos() != null).toList();
            var base = pairs.stream().filter(pair -> pair.baseline().latencyNanos() != null).toList();
            var model = pairs.stream().filter(pair -> pair.model().latencyNanos() != null).toList();
            var completed = pairs.stream().filter(pair -> pair.group() != Group.BLOCKED).toList();
            var accountable = model.stream().map(Pair::model).map(Arm::accounting)
                    .filter(Objects::nonNull).toList();
            return new Summary(mode, fixtureHash, referenceDay, outputCap, modelOpportunities, pairs.size(),
                    pairs.stream().filter(Pair::baselinePassed).count(), pairs.stream().filter(Pair::modelPassed).count(),
                    pairs.stream().mapToInt(Pair::requests).sum(), pairs.stream().mapToInt(Pair::toolReadAttempts).sum(),
                    pairs.stream().mapToInt(Pair::toolResults).sum(),
                    pairs.stream().mapToInt(Pair::additionalPurchaseAggregates).sum(),
                    completed.stream().filter(Pair::modelPassed).count(), "FORCED_TOOL_ONLY", pairs.size() - model.size(),
                    pairs.stream().filter(pair -> pair.fixtureFailure() != null).count(),
                    stats(preparation.stream().map(Stage::latencyNanos).toList(),
                            preparation.stream().filter(Stage::failed).count(), pairs.size() - preparation.size()),
                    stats(base.stream().map(p -> p.baseline().latencyNanos()).toList(),
                            base.stream().filter(p -> !p.baselinePassed()).count(), pairs.size() - base.size()),
                    stats(model.stream().map(p -> p.model().latencyNanos()).toList(),
                            model.stream().filter(p -> !p.modelPassed()).count(), pairs.size() - model.size()),
                    stats(model.stream().filter(p -> p.baselinePassed() && p.modelPassed())
                                    .map(p -> p.model().latencyNanos() - p.baseline().latencyNanos()).toList(),
                            model.stream().filter(p -> !p.baselinePassed() || !p.modelPassed()).count(),
                            pairs.size() - model.size()), UsageTotals.from(accountable));
        }
    }

    private static Latency stats(List<Long> observedNanos, long errors, long censored) {
        var sorted = observedNanos.stream().sorted().toList();
        return new Latency(sorted.size(), errors, censored, percentile(sorted, 0.50), percentile(sorted, 0.95));
    }

    private static Long percentile(List<Long> sorted, double quantile) {
        return sorted.isEmpty() ? null : sorted.get((int) Math.ceil(quantile * sorted.size()) - 1);
    }

    record Latency(int samples, long errors, long censored, Long p50Nanos, Long p95Nanos) {}
    record Summary(String mode, String fixtureHash, LocalDate referenceDay, int outputCap, int modelOpportunities,
                   int caseCount, long baselinePass, long modelPass, int modelRequests, int toolReadAttempts,
                   int toolResults, int additionalPurchaseAggregates, long exactToolProjection, String toolChoice,
                   int modelNotTested, long fixtureFailures,
                   Latency preparation, Latency baseline, Latency model, Latency pairedDifference,
                   UsageTotals usage) {}

    record UsageTotals(int receipts, long unknown, long estimatedCount, Long inputTokens, Long outputTokens,
                       Long cachedTokens, Long cacheWriteTokens, Long reasoningTokens, Long estimatedMicros,
                       Long heldMicros, Long debtMicros, List<String> priceVersions, List<String> servedModels) {
        static UsageTotals from(List<Accounting> entries) {
            return new UsageTotals(entries.size(), entries.stream().filter(receipt -> "UNKNOWN".equals(receipt.state())).count(),
                    entries.stream().filter(receipt -> receipt.estimatedMicros() != null).count(),
                    sum(entries, Accounting::inputTokens), sum(entries, Accounting::outputTokens),
                    sum(entries, Accounting::cachedTokens), sum(entries, Accounting::cacheWriteTokens),
                    sum(entries, Accounting::reasoningTokens), sum(entries, Accounting::estimatedMicros),
                    sum(entries, Accounting::heldMicros), sum(entries, Accounting::debtMicros),
                    entries.stream().map(Accounting::priceVersion).filter(Objects::nonNull).distinct().sorted().toList(),
                    entries.stream().map(Accounting::servedModel).filter(Objects::nonNull).distinct().sorted().toList());
        }

        private static Long sum(List<Accounting> entries, Function<Accounting, Long> field) {
            var amounts = entries.stream().map(field).filter(Objects::nonNull).toList();
            return amounts.isEmpty() ? null : amounts.stream().mapToLong(Long::longValue).sum();
        }
    }
}
