package com.project.backend_api.ax.model;

import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static com.project.backend_api.ax.model.LiveApproval.require;
import static com.project.backend_api.ax.model.LiveSalesEvaluation.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;

final class LiveContinuationEvidence {
    static final String SCOPE = "typed_forced_read_sales_summary_holdout_8";
    private static final String DIRECTORY = "2026-12-13-ax-budget-continuation";
    private static final String REJECTED = "MODEL_CONTINUATION_EVIDENCE";
    private static final Set<String> HASHES = Set.of("specSha256", "gateSha256", "consentSha256", "sourceManifestSha256",
            "reviewSha256", "priceEvidenceSha256");
    private static final Pattern SOURCE_ENTRY = Pattern.compile("([0-9a-f]{64}) [ *]([A-Za-z0-9_./-]+)");
    private static final Pattern APPROVED_SOURCE = Pattern.compile(
            "backend/(?:build|settings)\\.gradle|backend/gradlew|backend/gradle/wrapper/gradle-wrapper\\.(?:jar|properties)"
            + "|backend/src/(?:main|test)/java/com/project/backend_api/(?:ax|purchase)/[A-Za-z0-9_/]+\\.java"
            + "|backend/src/main/resources/db/migration/V1[234]__[A-Za-z0-9_]+\\.sql"
            + "|backend/src/test/resources/ax/m2-continuation/(?:SHA256SUMS|protocol-v1\\.txt|holdout-cases-v1\\.csv)"
            + "|backend/src/test/resources/ax/m2-live/(?:SHA256SUMS|protocol-v1\\.txt|orders-v1\\.csv|paired-cases-v1\\.csv)"
            + "|tmp/work-comparisons/" + DIRECTORY + "/(?:run-continuation|supply-key-and-run)\\.py");
    private final Path directory;
    private final Path root;
    private final String reviewRelative;
    private final boolean fixture;

    LiveContinuationEvidence(Path parentJournal, boolean fixture) {
        this.fixture = fixture;
        if (fixture) {
            directory = parentJournal.getParent().resolve("execution");
            root = directory;
            reviewRelative = "independent-review.json";
        } else {
            Path comparisons = parentJournal.getParent().getParent();
            directory = comparisons.resolve(DIRECTORY);
            root = comparisons.getParent().getParent();
            reviewRelative = root.relativize(directory.resolve("independent-review.json")).toString();
        }
    }

    void verify(ContinuationSpec spec, LiveApproval parent, ModelBudget childCap) {
        try {
            String rawBundle = read(directory.resolve("execution-evidence.json"));
            require(spec.executionEvidenceSha256().equals(hash(rawBundle)), REJECTED);
            Map<?, ?> bundle = decode(rawBundle, Map.class);
            require(bundle != null && bundle.keySet().equals(HASHES), REJECTED);
            for (Object value : bundle.values()) require(value instanceof String sha && isHash(sha), REJECTED);

            String frozen = requireFile(directory.resolve("continuation-spec.json"), bundle.get("specSha256"));
            require(spec.frozenSpecSha256().equals(bundle.get("specSha256")), REJECTED);
            verifySpec(tree(frozen), spec, parent, childCap);

            JsonNode gate = tree(requireFile(directory.resolve("evaluation-gate.json"), bundle.get("gateSha256")));
            require("PASS".equals(gate.path("status").asString()), REJECTED);
            for (String key : HASHES) {
                if (!"gateSha256".equals(key)) require(bundle.get(key).equals(gate.path(key).asString()), REJECTED);
            }
            String review = gate.path("reviewFile").asString();
            require(reviewRelative.equals(review) || (!fixture && "docs/ai/autonomous-ax/M2_CONTINUATION_REVIEW.md".equals(review)),
                    REJECTED);
            requireFile(root.resolve(review), bundle.get("reviewSha256"));

            JsonNode consent = tree(requireFile(directory.resolve("consent.json"), bundle.get("consentSha256")));
            require(consent.path("approved").asBoolean(false) && !consent.path("productionApproved").asBoolean(true)
                    && SCOPE.equals(consent.path("scope").asString()) && matchesCap(consent.path("cumulativeCap"), parent.cap()),
                    REJECTED);

            JsonNode price = tree(requireFile(directory.resolve("price-evidence.json"), bundle.get("priceEvidenceSha256")));
            require(parent.priceVersion().equals(price.path("knownModelPriceVersion").asString())
                    && ResponsesHttp.MODEL.equals(price.path("model").asString())
                    && ResponsesHttp.TIER.equals(price.path("serviceTier").asString()), REJECTED);
            verifySources(requireFile(directory.resolve("source.sha256"), bundle.get("sourceManifestSha256")));
        } catch (IOException | RuntimeException malformedOrChanged) {
            throw new LiveApproval.Rejected(REJECTED);
        }
    }

    private void verifySources(String manifest) throws IOException {
        var visited = new HashSet<Path>();
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        for (String line : manifest.lines().toList()) {
            var entry = SOURCE_ENTRY.matcher(line);
            require(entry.matches(), REJECTED);
            String name = entry.group(2);
            require(APPROVED_SOURCE.matcher(name).matches(), REJECTED);
            Path relative = Path.of(name);
            require(!relative.isAbsolute() && relative.toString().equals(name) && relative.normalize().equals(relative), REJECTED);
            Path path = root.resolve(relative);
            require(path.startsWith(root) && visited.add(path), REJECTED);
            byte[] bytes = ApprovalJournal.readFile(ApprovalJournal.path(path));
            require(entry.group(1).equals(HexFormat.of().formatHex(digest.digest(bytes))), REJECTED);
        }
        require(!visited.isEmpty(), REJECTED);
    }

    private static void verifySpec(JsonNode frozen, ContinuationSpec spec, LiveApproval parent, ModelBudget childCap) {
        require(frozen.path("schemaVersion").asInt(-1) == 1 && SCOPE.equals(frozen.path("scope").asString())
                && spec.runId().toString().equals(frozen.path("runId").asString())
                && spec.issuanceId().toString().equals(frozen.path("issuanceId").asString())
                && spec.ownerId() == frozen.path("ownerId").asLong(-1) && spec.epoch() == frozen.path("epoch").asInt(-1)
                && spec.expiresAt().equals(Instant.parse(frozen.path("expiresAt").asString()))
                && spec.priceExpiresAt().equals(Instant.parse(frozen.path("priceExpiresAt").asString()))
                && spec.fixtureHash().equals(frozen.path("fixtureSha256").asString())
                && parent.fixtureHash().equals(frozen.path("parentFixtureSha256").asString())
                && parent.endpoint().equals(frozen.path("endpoint").asString())
                && ResponsesHttp.MODEL.equals(frozen.path("model").asString())
                && ResponsesHttp.TIER.equals(frozen.path("serviceTier").asString())
                && ResponsesHttp.MAX_OUTPUT == frozen.path("outputCap").asInt(-1)
                && matchesCap(frozen.path("cumulativeCap"), parent.cap())
                && matchesCap(frozen.path("childCap"), childCap), REJECTED);
    }

    private static boolean matchesCap(JsonNode json, ModelBudget cap) {
        return json.path("calls").asLong(-1) == cap.calls() && json.path("inputTokens").asLong(-1) == cap.inputTokens()
                && json.path("outputTokens").asLong(-1) == cap.outputTokens() && json.path("micros").asLong(-1) == cap.micros();
    }

    private static String requireFile(Path path, Object digest) {
        String text = read(path);
        require(digest.equals(hash(text)), REJECTED);
        return text;
    }

    private static String read(Path file) {
        return ApprovalJournal.readText(ApprovalJournal.path(file));
    }
}
