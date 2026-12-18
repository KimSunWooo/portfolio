package com.project.backend_api.ax.model;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

import static com.project.backend_api.ax.model.AxMetadataRecoveryEvidence.*;
import static com.project.backend_api.ax.model.LiveApproval.require;
import static com.project.backend_api.ax.model.LiveSalesEvaluation.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.WRITE;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.CREATE;

public final class AxMetadataRecovery {
    private static final String REJECTED = "MODEL_RECOVERY_PERMIT";
    private final AxMetadataRecoveryEvidence evidence;
    private final Map<String, Goal> goals;
    private final Path parent;
    private final Path child;
    private final Path approval;
    private final Path journal;
    private final Path lease;
    private final Path claim;
    private final Path start;
    private final Path claimFence;
    private final Path startFence;
    private final Path issuance;
    private final Path rows;
    private final Path progress;
    private final Path joined;
    private final Path parentGate;
    private final Integer loopbackPort;

    public AxMetadataRecovery(Path root, String fixtureHash, Map<String, Goal> goals,
                              String specSha256, String bundleSha256, String gateSha256) {
        this(root, root.resolve(RECOVERY), null, fixtureHash, goals, specSha256, bundleSha256, gateSha256, null);
    }

    AxMetadataRecovery(Path root, Path directory, int port, String fixtureHash, Map<String, Goal> goals,
                       String specSha256, String bundleSha256, String gateSha256, Map<String, String> syntheticAncestors) {
        this(root, directory, Integer.valueOf(port), fixtureHash, goals, specSha256, bundleSha256, gateSha256, syntheticAncestors);
    }

    private AxMetadataRecovery(Path root, Path directory, Integer port, String fixtureHash, Map<String, Goal> goals,
                               String specSha256, String bundleSha256, String gateSha256, Map<String, String> syntheticAncestors) {
        require((port == null) == (syntheticAncestors == null), REJECTED);
        loopbackPort = port;
        evidence = new AxMetadataRecoveryEvidence(ApprovalJournal.path(root), directory, fixtureHash,
                specSha256, bundleSha256, gateSha256, syntheticAncestors);
        this.goals = Map.copyOf(goals);
        require(this.goals.keySet().equals(Set.copyOf(CASES)) && Set.copyOf(goals.values()).size() == CASES.size(), REJECTED);
        parent = evidence.ancestorPath(ROOT_JOURNAL);
        child = evidence.ancestorPath(CHILD_JOURNAL);
        Path markers = port == null ? child : directory.resolve("local-child");
        claim = beside(markers, ".recovery-claim");
        start = beside(markers, ".recovery-started");
        approval = ApprovalJournal.path(directory.resolve("recovery-approval.json"));
        journal = ApprovalJournal.path(directory.resolve("recovery-journal.json"));
        lease = ApprovalJournal.path(directory.resolve("recovery-permit.lock"));
        claimFence = ApprovalJournal.path(directory.resolve("recovery-claim-fence.json"));
        startFence = ApprovalJournal.path(directory.resolve("recovery-start-fence.json"));
        issuance = ApprovalJournal.path(directory.resolve("recovery-issuance.json"));
        rows = ApprovalJournal.path(directory.resolve("holdout-cases.jsonl"));
        progress = ApprovalJournal.path(directory.resolve("progress"));
        joined = ApprovalJournal.path(directory.resolve("recovery-credential-joined.json"));
        parentGate = port == null ? evidence.path(PARENT + "evaluation-gate.json")
                : ApprovalJournal.path(directory.resolve("local-parent-gate.json"));
    }

    public UUID runId() { return evidence.runId; }

    public String fixtureOutputSha256() { return evidence.fixtureOutputSha256(); }

    public void requireFixtureOutput(String digest) {
        require(fixtureOutputSha256().equals(digest), REJECTED);
    }

    public record Issuance(String approvalSha256, String issuanceId, String lockId, long generation,
                           String checksum, String witnessSha256, String claimSha256) {}

    public Issuance prepare() {
        return withAncestors(origins -> underLease(true, () -> {
            evidence.requireActive();
            requireAbsent(claim, claimFence, start, startFence, issuance, approval, journal, beside(journal, ".lock"),
                    joined, rows, progress);
            String claimData = claimData();
            ApprovalJournal.exclusiveWrite(claimFence, claimData);
            ApprovalJournal.exclusiveWrite(claim, claimData);
            String digest = loopbackPort == null ? initializeLive(approval, journal, evidence.approvalId, evidence.runId, 1, 0, evidence.expiry,
                    evidence.priceExpiry, evidence.fixtureHash, goals, origins.approval().servedModels(),
                    Math.toIntExact(CAP.calls()), CAP.inputTokens(), CAP.outputTokens(), CAP.micros())
                    : ApprovalJournal.initialize(approval, journal, LiveApproval.create(evidence.approvalId.toString(), null,
                    loopbackEndpoint(loopbackPort), LiveApproval.LOOPBACK, journal, 1, 0, evidence.expiry, evidence.priceExpiry,
                    evidence.fixtureHash, goals, origins.approval().servedModels(), Math.toIntExact(CAP.calls()),
                    CAP.inputTokens(), CAP.outputTokens(), CAP.micros()));
            var loaded = load(digest, origins.approval());
            return new ApprovalJournal(journal, loaded).inspect(snapshot -> {
                requireFresh(snapshot);
                var issued = new Issuance(digest, loaded.approval().issuanceId(), snapshot.state().lockId(),
                        snapshot.state().generation(), snapshot.checksum(), snapshot.witnessSha256(), hash(claimData));
                ApprovalJournal.exclusiveWrite(issuance, json(issued));
                return issued;
            });
        }));
    }

    /** Used by loopback fixtures. The credential-bearing evaluator joins a separately consumed start. */
    public Session start(DataSource dataSource, FrozenSalesRead read, Supplier<String> credential) {
        require(loopbackPort != null, REJECTED);
        String handoff = hash(UUID.randomUUID().toString());
        consumeStart(handoff);
        return joinStart(handoff, dataSource, read, credential);
    }

    public void consumeStart(String handoff) {
        String binding = handoffBinding(handoff);
        withInitial(ready -> {
            requireAbsent(start, startFence, joined, progress, rows);
            String startData = startData(ready, binding);
            ApprovalJournal.exclusiveWrite(startFence, startData);
            ApprovalJournal.exclusiveWrite(start, startData);
            try {
                Files.createDirectory(progress);
            } catch (IOException failure) {
                throw new LiveApproval.Rejected(REJECTED);
            }
            ApprovalJournal.exclusiveWrite(progress.resolve("initial.json"), ready.issuanceText());
            return null;
        });
    }

    public Session joinStart(String handoff, DataSource dataSource, FrozenSalesRead read, Supplier<String> credential) {
        java.util.Objects.requireNonNull(dataSource);
        java.util.Objects.requireNonNull(read);
        java.util.Objects.requireNonNull(credential);
        String binding = handoffBinding(handoff);
        return withInitial(ready -> {
            requireAbsent(joined, rows);
            String startSha = hash(startData(ready, binding));
            verifyFile(start, startSha);
            verifyFile(startFence, startSha);
            verifyFile(progress.resolve("initial.json"), hash(ready.issuanceText()));
            String joinData = json(Map.of("startSha256", startSha, "handoffSha256", binding));
            ApprovalJournal.exclusiveWrite(joined, joinData);
            return new Session(dataSource, read, credential, ready.loaded(), ready.issued(), ready.ledger(), startSha,
                    hash(joinData));
        });
    }

    private record Prepared(LiveApproval.Loaded loaded, Issuance issued, ApprovalJournal ledger, String issuanceText) {}

    private <T> T withInitial(Function<Prepared, T> action) {
        return withAncestors(origins -> {
            String claimSha = verifyClaim();
            String issuanceText = ApprovalJournal.readText(issuance);
            var issued = decode(issuanceText, Issuance.class);
            var loaded = load(issued.approvalSha256(), origins.approval());
            var ledger = new ApprovalJournal(journal, loaded);
            return ledger.inspect(snapshot -> underLease(false, () -> {
                evidence.requireActive();
                verifyPriorGates();
                require(verifyClaim().equals(claimSha), REJECTED);
                verifyFile(issuance, hash(issuanceText));
                var current = load(issued.approvalSha256(), origins.approval());
                requireFresh(snapshot);
                require(issued.generation() == 0 && issued.claimSha256().equals(claimSha)
                        && issued.issuanceId().equals(loaded.approval().issuanceId())
                        && issued.lockId().equals(snapshot.state().lockId())
                        && issued.checksum().equals(snapshot.checksum())
                        && issued.witnessSha256().equals(snapshot.witnessSha256()), REJECTED);
                return action.apply(new Prepared(current, issued, ledger, issuanceText));
            }));
        });
    }

    private String startData(Prepared ready, String binding) {
        return json(new java.util.TreeMap<>(Map.of("claimSha256", ready.issued().claimSha256(), "issuanceSha256",
                hash(ready.issuanceText()), "runId", evidence.runId.toString(), "lockId", ready.issued().lockId(),
                "handoffSha256", binding)));
    }

    private static String handoffBinding(String handoff) {
        require(isHash(handoff), REJECTED);
        return hash("metadata-recovery-handoff|" + handoff);
    }

    public final class Session implements DispatchPermit {
        private final LiveSalesEvaluation evaluation;
        private final LiveApproval.Loaded loaded;
        private final Issuance issued;
        private final ApprovalJournal ledger;
        private final String startSha;
        private final String joinSha;
        private final List<Checkpoint> passed = new ArrayList<>();
        private Attempt current;
        private boolean stopped;

        private Session(DataSource dataSource, FrozenSalesRead read, Supplier<String> credential,
                        LiveApproval.Loaded loaded, Issuance issued, ApprovalJournal ledger, String startSha, String joinSha) {
            this.loaded = loaded;
            this.issued = issued;
            this.ledger = ledger;
            this.startSha = startSha;
            this.joinSha = joinSha;
            evaluation = loopbackPort == null ? LiveSalesEvaluation.liveGuarded(dataSource, read, approval, journal,
                    loaded.digest(), credential, this) : LiveSalesEvaluation.loopbackGuarded(dataSource, read, loopbackPort,
                    approval, journal, credential, this);
        }

        public long httpAttempts() { return evaluation.httpAttempts(); }

        public synchronized Outcome run(RunContext context, Goal goal, Binding binding) {
            if (stopped || current != null || passed.size() >= CASES.size()) {
                return new Outcome(REJECTED, null, null);
            }
            try {
                current = new Attempt(context, goal, binding, LiveModelRun.requestKey(loaded.digest(), context),
                        LiveModelRun.fingerprint(loaded.digest(), context, goal, binding), hash("live-root|" + binding.goalId()));
                Outcome outcome = evaluation.run(context, goal, binding);
                if (!"TOOL_RESULT".equals(outcome.code())) stopped = true;
                return outcome;
            } catch (RuntimeException rejected) {
                stopped = true;
                return new Outcome(REJECTED, null, null);
            }
        }

        /** Joins the persisted evaluator row, DB receipt, and file journal before another case can start. */
        public synchronized Budget acceptRow() {
            require(!stopped && current != null && current.sendSha != null, REJECTED);
            var accepted = ledger.inspect(snapshot -> {
                var entry = snapshot.state().entries().get(current.request);
                require(entry != null && entry.actual() != null && entry.actual().calls() == 1
                        && entry.reserved().covers(entry.actual()) && entry.fingerprint().equals(current.fingerprint)
                        && entry.proof() != null && entry.usageBinding() != null
                        && snapshot.state().entries().size() == passed.size() + 1
                        && snapshot.state().generation() == lastGeneration() + 3
                        && issued.lockId().equals(snapshot.state().lockId()), REJECTED);
                requirePreviousState(snapshot);
                verifyFile(step(current.context.caseId(), ".send.json"), current.sendSha);
                return new Checkpoint(current.context.caseId(), current.request, current.fingerprint, snapshot.state().generation(),
                        snapshot.checksum(), snapshot.witnessSha256(), entry.actual(), rowSha(current.context.caseId(), entry.actual()),
                        current.admitSha, current.sendSha);
            });
            // Reconciliation uses the isolated DB and has no projection or transport capability.
            var cost = evaluation.reconcileCosts(current.context, current.goal, current.binding);
            require("MODEL_COST_RECONCILED".equals(cost.code()) && accounted(cost.accounting(), accepted.actual()), REJECTED);
            ledger.inspect(snapshot -> {
                require(accepted.generation() == snapshot.state().generation() && accepted.checksum().equals(snapshot.checksum()), REJECTED);
                ApprovalJournal.exclusiveWrite(step(accepted.caseId(), ".settled.json"), json(accepted));
                return null;
            });
            passed.add(accepted);
            current = null;
            ModelBudget actual = passed.stream().map(Checkpoint::actual).reduce(ModelBudget.ZERO, ModelBudget::plus);
            return Budget.of(EXPOSURE.plus(actual));
        }

        public synchronized Reconciliation costs(RunContext context, Goal goal, Binding binding) {
            try {
                String request = LiveModelRun.requestKey(loaded.digest(), context);
                ledger.inspect(snapshot -> {
                    verifyMarkers();
                    require(issued.lockId().equals(snapshot.state().lockId())
                            && snapshot.state().generation() >= lastGeneration(), REJECTED);
                    var archived = passed.stream().filter(checkpoint -> checkpoint.request().equals(request)).findFirst();
                    if (archived.isPresent()) {
                        var checkpoint = archived.orElseThrow();
                        verifyFile(step(checkpoint.caseId(), ".settled.json"), hash(json(checkpoint)));
                        require(checkpoint.rowSha256().equals(rowSha(checkpoint.caseId(), checkpoint.actual())), REJECTED);
                    } else if (current != null && current.request.equals(request) && current.admitSha != null) {
                        require(snapshot.state().entries().containsKey(request), REJECTED);
                        verifyFile(step(context.caseId(), ".admitted.json"), current.admitSha);
                        if (current.sendSha != null) verifyFile(step(context.caseId(), ".send.json"), current.sendSha);
                    }
                    return null;
                });
                return evaluation.reconcileCosts(context, goal, binding);
            } catch (RuntimeException rejected) {
                return new Reconciliation(REJECTED, null);
            }
        }

        @Override
        public void requireStart(RunContext context, Goal goal, Binding binding) {
            requireAttempt(context, goal, binding);
            require(current.admitSha == null && evidence.runId.equals(context.runId())
                    && CASES.get(passed.size()).equals(context.caseId()), REJECTED);
            withAncestors(origins -> ledger.inspect(snapshot -> {
                evidence.requireActive();
                verifyMarkers();
                require(!origins.rootHashes().contains(current.rootHash), REJECTED);
                require(snapshot.state().generation() == lastGeneration()
                        && snapshot.checksum().equals(lastChecksum()) && snapshot.witnessSha256().equals(lastWitness()), REJECTED);
                verifyPrior(snapshot, null);
                String record = json(Map.of("request", current.request, "fingerprint", current.fingerprint,
                        "rootHash", current.rootHash, "generation", snapshot.state().generation(),
                        "checksum", snapshot.checksum(), "startSha256", startSha));
                ApprovalJournal.exclusiveWrite(step(context.caseId(), ".admitted.json"), record);
                current.admitSha = hash(record);
                return null;
            }));
        }

        @Override
        public void requireSend(RunContext context, Goal goal, Binding binding) {
            requireAttempt(context, goal, binding);
            require(current.admitSha != null && current.sendSha == null, REJECTED);
            withAncestors(origins -> ledger.inspect(snapshot -> {
                evidence.requireActive();
                verifyMarkers();
                verifyFile(step(context.caseId(), ".admitted.json"), current.admitSha);
                var entry = snapshot.state().entries().get(current.request);
                require(!origins.rootHashes().contains(current.rootHash) && entry != null && entry.actual() == null
                        && entry.proof() == null && entry.fingerprint().equals(current.fingerprint)
                        && entry.rootHash().equals(current.rootHash) && snapshot.state().generation() == lastGeneration() + 1, REJECTED);
                requirePreviousState(snapshot);
                verifyPrior(snapshot, current.request);
                return underLease(false, () -> {
                    String record = json(Map.of("request", current.request, "fingerprint", current.fingerprint,
                            "generation", snapshot.state().generation(), "checksum", snapshot.checksum(),
                            "witnessSha256", snapshot.witnessSha256(), "admittedSha256", current.admitSha));
                    ApprovalJournal.exclusiveWrite(step(context.caseId(), ".send.json"), record);
                    current.sendSha = hash(record);
                    requireCurrentAuthority(context, goal);
                    return null;
                });
            }));
        }

        @Override
        public void requireProjection(RunContext context, Goal goal, Binding binding) {
            requireAttempt(context, goal, binding);
            require(current.sendSha != null, REJECTED);
            underLease(false, () -> {
                verifyMarkers();
                verifyFile(step(context.caseId(), ".send.json"), current.sendSha);
                evidence.requireActive();
                requireCurrentAuthority(context, goal);
                return null;
            });
        }

        private void verifyPrior(ApprovalJournal.Snapshot snapshot, String currentRequest) {
            var state = snapshot.state();
            require(issued.lockId().equals(state.lockId())
                    && state.entries().size() == passed.size() + (currentRequest == null ? 0 : 1), REJECTED);
            ModelBudget actual = ModelBudget.ZERO;
            for (var prior : passed) {
                var entry = state.entries().get(prior.request());
                require(entry != null && prior.actual().equals(entry.actual())
                        && prior.fingerprint().equals(entry.fingerprint()) && entry.proof() != null
                        && entry.usageBinding() != null && entry.reserved().covers(entry.actual())
                        && prior.rowSha256().equals(rowSha(prior.caseId(), prior.actual())), REJECTED);
                verifyFile(step(prior.caseId(), ".settled.json"), hash(json(prior)));
                verifyFile(step(prior.caseId(), ".admitted.json"), prior.admittedSha256());
                verifyFile(step(prior.caseId(), ".send.json"), prior.sendSha256());
                actual = actual.plus(entry.actual());
            }
            require(CAP.remainingAfter(actual).covers(ResponsesHttp.UPPER)
                    && ORIGINAL.remainingAfter(EXPOSURE.plus(actual)).covers(ResponsesHttp.UPPER), "MODEL_RECOVERY_BUDGET");
        }

        private void requirePreviousState(ApprovalJournal.Snapshot snapshot) {
            var state = snapshot.state();
            var entries = new java.util.TreeMap<>(state.entries());
            entries.remove(current.request);
            var previous = new ApprovalJournal.State(state.approvalDigest(), state.scope(), state.lockId(),
                    lastGeneration(), entries);
            require(lastChecksum().equals(hash(json(previous))), REJECTED);
        }

        private void verifyMarkers() {
            require(issued.claimSha256().equals(verifyClaim()), REJECTED);
            verifyFile(start, startSha);
            verifyFile(startFence, startSha);
            verifyFile(joined, joinSha);
            verifyFile(issuance, hash(json(issued)));
            verifyFile(progress.resolve("initial.json"), hash(json(issued)));
        }

        private void requireCurrentAuthority(RunContext context, Goal goal) {
            verifyPriorGates();
            LiveApproval frozen = loaded.approval();
            var current = LiveApproval.load(approval, journal, frozen.endpoint(), frozen.mode(), issued.approvalSha256());
            require(issued.approvalSha256().equals(current.digest()) && frozen.equals(current.approval()), REJECTED);
            current.approval().check(context, goal, Instant.now());
        }

        private void requireAttempt(RunContext context, Goal goal, Binding binding) {
            require(!stopped && current != null && current.context.equals(context)
                    && current.goal.equals(goal) && current.binding.equals(binding), REJECTED);
        }

        private long lastGeneration() { return passed.isEmpty() ? 0 : passed.getLast().generation(); }
        private String lastChecksum() { return passed.isEmpty() ? issued.checksum() : passed.getLast().checksum(); }
        private String lastWitness() { return passed.isEmpty() ? issued.witnessSha256() : passed.getLast().witnessSha256(); }
    }

    private record Checkpoint(String caseId, String request, String fingerprint, long generation, String checksum,
                              String witnessSha256, ModelBudget actual, String rowSha256, String admittedSha256,
                              String sendSha256) {}

    private static final class Attempt {
        final RunContext context;
        final Goal goal;
        final Binding binding;
        final String request;
        final String fingerprint;
        final String rootHash;
        String admitSha;
        String sendSha;

        Attempt(RunContext context, Goal goal, Binding binding, String request, String fingerprint, String rootHash) {
            this.context = context;
            this.goal = goal;
            this.binding = binding;
            this.request = request;
            this.fingerprint = fingerprint;
            this.rootHash = rootHash;
        }
    }

    private String rowSha(String caseId, ModelBudget actual) {
        var lines = ApprovalJournal.readText(ApprovalJournal.path(rows)).lines().toList();
        int index = CASES.indexOf(caseId);
        require(index >= 0 && index < lines.size(), REJECTED);
        String checkpoint = ApprovalJournal.readText(ApprovalJournal.path(step(caseId, ".row.json")));
        String line = lines.get(index);
        require(checkpoint.equals(line + "\n"), REJECTED);
        var row = readObject(line);
        var model = row.path("model");
        equal(row, "caseId", caseId);
        equal(row, "status", "PASS");
        equal(model, "code", "TOOL_RESULT");
        require(row.path("requests").asLong(-1) == 1 && row.path("toolReadAttempts").asInt(-1) == 1
                && row.path("toolResults").asInt(-1) == 1 && row.path("preparationPurchaseAggregates").asInt(-1) == 1
                && row.path("additionalPurchaseAggregates").asInt(-1) == 0
                && accounted(decode(model.path("accounting").toString(), Accounting.class), actual), REJECTED);
        return hash(line);
    }

    private static boolean accounted(Accounting accounting, ModelBudget actual) {
        return accounting != null && "SETTLED".equals(accounting.state()) && ResponsesHttp.MODEL.equals(accounting.servedModel())
                && ResponsesHttp.TIER.equals(accounting.servedTier()) && ResponsesHttp.PRICE_VERSION.equals(accounting.priceVersion())
                && Long.valueOf(0).equals(accounting.heldMicros()) && Long.valueOf(0).equals(accounting.debtMicros())
                && Long.valueOf(actual.inputTokens()).equals(accounting.inputTokens())
                && Long.valueOf(actual.outputTokens()).equals(accounting.outputTokens())
                && Long.valueOf(actual.micros()).equals(accounting.estimatedMicros());
    }

    private Path step(String caseId, String suffix) { return ApprovalJournal.path(progress.resolve(caseId + suffix)); }

    private <T> T underLease(boolean create, Supplier<T> operation) {
        var options = create ? Set.of(READ, WRITE, CREATE, NOFOLLOW_LINKS) : Set.of(READ, WRITE, NOFOLLOW_LINKS);
        try (var file = FileChannel.open(ApprovalJournal.path(lease), options);
             var lock = file.tryLock()) {
            require(lock != null && Files.isRegularFile(lease, NOFOLLOW_LINKS), REJECTED);
            evidence.requireCurrentGate();
            T value = operation.get();
            evidence.requireCurrentGate();
            return value;
        } catch (IOException | java.nio.channels.OverlappingFileLockException failure) {
            throw new LiveApproval.Rejected(REJECTED);
        }
    }

    private void verifyPriorGates() {
        verifyFile(parentGate, evidence.ancestors.get(PARENT + "evaluation-gate.json"));
        verifyFile(evidence.ancestorPath(OLD + "evaluation-gate.json"), evidence.ancestors.get(OLD + "evaluation-gate.json"));
    }

    private String claimData() {
        return json(new java.util.TreeMap<>(Map.of("approvalId", evidence.approvalId.toString(), "runId", evidence.runId.toString(),
                "priorExposure", EXPOSURE, "recoveryCap", CAP, "ancestorSha256", new java.util.TreeMap<>(evidence.ancestors),
                "specSha256", evidence.specSha, "bundleSha256", evidence.bundleSha, "gateSha256", evidence.gateSha,
                "approvalFile", approval.toString(), "journalFile", journal.toString())));
    }

    private String verifyClaim() {
        String sha = hash(claimData());
        verifyFile(claim, sha);
        verifyFile(claimFence, sha);
        return sha;
    }

    private LiveApproval.Loaded load(String digest, LiveApproval original) {
        var loaded = LiveApproval.load(approval, journal, loopbackPort == null ? ResponsesHttp.ENDPOINT : loopbackEndpoint(loopbackPort),
                loopbackPort == null ? LiveApproval.UNVERIFIED : LiveApproval.LOOPBACK, digest);
        var value = loaded.approval();
        var approvedGoals = new java.util.HashMap<String, Goal>();
        value.cases().forEach((key, approved) -> approvedGoals.put(key, approved.goal()));
        require(digest.equals(loaded.digest()) && evidence.approvalId.toString().equals(value.approvalId())
                && !original.issuanceId().equals(value.issuanceId())
                && (loopbackPort == null ? evidence.runId.toString().equals(value.runId()) : value.runId() == null)
                && value.ownerId() == 1 && value.epoch() == 0
                && evidence.fixtureHash.equals(value.fixtureHash()) && approvedGoals.equals(goals) && CAP.equals(value.cap())
                && value.expiresAt() == evidence.expiry.toEpochMilli() && value.priceExpiresAt() == evidence.priceExpiry.toEpochMilli()
                && value.servedModels().equals(original.servedModels()), REJECTED);
        return loaded;
    }

    private record Origins(LiveApproval approval, Set<String> rootHashes) {}

    private <T> T withAncestors(Function<Origins, T> use) {
        var rootDigest = evidence.ancestors.get(PARENT + "live-approval.json");
        var childDigest = evidence.ancestors.get(ROOT_JOURNAL + ".continuation-approval.json");
        boolean local = loopbackPort != null;
        String endpoint = local ? loopbackEndpoint(loopbackPort) : ResponsesHttp.ENDPOINT;
        String rootMode = local ? LiveApproval.LOOPBACK : LiveApproval.UNVERIFIED;
        String childMode = local ? LiveApproval.LOOPBACK_CONTINUATION : LiveApproval.CONTINUATION;
        var original = LiveApproval.load(evidence.ancestorPath(PARENT + "live-approval.json"), parent,
                endpoint, rootMode, rootDigest).approval();
        var previous = LiveApproval.load(evidence.ancestorPath(ROOT_JOURNAL + ".continuation-approval.json"), child,
                endpoint, childMode, childDigest).approval();
        require(evidence.approvalId.toString().equals(original.approvalId()) && original.approvalId().equals(previous.approvalId())
                && (local ? original.runId() == null && AxRecoveryLocalInputs.CHILD_RUN_ID.toString().equals(previous.runId())
                          : ROOT_RUN.toString().equals(original.runId()) && CHILD_RUN.toString().equals(previous.runId()))
                && ORIGINAL.equals(original.cap()) && original.ownerId() == 1 && previous.ownerId() == 1
                && original.epoch() == 0 && previous.epoch() == 0 && original.servedModels().equals(previous.servedModels())
                && Set.of(ResponsesHttp.MODEL).equals(original.servedModels())
                && goals.entrySet().stream().allMatch(entry -> previous.cases().containsKey(entry.getKey())
                && entry.getValue().equals(previous.cases().get(entry.getKey()).goal())), REJECTED);

        var rootLedger = ApprovalJournal.accounting(parent, rootMode, endpoint, rootDigest);
        var childLedger = ApprovalJournal.accounting(child, childMode, endpoint, childDigest);
        return rootLedger.inspect(root -> childLedger.inspect(old -> {
            require(root.witnessSha256().equals(evidence.ancestors.get(ROOT_JOURNAL + ".lock"))
                    && old.witnessSha256().equals(evidence.ancestors.get(CHILD_JOURNAL + ".lock")), REJECTED);
            evidence.ancestors.forEach((key, digest) -> {
                if (!key.equals(ROOT_JOURNAL + ".lock") && !key.equals(CHILD_JOURNAL + ".lock")) {
                    verifyFile(evidence.ancestorPath(key), digest);
                }
            });
            require(root.state().generation() == 48 && root.state().entries().size() == 16
                    && old.state().generation() == 2 && old.state().entries().size() == 1, REJECTED);
            var actual = ModelBudget.ZERO;
            var hashes = new java.util.HashSet<String>();
            for (var entry : root.state().entries().values()) {
                require(entry.actual() != null && entry.actual().calls() == 1 && entry.reserved().covers(entry.actual())
                        && entry.proof() != null && entry.receiptBinding() != null && entry.usageBinding() != null
                        && hashes.add(entry.rootHash()), REJECTED);
                actual = actual.plus(entry.actual());
            }
            var unknown = old.state().entries().values().iterator().next();
            require(unknown.actual() == null && unknown.usageBinding() == null && unknown.proof() != null
                    && unknown.receiptBinding() != null && unknown.calls().size() == 1 && hashes.add(unknown.rootHash())
                    && PARENT_ACTUAL.equals(actual) && EXPOSURE.equals(actual.plus(unknown.reserved()))
                    && CAP.equals(ORIGINAL.remainingAfter(EXPOSURE).min(new ModelBudget(7, 7 * ResponsesHttp.MAX_INPUT,
                    7 * ResponsesHttp.MAX_OUTPUT, 500_000))), REJECTED);
            verifyOldOutcome();
            return use.apply(new Origins(original, Set.copyOf(hashes)));
        }));
    }

    private void verifyOldOutcome() {
        var gate = readObject(ApprovalJournal.readText(evidence.ancestorPath(OLD + "evaluation-gate.json")));
        equal(gate, "status", "BLOCKED");
        require(gate.path("additionalPaidRequestsAllowed").isBoolean() && !gate.path("additionalPaidRequestsAllowed").asBoolean(), REJECTED);
        var oldRows = ApprovalJournal.readText(evidence.ancestorPath(OLD_ROWS)).lines().map(SalesModelProtocol::readObject).toList();
        require(oldRows.size() == 8, REJECTED);
        for (int index = 0; index < oldRows.size(); index++) {
            var row = oldRows.get(index);
            require(row.path("requests").asLong(-1) == (index == 0 ? 1 : 0) && row.path("toolReadAttempts").asLong(-1) == 0
                    && row.path("toolResults").asLong(-1) == 0, REJECTED);
        }
        var smoke = oldRows.getFirst();
        equal(smoke, "caseId", "holdout-01");
        equal(smoke.path("model"), "code", "MODEL_RESPONSE_FIELDS");
        var accounting = smoke.path("model").path("accounting");
        equal(accounting, "state", "UNKNOWN");
        require(accounting.path("estimatedMicros").isNull() && accounting.path("inputTokens").isNull()
                && accounting.path("outputTokens").isNull() && accounting.path("heldMicros").asLong(-1) == 230_884, REJECTED);
    }

    private static void requireFresh(ApprovalJournal.Snapshot snapshot) {
        require(snapshot.state().generation() == 0 && snapshot.state().entries().isEmpty(), REJECTED);
    }

    private static Path beside(Path file, String suffix) {
        return ApprovalJournal.path(file.resolveSibling(file.getFileName() + suffix));
    }

    private static void requireAbsent(Path... paths) {
        for (Path path : paths) require(Files.notExists(path, NOFOLLOW_LINKS), REJECTED);
    }
}
