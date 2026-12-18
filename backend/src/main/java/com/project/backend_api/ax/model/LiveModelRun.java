package com.project.backend_api.ax.model;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import static com.project.backend_api.ax.model.LiveApproval.require;
import static com.project.backend_api.ax.model.LiveSalesEvaluation.*;
import static com.project.backend_api.ax.model.ModelLedger.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;

final class LiveModelRun {
    private final ModelLedger ledger;
    private final FrozenSalesRead read;
    private final Path approvalFile;
    private final Path journalFile;
    private final String endpoint;
    private final String mode;
    private final String expectedDigest;
    private final Supplier<String> credentials;
    private final ResponsesHttp loopback;
    private final LiveContinuation.Session continuation;
    private final DispatchPermit dispatchPermit;
    private ResponsesHttp livePort;
    private final java.util.concurrent.atomic.AtomicLong httpAttempts = new java.util.concurrent.atomic.AtomicLong();

    private LiveModelRun(DataSource dataSource, FrozenSalesRead read, Path approvalFile, Path journalFile,
                         String endpoint, String mode, String expectedDigest, Supplier<String> credentials,
                         ResponsesHttp loopback, LiveContinuation.Session continuation, DispatchPermit dispatchPermit) {
        ledger = new ModelLedger(new JdbcTemplate(dataSource), new DataSourceTransactionManager(dataSource));
        this.read = Objects.requireNonNull(read);
        this.approvalFile = Objects.requireNonNull(approvalFile);
        this.journalFile = Objects.requireNonNull(journalFile);
        this.endpoint = endpoint;
        this.mode = mode;
        this.expectedDigest = expectedDigest;
        this.credentials = credentials;
        this.loopback = loopback;
        this.continuation = continuation;
        this.dispatchPermit = dispatchPermit;
    }

    static LiveModelRun loopback(DataSource dataSource, FrozenSalesRead read, int port,
                                 Path approvalFile, Path journalFile) {
        return loopback(dataSource, read, port, approvalFile, journalFile, null);
    }

    static LiveModelRun loopback(DataSource dataSource, FrozenSalesRead read, int port, Path approvalFile,
                                 Path journalFile, Supplier<String> fixtureCredentials) {
        return loopback(dataSource, read, port, approvalFile, journalFile, fixtureCredentials, null);
    }

    static LiveModelRun loopback(DataSource dataSource, FrozenSalesRead read, int port, Path approvalFile,
                                 Path journalFile, Supplier<String> fixtureCredentials, DispatchPermit permit) {
        return new LiveModelRun(dataSource, read, approvalFile, journalFile, loopbackEndpoint(port),
                LiveApproval.LOOPBACK, null, null, new ResponsesHttp(port, fixtureCredentials), null, permit);
    }

    static LiveModelRun live(DataSource dataSource, FrozenSalesRead read, Path approvalFile, Path journalFile,
                             String expectedDigest, Supplier<String> credentials) {
        return live(dataSource, read, approvalFile, journalFile, expectedDigest, credentials, null);
    }

    static LiveModelRun live(DataSource dataSource, FrozenSalesRead read, Path approvalFile, Path journalFile,
                             String expectedDigest, Supplier<String> credentials, DispatchPermit permit) {
        return new LiveModelRun(dataSource, read, approvalFile, journalFile, ResponsesHttp.ENDPOINT,
                LiveApproval.UNVERIFIED, expectedDigest, Objects.requireNonNull(credentials), null, null, permit);
    }

    static LiveModelRun continuation(DataSource dataSource, FrozenSalesRead read, LiveContinuation.Session session,
                                     Supplier<String> credentials, ResponsesHttp loopback) {
        LiveApproval.Loaded loaded = session.loaded();
        return new LiveModelRun(dataSource, read, session.approvalFile(), session.journalFile(), loaded.approval().endpoint(),
                loaded.approval().mode(), loaded.digest(), credentials, loopback, session, null);
    }

    long httpAttempts() { return httpAttempts.get(); }

    Outcome run(RunContext context, Goal goal, Binding binding) {
        if (dispatchPermit != null) {
            synchronized (dispatchPermit) {
                return execute(context, goal, binding);
            }
        }
        if (continuation == null) return execute(context, goal, binding);
        if (!continuation.dispatchEnabled()) return outcome("MODEL_ACCOUNTING_ONLY", null);
        synchronized (continuation) {
            return execute(context, goal, binding);
        }
    }

    ContinuationTotals continuationTotals() {
        require(continuation != null, "MODEL_CONTINUATION_PERMIT");
        return continuation.totals();
    }

    private Outcome execute(RunContext context, Goal goal, Binding binding) {
        Key key = null;
        boolean sending = false;
        boolean heldByFile = false;
        try {
            LiveApproval.Loaded approved = LiveApproval.load(approvalFile, journalFile, endpoint, mode, expectedDigest);
            LiveApproval approval = approved.approval();
            approval.check(context, goal, Instant.now());
            verifyFrozen(context, goal, binding);
            if (dispatchPermit != null) dispatchPermit.requireStart(context, goal, binding);

            String request = requestKey(approved.digest(), context);
            String fingerprint = fingerprint(approved.digest(), context, goal, binding);
            var journal = new ApprovalJournal(journalFile, approved, continuation);
            key = new Key(new Root(context.ownerId(), binding.goalId(), context.epoch(), context.deadline()), request);
            ApprovalJournal.Entry previous = journal.prior(request, fingerprint);
            if (previous != null) {
                if (continuation != null) {
                    return previous.actual() == null ? pendingOutcome("MODEL_APPROVAL_UNKNOWN", null)
                            : outcome("MODEL_CASE_ALREADY_USED", null);
                }
                return prior(key, fingerprint, approved, journal, previous, context, goal, binding);
            }

            String rootHash = hash("live-root|" + binding.goalId());
            if (continuation != null) journal.assertContinuationReady(rootHash);

            Dispatch dispatch = ledger.reserveLive(key, fingerprint, approved);
            if (dispatch.state() != State.RESERVED) {
                var concurrent = journal.prior(request, fingerprint);
                return concurrent == null ? outcome("MODEL_LEDGER_DIVERGED", dispatch)
                        : prior(key, fingerprint, approved, journal, concurrent, context, goal, binding);
            }
            boolean reserved;
            try {
                reserved = journal.reserve(request, fingerprint, rootHash);
            } catch (LiveApproval.Rejected rejected) {
                if (continuation == null) throw rejected;
                return abortBeforeTransport(rejected.getMessage(), key, fingerprint, approved.digest(), journal);
            }
            if (!reserved) {
                return prior(key, fingerprint, approved, journal, journal.prior(request, fingerprint), context, goal, binding);
            }
            heldByFile = true;
            ResponsesHttp port;
            java.net.http.HttpRequest prepared;
            try {
                port = port(approval);
                prepared = port.prepare(goal);
                requireCurrentApproval(approved, journal, request, fingerprint, context, goal);
                if (!ledger.beginSend(key, approval.cap(), capacity -> {
                    approval.check(context, goal, capacity.now());
                    verifyFrozen(context, goal, binding);
                    return dispatch.profileBinding().equals(approved.digest()) && dispatch.upper().equals(ResponsesHttp.UPPER);
                })) {
                    return abortBeforeTransport("MODEL_SEND_BLOCKED", key, fingerprint, approved.digest(), journal);
                }
                // The DB transition and snapshot check can wait on locks. Check the external permit after both.
                verifyFrozen(context, goal, binding);
                requireCurrentApproval(approved, journal, request, fingerprint, context, goal);
                if (dispatchPermit != null) {
                    dispatchPermit.requireSend(context, goal, binding);
                    approval.check(context, goal, Instant.now());
                }
            } catch (LiveApproval.Rejected | ModelLedger.Rejected denied) {
                return abortBeforeTransport(denied.getMessage(), key, fingerprint, approved.digest(), journal);
            } catch (RuntimeException failed) {
                return abortBeforeTransport("MODEL_PREPARATION_FAILED", key, fingerprint, approved.digest(), journal);
            }
            sending = true;
            httpAttempts.incrementAndGet();
            var reply = port.send(goal, prepared);
            if (!reply.terminal()) {
                return outcome(reply.code(), ledger.reconcile(key, Receipt.uncertain()));
            }
            String proof = hash("responses-response-id|" + reply.responseId());
            List<String> calls = reply.callIds().stream().map(id -> hash("responses-call-id|" + id)).toList();
            boolean priceCurrent = Instant.now().toEpochMilli() < approval.priceExpiresAt();
            String proposalCode = priceCurrent ? reply.code() : "MODEL_PRICE_EXPIRED";
            String actionHash = hash("live-action|" + key.root().key() + "|" + request + "|" + fingerprint
                    + "|" + proof + "|" + calls + "|" + reply.argumentBinding() + "|" + proposalCode);
            var evidence = new LiveEvidence(approved.digest(), proof, calls, reply.argumentBinding(), reply.servedModel(), reply.servedTier(),
                    priceCurrent ? reply.usage() : null);
            journal.stage(request, fingerprint, evidence);
            Dispatch settled = ledger.completeLive(key, evidence, actionHash, () -> {
                if (!priceCurrent || !reply.executable()) return new ToolOutcome(proposalCode, null);
                if (continuation != null) {
                    try {
                        continuation.requireProjectionPermit();
                    } catch (LiveApproval.Rejected denied) {
                        return new ToolOutcome(denied.getMessage(), null);
                    }
                }
                try {
                    approval.check(context, goal, Instant.now());
                    if (dispatchPermit != null) dispatchPermit.requireProjection(context, goal, binding);
                    Projection projection = Objects.requireNonNull(read.read(context, goal, binding));
                    return new ToolOutcome("TOOL_RESULT", json(projection));
                } catch (RuntimeException rejected) {
                    return new ToolOutcome("FROZEN_READ_REJECTED", null);
                }
            });
            if (settled.actual() != null) {
                journal.settle(request, fingerprint, evidence, settled.actual());
                heldByFile = false;
            }
            return authorizedOutcome(settled, context, goal, binding);
        } catch (LiveApproval.Rejected | ModelLedger.Rejected rejected) {
            return stopped(rejected.getMessage(), key, sending, heldByFile);
        } catch (RuntimeException failed) {
            return stopped("MODEL_EVALUATION_FAILED", key, sending, heldByFile);
        }
    }

    private void requireCurrentApproval(LiveApproval.Loaded approved, ApprovalJournal journal,
                                        String request, String fingerprint, RunContext context, Goal goal) {
        journal.assertSendPermit(request, fingerprint);
        var current = LiveApproval.load(approvalFile, journalFile, endpoint, mode, expectedDigest);
        require(current.digest().equals(approved.digest()), "MODEL_APPROVAL_DIGEST");
        current.approval().check(context, goal, Instant.now());
    }

    private Outcome abortBeforeTransport(String code, Key key, String fingerprint, String digest, ApprovalJournal journal) {
        try {
            Dispatch released = ledger.voidLiveBeforeTransport(key, digest);
            journal.voidUnsent(key.request(), fingerprint);
            return outcome(code, released);
        } catch (RuntimeException unconfirmed) {
            return pendingOutcome(code, null);
        }
    }

    static String requestKey(String approvalDigest, RunContext context) {
        return hash("live-request|" + approvalDigest + "|" + context.caseId());
    }

    static String fingerprint(String approvalDigest, RunContext context, Goal goal, Binding binding) {
        return hash("live-frozen|" + approvalDigest + "|" + context + "|" + goal + "|" + binding);
    }

    Reconciliation reconcileCosts(RunContext context, Goal goal, Binding binding) {
        boolean stagedCase = false;
        try {
            var journal = continuation == null ? ApprovalJournal.accounting(journalFile, mode, endpoint, expectedDigest)
                    : new ApprovalJournal(journalFile, continuation.loaded(), continuation);
            String digest = journal.approvalDigest();
            String request = requestKey(digest, context);
            String fingerprint = fingerprint(digest, context, goal, binding);
            var key = new Key(new Root(context.ownerId(), binding.goalId(), context.epoch(), context.deadline()), request);
            ApprovalJournal.Entry previous = journal.prior(request, fingerprint);
            if (previous == null) return new Reconciliation("MODEL_ACCOUNTING_ABSENT", null);
            stagedCase = true;
            Outcome receipt = reconcileStored(key, fingerprint, digest, journal, previous, ledger.lookupForAccounting(key));
            return new Reconciliation(receipt.code(), receipt.accounting());
        } catch (LiveApproval.Rejected | ModelLedger.Rejected rejected) {
            return new Reconciliation(rejected.getMessage(),
                    stagedCase ? pendingOutcome(rejected.getMessage(), null).accounting() : null);
        } catch (RuntimeException failed) {
            String code = "MODEL_ACCOUNTING_FAILED";
            return new Reconciliation(code, stagedCase ? pendingOutcome(code, null).accounting() : null);
        }
    }

    private synchronized ResponsesHttp port(LiveApproval approval) {
        if (loopback != null) return loopback;
        if (livePort == null) livePort = new ResponsesHttp(credentials, approval.servedModels());
        return livePort;
    }

    private Outcome prior(Key key, String fingerprint, LiveApproval.Loaded approved, ApprovalJournal journal,
                          ApprovalJournal.Entry previous, RunContext context, Goal goal, Binding binding) {
        Dispatch saved = ledger.lookup(key);
        Outcome receipt = reconcileStored(key, fingerprint, approved.digest(), journal, previous, saved);
        if (!"MODEL_COST_RECONCILED".equals(receipt.code()) && !"RESULT_UNCONFIRMED".equals(receipt.code())) {
            return receipt;
        }
        ledger.capacity(key.root());
        return authorizedOutcome(saved, context, goal, binding);
    }

    private Outcome reconcileStored(Key key, String fingerprint, String digest, ApprovalJournal journal,
                                    ApprovalJournal.Entry previous, Dispatch saved) {
        if (saved == null) {
            return previous.actual() == null ? pendingOutcome("MODEL_APPROVAL_UNKNOWN", null)
                    : outcome("MODEL_CASE_ALREADY_USED", null);
        }
        boolean sameDispatch = saved.hash().equals(fingerprint) && saved.epoch() == key.root().epoch()
                && digest.equals(saved.profileBinding()) && previous.reserved().equals(saved.upper());
        if (!sameDispatch) return pendingOutcome("MODEL_LEDGER_DIVERGED", null);

        LiveEvidence evidence = null;
        try {
            evidence = decode(saved.routing(), LiveEvidence.class);
            if (saved.state() == State.VOID && saved.resolution() == Resolution.RESERVE_VOID
                    && ModelBudget.ZERO.equals(saved.actual()) && previous.proof() == null) {
                journal.voidUnsent(key.request(), fingerprint);
                return outcome("MODEL_NOT_SENT", saved);
            }
            if (saved.state() != State.SETTLED || saved.actual() == null || saved.proof() == null) {
                return pendingOutcome("MODEL_APPROVAL_UNKNOWN", evidence);
            }
            require(saved.proof().equals(evidence.proof()) && saved.actionCode() != null, "MODEL_LEDGER_DIVERGED");
            journal.settle(key.request(), fingerprint, evidence, saved.actual());
            String code = "RESULT_UNCONFIRMED".equals(saved.actionCode()) ? saved.actionCode() : "MODEL_COST_RECONCILED";
            return outcome(code, saved);
        } catch (RuntimeException inconsistent) {
            return pendingOutcome("MODEL_LEDGER_DIVERGED", evidence);
        }
    }

    private Outcome authorizedOutcome(Dispatch saved, RunContext context, Goal goal, Binding binding) {
        if (saved.projection() != null) {
            verifyFrozen(context, goal, binding);
            if (dispatchPermit != null) dispatchPermit.requireProjection(context, goal, binding);
        }
        return outcome(saved.actionCode(), saved);
    }

    private void verifyFrozen(RunContext context, Goal goal, Binding binding) {
        try {
            read.verify(context, goal, binding);
        } catch (RuntimeException rejected) {
            throw new LiveApproval.Rejected("FROZEN_REJECTED");
        }
    }

    private Outcome stopped(String code, Key key, boolean sending, boolean heldByFile) {
        if (!sending && !heldByFile) return outcome(code, null);
        try {
            Dispatch row = ledger.lookup(key);
            if (row != null && row.state() == State.SENDING) row = ledger.reconcile(key, Receipt.uncertain());
            if (heldByFile) {
                LiveEvidence evidence = row == null ? null : decode(row.routing(), LiveEvidence.class);
                return pendingOutcome(code, evidence);
            }
            Outcome saved = outcome(code, row);
            return new Outcome(code, null, saved.accounting());
        } catch (RuntimeException failed) {
            return heldByFile ? pendingOutcome(code, null) : outcome(code, null);
        }
    }

    private static Outcome pendingOutcome(String code, LiveEvidence evidence) {
        var accounting = new Accounting("UNKNOWN", evidence == null ? null : evidence.servedModel(),
                evidence == null ? null : evidence.servedTier(), ResponsesHttp.PRICE_VERSION,
                null, null, null, null, null, null, ResponsesHttp.UPPER.micros(), null);
        return new Outcome(code, null, accounting);
    }

    private static Outcome outcome(String code, Dispatch dispatch) {
        if (dispatch == null) return new Outcome(code, null, null);
        LiveEvidence evidence = decode(dispatch.routing(), LiveEvidence.class);
        ResponsesHttp.Usage usage = evidence.usage();
        ModelBudget actual = dispatch.actual();
        Long held = actual == null ? dispatch.upper().micros() : 0L;
        Long debt = actual == null ? null : actual.micros() - Math.min(actual.micros(), dispatch.upper().micros());
        Accounting accounting = new Accounting(dispatch.state().name(), evidence.servedModel(), evidence.servedTier(),
                ResponsesHttp.PRICE_VERSION, usage == null ? null : usage.input(), usage == null ? null : usage.output(),
                usage == null ? null : usage.cached(), usage == null ? null : usage.written(),
                usage == null ? null : usage.reasoning(), actual == null ? null : actual.micros(), held, debt);
        Projection result = "TOOL_RESULT".equals(code) ? decode(dispatch.projection(), Projection.class) : null;
        return new Outcome(code, result, accounting);
    }
}
