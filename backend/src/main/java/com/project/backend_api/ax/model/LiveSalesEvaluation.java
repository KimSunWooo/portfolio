package com.project.backend_api.ax.model;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

public final class LiveSalesEvaluation {
    public enum Source { DEMO, LIVE }

    public record Goal(Source source, LocalDate from, LocalDate to) {
        public Goal {
            Objects.requireNonNull(source);
            Objects.requireNonNull(from);
            Objects.requireNonNull(to);
            if (from.isAfter(to)) throw new IllegalArgumentException("MODEL_GOAL_PERIOD");
        }
    }

    public record RunContext(UUID runId, String caseId, int repetition, long ownerId, int epoch,
                             Instant deadline, String fixtureHash) {
        public RunContext {
            Objects.requireNonNull(runId);
            Objects.requireNonNull(deadline);
            if (caseId == null || !caseId.matches("[a-zA-Z0-9_-]{1,64}") || repetition < 1
                    || ownerId < 1 || epoch < 0 || !isHash(fixtureHash)) {
                throw new IllegalArgumentException("MODEL_RUN_CONTEXT");
            }
        }
    }

    public record Binding(UUID goalId, UUID taskId, UUID artifactId, int artifactVersion,
                          String artifactHash, String checkpointHash, Instant asOf) {
        public Binding {
            Objects.requireNonNull(goalId);
            Objects.requireNonNull(taskId);
            Objects.requireNonNull(artifactId);
            Objects.requireNonNull(asOf);
            if (artifactVersion < 1 || !isHash(artifactHash) || !isHash(checkpointHash)) {
                throw new IllegalArgumentException("MODEL_FROZEN_BINDING");
            }
        }
    }

    public record Projection(long quantity, String salesAmount) {
        public Projection {
            if (quantity < 0 || salesAmount == null || !salesAmount.matches("0|-?[1-9][0-9]{0,63}")) {
                throw new IllegalArgumentException("MODEL_PROJECTION");
            }
        }
    }

    public record Outcome(String code, Projection projection, Accounting accounting) {}

    public record Reconciliation(String code, Accounting accounting) {}

    /** Permit checks for the isolated evaluation runner. Reject by throwing a runtime exception. */
    public interface DispatchPermit {
        void requireStart(RunContext context, Goal goal, Binding binding);
        void requireSend(RunContext context, Goal goal, Binding binding);
        void requireProjection(RunContext context, Goal goal, Binding binding);
    }

    public record Accounting(String state, String servedModel, String servedTier, String priceVersion,
                             Long inputTokens, Long outputTokens, Long cachedTokens, Long cacheWriteTokens,
                             Long reasoningTokens, Long estimatedMicros, Long heldMicros, Long debtMicros) {}

    public record ContinuationParent(Path journalFile) {
        public ContinuationParent { Objects.requireNonNull(journalFile); }
    }

    public record ContinuationSpec(UUID runId, UUID issuanceId, long ownerId, int epoch,
                                   Instant expiresAt, Instant priceExpiresAt, String fixtureHash,
                                   Map<String, Goal> allowedCases, String frozenSpecSha256, String executionEvidenceSha256) {
        public ContinuationSpec {
            Objects.requireNonNull(runId);
            Objects.requireNonNull(issuanceId);
            Objects.requireNonNull(expiresAt);
            Objects.requireNonNull(priceExpiresAt);
            allowedCases = Map.copyOf(allowedCases);
            if (!isHash(fixtureHash) || !isHash(frozenSpecSha256) || !isHash(executionEvidenceSha256)) {
                throw new IllegalArgumentException("MODEL_CONTINUATION_SPEC");
            }
        }
    }

    public record ContinuationPermit(Path approvalFile, Path journalFile, String approvalSha256,
                                     boolean alreadyIssued) {}

    public record Budget(long calls, long inputTokens, long outputTokens, long micros) {
        static Budget of(ModelBudget budget) {
            return new Budget(budget.calls(), budget.inputTokens(), budget.outputTokens(), budget.micros());
        }
    }

    public record ContinuationTotals(Budget parentActual, Budget childActual, Budget totalActual,
                                     Budget childCap, Budget held, Budget debt) {}

    /** Issues the single successor of the pinned completed evaluation. No credential is used. */
    public static ContinuationPermit prepareContinuation(ContinuationParent parent, ContinuationSpec spec) {
        return LiveContinuation.live(parent, spec).prepare();
    }

    /** Consumes the one-time start marker before constructing a transport-enabled runner. */
    public static LiveSalesEvaluation openContinuation(DataSource dataSource, FrozenSalesRead read,
                                                       ContinuationParent parent, ContinuationSpec spec,
                                                       Supplier<String> credentials) {
        Objects.requireNonNull(dataSource);
        Objects.requireNonNull(read);
        Objects.requireNonNull(credentials);
        return new LiveSalesEvaluation(LiveModelRun.continuation(dataSource, read,
                LiveContinuation.live(parent, spec).open(), credentials, null));
    }

    /** Loads an already started successor for receipt reconciliation and accounting only. */
    public static LiveSalesEvaluation continuationAccounting(DataSource dataSource, FrozenSalesRead read,
                                                             ContinuationParent parent, ContinuationSpec spec) {
        return new LiveSalesEvaluation(LiveModelRun.continuation(dataSource, read,
                LiveContinuation.live(parent, spec).accounting(), null, null));
    }

    /** Called explicitly by the fixture owner before one loopback evaluation. */
    public static void initializeLoopback(Path approvalFile, Path journalFile, int port, long ownerId, int epoch,
                                          Instant expiresAt, String fixtureHash, Map<String, Goal> allowedCases,
                                          int maxCalls, long maxMicros) {
        LiveApproval approval = LiveApproval.create(UUID.randomUUID().toString(), null, loopbackEndpoint(port),
                LiveApproval.LOOPBACK, journalFile, ownerId, epoch, expiresAt, expiresAt, fixtureHash, allowedCases,
                Set.of(ResponsesHttp.MODEL), maxCalls, (long) maxCalls * ResponsesHttp.MAX_INPUT,
                (long) maxCalls * ResponsesHttp.MAX_OUTPUT, maxMicros);
        ApprovalJournal.initialize(approvalFile, journalFile, approval);
    }

    /** Explicit one-time issuance by the owner of an externally approved synthetic run. */
    public static String initializeLive(Path approvalFile, Path journalFile, UUID approvalId, UUID runId,
                                        long ownerId, int epoch, Instant expiresAt, Instant priceExpiresAt,
                                        String fixtureHash, Map<String, Goal> allowedCases,
                                        Set<String> allowedServedModels, int maxCalls, long maxInput,
                                        long maxOutput, long maxMicros) {
        LiveApproval approval = LiveApproval.create(approvalId.toString(), runId.toString(), ResponsesHttp.ENDPOINT,
                LiveApproval.UNVERIFIED, journalFile, ownerId, epoch, expiresAt, priceExpiresAt, fixtureHash,
                allowedCases, allowedServedModels, maxCalls, maxInput, maxOutput, maxMicros);
        return ApprovalJournal.initialize(approvalFile, journalFile, approval);
    }

    /** Explicit fixture-only assembly. The target is always the IPv4 loopback address. */
    public static LiveSalesEvaluation loopback(DataSource dataSource, FrozenSalesRead read, int port,
                                               Path approvalFile, Path journalFile) {
        return new LiveSalesEvaluation(LiveModelRun.loopback(dataSource, read, port, approvalFile, journalFile));
    }

    /** Bootstrap for the approved synthetic run. The normal service does not assemble this entry point. */
    public static LiveSalesEvaluation live(DataSource dataSource, FrozenSalesRead read, Path approvalFile,
                                           Path journalFile, String approvalSha256, Supplier<String> credentials) {
        return new LiveSalesEvaluation(LiveModelRun.live(dataSource, read, approvalFile, journalFile,
                approvalSha256, credentials));
    }

    /** Fixture-only assembly with an external permit checked again at the transport boundary. */
    public static LiveSalesEvaluation liveGuarded(DataSource dataSource, FrozenSalesRead read, Path approvalFile,
                                                  Path journalFile, String approvalSha256, Supplier<String> credentials,
                                                  DispatchPermit permit) {
        return new LiveSalesEvaluation(LiveModelRun.live(dataSource, read, approvalFile, journalFile,
                approvalSha256, credentials, Objects.requireNonNull(permit)));
    }

    static LiveSalesEvaluation loopbackGuarded(DataSource dataSource, FrozenSalesRead read, int port,
                                                Path approvalFile, Path journalFile, Supplier<String> credentials,
                                                DispatchPermit permit) {
        return new LiveSalesEvaluation(LiveModelRun.loopback(dataSource, read, port, approvalFile, journalFile,
                credentials, Objects.requireNonNull(permit)));
    }

    static String loopbackEndpoint(int port) {
        if (port < 1 || port > 65535) throw new IllegalArgumentException("MODEL_LOOPBACK_PORT");
        return "http://127.0.0.1:" + port + "/v1/responses";
    }

    private final LiveModelRun runner;

    private LiveSalesEvaluation(LiveModelRun runner) {
        this.runner = runner;
    }

    public long httpAttempts() { return runner.httpAttempts(); }

    public ContinuationTotals continuationTotals() { return runner.continuationTotals(); }

    /** Reconciles only a previously staged charge from the isolated model ledger. */
    public Reconciliation reconcileCosts(RunContext context, Goal goal, Binding binding) {
        return runner.reconcileCosts(context, goal, binding);
    }

    public Outcome run(RunContext context, Goal goal, Binding binding) {
        return runner.run(context, goal, binding);
    }

    static boolean isHash(String value) {
        return value != null && value.matches("[a-f0-9]{64}");
    }
}
