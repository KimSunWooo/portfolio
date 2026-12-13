package com.project.backend_api.ax.model;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;

import static com.project.backend_api.ax.model.LiveApproval.require;
import static com.project.backend_api.ax.model.LiveSalesEvaluation.isHash;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.nio.file.StandardOpenOption.*;

final class ApprovalJournal {
    private static final int MAX_FILE_BYTES = 262_144;
    private static final Object JVM_LOCK = new Object();

    private final Path journal;
    private final Path lock;
    private final LiveApproval.Loaded approved;
    private final String scope;
    private final String expectedDigest;
    private final LiveContinuation.Session continuation;

    ApprovalJournal(Path journal, LiveApproval.Loaded approved) {
        this(journal, approved, null);
    }

    ApprovalJournal(Path journal, LiveApproval.Loaded approved, LiveContinuation.Session continuation) {
        this(journal, approved, approved.approval().mode(), approved.approval().endpoint(), approved.digest(), continuation);
        require((approved.approval().continuation() == null) == (continuation == null), "MODEL_CONTINUATION_PERMIT");
    }

    static ApprovalJournal accounting(Path journal, String mode, String endpoint, String expectedDigest) {
        require(LiveApproval.LOOPBACK.equals(mode) || isHash(expectedDigest), "MODEL_APPROVAL_DIGEST");
        return new ApprovalJournal(journal, null, mode, endpoint, expectedDigest, null);
    }

    private ApprovalJournal(Path journal, LiveApproval.Loaded approved, String mode, String endpoint,
                            String expectedDigest, LiveContinuation.Session continuation) {
        this.journal = path(journal);
        this.lock = lockPath(this.journal);
        this.approved = approved;
        this.expectedDigest = expectedDigest;
        this.scope = LiveApproval.journalScope(mode, endpoint, this.journal);
        this.continuation = continuation;
    }

    record Entry(String fingerprint, String rootHash, ModelBudget reserved, ModelBudget actual, String proof,
                 List<String> calls, String receiptBinding, String usageBinding) {
        Entry {
            require(isHash(fingerprint) && isHash(rootHash) && reserved != null && reserved.equals(ResponsesHttp.UPPER)
                    && calls != null && calls.stream().allMatch(LiveSalesEvaluation::isHash)
                    && new HashSet<>(calls).size() == calls.size() && (proof == null || isHash(proof))
                    && ((proof == null && receiptBinding == null && calls.isEmpty() && usageBinding == null)
                        || (proof != null && isHash(receiptBinding)))
                    && (usageBinding == null || isHash(usageBinding))
                    && (actual == null || (ModelBudget.ZERO.equals(actual) && proof == null)
                        || (usageBinding != null && actual.calls() == 1)), "MODEL_JOURNAL_CONTENT");
            calls = List.copyOf(calls);
        }
    }

    record State(String approvalDigest, String scope, String lockId, long generation, Map<String, Entry> entries) {}
    private record FileRecord(String content, String checksum) {}
    private record Witness(String lockId, long generation, String checksum) {}
    private record LockedState(FileChannel channel, Snapshot snapshot) {
        State state() { return snapshot.state(); }
    }
    record Snapshot(State state, String checksum, String witnessSha256) {}

    static String initialize(Path approvalFile, Path journalFile, LiveApproval approval) {
        require(approval.continuation() == null, "MODEL_CONTINUATION_PERMIT");
        Path journal = path(journalFile);
        Path lock = lockPath(journal);
        Path manifest = path(approvalFile);
        if (manifest.equals(journal) || manifest.equals(lock)) throw new LiveApproval.Rejected("MODEL_APPROVAL_PATH");
        synchronized (JVM_LOCK) {
            try {
                require(Files.notExists(journal, NOFOLLOW_LINKS) && Files.notExists(manifest, NOFOLLOW_LINKS),
                        "MODEL_JOURNAL_EXISTS");
                String manifestData = json(approval);
                String digest = hash(manifestData);
                String lockId = UUID.randomUUID().toString();
                try (var channel = FileChannel.open(lock, CREATE_NEW, READ, WRITE, NOFOLLOW_LINKS);
                     var ignored = channel.lock()) {
                    syncDirectory(lock.getParent());
                    save(journal, channel, new State(digest,
                            LiveApproval.journalScope(approval.mode(), approval.endpoint(), journal), lockId, 0, Map.of()), null);
                    atomicWrite(manifest, manifestData);
                }
                return digest;
            } catch (IOException failure) {
                throw new LiveApproval.Rejected("MODEL_JOURNAL_INIT");
            }
        }
    }

    static Snapshot initializeContinuation(Path manifest, Path journal, LiveApproval approval) {
        require(approval.continuation() != null, "MODEL_CONTINUATION_PERMIT");
        String manifestData = json(approval);
        State state = new State(hash(manifestData), LiveApproval.journalScope(approval.mode(), approval.endpoint(), journal),
                UUID.randomUUID().toString(), 0, Map.of());
        String content = json(state);
        String checksum = hash(content);
        exclusiveWrite(manifest, manifestData);
        exclusiveWrite(journal, json(new FileRecord(content, checksum)));
        String witness = json(new Witness(state.lockId(), 0, checksum));
        exclusiveWrite(lockPath(journal), witness);
        return new Snapshot(state, checksum, hash(witness));
    }

    <T> T inspect(Function<Snapshot, T> work) {
        return locked(locked -> work.apply(locked.snapshot()));
    }

    String approvalDigest() {
        return verified((locked, parent) -> locked.state().approvalDigest());
    }

    Entry prior(String key, String fingerprint) {
        return verified((locked, parent) -> {
            State state = locked.state();
            Entry entry = state.entries().get(key);
            require(entry == null || entry.fingerprint().equals(fingerprint), "MODEL_CASE_CONFLICT");
            return entry;
        });
    }

    boolean reserve(String key, String fingerprint, String rootHash) {
        return withDispatchPermit((locked, parent) -> {
            State state = locked.state();
            Entry existing = state.entries().get(key);
            if (existing != null) {
                require(existing.fingerprint().equals(fingerprint), "MODEL_CASE_CONFLICT");
                return false;
            }
            require(approved != null, "MODEL_ACCOUNTING_ONLY");
            requireReservation(state, parent, rootHash);
            put(locked, key, new Entry(fingerprint, rootHash, ResponsesHttp.UPPER, null, null, List.of(), null, null));
            return true;
        });
    }

    void assertContinuationReady(String rootHash) {
        require(continuation != null, "MODEL_CONTINUATION_PERMIT");
        withDispatchPermit((locked, parent) -> {
            requireReservation(locked.state(), parent, rootHash);
            return null;
        });
    }

    private void requireReservation(State state, LiveContinuation.ParentState parent, String rootHash) {
        LiveApproval approval = approved.approval();
        require(Instant.now().toEpochMilli() < approval.expiresAt(), "MODEL_APPROVAL_SCOPE");
        require(state.entries().values().stream().noneMatch(entry -> entry.rootHash().equals(rootHash)),
                "MODEL_ROOT_ALREADY_DISPATCHED");
        ModelBudget exposure = settledExposure(state, null);
        require(approval.cap().remainingAfter(exposure).covers(ResponsesHttp.UPPER), "MODEL_APPROVAL_BUDGET");
        if (parent != null) {
            require(parent.snapshot().state().entries().values().stream().noneMatch(entry -> entry.rootHash().equals(rootHash)),
                    "MODEL_ROOT_ALREADY_DISPATCHED");
            parent.requireBudget(exposure, ResponsesHttp.UPPER);
        }
    }

    void assertSendPermit(String key, String fingerprint) {
        withDispatchPermit((locked, parent) -> {
            Entry entry = required(locked.state(), key, fingerprint);
            require(entry.proof() == null && entry.actual() == null, "MODEL_JOURNAL_SEND_PERMIT");
            if (parent != null) {
                require(parent.snapshot().state().entries().values().stream().noneMatch(other -> other.rootHash().equals(entry.rootHash())),
                        "MODEL_ROOT_ALREADY_DISPATCHED");
                ModelBudget exposure = settledExposure(locked.state(), key);
                require(approved.approval().cap().remainingAfter(exposure).covers(entry.reserved()), "MODEL_APPROVAL_BUDGET");
                parent.requireBudget(exposure, entry.reserved());
            }
            return null;
        });
    }

    private static ModelBudget settledExposure(State state, String permitKey) {
        ModelBudget exposure = ModelBudget.ZERO;
        for (var item : state.entries().entrySet()) {
            if (item.getKey().equals(permitKey)) continue;
            Entry entry = item.getValue();
            require(entry.actual() != null, "MODEL_APPROVAL_UNKNOWN");
            require(entry.reserved().covers(entry.actual()), "MODEL_APPROVAL_DEBT");
            exposure = exposure.plus(entry.actual());
        }
        return exposure;
    }

    void voidUnsent(String key, String fingerprint) {
        verified((locked, parent) -> {
            Entry entry = required(locked.state(), key, fingerprint);
            require(entry.proof() == null && (entry.actual() == null || ModelBudget.ZERO.equals(entry.actual())),
                    "MODEL_RECEIPT_CONFLICT");
            if (entry.actual() == null) {
                put(locked, key, new Entry(fingerprint, entry.rootHash(), entry.reserved(), ModelBudget.ZERO,
                        null, List.of(), null, null));
            }
            return null;
        });
    }

    void stage(String key, String fingerprint, ModelLedger.LiveEvidence evidence) {
        verified((locked, parent) -> {
            State state = locked.state();
            Entry current = required(state, key, fingerprint);
            String receipt = evidence.receiptBinding();
            String usage = evidence.usageBinding();
            require(approved != null && (continuation == null || continuation.dispatchEnabled())
                    && !ModelBudget.ZERO.equals(current.actual())
                    && state.approvalDigest().equals(evidence.approval()) && (current.proof() == null
                    || (current.proof().equals(evidence.proof()) && current.calls().equals(evidence.calls())
                        && current.receiptBinding().equals(receipt)
                        && (current.usageBinding() == null || current.usageBinding().equals(usage)))),
                    "MODEL_RECEIPT_CONFLICT");
            for (var entry : state.entries().entrySet()) {
                Entry other = entry.getValue();
                require(entry.getKey().equals(key) || (!evidence.proof().equals(other.proof())
                        && evidence.calls().stream().noneMatch(other.calls()::contains)), "MODEL_RECEIPT_CONFLICT");
            }
            if (parent != null) {
                for (Entry other : parent.snapshot().state().entries().values()) {
                    require(!evidence.proof().equals(other.proof()) && evidence.calls().stream().noneMatch(other.calls()::contains),
                            "MODEL_RECEIPT_CONFLICT");
                }
            }
            if (current.proof() == null || (current.usageBinding() == null && usage != null)) {
                put(locked, key, new Entry(fingerprint, current.rootHash(), current.reserved(), null,
                        evidence.proof(), evidence.calls(), receipt, usage));
            }
            return null;
        });
    }

    void settle(String key, String fingerprint, ModelLedger.LiveEvidence evidence, ModelBudget actual) {
        verified((locked, parent) -> {
            Entry current = required(locked.state(), key, fingerprint);
            require(locked.state().approvalDigest().equals(evidence.approval())
                    && evidence.proof().equals(current.proof()) && evidence.calls().equals(current.calls())
                    && evidence.receiptBinding().equals(current.receiptBinding())
                    && evidence.usageBinding() != null && evidence.usageBinding().equals(current.usageBinding())
                    && actual.equals(evidence.usage().actual())
                    && (current.actual() == null || current.actual().equals(actual)), "MODEL_RECEIPT_CONFLICT");
            if (current.actual() == null) {
                put(locked, key, new Entry(fingerprint, current.rootHash(), current.reserved(), actual,
                        current.proof(), current.calls(), current.receiptBinding(), current.usageBinding()));
            }
            return null;
        });
    }

    private static Entry required(State state, String key, String fingerprint) {
        Entry entry = state.entries().get(key);
        require(entry != null && fingerprint.equals(entry.fingerprint()), "MODEL_CASE_CONFLICT");
        return entry;
    }

    private void put(LockedState locked, String key, Entry entry) {
        State state = locked.state();
        var next = new TreeMap<>(state.entries());
        next.put(key, entry);
        try {
            save(journal, locked.channel(), new State(state.approvalDigest(), state.scope(), state.lockId(),
                    Math.incrementExact(state.generation()), next), continuation);
        } catch (IOException failure) {
            throw new LiveApproval.Rejected("MODEL_JOURNAL_WRITE");
        }
    }

    private <T> T locked(Function<LockedState, T> work) {
        synchronized (JVM_LOCK) {
            try (var channel = FileChannel.open(lock, READ, WRITE, NOFOLLOW_LINKS); var ignored = channel.lock()) {
                FileRecord record = parseFile(journal, FileRecord.class);
                require(record.content() != null && hash(record.content()).equals(record.checksum()),
                        "MODEL_JOURNAL_CHECKSUM");
                State state = decode(record.content(), State.class);
                String witnessText = readWitness(channel);
                Witness witness = decode(witnessText, Witness.class);
                require(witness != null && witness.lockId() != null && isHash(witness.checksum()), "MODEL_JOURNAL_WITNESS");
                require(witness.lockId().equals(state.lockId()) && witness.generation() == state.generation()
                        && record.checksum().equals(witness.checksum()), "MODEL_JOURNAL_ROLLBACK");
                require(isHash(state.approvalDigest())
                        && (expectedDigest == null || expectedDigest.equals(state.approvalDigest()))
                        && scope.equals(state.scope()) && state.generation() >= 0
                        && state.entries() != null && state.entries().size() <= 24
                        && state.entries().keySet().stream().allMatch(LiveSalesEvaluation::isHash),
                        "MODEL_JOURNAL_CONTENT");
                return work.apply(new LockedState(channel, new Snapshot(state, record.checksum(), hash(witnessText))));
            } catch (IOException | RuntimeException failure) {
                if (failure instanceof LiveApproval.Rejected rejected) throw rejected;
                throw new LiveApproval.Rejected("MODEL_JOURNAL_FILE");
            }
        }
    }

    private <T> T verified(BiFunction<LockedState, LiveContinuation.ParentState, T> work) {
        if (continuation == null) return locked(child -> work.apply(child, null));
        return continuation.withParent(parent -> locked(child -> {
            continuation.verify(parent, child.snapshot());
            return work.apply(child, parent);
        }));
    }

    private <T> T withDispatchPermit(BiFunction<LockedState, LiveContinuation.ParentState, T> work) {
        return verified((locked, parent) -> {
            if (continuation != null) continuation.requireExecutionEvidence(parent);
            return work.apply(locked, parent);
        });
    }

    private static String readWitness(FileChannel channel) throws IOException {
        require(channel.size() > 0 && channel.size() <= 512, "MODEL_JOURNAL_WITNESS");
        ByteBuffer bytes = ByteBuffer.allocate(Math.toIntExact(channel.size()));
        while (bytes.hasRemaining() && channel.read(bytes) >= 0) {}
        bytes.flip();
        return StandardCharsets.UTF_8.newDecoder().decode(bytes).toString();
    }

    private static void save(Path journal, FileChannel witnessFile, State state, LiveContinuation.Session continuation) throws IOException {
        String content = json(state);
        String checksum = hash(content);
        // Advance the independent successor record before either replaceable ledger file.
        if (continuation != null) continuation.advanceProgress(state, checksum);
        atomicWrite(journal, json(new FileRecord(content, checksum)));
        // A send permit is usable only after the independently held generation and digest are durable.
        witnessFile.position(0);
        witnessFile.truncate(0);
        write(witnessFile, json(new Witness(state.lockId(), state.generation(), checksum)));
        witnessFile.force(true);
    }

    private static <T> T parseFile(Path file, Class<T> type) throws IOException {
        return decode(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(readFile(file))).toString(), type);
    }

    static byte[] readFile(Path file) throws IOException {
        require(Files.isRegularFile(file, NOFOLLOW_LINKS), "MODEL_JOURNAL_FILE");
        try (InputStream input = Files.newInputStream(file, READ, NOFOLLOW_LINKS)) {
            byte[] data = input.readNBytes(MAX_FILE_BYTES + 1);
            require(data.length > 0 && data.length <= MAX_FILE_BYTES, "MODEL_JOURNAL_SIZE");
            return data;
        }
    }

    static String readText(Path file) {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(readFile(file))).toString();
        } catch (IOException failure) {
            throw new LiveApproval.Rejected("MODEL_CONTINUATION_FILE");
        }
    }

    static void exclusiveWrite(Path target, String content) {
        try (var channel = FileChannel.open(target, CREATE_NEW, WRITE, NOFOLLOW_LINKS)) {
            write(channel, content);
            channel.force(true);
            syncDirectory(target.getParent());
        } catch (IOException failure) {
            throw new LiveApproval.Rejected("MODEL_CONTINUATION_CREATE");
        }
    }

    static void atomicWrite(Path target, String text) throws IOException {
        Path temp = Files.createTempFile(target.getParent(), ".ax-model-", ".tmp");
        try {
            try (var channel = FileChannel.open(temp, WRITE, NOFOLLOW_LINKS)) {
                write(channel, text);
                channel.force(true);
            }
            Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING);
            syncDirectory(target.getParent());
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void write(FileChannel channel, String text) throws IOException {
        ByteBuffer bytes = StandardCharsets.UTF_8.encode(text);
        if (bytes.remaining() > MAX_FILE_BYTES) throw new IOException("MODEL_JOURNAL_SIZE");
        while (bytes.hasRemaining()) channel.write(bytes);
    }

    private static void syncDirectory(Path parent) throws IOException {
        try (var directory = FileChannel.open(parent, READ)) {
            directory.force(true);
        }
    }

    private static Path lockPath(Path journal) {
        return journal.resolveSibling(journal.getFileName() + ".lock");
    }

    static Path path(Path given) {
        try {
            Path candidate = given.toAbsolutePath().normalize();
            Path parent = candidate.getParent();
            require(parent != null && parent.equals(parent.toRealPath()) && !Files.isSymbolicLink(candidate),
                    "MODEL_APPROVAL_PATH");
            return candidate;
        } catch (IOException | RuntimeException failure) {
            throw new LiveApproval.Rejected("MODEL_APPROVAL_PATH");
        }
    }
}
