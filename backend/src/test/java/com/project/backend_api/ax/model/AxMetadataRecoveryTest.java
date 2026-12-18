package com.project.backend_api.ax.model;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static com.project.backend_api.ax.model.AxMetadataRecoveryEvidence.*;
import static com.project.backend_api.ax.model.LiveSalesEvaluation.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;
import static org.junit.jupiter.api.Assertions.*;

public class AxMetadataRecoveryTest {
    static final Path ROOT = Path.of("..").toAbsolutePath().normalize();
    private static final String FIXTURE = "071e18fb544b1eb3afe3f99c4211df6dc5d84359562bbb8946ac342d629e13a1";
    @TempDir Path directory;

    @Test
    void independentProcessesConsumeIssuanceAndStartOnce() throws Exception {
        var fixture = new Fixture(directory, 9999);
        assertEquals(List.of(0, 31), race(fixture, "prepare"));
        var copied = new Fixture(Files.createDirectory(directory.resolve("copied")), 9999);
        Files.copy(directory.resolve("local-child.recovery-claim"), copied.directory.resolve("local-child.recovery-claim"));
        assertThrows(LiveApproval.Rejected.class, () -> copied.recovery().prepare());
        assertEquals(List.of(0, 31), race(fixture, "start"));
        assertEquals(0, tree(Files.readString(directory.resolve("recovery-issuance.json"))).path("generation").asInt(-1));
        assertTrue(Files.isRegularFile(directory.resolve("progress/initial.json")));

        // A copied or deleted marker cannot authorize an alternate issuance or replay a start.
        Files.delete(directory.resolve("local-child.recovery-started"));
        assertThrows(LiveApproval.Rejected.class, () -> fixture.recovery().start(new DriverManagerDataSource(), NO_READ, () -> "fixture"));
        Files.delete(directory.resolve("local-child.recovery-claim"));
        assertThrows(LiveApproval.Rejected.class, () -> fixture.recovery().prepare());
        fixture.assertAncestorsUnchanged();
    }

    @Test
    void signedButMisstatedExposureOrCapInAnyDimensionFailsClosed() throws IOException {
        var badExposure = List.of(new ModelBudget(16, 924_928, 1_112, 231_484), new ModelBudget(17, 924_927, 1_112, 231_484),
                new ModelBudget(17, 924_928, 1_111, 231_484), new ModelBudget(17, 924_928, 1_112, 231_483));
        var badCaps = List.of(new ModelBudget(8, 6_454_000, 3_584, 268_516), new ModelBudget(7, 6_454_001, 3_584, 268_516),
                new ModelBudget(7, 6_454_000, 3_585, 268_516), new ModelBudget(7, 6_454_000, 3_584, 268_517));
        for (int i = 0; i < 4; i++) {
            var exposure = new Fixture(Files.createDirectory(directory.resolve("exposure-" + i)), 9999,
                    Instant.now().plusSeconds(300), badExposure.get(i), CAP);
            var cap = new Fixture(Files.createDirectory(directory.resolve("cap-" + i)), 9999,
                    Instant.now().plusSeconds(300), EXPOSURE, badCaps.get(i));
            assertThrows(RuntimeException.class, exposure::recovery);
            assertThrows(RuntimeException.class, cap::recovery);
        }
    }

    @Test
    void exactPriceMultipliersRejectRoundedOrNonNumericEvidence() throws IOException {
        var fixture = new Fixture(Files.createDirectory(directory.resolve("exponent")), 9999, Instant.now().plusSeconds(300),
                EXPOSURE, CAP, new RawDecimal("1.5e0"));
        assertNotNull(fixture.recovery());
        var invalid = List.of(new BigDecimal("1.5000000000000001"), new BigDecimal("1.4999999999999999"), "1.5");
        for (int i = 0; i < invalid.size(); i++) {
            var altered = new Fixture(Files.createDirectory(directory.resolve("price-" + i)), 9999,
                    Instant.now().plusSeconds(300), EXPOSURE, CAP, invalid.get(i));
            assertThrows(RuntimeException.class, altered::recovery);
            assertFalse(Files.exists(altered.directory.resolve("local-child.recovery-claim")));
        }
    }

    @Test
    void migrationSourceFenceRejectsAddedOrReplacedFixtureInputs() throws IOException {
        var hashes = new LinkedHashMap<String, String>();
        for (String name : migrationPaths()) {
            Path copy = directory.resolve(name);
            Files.createDirectories(copy.getParent());
            Files.copy(ROOT.resolve(name), copy);
            hashes.put(name, fileSha(copy));
        }
        verifySources(directory, hashes);
        for (String added : List.of("backend/src/main/resources/db/migration/V15__fixture.sql",
                "backend/src/main/java/db/migration/V15__Fixture.java",
                "backend/src/test/java/db/migration/nested/V15__Fixture.java",
                "backend/src/test/resources/db/migration/nested/V15__fixture.sql",
                "backend/src/test/resources/db/schema/current-schema.sql")) {
            Path extra = directory.resolve(added);
            Files.createDirectories(extra.getParent());
            if (added.endsWith("current-schema.sql")) {
                Files.copy(directory.resolve("backend/src/main/resources/db/schema/current-schema.sql"), extra);
            } else {
                Files.writeString(extra, "unexpected fixture migration");
            }
            assertThrows(LiveApproval.Rejected.class, () -> verifySources(directory, hashes), added);
            Files.delete(extra);
            if (added.contains("/nested/")) {
                Files.delete(extra.getParent());
                Files.delete(extra.getParent().getParent());
            }
        }
        for (String name : hashes.keySet()) {
            Path copy = directory.resolve(name);
            Files.writeString(copy, "replacement fixture migration input");
            assertThrows(LiveApproval.Rejected.class, () -> verifySources(directory, hashes), name);
            Files.copy(ROOT.resolve(name), copy, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        verifySources(directory, hashes);
    }

    @ParameterizedTest
    @ValueSource(strings = {"db/migration/nested/V15__Fixture.class", "db/migration/nested/V15__fixture.sql",
            "db/schema/current-schema.sql"})
    void migrationClasspathFenceRejectsAdditionalFlywayInputs(String name) throws IOException {
        var hashes = new LinkedHashMap<String, String>();
        for (String source : migrationPaths()) hashes.put(source, fileSha(ROOT.resolve(source)));
        var loader = Flyway.configure().getClassLoader();
        verifyFixtureClasspath(ROOT, hashes, loader);

        Path extra = directory.resolve(name);
        Files.createDirectories(extra.getParent());
        if (name.endsWith("current-schema.sql")) {
            Files.copy(ROOT.resolve("backend/src/main/resources").resolve(name), extra);
        } else {
            Files.writeString(extra, "unexpected fixture migration");
        }
        try (var expanded = new URLClassLoader(new URL[]{directory.toUri().toURL()}, loader)) {
            assertThrows(LiveApproval.Rejected.class, () -> verifyFixtureClasspath(ROOT, hashes, expanded), name);
        }
    }

    @Test
    void fixtureOutputHandoffRequiresTheVerifiedClasspathDigest() throws IOException {
        var recovery = new Fixture(directory, 9999).recovery();
        String digest = recovery.fixtureOutputSha256();
        assertTrue(digest.matches("[a-f0-9]{64}"));
        assertDoesNotThrow(() -> recovery.requireFixtureOutput(digest));
        assertThrows(LiveApproval.Rejected.class, () -> recovery.requireFixtureOutput(hash(digest)));
        assertThrows(LiveApproval.Rejected.class, () -> recovery.requireFixtureOutput(null));
        System.out.println("recovery-fixture-output-sha256=" + digest);
    }

    @Test
    void consumedHandoffRejectsAnotherTokenAndCanBeJoinedOnceWithoutCredentialRead() throws IOException {
        var recovery = new Fixture(directory, 9999).recovery();
        recovery.prepare();
        String handoff = hash("authorized test supervisor");
        recovery.consumeStart(handoff);
        var db = new DriverManagerDataSource();
        java.util.function.Supplier<String> untouched = () -> { throw new AssertionError("credential supplier invoked"); };
        assertThrows(RuntimeException.class, () -> recovery.joinStart(hash("loser"), db, NO_READ, untouched));
        assertEquals(0, recovery.joinStart(handoff, db, NO_READ, untouched).httpAttempts());
        assertThrows(RuntimeException.class, () -> recovery.joinStart(handoff, db, NO_READ, untouched));
    }

    @Test
    void concurrentCloseCreatesLeaseAndWinsBeforeWaitingPrepareCanIssue() throws Exception {
        var fixture = new Fixture(directory, 9999);
        var recovery = fixture.recovery();
        Path ready = directory.resolve("ancestor-locked");
        Path close = directory.resolve("close-now");
        var closer = new ProcessBuilder("python3", "-B", "-c", """
                import fcntl, importlib.util, pathlib, sys, time
                spec = importlib.util.spec_from_file_location('recovery', sys.argv[1])
                app = importlib.util.module_from_spec(spec)
                spec.loader.exec_module(app)
                app.HERE = pathlib.Path(sys.argv[2])
                app.GATE = app.HERE / 'recovery-gate.json'
                app.LEASE = app.HERE / 'recovery-permit.lock'
                with open(sys.argv[3], 'r+b') as ancestor:
                    fcntl.lockf(ancestor, fcntl.LOCK_EX)
                    pathlib.Path(sys.argv[4]).touch()
                    until = time.monotonic() + 10
                    while not pathlib.Path(sys.argv[5]).exists() and time.monotonic() < until:
                        time.sleep(.01)
                    if not pathlib.Path(sys.argv[5]).exists(): sys.exit(2)
                    app.close_gate(sys.argv[6], sys.argv[7], 'BLOCKED')
                """, fixture.restoreRunnerArchive().toString(), directory.toString(),
                AxRecoveryLocalInputs.path(directory, ROOT_JOURNAL + ".lock").toString(), ready.toString(), close.toString(),
                fixture.specSha, fixture.bundleSha).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
        try {
            waitFor(() -> Files.exists(ready));
            var issue = new java.util.concurrent.FutureTask<>(recovery::prepare);
            Thread worker = Thread.ofPlatform().daemon().start(issue);
            waitFor(() -> java.util.Arrays.stream(worker.getStackTrace()).anyMatch(frame ->
                    frame.getClassName().startsWith("sun.nio.ch.FileChannelImpl") && frame.getMethodName().equals("lock")));
            assertFalse(Files.exists(directory.resolve("recovery-permit.lock")));
            Files.createFile(close);
            assertTrue(closer.waitFor(10, TimeUnit.SECONDS));
            assertEquals(0, closer.exitValue());
            var failure = assertThrows(java.util.concurrent.ExecutionException.class, () -> issue.get(10, TimeUnit.SECONDS));
            assertInstanceOf(LiveApproval.Rejected.class, failure.getCause());
            assertTrue(Files.isRegularFile(directory.resolve("recovery-permit.lock")));
            assertFalse(tree(Files.readString(directory.resolve("recovery-gate.json"))).path("additionalPaidRequestsAllowed").asBoolean(true));
            assertFalse(Files.exists(directory.resolve("local-child.recovery-claim")));
            assertFalse(Files.exists(directory.resolve("local-child.recovery-started")));
            assertFalse(Files.exists(directory.resolve("recovery-approval.json")));
            System.out.println("recovery close while prepare waits: lease created, gate blocked, issuance=0 start=0 wire=0");
        } finally {
            if (closer.isAlive()) closer.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
        }
    }

    private static void waitFor(java.util.function.BooleanSupplier ready) throws InterruptedException {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!ready.getAsBoolean() && System.nanoTime() < limit) Thread.sleep(10);
        assertTrue(ready.getAsBoolean(), "expected lock boundary was not observed");
    }

    @Test
    void byteChangesExpiryAndUnsafePathsRejectWithoutIssuance() throws IOException {
        var fixture = new Fixture(directory, 9999);
        Files.writeString(directory.resolve("recovery-consent.json"), "{}");
        assertThrows(RuntimeException.class, fixture::recovery);
        assertFalse(Files.exists(directory.resolve("local-child.recovery-claim")));
        var expired = new Fixture(Files.createDirectory(directory.resolve("expired")), 9999, Instant.now().minusSeconds(1));
        assertThrows(RuntimeException.class, expired::recovery);
        var partial = new Fixture(Files.createDirectory(directory.resolve("partial")), 9999);
        Files.createFile(partial.directory.resolve("recovery-journal.json.lock"));
        assertThrows(RuntimeException.class, () -> partial.recovery().prepare());
        var linked = new Fixture(Files.createDirectory(directory.resolve("linked")), 9999);
        Files.createSymbolicLink(linked.directory.resolve("local-child.recovery-claim"), directory.resolve("absent"));
        assertThrows(RuntimeException.class, () -> linked.recovery().prepare());
        assertThrows(RuntimeException.class, () -> checksums("a".repeat(64) + "  ../outside\n"));
        assertThrows(RuntimeException.class, () -> checksums("a".repeat(64) + " bad-spacing\n"));
        fixture.assertAncestorsUnchanged();
        var tampered = new Fixture(Files.createDirectory(directory.resolve("tampered")), 9999);
        Path oldGate = AxRecoveryLocalInputs.path(tampered.directory, AxRecoveryLocalInputs.CHILD_GATE);
        Files.writeString(oldGate, "{\"status\":\"PASS\"}");
        assertThrows(LiveApproval.Rejected.class, () -> tampered.recovery().prepare());
        assertFalse(Files.exists(tampered.directory.resolve("local-child.recovery-claim")));
    }

    private static List<Integer> race(Fixture fixture, String mode) throws Exception {
        Process first = process(fixture, mode).start();
        Process second = process(fixture, mode).start();
        try {
            assertTrue(first.waitFor(30, TimeUnit.SECONDS) && second.waitFor(30, TimeUnit.SECONDS));
            return List.of(first.exitValue(), second.exitValue()).stream().sorted().toList();
        } finally {
            first.destroyForcibly();
            second.destroyForcibly();
        }
    }

    private static ProcessBuilder process(Fixture fixture, String mode) {
        var classpath = new LinkedHashSet<>(List.of(System.getProperty("java.class.path").split(java.io.File.pathSeparator)));
        for (ClassLoader loader = AxMetadataRecoveryTest.class.getClassLoader(); loader != null; loader = loader.getParent()) {
            if (loader instanceof URLClassLoader urlLoader) {
                for (var url : urlLoader.getURLs()) {
                    if ("file".equals(url.getProtocol())) classpath.add(Path.of(java.net.URI.create(url.toString())).toString());
                }
            }
        }
        return new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp",
                String.join(java.io.File.pathSeparator, classpath), ProcessMain.class.getName(), mode,
                fixture.directory.toString(), fixture.specSha, fixture.bundleSha, fixture.gateSha, json(fixture.ancestors))
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.INHERIT);
    }

    public static final class ProcessMain {
        public static void main(String[] args) throws IOException {
            try {
                var hashes = new LinkedHashMap<String, String>();
                tree(args[5]).properties().forEach(entry -> hashes.put(entry.getKey(), entry.getValue().asString()));
                var recovery = new AxMetadataRecovery(ROOT, Path.of(args[1]), 9999, FIXTURE, goals(), args[2], args[3], args[4], hashes);
                if ("prepare".equals(args[0])) recovery.prepare();
                else recovery.start(new DriverManagerDataSource(), NO_READ, () -> { throw new AssertionError("credential"); });
            } catch (LiveApproval.Rejected expected) {
                System.exit(31);
            }
        }
    }

    static final FrozenSalesRead NO_READ = new FrozenSalesRead() {
        @Override public void verify(RunContext context, Goal goal, Binding binding) { throw new AssertionError("verify"); }
        @Override public Projection read(RunContext context, Goal goal, Binding binding) { throw new AssertionError("projection"); }
    };

    private record RawDecimal(String value) {}

    public static final class Fixture {
        final Path directory;
        final int port;
        final UUID runId = UUID.randomUUID();
        final String specSha;
        final String bundleSha;
        final String gateSha;
        final Instant expiry;
        final Map<String, Goal> goals;
        final Map<String, String> ancestors;

        public Fixture(Path directory, int port) throws IOException {
            this(directory, port, Instant.now().plusSeconds(300));
        }

        Fixture(Path directory, int port, Instant expiry) throws IOException {
            this(directory, port, expiry, EXPOSURE, CAP);
        }

        Fixture(Path directory, int port, Instant expiry, ModelBudget exposure, ModelBudget cap) throws IOException {
            this(directory, port, expiry, exposure, cap, new BigDecimal("1.5"));
        }

        Fixture(Path directory, int port, Instant expiry, ModelBudget exposure, ModelBudget cap,
                Object outputMultiplier) throws IOException {
            this.directory = directory;
            this.port = port;
            this.expiry = expiry;
            goals = goals();
            ancestors = AxRecoveryLocalInputs.create(directory, port, FIXTURE, goals);
            Files.copy(AxRecoveryLocalInputs.path(directory, AxRecoveryLocalInputs.ROOT_GATE),
                    directory.resolve("local-parent-gate.json"));
            var spec = profile();
            spec.put("approvalId", AxRecoveryLocalInputs.APPROVAL.toString());
            spec.put("runId", runId.toString());
            spec.put("ownerId", 1);
            spec.put("epoch", 0);
            spec.put("issuedAt", Instant.now().minusSeconds(60).toString());
            spec.put("expiresAt", expiry.toString());
            spec.put("priceExpiresAt", expiry.toString());
            spec.put("fixtureSha256", FIXTURE);
            spec.put("caseIds", CASES);
            spec.put("priorExposure", exposure);
            spec.put("recoveryCap", cap);
            specSha = write("recovery-spec.json", spec);
            var consent = Map.of("schemaVersion", 1, "approved", true, "productionApproved", false,
                    "approvalId", AxRecoveryLocalInputs.APPROVAL.toString(), "runId", runId.toString(), "expiresAt", expiry.toString(),
                    "specSha256", specSha, "approvalEvidence", "synthetic local regression");
            String consentSha = write("recovery-consent.json", consent);
            var price = profile();
            price.put("priceVersion", ResponsesHttp.PRICE_VERSION);
            price.put("validUntil", expiry.toString());
            price.put("inputNanoUsdPerToken", 100);
            price.put("outputNanoUsdPerToken", 500);
            price.put("cachedInputNanoUsdPerToken", 10);
            price.put("cacheWrite30mNanoUsdPerToken", 125);
            price.put("longContextThreshold", 272_000);
            price.put("longContextInputMultiplier", 2);
            price.put("longContextOutputMultiplier", outputMultiplier instanceof RawDecimal ? "EXACT_DECIMAL" : outputMultiplier);
            price.put("source", "https://developers.openai.com/api/docs/models/gpt-6-luna");
            String serializedPrice = json(price);
            if (outputMultiplier instanceof RawDecimal decimal) {
                serializedPrice = serializedPrice.replace("\"EXACT_DECIMAL\"", decimal.value());
            }
            String priceSha = fileSha(Files.writeString(directory.resolve("recovery-price.json"), serializedPrice));
            var lines = new ArrayList<String>();
            for (String name : AxRecoveryLocalInputs.sources().stream().sorted().toList()) {
                lines.add(fileSha(ROOT.resolve(name)) + "  " + name);
            }
            Path source = Files.write(directory.resolve("recovery-source.sha256"), lines);
            String review = "docs/ai/autonomous-ax/M2_METADATA_RECOVERY_PLAN.md";
            bundleSha = write("recovery-bundle.json", Map.of("schemaVersion", 1, "specSha256", specSha,
                    "consentSha256", consentSha, "priceSha256", priceSha, "sourceManifestSha256", fileSha(source),
                    "reviewPath", review, "reviewSha256", fileSha(ROOT.resolve(review))));
            gateSha = write("recovery-gate.json", Map.of("schemaVersion", 1, "status", "PASS",
                    "additionalPaidRequestsAllowed", true, "specSha256", specSha, "bundleSha256", bundleSha));
        }

        public AxMetadataRecovery recovery() {
            return new AxMetadataRecovery(ROOT, directory, port, FIXTURE, goals, specSha, bundleSha, gateSha, ancestors);
        }

        Path restoreRunnerArchive() throws IOException {
            String archive = Files.readString(ROOT.resolve(AxRecoveryLocalInputs.RUNNER_ARCHIVE));
            String runner = archive.split("BEGIN FILE\n", 2)[1].split("END FILE\n", 2)[0];
            assertEquals(AxRecoveryLocalInputs.RUNNER_SHA, hash(runner));
            Path location = directory.resolve("runner/tmp/work-comparisons/recovery/recovery.py");
            Files.createDirectories(location.getParent());
            return Files.writeString(location, runner);
        }

        void assertAncestorsUnchanged() {
            ancestors.forEach((key, digest) ->
                    assertEquals(digest, fileSha(AxRecoveryLocalInputs.path(directory, key)), key));
        }

        public String response(int index) {
            var reply = AxLiveResponsesContractTest.response("resp_local_recovery" + index, "call_local_recovery" + index,
                    goals.get(CASES.get(index)));
            reply.put("frequency_penalty", -0.25);
            reply.put("presence_penalty", 2);
            return reply.toString();
        }

        RunContext context(int index) {
            return new RunContext(runId, CASES.get(index), 1, 1, 0, expiry, FIXTURE);
        }

        void withdraw() throws IOException {
            Files.writeString(directory.resolve("recovery-gate.json"), "{\"status\":\"BLOCKED\"}");
        }

        private String write(String file, Object data) throws IOException {
            return fileSha(Files.writeString(directory.resolve(file), json(data)));
        }

        private static Map<String, Object> profile() {
            return new LinkedHashMap<>(Map.of("schemaVersion", 1, "model", ResponsesHttp.MODEL, "serviceTier", ResponsesHttp.TIER,
                    "endpoint", ResponsesHttp.ENDPOINT));
        }
    }

    static Map<String, Goal> goals() throws IOException {
        var goals = new TreeMap<String, Goal>();
        for (String line : Files.readAllLines(ROOT.resolve("backend/src/test/resources/ax/m2-continuation/holdout-cases-v1.csv")).subList(1, 8)) {
            String[] fields = line.split(",");
            goals.put(fields[0], new Goal(Source.valueOf(fields[1]), LocalDate.parse(fields[2]), LocalDate.parse(fields[3])));
        }
        return goals;
    }

    static Binding binding() {
        return new Binding(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 1, hash("artifact"), hash("checkpoint"), Instant.now());
    }
}
