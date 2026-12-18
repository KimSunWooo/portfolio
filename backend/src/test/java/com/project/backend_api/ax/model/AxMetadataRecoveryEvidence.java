package com.project.backend_api.ax.model;

import db.migration.V4__CreateCurrentSchemaWhenEmpty;
import org.flywaydb.core.Flyway;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static com.project.backend_api.ax.model.LiveApproval.require;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

final class AxMetadataRecoveryEvidence {
    static final String WORK = "tmp/work-comparisons/";
    static final String RECOVERY = WORK + "2026-12-13-ax-metadata-recovery/";
    static final String PARENT = WORK + "2026-12-13-autonomous-ax-m2-live-evaluation/";
    static final String OLD = WORK + "2026-12-13-ax-budget-continuation/";
    static final String ROOT_JOURNAL = PARENT + "live-journal.json";
    static final String CHILD_JOURNAL = ROOT_JOURNAL + ".continuation-journal.json";
    static final String OLD_ROWS = OLD + "fixture/run-64a6d36d-de8b-41fc-a0d9-a112cc9fbb31-18008944445035376722/holdout-cases.jsonl";
    static final UUID APPROVAL_ID = UUID.fromString("888bf04e-2588-401b-aa4a-d36cf1aab638");
    static final UUID ROOT_RUN = UUID.fromString("54aab28d-b27d-459e-9cf6-524d9a61d3d7");
    static final UUID CHILD_RUN = UUID.fromString("64a6d36d-de8b-41fc-a0d9-a112cc9fbb31");
    static final ModelBudget ORIGINAL = new ModelBudget(24, 22_128_000, 12_288, 500_000);
    static final ModelBudget PARENT_ACTUAL = new ModelBudget(16, 2_928, 600, 600);
    static final ModelBudget EXPOSURE = new ModelBudget(17, 924_928, 1_112, 231_484);
    static final ModelBudget CAP = new ModelBudget(7, 6_454_000, 3_584, 268_516);
    static final List<String> CASES = List.of("holdout-01", "holdout-02", "holdout-03", "holdout-04",
            "holdout-05", "holdout-06", "holdout-07");
    private static final String RESOURCE = "/ax/m2-metadata-recovery/ancestors.sha256";
    private static final String PINS_SHA = "21992691c76e69bb621d1db9479996a111e349e28886739af760a58912099f0b";
    private static final String REJECTED = "MODEL_RECOVERY_EVIDENCE";
    private static final String MIGRATIONS = "db/migration";
    private static final String SCHEMA = "db/schema/current-schema.sql";
    private static final String JAVA_MIGRATIONS = "backend/src/main/java/" + MIGRATIONS;
    private static final String SQL_MIGRATIONS = "backend/src/main/resources/" + MIGRATIONS;
    private static final String CURRENT_SCHEMA = "backend/src/main/resources/" + SCHEMA;
    private static final List<String> JAVA_MIGRATION_FILES = List.of(
            "V2__AddCartItemColor.java", "V3__AddUserSessionEpoch.java", "V4__CreateCurrentSchemaWhenEmpty.java");
    private static final List<String> SQL_MIGRATION_FILES = List.of(
            "V1__cart_sync_requests.sql", "V5__messaging_and_purchase_analytics.sql", "V6__purchase_orders.sql",
            "V7__purchase_bulk_demo.sql", "V8__demo_role.sql", "V9__demo_orders.sql", "V10__project_revisions.sql",
            "V11__test_payment_claims.sql", "V12__ax_sales_m1.sql", "V13__ax_intake_m2.sql", "V14__ax_model_experiment.sql");
    private final Path root;
    private final Path dir;
    final Map<String, String> ancestors;
    final UUID approvalId;
    private final boolean synthetic;
    private final Map<String, String> sources;
    private final Map<Path, String> approvals;
    final String specSha;
    final String bundleSha;
    final String gateSha;
    final UUID runId;
    final Instant issuedAt;
    final Instant expiry;
    final Instant priceExpiry;
    final String fixtureHash;

    AxMetadataRecoveryEvidence(Path root, Path directory, String fixtureHash, String specSha, String bundleSha, String gateSha,
                               Map<String, String> syntheticAncestors) {
        this.root = root;
        this.dir = ApprovalJournal.path(directory);
        this.fixtureHash = fixtureHash;
        this.specSha = specSha;
        this.bundleSha = bundleSha;
        this.gateSha = gateSha;
        synthetic = syntheticAncestors != null;
        ancestors = synthetic ? Map.copyOf(syntheticAncestors) : pinnedAncestors();
        approvalId = synthetic ? AxRecoveryLocalInputs.APPROVAL : APPROVAL_ID;
        require(!synthetic || ancestors.keySet().equals(AxRecoveryLocalInputs.ANCESTOR_KEYS)
                && ancestors.values().stream().allMatch(LiveSalesEvaluation::isHash), REJECTED);

        var spec = bound("recovery-spec.json", specSha);
        exact(spec, Set.of("schemaVersion", "approvalId", "runId", "ownerId", "epoch", "issuedAt", "expiresAt",
                "priceExpiresAt", "fixtureSha256", "model", "serviceTier", "endpoint", "caseIds", "priorExposure", "recoveryCap"));
        version(spec);
        profile(spec);
        equal(spec, "approvalId", approvalId.toString());
        equal(spec, "fixtureSha256", fixtureHash);
        require(integer(spec, "ownerId", 1) && integer(spec, "epoch", 0), REJECTED);
        runId = UUID.fromString(string(spec, "runId"));
        require(!runId.equals(ROOT_RUN) && !runId.equals(CHILD_RUN)
                && (!synthetic || !runId.equals(AxRecoveryLocalInputs.CHILD_RUN_ID)), REJECTED);
        issuedAt = time(spec, "issuedAt");
        expiry = time(spec, "expiresAt");
        priceExpiry = time(spec, "priceExpiresAt");
        var order = new ArrayList<String>();
        require(spec.path("caseIds").isArray(), REJECTED);
        spec.path("caseIds").forEach(node -> order.add(node.asString()));
        require(CASES.equals(order) && budget(spec.path("priorExposure")).equals(EXPOSURE)
                && budget(spec.path("recoveryCap")).equals(CAP), REJECTED);

        var bundle = bound("recovery-bundle.json", bundleSha);
        exact(bundle, Set.of("schemaVersion", "specSha256", "consentSha256", "priceSha256",
                "sourceManifestSha256", "reviewPath", "reviewSha256"));
        version(bundle);
        equal(bundle, "specSha256", specSha);
        String consentSha = string(bundle, "consentSha256");
        String priceSha = string(bundle, "priceSha256");
        String reviewPath = string(bundle, "reviewPath");
        String reviewSha = string(bundle, "reviewSha256");
        require(reviewPath.matches("docs/ai/autonomous-ax/[A-Za-z0-9_-]+\\.md"), REJECTED);
        String sourceSha = string(bundle, "sourceManifestSha256");
        approvals = Map.of(dir.resolve("recovery-consent.json"), consentSha, dir.resolve("recovery-price.json"), priceSha,
                dir.resolve("recovery-source.sha256"), sourceSha, path(reviewPath), reviewSha);
        verifyConsent(bound("recovery-consent.json", consentSha));
        verifyPrice(treeWithExactDecimals(boundText("recovery-price.json", priceSha)));
        verifyFile(dir.resolve("recovery-source.sha256"), sourceSha);
        sources = checksums(ApprovalJournal.readText(dir.resolve("recovery-source.sha256")));
        if (synthetic) {
            require(sources.keySet().equals(AxRecoveryLocalInputs.sources()), REJECTED);
        } else {
            verifyFile(path(OLD + "source.sha256"), ancestors.get(OLD + "source.sha256"));
            var oldSources = checksums(ApprovalJournal.readText(path(OLD + "source.sha256")));
            require(oldSources.size() == 101 && sources.size() == 121
                    && sources.keySet().equals(sourcePaths(oldSources.keySet())), REJECTED);
        }
        requireActive();
    }

    void requireActive() {
        verifyFile(dir.resolve("recovery-spec.json"), specSha);
        verifyFile(dir.resolve("recovery-bundle.json"), bundleSha);
        approvals.forEach(AxMetadataRecoveryEvidence::verifyFile);
        verifySources(root, sources);
        fixtureOutputSha256();
        requireCurrentGate();
    }

    String fixtureOutputSha256() {
        return verifyFixtureClasspath(root, sources, Flyway.configure().getClassLoader());
    }

    void requireCurrentGate() {
        var gate = bound("recovery-gate.json", gateSha);
        exact(gate, Set.of("schemaVersion", "status", "additionalPaidRequestsAllowed", "specSha256", "bundleSha256"));
        version(gate);
        equal(gate, "specSha256", specSha);
        equal(gate, "bundleSha256", bundleSha);
        equal(gate, "status", "PASS");
        require(gate.path("additionalPaidRequestsAllowed").isBoolean()
                && gate.path("additionalPaidRequestsAllowed").asBoolean(), REJECTED);
        Instant now = Instant.now();
        require(!now.isBefore(issuedAt) && now.isBefore(expiry) && !priceExpiry.isBefore(expiry), REJECTED);
    }

    Path ancestorPath(String key) {
        return synthetic ? ApprovalJournal.path(AxRecoveryLocalInputs.path(dir, key)) : path(key);
    }

    Path path(String relative) {
        return ApprovalJournal.path(root.resolve(relative));
    }

    private JsonNode bound(String file, String digest) {
        return readObject(boundText(file, digest));
    }

    private String boundText(String file, String digest) {
        String raw = ApprovalJournal.readText(ApprovalJournal.path(dir.resolve(file)));
        require(raw.getBytes(StandardCharsets.UTF_8).length <= MAX_RESPONSE_BYTES
                && LiveSalesEvaluation.isHash(digest) && digest.equals(hash(raw)), REJECTED);
        return raw;
    }

    private void verifyConsent(JsonNode consent) {
        exact(consent, Set.of("schemaVersion", "approved", "productionApproved", "approvalId", "runId", "expiresAt",
                "specSha256", "approvalEvidence"));
        version(consent);
        equal(consent, "approvalId", approvalId.toString());
        equal(consent, "runId", runId.toString());
        equal(consent, "specSha256", specSha);
        require(consent.path("approved").isBoolean() && consent.path("approved").asBoolean()
                && consent.path("productionApproved").isBoolean() && !consent.path("productionApproved").asBoolean()
                && time(consent, "expiresAt").equals(expiry) && !string(consent, "approvalEvidence").isBlank(), REJECTED);
    }

    private void verifyPrice(JsonNode price) {
        exact(price, Set.of("schemaVersion", "model", "serviceTier", "endpoint", "priceVersion", "validUntil",
                "inputNanoUsdPerToken", "outputNanoUsdPerToken", "cachedInputNanoUsdPerToken", "cacheWrite30mNanoUsdPerToken",
                "longContextThreshold", "longContextInputMultiplier", "longContextOutputMultiplier", "source"));
        version(price);
        profile(price);
        equal(price, "priceVersion", ResponsesHttp.PRICE_VERSION);
        equal(price, "source", "https://developers.openai.com/api/docs/models/gpt-6-luna");
        require(time(price, "validUntil").equals(priceExpiry) && integer(price, "inputNanoUsdPerToken", 100)
                && integer(price, "outputNanoUsdPerToken", 500) && integer(price, "cachedInputNanoUsdPerToken", 10)
                && integer(price, "cacheWrite30mNanoUsdPerToken", 125) && integer(price, "longContextThreshold", 272_000)
                && decimal(price, "longContextInputMultiplier", "2")
                && decimal(price, "longContextOutputMultiplier", "1.5"), REJECTED);
    }

    private static boolean decimal(JsonNode price, String field, String expected) {
        JsonNode value = price.path(field);
        return value.isNumber() && value.decimalValue().compareTo(new java.math.BigDecimal(expected)) == 0;
    }

    static Set<String> sourcePaths(Set<String> original) {
        var paths = new java.util.HashSet<>(original);
        String tests = "backend/src/test/java/com/project/backend_api/ax/";
        for (String file : List.of("model/AxMetadataRecovery.java", "model/AxMetadataRecoveryEvidence.java",
                "model/AxMetadataRecoveryTest.java", "model/AxMetadataRecoveryMySqlTest.java",
                "AxMetadataRecoveryLiveEvaluationTest.java")) {
            paths.add(tests + file);
        }
        paths.add("backend/src/test/resources" + RESOURCE);
        paths.add(RECOVERY + "recovery.py");
        paths.add(RECOVERY + "supply-key-and-run.py");
        paths.addAll(migrationPaths());
        return paths;
    }

    static Set<String> migrationPaths() {
        var paths = new java.util.HashSet<String>();
        JAVA_MIGRATION_FILES.forEach(file -> paths.add(JAVA_MIGRATIONS + "/" + file));
        SQL_MIGRATION_FILES.forEach(file -> paths.add(SQL_MIGRATIONS + "/" + file));
        paths.add(CURRENT_SCHEMA);
        return paths;
    }

    static void verifySources(Path root, Map<String, String> sources) {
        verifyMigrationDirectory(root.resolve(JAVA_MIGRATIONS), JAVA_MIGRATION_FILES);
        verifyMigrationDirectory(root.resolve(SQL_MIGRATIONS), SQL_MIGRATION_FILES);
        for (String testRoot : List.of("backend/src/test/java/", "backend/src/test/resources/")) {
            require(Files.notExists(root.resolve(testRoot + MIGRATIONS), NOFOLLOW_LINKS)
                    && Files.notExists(root.resolve(testRoot + SCHEMA), NOFOLLOW_LINKS), REJECTED);
        }
        sources.forEach((file, digest) -> verifyFile(root.resolve(file), digest));
    }

    // The paired fixture uses Flyway's default classloader and classpath:db/migration location.
    static String verifyFixtureClasspath(Path root, Map<String, String> sources, ClassLoader loader) {
        Path classes = root.resolve("backend/build/classes/java/main/" + MIGRATIONS);
        Path resources = root.resolve("backend/build/resources/main");
        Path sql = resources.resolve(MIGRATIONS);
        Path schema = resources.resolve(SCHEMA);
        var classFiles = JAVA_MIGRATION_FILES.stream().map(file -> file.replace(".java", ".class")).toList();
        require(classpathEntries(loader, MIGRATIONS).equals(Set.of(classes, sql)), REJECTED);
        verifyMigrationDirectory(classes, classFiles);
        verifyMigrationDirectory(sql, SQL_MIGRATION_FILES);
        var hashes = new TreeMap<String, String>();
        for (String name : classFiles) {
            Path expected = classes.resolve(name);
            String resource = MIGRATIONS + "/" + name;
            require(classpathEntries(loader, resource).equals(Set.of(expected)), REJECTED);
            hashes.put(resource, fileSha(expected));
        }
        for (String name : SQL_MIGRATION_FILES) {
            Path expected = sql.resolve(name);
            String resource = MIGRATIONS + "/" + name;
            require(classpathEntries(loader, resource).equals(Set.of(expected)), REJECTED);
            String digest = fileSha(expected);
            require(digest.equals(sources.get(SQL_MIGRATIONS + "/" + name)), REJECTED);
            hashes.put(resource, digest);
        }
        require(classpathEntries(loader, SCHEMA).equals(Set.of(schema))
                && classpathEntries(V4__CreateCurrentSchemaWhenEmpty.class.getClassLoader(), SCHEMA).equals(Set.of(schema)), REJECTED);
        String schemaSha = fileSha(schema);
        require(schemaSha.equals(sources.get(CURRENT_SCHEMA)), REJECTED);
        hashes.put(SCHEMA, schemaSha);
        var manifest = new StringBuilder();
        hashes.forEach((path, digest) -> manifest.append(digest).append("  ").append(path).append('\n'));
        return hash(manifest.toString());
    }

    private static Set<Path> classpathEntries(ClassLoader loader, String name) {
        try {
            var urls = Collections.list(loader.getResources(name));
            var paths = new java.util.HashSet<Path>();
            for (var url : urls) {
                require(url.getProtocol().equals("file") && paths.add(Path.of(url.toURI())), REJECTED);
            }
            return paths;
        } catch (IOException | URISyntaxException failure) {
            throw new LiveApproval.Rejected(REJECTED);
        }
    }

    private static void verifyMigrationDirectory(Path directory, List<String> expected) {
        require(Files.isDirectory(ApprovalJournal.path(directory), NOFOLLOW_LINKS), REJECTED);
        try (var entries = Files.list(directory)) {
            require(entries.map(path -> path.getFileName().toString()).collect(java.util.stream.Collectors.toSet())
                    .equals(Set.copyOf(expected)), REJECTED);
        } catch (IOException failure) {
            throw new LiveApproval.Rejected(REJECTED);
        }
    }

    static Map<String, String> pinnedAncestors() {
        try (var stream = AxMetadataRecoveryEvidence.class.getResourceAsStream(RESOURCE)) {
            require(stream != null, REJECTED);
            String content = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            require(hash(content).equals(PINS_SHA), REJECTED);
            return checksums(content);
        } catch (IOException failure) {
            throw new LiveApproval.Rejected(REJECTED);
        }
    }

    static Map<String, String> checksums(String data) {
        require(data.endsWith("\n") && !data.contains("\r"), REJECTED);
        var files = new LinkedHashMap<String, String>();
        for (String line : data.lines().toList()) {
            require(line.matches("[0-9a-f]{64}  [A-Za-z0-9][A-Za-z0-9._/-]+"), REJECTED);
            String path = line.substring(66);
            require(Path.of(path).normalize().toString().equals(path)
                    && files.putIfAbsent(path, line.substring(0, 64)) == null, REJECTED);
        }
        return Map.copyOf(files);
    }

    static String fileSha(Path path) {
        try {
            path = ApprovalJournal.path(path);
            require(Files.isRegularFile(path, NOFOLLOW_LINKS), REJECTED);
            var sha = MessageDigest.getInstance("SHA-256");
            try (var input = Files.newInputStream(path, NOFOLLOW_LINKS)) {
                byte[] bytes = input.readNBytes(262_145);
                require(bytes.length > 0 && bytes.length <= 262_144, REJECTED);
                sha.update(bytes);
            }
            return HexFormat.of().formatHex(sha.digest());
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new LiveApproval.Rejected(REJECTED);
        }
    }

    static void verifyFile(Path path, String sha) {
        require(LiveSalesEvaluation.isHash(sha) && sha.equals(fileSha(path)), REJECTED);
    }

    private static void profile(JsonNode node) {
        equal(node, "endpoint", ResponsesHttp.ENDPOINT);
        equal(node, "model", ResponsesHttp.MODEL);
        equal(node, "serviceTier", ResponsesHttp.TIER);
    }

    static void equal(JsonNode node, String key, String expected) {
        require(expected.equals(string(node, key)), REJECTED);
    }

    private static void version(JsonNode node) {
        require(integer(node, "schemaVersion", 1), REJECTED);
    }

    private static boolean integer(JsonNode node, String key, long value) {
        return node.path(key).isIntegralNumber() && node.path(key).canConvertToLong() && node.path(key).longValue() == value;
    }

    private static Instant time(JsonNode node, String key) {
        return Instant.parse(string(node, key));
    }

    private static ModelBudget budget(JsonNode node) {
        exact(node, Set.of("calls", "inputTokens", "outputTokens", "micros"));
        var values = List.of(node.path("calls"), node.path("inputTokens"), node.path("outputTokens"), node.path("micros"));
        require(values.stream().allMatch(value -> value.isIntegralNumber() && value.canConvertToLong()), REJECTED);
        return new ModelBudget(values.get(0).longValue(), values.get(1).longValue(), values.get(2).longValue(), values.get(3).longValue());
    }
}
