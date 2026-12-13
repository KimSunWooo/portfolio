package com.project.backend_api.ax.model;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;

import static com.project.backend_api.ax.model.LiveApproval.require;
import static com.project.backend_api.ax.model.LiveSalesEvaluation.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

final class LiveContinuation {
    private static final String APPROVAL = "live-approval.json";
    private static final String JOURNAL = "live-journal.json";
    private static final String WITNESS = "live-journal.json.lock";
    private static final String IDENTITY = "evaluation-identity.json";
    private static final String GATE = "evaluation-gate.json";
    private static final String CONSENT = "approval-status.json";
    private static final ModelBudget ORIGINAL = new ModelBudget(24, 22_128_000, 12_288, 500_000);
    private static final ModelBudget ALREADY_USED = new ModelBudget(16, 2_928, 600, 600);
    private static final long PARENT_GENERATION = 48;
    private static final Pin APPROVED_PARENT = new Pin(
            "888bf04e-2588-401b-aa4a-d36cf1aab638", "54aab28d-b27d-459e-9cf6-524d9a61d3d7",
            Map.of(
                    APPROVAL, "29d0c5c89f34fc3514ef64960fcd412a93cc7670af3a6aab7c206f68571714c8",
                    JOURNAL, "36704318b6490aa7b9cbb70aed941e3ce99822c9e9a7ad94f8071632b5c44ea4",
                    WITNESS, "dfb58410e7bb55d4259eff7ed03eca551c9a52b7045ce33932c891bd57ffea5d",
                    IDENTITY, "d360edcacc34077716ab669c24407b05c642748cac714fdfbe194fe83e649f17",
                    GATE, "44301c55253d552b83525b922272dc6ac71b272c5860dd7b1bd932adc84baeb3",
                    CONSENT, "07e51c6811d90a434be70530bf45e22f6916f09c13ab7d8bc5b9bb89e53e4af5"));

    record Pin(String approvalId, String runId, Map<String, String> evidence) {
        Pin { evidence = Map.copyOf(evidence); }
    }

    record Link(String parentApprovalDigest, String parentJournal, String parentJournalSha256,
                String parentWitnessSha256, String parentLockId, long parentGeneration, String parentChecksum,
                String parentEvidenceDigest, ModelBudget parentActual, String specDigest, String executionEvidenceSha256) {}

    private record Claim(String parentJournal, String parentApprovalDigest, String childApproval, String childJournal,
                         String childApprovalDigest, String childInitialChecksum, String childLockId, String specDigest,
                         String executionEvidenceSha256) {}

    private record Progress(String approvalDigest, String lockId, long generation, String checksum) {
        static Progress of(ApprovalJournal.State state, String checksum) {
            return new Progress(state.approvalDigest(), state.lockId(), state.generation(), checksum);
        }
    }

    private record Start(String claimDigest, String runId, String issuanceId, String startId) {}

    record ParentState(LiveApproval approval, ApprovalJournal.Snapshot snapshot, ModelBudget actual) {
        void requireBudget(ModelBudget childActual, ModelBudget next) {
            require(approval.cap().remainingAfter(actual.plus(childActual)).covers(next), "MODEL_APPROVAL_BUDGET");
        }

        ModelBudget residualCap() {
            return approval.cap().minus(actual).min(new ModelBudget(8, 8L * ResponsesHttp.MAX_INPUT,
                    8L * ResponsesHttp.MAX_OUTPUT, ORIGINAL.micros() - ALREADY_USED.micros()));
        }
    }

    private final ContinuationSpec spec;
    private final String specDigest;
    private final Pin pin;
    private final String parentMode;
    private final String childMode;
    private final String endpoint;
    private final Path parentJournal;
    private final Path childApproval;
    private final Path childJournal;
    private final Path claimPath;
    private final Path startPath;
    private final Path progressPath;
    private final LiveContinuationEvidence executionEvidence;

    static LiveContinuation live(ContinuationParent parent, ContinuationSpec spec) {
        return new LiveContinuation(parent, spec, APPROVED_PARENT, LiveApproval.UNVERIFIED, LiveApproval.CONTINUATION,
                ResponsesHttp.ENDPOINT);
    }

    static LiveContinuation loopbackFixture(ContinuationParent parent, ContinuationSpec spec, Pin pin, int port) {
        return new LiveContinuation(parent, spec, pin, LiveApproval.LOOPBACK, LiveApproval.LOOPBACK_CONTINUATION,
                loopbackEndpoint(port));
    }

    private LiveContinuation(ContinuationParent parent, ContinuationSpec spec, Pin pin, String parentMode,
                             String childMode, String endpoint) {
        this.spec = spec;
        this.pin = pin;
        this.parentMode = parentMode;
        this.childMode = childMode;
        this.endpoint = endpoint;
        Path submitted = parent.journalFile().toAbsolutePath();
        parentJournal = ApprovalJournal.path(submitted);
        require(parentJournal.equals(submitted) && JOURNAL.equals(parentJournal.getFileName().toString()),
                "MODEL_CONTINUATION_PATH");
        childApproval = artifact("approval.json");
        childJournal = artifact("journal.json");
        claimPath = artifact("claim");
        startPath = artifact("started");
        progressPath = artifact("progress");
        executionEvidence = new LiveContinuationEvidence(parentJournal, LiveApproval.LOOPBACK.equals(parentMode));
        var goals = new TreeMap<String, LiveApproval.ApprovedGoal>();
        spec.allowedCases().forEach((id, goal) -> goals.put(id, LiveApproval.ApprovedGoal.of(goal)));
        specDigest = hash(json(List.of(spec.runId().toString(), spec.issuanceId().toString(), spec.ownerId(), spec.epoch(),
                spec.expiresAt().toString(), spec.priceExpiresAt().toString(), spec.fixtureHash(), goals,
                spec.frozenSpecSha256(), spec.executionEvidenceSha256())));
    }

    private Path artifact(String suffix) {
        return parentJournal.resolveSibling(JOURNAL + ".continuation-" + suffix);
    }

    ContinuationPermit prepare() {
        return withParent(parent -> {
            requireCurrentSpec();
            LiveApproval expected = expectedApproval(parent);
            executionEvidence.verify(spec, parent.approval(), parent.residualCap());
            require(Files.notExists(startPath, NOFOLLOW_LINKS), "MODEL_CONTINUATION_STARTED");
            if (!Files.notExists(claimPath, NOFOLLOW_LINKS)) {
                Claim claim = readClaim(expected);
                childLedger(claim).inspect(child -> verifiedChild(claim, expected, child, true));
                return permit(claim, true);
            }
            require(Files.notExists(childApproval, NOFOLLOW_LINKS) && Files.notExists(childJournal, NOFOLLOW_LINKS)
                    && Files.notExists(progressPath, NOFOLLOW_LINKS)
                    && Files.notExists(childJournal.resolveSibling(childJournal.getFileName() + ".lock"), NOFOLLOW_LINKS),
                    "MODEL_CONTINUATION_PARTIAL");
            var initial = ApprovalJournal.initializeContinuation(childApproval, childJournal, expected);
            ApprovalJournal.exclusiveWrite(progressPath, json(Progress.of(initial.state(), initial.checksum())));
            var claim = new Claim(parentJournal.toString(), expected.continuation().parentApprovalDigest(),
                    childApproval.toString(), childJournal.toString(), initial.state().approvalDigest(), initial.checksum(),
                    initial.state().lockId(), specDigest, spec.executionEvidenceSha256());
            ApprovalJournal.exclusiveWrite(claimPath, json(claim));
            return permit(claim, false);
        });
    }

    Session open() {
        return withParent(parent -> {
            requireCurrentSpec();
            LiveApproval expected = expectedApproval(parent);
            executionEvidence.verify(spec, parent.approval(), parent.residualCap());
            require(Files.notExists(startPath, NOFOLLOW_LINKS), "MODEL_CONTINUATION_STARTED");
            Claim claim = readClaim(expected);
            return childLedger(claim).inspect(child -> {
                LiveApproval.Loaded loaded = verifiedChild(claim, expected, child, true);
                Start start = new Start(hash(json(claim)), expected.runId(), expected.issuanceId(), UUID.randomUUID().toString());
                ApprovalJournal.exclusiveWrite(startPath, json(start));
                return new Session(this, claim, start, loaded, true);
            });
        });
    }

    Session accounting() {
        return withParent(parent -> {
            LiveApproval expected = expectedApproval(parent);
            Claim claim = readClaim(expected);
            Start start = readStart(claim, expected);
            return childLedger(claim).inspect(child ->
                    new Session(this, claim, start, verifiedChild(claim, expected, child, false), false));
        });
    }

    private ContinuationPermit permit(Claim claim, boolean existing) {
        return new ContinuationPermit(childApproval, childJournal, claim.childApprovalDigest(), existing);
    }

    private Claim readClaim(LiveApproval expected) {
        Claim claim = decode(read(claimPath), Claim.class);
        require(claim != null && parentJournal.toString().equals(claim.parentJournal())
                && expected.continuation().parentApprovalDigest().equals(claim.parentApprovalDigest())
                && childApproval.toString().equals(claim.childApproval()) && childJournal.toString().equals(claim.childJournal())
                && specDigest.equals(claim.specDigest()) && isHash(claim.childApprovalDigest())
                && spec.executionEvidenceSha256().equals(claim.executionEvidenceSha256())
                && isHash(claim.childInitialChecksum()) && claim.childLockId() != null, "MODEL_CONTINUATION_CLAIM");
        return claim;
    }

    private Start readStart(Claim claim, LiveApproval expected) {
        Start start = decode(read(startPath), Start.class);
        require(start != null && hash(json(claim)).equals(start.claimDigest()) && expected.runId().equals(start.runId())
                && expected.issuanceId().equals(start.issuanceId()) && start.startId() != null, "MODEL_CONTINUATION_STARTED");
        return start;
    }

    private ApprovalJournal childLedger(Claim claim) {
        return ApprovalJournal.accounting(childJournal, childMode, endpoint, claim.childApprovalDigest());
    }

    private LiveApproval.Loaded verifiedChild(Claim claim, LiveApproval expected, ApprovalJournal.Snapshot child,
                                              boolean initialOnly) {
        require(claim.childLockId().equals(child.state().lockId())
                && (!initialOnly || child.state().generation() == 0)
                && (child.state().generation() > 0 || (child.state().entries().isEmpty()
                    && claim.childInitialChecksum().equals(child.checksum()))), "MODEL_CONTINUATION_CHILD");
        require(Progress.of(child.state(), child.checksum()).equals(decode(read(progressPath), Progress.class)),
                "MODEL_CONTINUATION_PROGRESS");
        LiveApproval.Loaded loaded = LiveApproval.load(childApproval, childJournal, endpoint, childMode,
                claim.childApprovalDigest());
        require(expected.equals(loaded.approval()), "MODEL_CONTINUATION_SCOPE");
        return loaded;
    }

    private void requireCurrentSpec() {
        require(Instant.now().isBefore(spec.expiresAt()) && !spec.priceExpiresAt().isBefore(spec.expiresAt()),
                "MODEL_CONTINUATION_EXPIRED");
    }

    private LiveApproval expectedApproval(ParentState parent) {
        LiveApproval original = parent.approval();
        require(!spec.runId().toString().equals(original.runId()) && !spec.issuanceId().toString().equals(original.issuanceId())
                && spec.ownerId() == original.ownerId() && spec.epoch() == original.epoch()
                && spec.allowedCases().size() <= parent.residualCap().calls(), "MODEL_CONTINUATION_SCOPE");
        var cases = new TreeMap<String, LiveApproval.ApprovedGoal>();
        spec.allowedCases().forEach((id, goal) -> cases.put(id, LiveApproval.ApprovedGoal.of(goal)));
        var distinctGoals = new HashSet<>(cases.values());
        require(distinctGoals.size() == cases.size() && original.cases().values().stream().noneMatch(distinctGoals::contains),
                "MODEL_CONTINUATION_CASE");
        var parentState = parent.snapshot().state();
        Link link = new Link(pin.evidence().get(APPROVAL), parentJournal.toString(), pin.evidence().get(JOURNAL),
                pin.evidence().get(WITNESS), parentState.lockId(), parentState.generation(), parent.snapshot().checksum(),
                hash(json(new TreeMap<>(pin.evidence()))), parent.actual(), specDigest, spec.executionEvidenceSha256());
        ModelBudget cap = parent.residualCap();
        return new LiveApproval(original.approvalId(), spec.issuanceId().toString(), spec.runId().toString(), endpoint,
                original.region(), childMode, childJournal.toString(), original.hostHash(), spec.ownerId(), spec.epoch(),
                spec.expiresAt().toEpochMilli(), spec.priceExpiresAt().toEpochMilli(), original.priceVersion(),
                original.profileVersion(), original.schemaVersion(), original.toolVersion(), spec.fixtureHash(), cases,
                original.servedModels(), Math.toIntExact(cap.calls()), cap.inputTokens(), cap.outputTokens(), cap.micros(), link);
    }

    private <T> T withParent(Function<ParentState, T> work) {
        String digest = pin.evidence().get(APPROVAL);
        return ApprovalJournal.accounting(parentJournal, parentMode, endpoint, digest).inspect(snapshot -> {
            require(pin.evidence().keySet().equals(Set.of(APPROVAL, JOURNAL, WITNESS, IDENTITY, GATE, CONSENT)),
                    "MODEL_CONTINUATION_PARENT_EVIDENCE");
            for (var item : pin.evidence().entrySet()) {
                // Reading through another descriptor of the locked witness can release a POSIX record lock.
                String actual = WITNESS.equals(item.getKey()) ? snapshot.witnessSha256()
                        : hash(read(parentJournal.resolveSibling(item.getKey())));
                require(item.getValue().equals(actual),
                        "MODEL_CONTINUATION_PARENT_EVIDENCE");
            }
            Path approvalPath = parentJournal.resolveSibling(APPROVAL);
            LiveApproval.Loaded loaded = LiveApproval.load(approvalPath, parentJournal, endpoint, parentMode, digest);
            LiveApproval original = loaded.approval();
            require(digest.equals(loaded.digest()) && pin.approvalId().equals(original.approvalId())
                    && Objects.equals(pin.runId(), original.runId()) && original.cap().equals(ORIGINAL)
                    && original.expiresAt() <= Instant.now().toEpochMilli(), "MODEL_CONTINUATION_PARENT_SCOPE");
            verifyCompletion(original, approvalPath, digest);
            var roots = new HashSet<String>();
            var proofs = new HashSet<String>();
            var calls = new HashSet<String>();
            ModelBudget used = ModelBudget.ZERO;
            for (var entry : snapshot.state().entries().values()) {
                require(entry.actual() != null && entry.actual().calls() == 1 && entry.proof() != null
                        && entry.receiptBinding() != null && entry.usageBinding() != null
                        && entry.reserved().covers(entry.actual()) && roots.add(entry.rootHash()) && proofs.add(entry.proof())
                        && entry.calls().stream().allMatch(calls::add), "MODEL_CONTINUATION_PARENT_UNSETTLED");
                used = used.plus(entry.actual());
            }
            require(snapshot.state().generation() == PARENT_GENERATION && snapshot.state().entries().size() == ALREADY_USED.calls()
                    && used.equals(ALREADY_USED), "MODEL_CONTINUATION_PARENT_ACCOUNTING");
            return work.apply(new ParentState(original, snapshot, used));
        });
    }

    private void verifyCompletion(LiveApproval original, Path approvalPath, String digest) {
        JsonNode identity = tree(read(parentJournal.resolveSibling(IDENTITY)));
        JsonNode gate = tree(read(parentJournal.resolveSibling(GATE)));
        JsonNode consent = tree(read(parentJournal.resolveSibling(CONSENT)));
        require(original.approvalId().equals(identity.path("approvalId").asString())
                && Objects.equals(original.runId(), identity.path("runId").asString(null))
                && approvalPath.toString().equals(identity.path("approvalFile").asString())
                && parentJournal.toString().equals(identity.path("journalFile").asString())
                && digest.equals(identity.path("approvalSha256").asString())
                && original.fixtureHash().equals(identity.path("fixtureSha256").asString())
                && identity.path("prepared").asBoolean(false) && identity.path("remoteRunStarted").asBoolean(false)
                && identity.path("remoteRunExit").asInt(-1) == 0
                && original.expiresAt() == Instant.parse(identity.path("expiresAt").asString()).toEpochMilli()
                && original.priceExpiresAt() == Instant.parse(identity.path("priceExpiresAt").asString()).toEpochMilli()
                && "BLOCKED".equals(gate.path("status").asString()) && !gate.path("additionalPaidRequestsAllowed").asBoolean(true)
                && original.fixtureHash().equals(gate.path("fixtureSha256").asString())
                && gate.path("maxCalls").asLong(-1) == ORIGINAL.calls() && gate.path("maxMicros").asLong(-1) == ORIGINAL.micros()
                && consent.path("approved").asBoolean(false) && !consent.path("productionApproved").asBoolean(true)
                && endpoint.equals(consent.path("endpoint").asString())
                && consent.path("maxCalls").asLong(-1) == ORIGINAL.calls() && consent.path("maxMicros").asLong(-1) == ORIGINAL.micros()
                && consent.path("realApiPostsObserved").asLong(-1) == ALREADY_USED.calls()
                && consent.path("heldMicros").asLong(-1) == 0 && consent.path("debtMicros").asLong(-1) == 0,
                "MODEL_CONTINUATION_PARENT_COMPLETION");
    }

    private static String read(Path path) {
        return ApprovalJournal.readText(ApprovalJournal.path(path));
    }

    record Session(LiveContinuation store, Claim claim, Start start, LiveApproval.Loaded loaded, boolean dispatchEnabled) {
        Path approvalFile() { return store.childApproval; }
        Path journalFile() { return store.childJournal; }

        <T> T withParent(Function<ParentState, T> work) {
            return store.withParent(work);
        }

        void requireExecutionEvidence(ParentState parent) {
            require(dispatchEnabled, "MODEL_ACCOUNTING_ONLY");
            store.requireCurrentSpec();
            store.executionEvidence.verify(store.spec, parent.approval(), parent.residualCap());
        }

        void advanceProgress(ApprovalJournal.State state, String checksum) throws IOException {
            ApprovalJournal.atomicWrite(ApprovalJournal.path(store.progressPath), json(Progress.of(state, checksum)));
        }

        void requireProjectionPermit() {
            withParent(parent -> {
                requireExecutionEvidence(parent);
                return null;
            });
        }

        void verify(ParentState parent, ApprovalJournal.Snapshot child) {
            LiveApproval expected = store.expectedApproval(parent);
            verifyIdentity(expected, child);
        }

        private void verifyIdentity(LiveApproval expected, ApprovalJournal.Snapshot child) {
            Claim current = store.readClaim(expected);
            require(claim.equals(current) && start.equals(store.readStart(current, expected)), "MODEL_CONTINUATION_CLAIM");
            require(loaded.equals(store.verifiedChild(current, expected, child, false)), "MODEL_CONTINUATION_SCOPE");
        }

        ContinuationTotals totals() {
            return store.withParent(parent -> store.childLedger(claim).inspect(child -> {
                verifyIdentity(store.expectedApproval(parent), child);
                ModelBudget actual = ModelBudget.ZERO;
                ModelBudget held = ModelBudget.ZERO;
                ModelBudget debt = ModelBudget.ZERO;
                for (var entry : child.state().entries().values()) {
                    if (entry.actual() == null) {
                        held = held.plus(entry.reserved());
                    } else {
                        actual = actual.plus(entry.actual());
                        debt = debt.plus(entry.actual().minus(entry.actual().min(entry.reserved())));
                    }
                }
                return new ContinuationTotals(Budget.of(parent.actual()), Budget.of(actual), Budget.of(parent.actual().plus(actual)),
                        Budget.of(parent.residualCap()), Budget.of(held), Budget.of(debt));
            }));
        }
    }
}
