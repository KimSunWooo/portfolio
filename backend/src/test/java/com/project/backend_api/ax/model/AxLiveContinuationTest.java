package com.project.backend_api.ax.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.net.URLClassLoader;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static com.project.backend_api.ax.model.AxLiveResponsesContractTest.GOAL;
import static com.project.backend_api.ax.model.LiveSalesEvaluation.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;
import static org.junit.jupiter.api.Assertions.*;
import static java.nio.file.StandardOpenOption.WRITE;

class AxLiveContinuationTest {
    static final String SOURCE_FILE = "backend/gradle/wrapper/gradle-wrapper.jar";
    private static final int PORT = 22345;
    private static final ModelBudget USED = new ModelBudget(16, 2_928, 600, 600);
    private static final Budget CHILD_CAP = new Budget(8, 7_376_000, 4_096, 499_400);
    private static final Goal NEXT = new Goal(GOAL.source(), GOAL.from().minusYears(1), GOAL.to().minusYears(1));
    @TempDir Path folder;

    @Test
    void twoProcessesIssueOneClaimAndAStartedThenHaltedProcessCannotBeReplaced() throws Exception {
        var fixture = parent(folder, PORT, 1);
        assertEquals(List.of(0, 11), race(fixture, "prepare"));
        assertTrue(fixture.plan().prepare().alreadyIssued());
        var otherSpec = new ContinuationSpec(UUID.randomUUID(), fixture.spec().issuanceId(), 1, 0,
                fixture.spec().expiresAt(), fixture.spec().priceExpiresAt(), fixture.spec().fixtureHash(),
                fixture.spec().allowedCases(), fixture.spec().frozenSpecSha256(), fixture.spec().executionEvidenceSha256());
        rejects("MODEL_CONTINUATION_EVIDENCE", () -> fixture.plan(otherSpec).prepare());
        assertEquals(List.of(12, 87), race(fixture, "open"));
        rejects("MODEL_CONTINUATION_STARTED", () -> fixture.plan().open());
        rejects("MODEL_CONTINUATION_STARTED", () -> fixture.plan().prepare());
        assertEquals(Budget.of(USED), fixture.plan().accounting().totals().totalActual());
        assertEquals(CHILD_CAP, fixture.plan().accounting().totals().childCap());
        assertEquals(fixture.pin().evidence(), evidence(folder));
    }

    @Test
    void separateJvmCannotAcquireParentLockWhileChildCallbackIsRunning() throws Exception {
        var fixture = parent(folder, PORT, 1);
        var permit = fixture.plan().prepare();
        var session = fixture.plan().open();
        var child = ApprovalJournal.accounting(permit.journalFile(), LiveApproval.LOOPBACK_CONTINUATION,
                loopbackEndpoint(PORT), permit.approvalSha256());
        Path barrier = Files.createFile(folder.resolve("lock-barrier"));
        session.withParent(parent -> child.inspect(snapshot -> {
            session.verify(parent, snapshot);
            assertEquals(13, contender(barrier, "while-child-locked"));
            return null;
        }));
        assertEquals(0, contender(barrier, "after-child-unlocked"));
    }

    private int contender(Path barrier, String phase) {
        try {
            Process process = startWorker(folder.resolve("unused.json"), barrier, "lock", phase);
            try {
                assertTrue(process.waitFor(20, TimeUnit.SECONDS));
                return process.exitValue();
            } finally {
                if (process.isAlive()) process.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
            }
        } catch (Exception failed) {
            throw new AssertionError(failed);
        }
    }

    @Test
    void partialFilesTornClaimAndCopiedParentNeverBecomeAnIssuance() throws Exception {
        for (String suffix : List.of("approval.json", "journal.json", "journal.json.lock", "progress", "claim", "started")) {
            var fixture = parent(Files.createDirectory(folder.resolve(suffix)), PORT, 1);
            Path artifact = fixture.artifact(suffix);
            Files.writeString(artifact, "{");
            assertThrows(LiveApproval.Rejected.class, () -> fixture.plan().prepare(), suffix);
            assertThrows(LiveApproval.Rejected.class, () -> fixture.plan().open(), suffix);
            assertEquals("{", Files.readString(artifact));
        }
        var source = parent(Files.createDirectory(folder.resolve("source")), PORT, 1);
        var copy = Files.createDirectory(folder.resolve("copy"));
        for (String name : source.pin().evidence().keySet()) {
            Files.copy(source.directory().resolve(name), copy.resolve(name));
        }
        var copied = new ParentFixture(copy, PORT, source.pin(), source.spec());
        rejects("MODEL_JOURNAL_CONTENT", () -> copied.plan().prepare());
        Path alias = Files.createSymbolicLink(folder.resolve("alias"), source.directory());
        var aliased = new ParentFixture(alias, PORT, source.pin(), source.spec());
        rejects("MODEL_APPROVAL_PATH", () -> aliased.plan().prepare());
    }

    @Test
    void replacementChildStateMissingClaimAndWitnessRollbackStopThePermit() throws Exception {
        var fixture = parent(folder, PORT, 1);
        var permit = fixture.plan().prepare();
        var session = fixture.plan().open();
        var journal = new ApprovalJournal(permit.journalFile(), session.loaded(), session);
        Path witness = fixture.artifact("journal.json.lock");
        byte[] childAtIssuance = Files.readAllBytes(permit.journalFile());
        byte[] witnessAtIssuance = Files.readAllBytes(witness);
        String fabricatedId = UUID.randomUUID().toString();
        String scope = LiveApproval.journalScope(LiveApproval.LOOPBACK_CONTINUATION, loopbackEndpoint(PORT), permit.journalFile());
        String emptyLedger = json(new ApprovalJournal.State(permit.approvalSha256(), scope, fabricatedId, 0, Map.of()));
        String emptyChecksum = hash(emptyLedger);
        Files.writeString(permit.journalFile(), json(Map.of("content", emptyLedger, "checksum", emptyChecksum)));
        Files.writeString(witness, json(Map.of("lockId", fabricatedId, "generation", 0, "checksum", emptyChecksum)));
        String request = hash("next");
        rejects("MODEL_CONTINUATION_CHILD", () -> journal.reserve(request, request, request));
        Files.write(permit.journalFile(), childAtIssuance);
        Files.write(witness, witnessAtIssuance);
        assertTrue(journal.reserve(request, request, request));
        journal.assertSendPermit(request, request);
        Files.write(witness, witnessAtIssuance);
        rejects("MODEL_JOURNAL_ROLLBACK", () -> journal.assertSendPermit(request, request));
        Files.delete(fixture.artifact("claim"));
        assertThrows(LiveApproval.Rejected.class, () -> journal.assertSendPermit(request, request));
        rejects("MODEL_CONTINUATION_STARTED", () -> fixture.plan().prepare());
    }

    @Test
    void progressAheadOrTornCannotBeHealedFromAnOlderLedger() throws Exception {
        var fixture = parent(folder, PORT, 1);
        var permit = fixture.plan().prepare();
        var session = fixture.plan().open();
        var journal = new ApprovalJournal(permit.journalFile(), session.loaded(), session);
        Path progress = fixture.artifact("progress");
        var raw = (tools.jackson.databind.node.ObjectNode) tree(Files.readString(progress));
        Files.writeString(progress, raw.put("generation", 1).toString());
        String request = hash("blocked by progress");
        rejects("MODEL_CONTINUATION_PROGRESS", () -> journal.reserve(request, request, request));
        rejects("MODEL_CONTINUATION_PROGRESS", () -> fixture.plan().accounting());
        Files.writeString(progress, "{");
        assertThrows(LiveApproval.Rejected.class, () -> journal.reserve(request, request, request));
        assertEquals("{", Files.readString(progress));
    }

    @Test
    void ordinaryBootstrapRejectsSuccessorAndParentRootAndReceiptReuseAreBlocked() throws Exception {
        var fixture = parent(folder, PORT, 1);
        var permit = fixture.plan().prepare();
        rejects("MODEL_APPROVAL_SCOPE", () -> LiveApproval.load(permit.approvalFile(), permit.journalFile(),
                loopbackEndpoint(PORT), LiveApproval.LOOPBACK, null));
        var session = fixture.plan().open();
        var journal = new ApprovalJournal(permit.journalFile(), session.loaded(), session);
        String key = hash("next");
        rejects("MODEL_ROOT_ALREADY_DISPATCHED", () -> journal.reserve(key, key, hash("parent-root0")));
        assertTrue(journal.reserve(key, key, key));
        var usage = new ResponsesHttp.Usage(183, 38, 0, 0, 0, 38);
        rejects("MODEL_RECEIPT_CONFLICT", () -> journal.stage(key, key,
                receipt(session, hash("parent-proof0"), hash("new-call"), usage)));
        rejects("MODEL_RECEIPT_CONFLICT", () -> journal.stage(key, key,
                receipt(session, hash("new-proof"), hash("parent-call0"), usage)));
        String second = hash("next2");
        rejects("MODEL_APPROVAL_UNKNOWN", () -> journal.reserve(second, second, second));
        Files.writeString(folder.resolve("approval-status.json"), "{}");
        rejects("MODEL_CONTINUATION_PARENT_EVIDENCE", () -> journal.assertSendPermit(key, key));
    }

    @Test
    void measuredParentAndChildBudgetsAddAndTheNinthReserveIsRejected() throws Exception {
        var fixture = parent(folder, PORT, 1);
        var permit = fixture.plan().prepare();
        var session = fixture.plan().open();
        var journal = new ApprovalJournal(permit.journalFile(), session.loaded(), session);
        var usage = new ResponsesHttp.Usage(100, 20, 0, 0, 0, 29);
        for (int i = 0; i < 8; i++) {
            String key = hash("next" + i);
            assertTrue(journal.reserve(key, key, key));
            journal.assertSendPermit(key, key);
            var receipt = receipt(session, hash("new-proof" + i), hash("new-call" + i), usage);
            journal.stage(key, key, receipt);
            journal.settle(key, key, receipt, usage.actual());
        }
        assertEquals(new Budget(8, 800, 160, 232), session.totals().childActual());
        assertEquals(new Budget(24, 3_728, 760, 832), session.totals().totalActual());
        assertEquals(Budget.of(ModelBudget.ZERO), session.totals().held());
        String ninth = hash("ninth");
        rejects("MODEL_APPROVAL_BUDGET", () -> journal.reserve(ninth, ninth, ninth));
        assertEquals(fixture.pin().evidence(), evidence(folder));
    }

    @Test
    void ownerEpochAndExpiredSpecRejectBeforeCreatingAnyChildFiles() throws Exception {
        var fixture = parent(folder, PORT, 1);
        ContinuationSpec base = fixture.spec();
        Instant past = Instant.now().minusSeconds(1);
        rejects("MODEL_CONTINUATION_EXPIRED", () -> fixture.plan(new ContinuationSpec(base.runId(), base.issuanceId(),
                1, 0, past, past, base.fixtureHash(), base.allowedCases(), base.frozenSpecSha256(),
                base.executionEvidenceSha256())).prepare());
        rejects("MODEL_CONTINUATION_SCOPE", () -> fixture.plan(new ContinuationSpec(base.runId(), base.issuanceId(),
                1, 1, base.expiresAt(), base.priceExpiresAt(), base.fixtureHash(), base.allowedCases(),
                base.frozenSpecSha256(), base.executionEvidenceSha256())).prepare());
        assertFalse(Files.exists(fixture.artifact("approval.json")));
    }

    @Test
    void everyBoundEvidenceFileIsCheckedBeforeIssuanceAndGateIsRecheckedBeforeStart() throws Exception {
        var fixture = parent(folder, PORT, 1);
        for (String name : List.of("execution-evidence.json", "continuation-spec.json", "evaluation-gate.json", "consent.json",
                "source.sha256", "independent-review.json", "price-evidence.json")) {
            Path file = fixture.execution(name);
            String original = Files.readString(file);
            Files.writeString(file, original + "\n");
            rejects("MODEL_CONTINUATION_EVIDENCE", () -> fixture.plan().prepare());
            assertFalse(Files.exists(fixture.artifact("claim")));
            Files.writeString(file, original);
        }
        fixture.plan().prepare();
        Files.writeString(fixture.execution("evaluation-gate.json"), "{\"status\":\"BLOCKED\"}");
        rejects("MODEL_CONTINUATION_EVIDENCE", () -> fixture.plan().open());
        assertFalse(Files.exists(fixture.artifact("started")));
    }

    @Test
    void unchangedSourceManifestCannotAuthorizeChangedBinaryOrSymlinkAtIssuance() throws Exception {
        var fixture = parent(folder, PORT, 1);
        Path source = fixture.execution(SOURCE_FILE);
        byte[] original = Files.readAllBytes(source);
        String manifest = Files.readString(fixture.execution("source.sha256"));
        Files.write(source, new byte[]{(byte) 0xFF, 0x00, 0x02});
        rejects("MODEL_CONTINUATION_EVIDENCE", () -> fixture.plan().prepare());
        assertFalse(Files.exists(fixture.artifact("claim")));

        Path outside = Files.write(folder.resolve("same-bytes.jar"), original);
        Files.delete(source);
        Files.createSymbolicLink(source, outside);
        rejects("MODEL_CONTINUATION_EVIDENCE", () -> fixture.plan().prepare());

        Files.delete(source);
        Path wrapper = source.getParent();
        Path outsideDirectory = Files.createDirectory(folder.resolve("outside-wrapper"));
        Files.write(outsideDirectory.resolve(source.getFileName()), original);
        Files.delete(wrapper);
        Files.createSymbolicLink(wrapper, outsideDirectory);
        rejects("MODEL_CONTINUATION_EVIDENCE", () -> fixture.plan().prepare());
        assertFalse(Files.exists(fixture.artifact("claim")));
        assertEquals(manifest, Files.readString(fixture.execution("source.sha256")));
    }

    @Test
    void allFourParentBudgetDimensionsIncludeTheReservationAndRejectOneOver() {
        var approval = LiveApproval.create(UUID.randomUUID().toString(), null, loopbackEndpoint(PORT),
                LiveApproval.LOOPBACK, folder.resolve("budget.json"), 1, 0, Instant.now(), Instant.now().plusSeconds(1),
                hash("fixture"), Map.of("parent", GOAL), java.util.Set.of(ResponsesHttp.MODEL),
                24, 22_128_000, 12_288, 500_000);
        var parent = new LiveContinuation.ParentState(approval, null, USED);
        ModelBudget next = ResponsesHttp.UPPER;
        ModelBudget exact = approval.cap().minus(USED).minus(next);
        parent.requireBudget(exact, next);
        for (ModelBudget unit : List.of(new ModelBudget(1, 0, 0, 0), new ModelBudget(0, 1, 0, 0),
                new ModelBudget(0, 0, 1, 0), new ModelBudget(0, 0, 0, 1))) {
            parent.requireBudget(exact.minus(unit), next);
            rejects("MODEL_APPROVAL_BUDGET", () -> parent.requireBudget(exact.plus(unit), next));
        }
    }

    private static ModelLedger.LiveEvidence receipt(LiveContinuation.Session session, String proof, String call,
                                                    ResponsesHttp.Usage usage) {
        return new ModelLedger.LiveEvidence(session.loaded().digest(), proof, List.of(call), hash("arguments"),
                ResponsesHttp.MODEL, ResponsesHttp.TIER, usage);
    }

    static ParentFixture parent(Path directory, int port, long owner) throws Exception {
        return parent(directory, port, owner, "settled", 180);
    }

    static ParentFixture parent(Path directory, int port, long owner, long validSeconds) throws Exception {
        return parent(directory, port, owner, "settled", validSeconds);
    }

    private static ParentFixture parent(Path directory, int port, long owner, String variant, long validSeconds) throws Exception {
        Path approvalPath = directory.resolve("live-approval.json");
        Path journal = directory.resolve("live-journal.json");
        Path witness = directory.resolve("live-journal.json.lock");
        String endpoint = loopbackEndpoint(port);
        Instant expiry = Instant.now().minusSeconds(2);
        String approvalId = UUID.randomUUID().toString();
        String fixtureHash = hash("parent-fixture");
        var approval = LiveApproval.create(approvalId, null, endpoint, LiveApproval.LOOPBACK, journal, owner, 0,
                expiry, expiry, fixtureHash, Map.of("parent", GOAL), java.util.Set.of(ResponsesHttp.MODEL),
                24, 22_128_000, 12_288, 500_000);
        String approvalDigest = ApprovalJournal.initialize(approvalPath, journal, approval);
        var entries = new TreeMap<String, ApprovalJournal.Entry>();
        for (int i = 0; i < 16; i++) {
            long cost = i < 8 ? 38 : 37;
            ModelBudget actual = new ModelBudget(1, 183, cost, cost);
            if (i == 0 && "unknown".equals(variant)) actual = null;
            if (i == 0 && "debt".equals(variant)) actual = ResponsesHttp.UPPER.plus(new ModelBudget(0, 0, 0, 1));
            entries.put(hash("parent-case" + i), new ApprovalJournal.Entry(hash("parent-fp" + i),
                    hash("parent-root" + i), ResponsesHttp.UPPER, actual, hash("parent-proof" + i),
                    List.of(hash("parent-call" + i)), hash("parent-receipt" + i), hash("parent-usage" + i)));
        }
        String lockId = UUID.randomUUID().toString();
        String content = json(new ApprovalJournal.State(approvalDigest, LiveApproval.journalScope(LiveApproval.LOOPBACK,
                endpoint, journal), lockId, 48, entries));
        Files.writeString(journal, json(Map.of("content", content, "checksum", hash(content))));
        Files.writeString(witness, json(Map.of("lockId", lockId, "generation", 48, "checksum", hash(content))));
        Files.writeString(directory.resolve("evaluation-identity.json"), json(Map.ofEntries(
                Map.entry("approvalId", approvalId), Map.entry("approvalFile", approvalPath.toString()),
                Map.entry("journalFile", journal.toString()), Map.entry("approvalSha256", approvalDigest),
                Map.entry("fixtureSha256", fixtureHash), Map.entry("prepared", true), Map.entry("remoteRunStarted", true),
                Map.entry("remoteRunExit", 0), Map.entry("expiresAt", expiry.toString()), Map.entry("priceExpiresAt", expiry.toString()))));
        Files.writeString(directory.resolve("evaluation-gate.json"), json(Map.of("status", "BLOCKED",
                "additionalPaidRequestsAllowed", false, "fixtureSha256", fixtureHash, "maxCalls", 24, "maxMicros", 500_000)));
        Files.writeString(directory.resolve("approval-status.json"), json(Map.of("approved", true, "productionApproved", false,
                "endpoint", endpoint, "maxCalls", 24, "maxMicros", 500_000, "realApiPostsObserved", 16,
                "heldMicros", 0, "debtMicros", 0)));
        Instant deadline = Instant.now().plusSeconds(validSeconds);
        var goals = new TreeMap<String, Goal>();
        for (int i = 0; i < 8; i++) {
            goals.put("child" + i, new Goal(NEXT.source(), NEXT.from().minusDays(i), NEXT.to().minusDays(i)));
        }
        var spec = executionSpec(directory, approval, deadline, goals);
        return new ParentFixture(directory, port, new LiveContinuation.Pin(approvalId, null, evidence(directory)), spec);
    }

    @Test
    void evenAConsistentFixturePinCannotAuthorizeUnknownOrDebtInTheParent() throws Exception {
        for (String variant : List.of("unknown", "debt")) {
            var fixture = parent(Files.createDirectory(folder.resolve(variant)), PORT, 1, variant, 180);
            rejects("MODEL_CONTINUATION_PARENT_UNSETTLED", () -> fixture.plan().prepare());
            assertFalse(Files.exists(fixture.artifact("claim")));
        }
    }

    private static Map<String, String> evidence(Path directory) throws Exception {
        var hashes = new TreeMap<String, String>();
        for (String name : List.of("live-approval.json", "live-journal.json", "live-journal.json.lock",
                "evaluation-identity.json", "evaluation-gate.json", "approval-status.json")) {
            hashes.put(name, hash(Files.readString(directory.resolve(name))));
        }
        return hashes;
    }

    private static ContinuationSpec executionSpec(Path directory, LiveApproval parent, Instant deadline,
                                                   Map<String, Goal> goals) throws Exception {
        Path execution = Files.createDirectory(directory.resolve("execution"));
        UUID run = UUID.randomUUID();
        UUID issuance = UUID.randomUUID();
        String childFixture = hash("child-fixture");
        var cap = Budget.of(parent.cap());
        // Invalid UTF-8 ensures this fixture can only be verified by hashing the original bytes.
        byte[] sourceBytes = {(byte) 0xFF, 0x00, 0x01};
        Path source = execution.resolve(SOURCE_FILE);
        Files.createDirectories(source.getParent());
        Files.write(source, sourceBytes);
        String sourceDigest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(sourceBytes));
        var files = Map.of(
                "specSha256", Files.writeString(execution.resolve("continuation-spec.json"), json(Map.ofEntries(
                        Map.entry("schemaVersion", 1), Map.entry("scope", LiveContinuationEvidence.SCOPE),
                        Map.entry("runId", run.toString()), Map.entry("issuanceId", issuance.toString()),
                        Map.entry("ownerId", parent.ownerId()), Map.entry("epoch", parent.epoch()),
                        Map.entry("expiresAt", deadline.toString()), Map.entry("priceExpiresAt", deadline.toString()),
                        Map.entry("fixtureSha256", childFixture), Map.entry("parentFixtureSha256", parent.fixtureHash()),
                        Map.entry("endpoint", parent.endpoint()), Map.entry("model", ResponsesHttp.MODEL),
                        Map.entry("serviceTier", ResponsesHttp.TIER), Map.entry("outputCap", ResponsesHttp.MAX_OUTPUT),
                        Map.entry("cumulativeCap", cap), Map.entry("childCap", CHILD_CAP)))),
                "consentSha256", Files.writeString(execution.resolve("consent.json"), json(Map.of("approved", true,
                        "productionApproved", false, "scope", LiveContinuationEvidence.SCOPE, "cumulativeCap", cap))),
                "priceEvidenceSha256", Files.writeString(execution.resolve("price-evidence.json"), json(Map.of(
                        "model", ResponsesHttp.MODEL, "serviceTier", ResponsesHttp.TIER, "knownModelPriceVersion", parent.priceVersion()))),
                "sourceManifestSha256", Files.writeString(execution.resolve("source.sha256"), sourceDigest + "  " + SOURCE_FILE + "\n"),
                "reviewSha256", Files.writeString(execution.resolve("independent-review.json"), "{\"status\":\"PASS\"}"));
        var bundle = new TreeMap<String, String>();
        for (var entry : files.entrySet()) bundle.put(entry.getKey(), hash(Files.readString(entry.getValue())));
        var gate = new TreeMap<String, String>(bundle);
        gate.put("status", "PASS");
        gate.put("reviewFile", "independent-review.json");
        String gateText = json(gate);
        Files.writeString(execution.resolve("evaluation-gate.json"), gateText);
        bundle.put("gateSha256", hash(gateText));
        String bundleText = json(bundle);
        Files.writeString(execution.resolve("execution-evidence.json"), bundleText);
        return new ContinuationSpec(run, issuance, parent.ownerId(), parent.epoch(), deadline, deadline,
                childFixture, goals, bundle.get("specSha256"), hash(bundleText));
    }

    record ParentFixture(Path directory, int port, LiveContinuation.Pin pin, ContinuationSpec spec) {
        LiveContinuation plan() { return plan(spec); }

        LiveContinuation plan(ContinuationSpec frozen) {
            return LiveContinuation.loopbackFixture(new ContinuationParent(directory.resolve("live-journal.json")),
                    frozen, pin, port);
        }

        Path artifact(String suffix) { return directory.resolve("live-journal.json.continuation-" + suffix); }

        Path execution(String file) { return directory.resolve("execution").resolve(file); }
    }

    private static void rejects(String code, Runnable action) {
        assertEquals(code, assertThrows(LiveApproval.Rejected.class, action::run).getMessage());
    }

    private static List<Integer> race(ParentFixture fixture, String operation) throws Exception {
        var workerSpec = new WorkerSpec(fixture.port(), fixture.pin(), fixture.spec().runId().toString(),
                fixture.spec().issuanceId().toString(), fixture.spec().expiresAt().toString(), fixture.spec().fixtureHash(),
                fixture.spec().frozenSpecSha256(), fixture.spec().executionEvidenceSha256(), fixture.spec().allowedCases().entrySet().stream()
                        .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, item -> LiveApproval.ApprovedGoal.of(item.getValue()))));
        Path specFile = fixture.directory().resolve("race-spec.json");
        Files.writeString(specFile, json(workerSpec));
        Path barrier = fixture.directory().resolve(operation + "-barrier");
        Process first = startWorker(specFile, barrier, operation, "first");
        Process second = startWorker(specFile, barrier, operation, "second");
        try {
            Files.createFile(barrier);
            assertTrue(first.waitFor(20, TimeUnit.SECONDS));
            assertTrue(second.waitFor(20, TimeUnit.SECONDS));
            return java.util.stream.IntStream.of(first.exitValue(), second.exitValue()).sorted().boxed().toList();
        } finally {
            for (Process process : List.of(first, second)) {
                if (process.isAlive()) process.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
            }
        }
    }

    private static Process startWorker(Path spec, Path barrier, String operation, String id) throws Exception {
        var classpath = new LinkedHashSet<>(List.of(System.getProperty("java.class.path")
                .split(Pattern.quote(File.pathSeparator))));
        for (ClassLoader loader = AxLiveContinuationTest.class.getClassLoader(); loader != null; loader = loader.getParent()) {
            if (loader instanceof URLClassLoader urls) {
                for (var url : urls.getURLs()) {
                    if ("file".equals(url.getProtocol())) classpath.add(Path.of(url.toURI()).toString());
                }
            }
        }
        return new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", String.join(File.pathSeparator, classpath), Worker.class.getName(), spec.toString(),
                barrier.toString(), operation)
                .redirectErrorStream(true).redirectOutput(spec.resolveSibling(operation + "-" + id + ".log").toFile()).start();
    }

    private record WorkerSpec(int port, LiveContinuation.Pin pin, String run, String issuance, String expiry, String fixture,
                              String spec, String executionEvidence, Map<String, LiveApproval.ApprovedGoal> cases) {}

    public static final class Worker {
        public static void main(String[] args) throws Exception {
            Path file = Path.of(args[0]);
            Path barrier = Path.of(args[1]);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!Files.exists(barrier) && System.nanoTime() < deadline) Thread.sleep(10);
            if (!Files.exists(barrier)) System.exit(32);
            if ("lock".equals(args[2])) {
                try (var channel = FileChannel.open(file.getParent().resolve("live-journal.json.lock"), WRITE);
                     var lock = channel.tryLock()) {
                    if (lock == null) System.exit(13);
                }
                return;
            }
            var input = decode(Files.readString(file), WorkerSpec.class);
            var goals = new TreeMap<String, Goal>();
            input.cases().forEach((id, goal) -> goals.put(id, goal.goal()));
            Instant expiry = Instant.parse(input.expiry());
            var spec = new ContinuationSpec(UUID.fromString(input.run()), UUID.fromString(input.issuance()), 1, 0,
                    expiry, expiry, input.fixture(), goals, input.spec(), input.executionEvidence());
            var fixture = new ParentFixture(file.getParent(), input.port(), input.pin(), spec);
            try {
                if ("prepare".equals(args[2])) System.exit(fixture.plan().prepare().alreadyIssued() ? 11 : 0);
                fixture.plan().open();
                Runtime.getRuntime().halt(87);
            } catch (LiveApproval.Rejected refused) {
                System.err.println(refused.getMessage());
                System.exit("MODEL_CONTINUATION_STARTED".equals(refused.getMessage()) ? 12 : 31);
            }
        }
    }
}
