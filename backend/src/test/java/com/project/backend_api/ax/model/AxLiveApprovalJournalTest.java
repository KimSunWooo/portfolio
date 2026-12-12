package com.project.backend_api.ax.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static com.project.backend_api.ax.model.AxLiveResponsesContractTest.GOAL;
import static com.project.backend_api.ax.model.LiveApproval.LOOPBACK;
import static com.project.backend_api.ax.model.LiveSalesEvaluation.initializeLoopback;
import static com.project.backend_api.ax.model.LiveSalesEvaluation.loopbackEndpoint;
import static com.project.backend_api.ax.model.SalesModelProtocol.hash;
import static org.junit.jupiter.api.Assertions.*;

class AxLiveApprovalJournalTest {
    private static final String FIXTURE = hash("fixtures");
    private static final int PORT = 22345;
    private static final String PROOF = hash("proof");
    private static final String CALL = hash("call");
    @TempDir Path folder;

    @Test
    void capacityAndReceiptBindingsRemainAcrossJournalInstances() {
        var files = create(3, 500_000);
        ApprovalJournal initial = files.open();
        String one = hash("one");
        String two = hash("two");
        assertTrue(initial.reserve(one, one, one));
        var evidence = files.evidence(PROOF, List.of(CALL), new ResponsesHttp.Usage(100, 20, 0, 0, 0, 22));
        initial.stage(one, one, evidence);
        var actual = evidence.usage().actual();
        initial.settle(one, one, evidence, actual);
        initial.settle(one, one, evidence, actual);
        assertFalse(files.open().reserve(one, one, one));
        assertEquals(actual, files.open().prior(one, one).actual());
        rejects("MODEL_CASE_CONFLICT", () -> files.open().reserve(one, two, one));

        rejects("MODEL_ROOT_ALREADY_DISPATCHED", () -> files.open().reserve(two, two, one));
        assertTrue(files.open().reserve(two, two, two));
        rejects("MODEL_RECEIPT_CONFLICT", () -> files.open().stage(two, two, files.evidence(PROOF, List.of(hash("other-call")), null)));
        rejects("MODEL_RECEIPT_CONFLICT", () -> files.open().stage(two, two, files.evidence(hash("other-response"), List.of(CALL), null)));
        assertNull(files.open().prior(two, two).actual());
        rejects("MODEL_APPROVAL_UNKNOWN", () -> files.open().reserve(hash("three"), hash("three"), hash("three")));
    }

    @Test
    void budgetChecksRemainingCostBeforeReservingTheNextFullUpper() {
        var files = create(2, ResponsesHttp.UPPER.micros());
        ApprovalJournal journal = files.open();
        String one = hash("one");
        assertTrue(journal.reserve(one, one, one));
        var evidence = files.evidence(PROOF, List.of(CALL), new ResponsesHttp.Usage(1, 1, 0, 0, 0, 1));
        journal.stage(one, one, evidence);
        journal.settle(one, one, evidence, evidence.usage().actual());
        rejects("MODEL_APPROVAL_BUDGET", () -> files.open().reserve(hash("two"), hash("two"), hash("two")));
    }

    @Test
    void twoJvmsCompeteForFinalCallAndCrashLeavesTheWinningHold() throws Exception {
        var files = create(2, 500_000);
        String paid = hash("paid");
        assertTrue(files.open().reserve(paid, paid, paid));
        var evidence = files.evidence(PROOF, List.of(CALL), new ResponsesHttp.Usage(10, 10, 0, 0, 0, 8));
        files.open().stage(paid, paid, evidence);
        files.open().settle(paid, paid, evidence, evidence.usage().actual());
        Path barrier = folder.resolve("race-start");
        Process first = worker(files, "one", barrier, true);
        Process second = worker(files, "two", barrier, true);
        try {
            Files.createFile(barrier);
            assertTrue(first.waitFor(20, TimeUnit.SECONDS));
            assertTrue(second.waitFor(20, TimeUnit.SECONDS));
            assertEquals(List.of(10, 87), java.util.stream.IntStream.of(first.exitValue(), second.exitValue())
                    .sorted().boxed().toList());
            String winner = hash(first.exitValue() == 87 ? "one" : "two");
            ApprovalJournal.Entry held = files.open().prior(winner, winner);
            assertEquals(ResponsesHttp.UPPER, held.reserved());
            assertNull(held.actual());
            assertFalse(files.open().reserve(winner, winner, winner));
            rejects("MODEL_APPROVAL_UNKNOWN", () -> files.open().reserve(hash("third"), hash("third"), hash("third")));
        } finally {
            stop(first);
            stop(second);
        }
    }

    @Test
    void missingOrCorruptStateCannotInitializeOrSpend() throws Exception {
        var files = create(2, 500_000);
        Path lock = files.journal().resolveSibling("journal.json.lock");
        Files.writeString(files.journal(), "{\"content\":\"invalid\",\"checksum\":\"wrong\"}");
        rejects("MODEL_JOURNAL_CHECKSUM", () -> files.open().reserve(hash("one"), hash("one"), hash("one")));
        Files.delete(files.journal());
        rejects("MODEL_JOURNAL_FILE", () -> files.open().reserve(hash("one"), hash("one"), hash("one")));
        Files.delete(files.approval());
        assertTrue(Files.exists(lock));
        rejects("MODEL_JOURNAL_INIT", () -> initializeLoopback(files.approval(), files.journal(), PORT, 7, 0,
                Instant.now().plusSeconds(60), FIXTURE, Map.of("one", GOAL), 2, 500_000));
    }

    @Test
    void staleJournalAfterCrashCannotSpendInANewJvm() throws Exception {
        var files = create(2, 500_000);
        byte[] oldJournal = Files.readAllBytes(files.journal());
        Path barrier = Files.createFile(folder.resolve("start"));
        Process crash = worker(files, "crash", barrier, true);
        try {
            assertTrue(crash.waitFor(20, TimeUnit.SECONDS));
            assertEquals(87, crash.exitValue());
        } finally {
            stop(crash);
        }
        Files.write(files.journal(), oldJournal);
        rejects("MODEL_JOURNAL_ROLLBACK", () -> files.open().reserve(hash("other"), hash("other"), hash("other")));
        Process fresh = worker(files, "fresh", barrier, false);
        try {
            assertTrue(fresh.waitFor(20, TimeUnit.SECONDS));
            assertEquals(12, fresh.exitValue());
        } finally {
            stop(fresh);
        }
    }

    @Test
    void absentWitnessAndAStagedGenerationWithoutItsWitnessFailClosed() throws Exception {
        var files = create(2, 500_000);
        Path lock = files.journal().resolveSibling("journal.json.lock");
        byte[] oldWitness = Files.readAllBytes(lock);
        String one = hash("one");
        assertTrue(files.open().reserve(one, one, one));
        Files.write(lock, oldWitness);
        rejects("MODEL_JOURNAL_ROLLBACK", () -> files.open().prior(one, one));
        Files.write(lock, new byte[0]);
        rejects("MODEL_JOURNAL_WITNESS", () -> files.open().prior(one, one));
        Files.delete(lock);
        rejects("MODEL_JOURNAL_FILE", () -> files.open().prior(one, one));
    }

    private static void stop(Process process) throws InterruptedException {
        if (process.isAlive()) {
            process.destroyForcibly();
            assertTrue(process.waitFor(10, TimeUnit.SECONDS));
        }
    }

    private Fileset create(int maxCalls, long maxMicros) {
        var files = new Fileset(folder.resolve("approval.json"), folder.resolve("journal.json"));
        initializeLoopback(files.approval(), files.journal(), PORT, 7, 0, Instant.now().plusSeconds(300), FIXTURE,
                Map.of("one", GOAL, "two", GOAL, "third", GOAL), maxCalls, maxMicros);
        return files;
    }

    private record Fileset(Path approval, Path journal) {
        ApprovalJournal open() {
            return new ApprovalJournal(journal, load());
        }

        private LiveApproval.Loaded load() {
            return LiveApproval.load(approval, journal, loopbackEndpoint(PORT), LOOPBACK, null);
        }

        ModelLedger.LiveEvidence evidence(String proof, List<String> calls, ResponsesHttp.Usage usage) {
            return new ModelLedger.LiveEvidence(load().digest(), proof, calls, hash("arguments"),
                    ResponsesHttp.MODEL, ResponsesHttp.TIER, usage);
        }
    }

    private static void rejects(String code, Runnable action) {
        assertEquals(code, assertThrows(LiveApproval.Rejected.class, action::run).getMessage());
    }

    private static Process worker(Fileset files, String id, Path barrier, boolean crash) throws Exception {
        var classpath = new LinkedHashSet<>(List.of(System.getProperty("java.class.path")
                .split(Pattern.quote(File.pathSeparator))));
        for (ClassLoader loader = AxLiveApprovalJournalTest.class.getClassLoader(); loader != null;
             loader = loader.getParent()) {
            if (loader instanceof URLClassLoader urls) {
                for (var url : urls.getURLs()) {
                    if ("file".equals(url.getProtocol())) classpath.add(Path.of(url.toURI()).toString());
                }
            }
        }
        return new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", String.join(File.pathSeparator, classpath), JournalWorker.class.getName(), files.approval().toString(),
                files.journal().toString(), id, barrier.toString(), Boolean.toString(crash))
                .redirectErrorStream(true).redirectOutput(files.journal().resolveSibling(id + ".log").toFile()).start();
    }

    public static final class JournalWorker {
        public static void main(String[] args) throws InterruptedException {
            Path barrier = Path.of(args[3]);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (!Files.exists(barrier) && System.nanoTime() < deadline) Thread.sleep(10);
            if (!Files.exists(barrier)) System.exit(32);
            var files = new Fileset(Path.of(args[0]), Path.of(args[1]));
            try {
                String key = hash(args[2]);
                if (!files.open().reserve(key, key, key)) System.exit(11);
                if (Boolean.parseBoolean(args[4])) Runtime.getRuntime().halt(87);
            } catch (LiveApproval.Rejected refused) {
                System.exit(switch (refused.getMessage()) {
                    case "MODEL_APPROVAL_UNKNOWN" -> 10;
                    case "MODEL_JOURNAL_ROLLBACK" -> 12;
                    default -> 31;
                });
            }
        }
    }
}
