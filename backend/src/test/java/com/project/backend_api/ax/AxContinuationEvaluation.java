package com.project.backend_api.ax;

import com.project.backend_api.ax.model.FrozenSalesRead;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Accounting;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Binding;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Budget;
import com.project.backend_api.ax.model.LiveSalesEvaluation.ContinuationTotals;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Goal;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Outcome;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Projection;
import com.project.backend_api.ax.model.LiveSalesEvaluation.RunContext;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static com.project.backend_api.ax.AxContinuationManifest.FROZEN_SHA256;
import static com.project.backend_api.ax.AxContinuationManifest.SMOKE;
import static com.project.backend_api.ax.AxPairedSalesEvaluation.Model;
import static com.project.backend_api.ax.AxPairedSalesEvaluation.Stage;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

final class AxContinuationEvaluation {
    private static final JsonMapper JSON = JsonMapper.builder().findAndAddModules().build();
    private static final Path EVIDENCE = Path.of("..", "tmp", "work-comparisons",
            "2026-12-13-ax-budget-continuation", "fixture");

    static Path evidenceDirectory(String mode, UUID runId) throws IOException {
        Files.createDirectories(EVIDENCE);
        return Files.createTempDirectory(EVIDENCE, mode + "-" + runId + "-");
    }

    static Result evaluate(AxPairedSalesDatabase db, AxContinuationManifest manifest, AxPairedSalesDatabase.Admin admin,
                           UUID runId, Path evidence, String mode, Model model, CountedBridge read,
                           LongSupplier wireCount) throws IOException {
        return evaluate(db, manifest, admin, runId, evidence, mode, model, read, wireCount, null);
    }

    static Result evaluate(AxPairedSalesDatabase db, AxContinuationManifest manifest, AxPairedSalesDatabase.Admin admin,
                           UUID runId, Path evidence, String mode, Model model, CountedBridge read,
                           LongSupplier wireCount, LedgerAudit ledger) throws IOException {
        return evaluate(db, manifest, admin, runId, evidence, mode, model, read, wireCount, ledger, null);
    }

    static Result evaluateRecovery(AxPairedSalesDatabase db, AxContinuationManifest manifest, AxPairedSalesDatabase.Admin admin,
                                  UUID runId, Path evidence, String mode, Model model, CountedBridge read,
                                  LongSupplier wireCount, int caseLimit, Consumer<Row> acceptRow,
                                  Consumer<Path> afterInterCaseCheck) throws IOException {
        return evaluate(db, manifest, admin, runId, evidence, mode, model, read, wireCount, null,
                new RecoveryRows(caseLimit, acceptRow, afterInterCaseCheck));
    }

    private static Result evaluate(AxPairedSalesDatabase db, AxContinuationManifest manifest, AxPairedSalesDatabase.Admin admin,
                                   UUID runId, Path evidence, String mode, Model model, CountedBridge read,
                                   LongSupplier wireCount, LedgerAudit ledger, RecoveryRows recovery) throws IOException {
        if (ledger != null && !ledger.isFresh()) {
            return blocked(evidence, manifest, mode, "INITIAL_LEDGER_UNCONFIRMED");
        }
        Path snapshots = Files.createFile(evidence.resolve("snapshot-manifest.jsonl"));
        Path raw = Files.createFile(evidence.resolve("holdout-cases.jsonl"));
        var rows = new ArrayList<>(manifest.cases().stream().map(sample -> notTested(sample, "PENDING")).toList());
        int caseLimit = recovery == null ? rows.size() : recovery.caseLimit();
        for (int excluded = caseLimit; excluded < rows.size(); excluded++) {
            rows.set(excluded, notTested(manifest.cases().get(excluded), "RECOVERY_CALL_CAP"));
        }
        RecoveryRaw rawEvidence = recovery == null ? null : new RecoveryRaw(raw);
        if (rawEvidence == null) writeRows(raw, rows);
        String stop = null;
        int next = 0;
        try {
            for (int index = 0; index < caseLimit; index++) {
                var sample = manifest.cases().get(index);
                rows.set(index, pending(sample, "IN_PROGRESS", "EXECUTION_INTERRUPTED"));
                if (rawEvidence == null) {
                    writeRows(raw, rows);
                } else {
                    rawEvidence.verify();
                    if (index > 0) {
                        recovery.afterInterCaseCheck().accept(raw);
                        rawEvidence.verify();
                    }
                }
                Row row = runCase(db, admin, runId, snapshots, sample, model, read, wireCount, ledger);
                rows.set(index, row);
                next = index + 1;
                stop = row.reason();
                if (stop != null) {
                    markRemaining(manifest, rows, next, caseLimit, stop);
                }
                if (rawEvidence == null) writeRows(raw, rows);
                else rawEvidence.complete(row);
                if (stop != null) break;
                if (recovery != null) {
                    try {
                        recovery.acceptRow().accept(row);
                    } catch (RuntimeException rejected) {
                        stop = "MODEL_RECOVERY_ACCOUNTING";
                        markRemaining(manifest, rows, next, caseLimit, stop);
                        break;
                    }
                }
            }
            if (rawEvidence != null && next < rows.size()) {
                rawEvidence.append(rows.subList(next, rows.size()).stream().map(AxContinuationEvaluation::serialize)
                        .collect(java.util.stream.Collectors.joining()));
            }
        } catch (RowsChanged changed) {
            stop = "MODEL_RECOVERY_RAW_EVIDENCE";
            markRemaining(manifest, rows, next, caseLimit, stop);
        }
        var result = new Result(mode, FROZEN_SHA256, SMOKE, stop, List.copyOf(rows));
        writeSummary(evidence, result);
        return result;
    }

    private static void markRemaining(AxContinuationManifest manifest, ArrayList<Row> rows, int first, int limit, String reason) {
        for (int index = first; index < limit; index++) {
            rows.set(index, notTested(manifest.cases().get(index), reason));
        }
    }

    private record RecoveryRows(int caseLimit, Consumer<Row> acceptRow, Consumer<Path> afterInterCaseCheck) {}

    private static final class RowsChanged extends IOException {}

    private static final class RecoveryRaw {
        private final Path raw;
        private final StringBuilder expected = new StringBuilder();

        RecoveryRaw(Path raw) {
            this.raw = raw;
        }

        void verify() throws RowsChanged {
            byte[] bytes = expected.toString().getBytes(StandardCharsets.UTF_8);
            try (var input = Files.newInputStream(raw, NOFOLLOW_LINKS)) {
                if (!Arrays.equals(bytes, input.readNBytes(bytes.length + 1))) throw new RowsChanged();
            } catch (IOException changed) {
                throw new RowsChanged();
            }
        }

        void complete(Row row) throws IOException {
            String line = serialize(row);
            verify();
            Path checkpoint = raw.resolveSibling("progress").resolve(row.caseId() + ".row.json");
            writeNewRow(checkpoint, line);
            append(line);
        }

        void append(String line) throws RowsChanged {
            try (var channel = FileChannel.open(raw, READ, WRITE, NOFOLLOW_LINKS)) {
                byte[] prefix = expected.toString().getBytes(StandardCharsets.UTF_8);
                ByteBuffer actual = ByteBuffer.allocate(prefix.length + 1);
                while (actual.hasRemaining() && channel.read(actual) != -1) {
                    // Compare the same open file before writing at the end of its verified prefix.
                }
                if (actual.position() != prefix.length || !Arrays.equals(prefix, 0, prefix.length,
                        actual.array(), 0, prefix.length)) throw new RowsChanged();
                var bytes = StandardCharsets.UTF_8.encode(line);
                while (bytes.hasRemaining()) channel.write(bytes);
                channel.force(true);
            } catch (IOException changed) {
                throw new RowsChanged();
            }
            expected.append(line);
            verify();
        }
    }

    private static void writeNewRow(Path checkpoint, String line) throws IOException {
        try (var channel = FileChannel.open(checkpoint, CREATE_NEW, WRITE, NOFOLLOW_LINKS)) {
            var bytes = StandardCharsets.UTF_8.encode(line);
            while (bytes.hasRemaining()) channel.write(bytes);
            channel.force(true);
        }
        try (var directory = FileChannel.open(checkpoint.getParent(), READ)) {
            directory.force(true);
        }
    }

    static Result blocked(Path evidence, AxContinuationManifest manifest, String mode, String reason) throws IOException {
        var rows = manifest.cases().stream().map(sample -> notTested(sample, reason)).toList();
        writeRows(Files.createFile(evidence.resolve("holdout-cases.jsonl")), rows);
        var result = new Result(mode, FROZEN_SHA256, SMOKE, reason, rows);
        writeSummary(evidence, result);
        return result;
    }

    private static void writeSummary(Path evidence, Result result) throws IOException {
        Files.writeString(evidence.resolve("summary.json"), JSON.writeValueAsString(result.summary()) + "\n", CREATE_NEW);
    }

    private static Row runCase(AxPairedSalesDatabase db, AxPairedSalesDatabase.Admin admin, UUID runId, Path snapshots,
                               AxContinuationManifest.Case sample, Model model, CountedBridge read,
                               LongSupplier wireCount, LedgerAudit ledger) throws IOException {
        int queriesBefore = db.aggregateSqlCount();
        long preparationStart = System.nanoTime();
        AxPairedSalesDatabase.Frozen frozen;
        try {
            frozen = db.freeze(admin, runId, sample.id(), sample.goal());
        } catch (RuntimeException | AssertionError failure) {
            String reason = failure instanceof AxPairedSalesDatabase.FixtureRejected
                    ? failure.getMessage() : "PREPARATION_FAILED";
            return new Row(sample.id(), sample.id().equals(SMOKE), sample.goal(), "FAIL", reason,
                    Stage.failed(reason, preparationStart), Stage.untested(reason), untested(reason), untested(reason),
                    0, 0, 0, db.aggregateSqlCount() - queriesBefore, 0, null);
        }
        Stage preparation = Stage.passed(preparationStart);
        int queriesAfterFreeze = db.aggregateSqlCount();
        var original = frozen.context();
        // The approval binds the new manifest. The bridge still validates the original M1 goal and binding.
        var context = new RunContext(original.runId(), original.caseId(), original.repetition(), original.ownerId(),
                original.epoch(), original.deadline(), FROZEN_SHA256);
        long callsBefore = wireCount.getAsLong();
        read.beginCase();
        Stage cleanup;
        Arm baseline;
        Arm proposal;
        try {
            Files.writeString(snapshots, JSON.writeValueAsString(
                    new Snapshot(sample.id(), context, frozen.goal(), frozen.binding())) + "\n", APPEND);
            baseline = baseline(db.bridge, sample, context, frozen.binding());
            if (!baseline.matched()) {
                proposal = untested("BASELINE_FAILED");
            } else if (db.aggregateSqlCount() != queriesAfterFreeze || queriesAfterFreeze - queriesBefore != 1) {
                proposal = untested("PURCHASE_AGGREGATE_CONTRACT");
            } else {
                proposal = proposal(model, context, frozen.goal(), frozen.binding(), baseline.projection());
            }
        } finally {
            cleanup = cleanup(db, admin, frozen);
        }
        long requests = wireCount.getAsLong() - callsBefore;
        int additionalQueries = db.aggregateSqlCount() - queriesAfterFreeze;
        String reason = failureReason(baseline, proposal, cleanup, requests, read, additionalQueries);
        ContinuationTotals totals = ledger == null ? null : ledger.read();
        if (reason == null && ledger != null && !ledger.matches(totals, proposal.accounting())) {
            reason = "CONTINUATION_TOTALS_UNCONFIRMED";
        }
        String status = reason == null ? "PASS" : accountingBlocked(proposal, reason) ? "BLOCKED" : "FAIL";
        return new Row(sample.id(), sample.id().equals(SMOKE), sample.goal(), status, reason,
                preparation, cleanup, baseline, proposal, requests, read.attempts, read.results,
                queriesAfterFreeze - queriesBefore, additionalQueries, totals);
    }

    private static boolean accountingBlocked(Arm model, String reason) {
        return "CONTINUATION_TOTALS_UNCONFIRMED".equals(reason) || "MODEL_USAGE_UNCONFIRMED".equals(reason)
                || model.accounting() != null && "UNKNOWN".equals(model.accounting().state())
                || model.code() != null && model.code().startsWith("MODEL_APPROVAL_");
    }

    private static Stage cleanup(AxPairedSalesDatabase db, AxPairedSalesDatabase.Admin admin,
                                 AxPairedSalesDatabase.Frozen frozen) {
        long start = System.nanoTime();
        try {
            db.releaseFixtureSlot(admin, frozen);
            return Stage.passed(start);
        } catch (RuntimeException | AssertionError failure) {
            return Stage.failed("SLOT_RELEASE_FAILED", start);
        }
    }

    private static Arm baseline(AxFrozenSalesBridge bridge, AxContinuationManifest.Case sample,
                                RunContext context, Binding binding) {
        long start = System.nanoTime();
        try {
            var report = bridge.baseline(context, sample.goal(), binding);
            var goal = sample.goal();
            boolean matched = sample.expected().equals(report.summary()) && goal.from().equals(report.from())
                    && goal.to().equals(report.to()) && goal.to().plusDays(1).equals(report.rangeEndExclusive())
                    && goal.source().name().equals(report.source().name()) && "Asia/Seoul".equals(report.timezone())
                    && "KRW".equals(report.currency()) && report.minorUnit() == 0
                    && report.empty() == (sample.expected().orderCount() == 0)
                    && OffsetDateTime.parse(report.asOf()).toInstant().equals(binding.asOf())
                    && binding.artifactId().toString().equals(report.evidence().artifactId())
                    && binding.artifactHash().equals(report.evidence().hash())
                    && "PURCHASE_ANALYTICS".equals(report.evidence().sourceType());
            return new Arm("COMPLETE", System.nanoTime() - start, matched,
                    new Projection(report.summary().quantity(), report.summary().salesAmount()), null, null);
        } catch (RuntimeException | AssertionError failure) {
            String code = failure instanceof AxFrozenSalesBridge.Rejected ? failure.getMessage() : "BASELINE_ERROR";
            return new Arm(code, System.nanoTime() - start, false, null, null, null);
        }
    }

    private static Arm proposal(Model model, RunContext context, Goal goal, Binding binding, Projection expected) {
        long start = System.nanoTime();
        try {
            Outcome outcome = model.run(context, goal, binding);
            return new Arm(outcome.code(), System.nanoTime() - start, expected.equals(outcome.projection()),
                    outcome.projection(), outcome.accounting(), null);
        } catch (RuntimeException | AssertionError failure) {
            return new Arm("MODEL_ERROR", System.nanoTime() - start, false, null, null, null);
        }
    }

    private static String failureReason(Arm baseline, Arm model, Stage cleanup, long requests,
                                        CountedBridge read, int additionalQueries) {
        if (cleanup.failed()) return cleanup.reason();
        if (additionalQueries != 0) return "PURCHASE_AGGREGATE_CONTRACT";
        if (!baseline.matched()) return "BASELINE_FAILED";
        if ("NOT_TESTED".equals(model.code())) return model.reason();
        if (!"TOOL_RESULT".equals(model.code())) return "MODEL_OUTCOME_REJECTED";
        if (!model.matched()) return "MODEL_PROJECTION_MISMATCH";
        if (requests != 1 || read.attempts != 1 || read.results != 1) return "MODEL_EXECUTION_COUNT";
        var usage = model.accounting();
        if (usage == null || !"SETTLED".equals(usage.state()) || usage.estimatedMicros() == null
                || usage.inputTokens() == null || usage.outputTokens() == null
                || usage.cachedTokens() == null || usage.cacheWriteTokens() == null || usage.reasoningTokens() == null
                || !Long.valueOf(0).equals(usage.heldMicros()) || !Long.valueOf(0).equals(usage.debtMicros())) {
            return "MODEL_USAGE_UNCONFIRMED";
        }
        return null;
    }

    private static Row notTested(AxContinuationManifest.Case sample, String reason) {
        return pending(sample, "NOT_TESTED", reason);
    }

    private static Row pending(AxContinuationManifest.Case sample, String status, String reason) {
        return new Row(sample.id(), sample.id().equals(SMOKE), sample.goal(), status, reason,
                Stage.untested(reason), Stage.untested(reason), untested(reason), untested(reason), 0, 0, 0, 0, 0, null);
    }

    private static Arm untested(String reason) {
        return new Arm("NOT_TESTED", null, false, null, null, reason);
    }

    private static void writeRows(Path destination, List<Row> rows) throws IOException {
        Path pending = Files.createTempFile(destination.getParent(), "holdout-cases-", ".tmp");
        try {
            Files.write(pending, rows.stream().map(JSON::writeValueAsString).toList());
            Files.move(pending, destination, ATOMIC_MOVE, REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static String serialize(Row row) {
        return JSON.writeValueAsString(row) + "\n";
    }

    static final class CountedBridge implements FrozenSalesRead {
        private final AxFrozenSalesBridge delegate;
        private int attempts;
        private int results;

        CountedBridge(AxFrozenSalesBridge delegate) {
            this.delegate = delegate;
        }

        void beginCase() {
            attempts = 0;
            results = 0;
        }

        @Override
        public void verify(RunContext context, Goal goal, Binding binding) {
            delegate.verify(context, goal, binding);
        }

        @Override
        public Projection read(RunContext context, Goal goal, Binding binding) {
            if (++attempts != 1) throw new IllegalStateException("Repeated AX continuation tool read");
            var projection = delegate.read(context, goal, binding);
            results++;
            return projection;
        }
    }

    static final class LedgerAudit {
        private static final Budget ORIGINAL = new Budget(24, 22_128_000, 12_288, 500_000);
        private static final Budget PARENT = new Budget(16, 2_928, 600, 600);
        private static final Budget CHILD_CAP = new Budget(8, 7_376_000, 4_096, 499_400);
        private static final Budget ZERO = new Budget(0, 0, 0, 0);
        private final Supplier<ContinuationTotals> source;
        private Budget childActual = ZERO;

        LedgerAudit(Supplier<ContinuationTotals> source) {
            this.source = source;
        }

        ContinuationTotals read() {
            try {
                return source.get();
            } catch (RuntimeException failure) {
                return null;
            }
        }

        boolean isFresh() {
            return exact(read(), ZERO);
        }

        boolean matches(ContinuationTotals totals, Accounting usage) {
            var expected = add(childActual, new Budget(1, usage.inputTokens(), usage.outputTokens(), usage.estimatedMicros()));
            if (!exact(totals, expected)) {
                return false;
            }
            childActual = expected;
            return true;
        }

        private static boolean exact(ContinuationTotals totals, Budget expected) {
            return totals != null && PARENT.equals(totals.parentActual()) && CHILD_CAP.equals(totals.childCap())
                    && ZERO.equals(totals.held()) && ZERO.equals(totals.debt())
                    && expected.equals(totals.childActual()) && add(PARENT, expected).equals(totals.totalActual())
                    && within(expected, CHILD_CAP) && within(totals.totalActual(), ORIGINAL);
        }

        private static Budget add(Budget left, Budget right) {
            return new Budget(left.calls() + right.calls(), left.inputTokens() + right.inputTokens(),
                    left.outputTokens() + right.outputTokens(), left.micros() + right.micros());
        }

        private static boolean within(Budget actual, Budget cap) {
            return actual.calls() <= cap.calls() && actual.inputTokens() <= cap.inputTokens()
                    && actual.outputTokens() <= cap.outputTokens() && actual.micros() <= cap.micros();
        }
    }

    record Snapshot(String caseId, RunContext context, Goal goal, Binding binding) {}
    record Arm(String code, Long latencyNanos, boolean matched, Projection projection, Accounting accounting,
               String reason) {}
    record Row(String caseId, boolean smoke, Goal goal, String status, String reason, Stage preparation, Stage cleanup,
               Arm baseline, Arm model, long requests, int toolReadAttempts, int toolResults,
               int preparationPurchaseAggregates, int additionalPurchaseAggregates, ContinuationTotals totals) {}
    record Summary(String mode, String fixtureHash, String smokeCase, String status, String typedHoldoutStatus,
                   String stopReason, int caseCount,
                   long passed, long notTested, long requests, int toolReadAttempts, int toolResults,
                   int preparationPurchaseAggregates, int additionalPurchaseAggregates) {}

    record Result(String mode, String fixtureHash, String smokeCase, String stopReason, List<Row> rows) {
        Summary summary() {
            long requests = rows.stream().mapToLong(Row::requests).sum();
            String status = stopReason == null ? "PASS"
                    : rows.stream().anyMatch(row -> "FAIL".equals(row.status())) ? "FAIL" : "BLOCKED";
            boolean knownModelFailure = rows.stream().anyMatch(row -> "FAIL".equals(row.status())
                    && ("MODEL_OUTCOME_REJECTED".equals(row.reason()) || "MODEL_PROJECTION_MISMATCH".equals(row.reason()))
                    && row.requests() == 1);
            String quality = stopReason == null ? "PASS" : knownModelFailure ? "FAIL" : "NOT_TESTED";
            return new Summary(mode, fixtureHash, smokeCase, status, quality, stopReason,
                    rows.size(), rows.stream().filter(row -> "PASS".equals(row.status())).count(),
                    rows.stream().filter(row -> "NOT_TESTED".equals(row.status())).count(), requests,
                    rows.stream().mapToInt(Row::toolReadAttempts).sum(), rows.stream().mapToInt(Row::toolResults).sum(),
                    rows.stream().mapToInt(Row::preparationPurchaseAggregates).sum(),
                    rows.stream().mapToInt(Row::additionalPurchaseAggregates).sum());
        }
    }
}
