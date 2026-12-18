package com.project.backend_api.ax.model;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.project.backend_api.ax.model.AxMetadataRecoveryEvidence.*;
import static com.project.backend_api.ax.model.LiveSalesEvaluation.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;

/** Fabricated loopback-only inputs. These snapshots are not evaluation or approval records. */
final class AxRecoveryLocalInputs {
    static final UUID APPROVAL = id("approval");
    static final UUID CHILD_RUN_ID = id("child-run");
    static final String RUNNER_ARCHIVE = "docs/ai/autonomous-ax/evidence/classpath-input-scripts.txt";
    static final String RUNNER_SHA = "6654ee35e7e3bf6a9b32cae76202c92ffa7bacab281f15872d9ee4113f8d29b0";
    static final String ROOT_APPROVAL = PARENT + "live-approval.json";
    static final String CHILD_APPROVAL = ROOT_JOURNAL + ".continuation-approval.json";
    static final String ROOT_GATE = PARENT + "evaluation-gate.json";
    static final String CHILD_GATE = OLD + "evaluation-gate.json";
    static final Set<String> ANCESTOR_KEYS = Set.of(ROOT_APPROVAL, CHILD_APPROVAL, ROOT_GATE, CHILD_GATE, OLD_ROWS,
            ROOT_JOURNAL, CHILD_JOURNAL, ROOT_JOURNAL + ".lock", CHILD_JOURNAL + ".lock");

    private AxRecoveryLocalInputs() {}

    static Path path(Path directory, String key) {
        if (!ANCESTOR_KEYS.contains(key)) throw new IllegalArgumentException("Unknown synthetic evidence key");
        Path local = directory.resolve("synthetic-ancestors");
        if (key.equals(OLD_ROWS)) return local.resolve("child-rows.jsonl");
        if (key.equals(ROOT_GATE)) return local.resolve("parent-gate.json");
        if (key.equals(CHILD_GATE)) return local.resolve("child-gate.json");
        return local.resolve(Path.of(key).getFileName());
    }

    static Set<String> sources() {
        var paths = new java.util.HashSet<>(migrationPaths());
        paths.add(RUNNER_ARCHIVE);
        paths.add("backend/src/main/java/com/project/backend_api/ax/model/ApprovalJournal.java");
        paths.add("backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecoveryEvidence.java");
        paths.add("backend/src/test/java/com/project/backend_api/ax/model/AxMetadataRecovery.java");
        paths.add("backend/src/test/java/com/project/backend_api/ax/model/AxRecoveryLocalInputs.java");
        return Set.copyOf(paths);
    }

    static Map<String, String> create(Path directory, int port, String fixture, Map<String, Goal> goals) throws IOException {
        Files.createDirectory(directory.resolve("synthetic-ancestors"));
        String endpoint = loopbackEndpoint(port);
        Path parent = path(directory, ROOT_JOURNAL);
        Path child = path(directory, CHILD_JOURNAL);
        Instant expiry = Instant.parse("2030-01-01T00:00:00Z");
        var parentApproval = LiveApproval.create(APPROVAL.toString(), null, endpoint, LiveApproval.LOOPBACK,
                parent, 1, 0, expiry, expiry, fixture, goals, Set.of(ResponsesHttp.MODEL),
                Math.toIntExact(ORIGINAL.calls()), ORIGINAL.inputTokens(), ORIGINAL.outputTokens(), ORIGINAL.micros());
        var settled = new LinkedHashMap<String, ApprovalJournal.Entry>();
        for (int i = 0; i < 16; i++) {
            // The simulated totals exercise the historic budget boundaries without performing any calls.
            var actual = new ModelBudget(1, 183, i < 8 ? 38 : 37, i < 8 ? 38 : 37);
            settled.put(hash("fixture-case-" + i), entry("settled-" + i, actual));
        }
        String parentChecksum = snapshot(directory, ROOT_APPROVAL, ROOT_JOURNAL, parentApproval, 48, settled);
        var link = new LiveContinuation.Link(fileSha(path(directory, ROOT_APPROVAL)), parent.toString(), fileSha(parent),
                fileSha(path(directory, ROOT_JOURNAL + ".lock")), id(ROOT_JOURNAL).toString(), 48, parentChecksum,
                hash("synthetic-parent-evidence"), PARENT_ACTUAL, hash("synthetic-spec"), hash("synthetic-execution"));
        var childApproval = new LiveApproval(APPROVAL.toString(), id("child-issuance").toString(), CHILD_RUN_ID.toString(),
                endpoint, LiveApproval.LOOPBACK, LiveApproval.LOOPBACK_CONTINUATION, child.toString(),
                parentApproval.hostHash(), 1, 0, expiry.toEpochMilli(), expiry.toEpochMilli(), parentApproval.priceVersion(),
                parentApproval.profileVersion(), parentApproval.schemaVersion(), parentApproval.toolVersion(), fixture,
                parentApproval.cases(), parentApproval.servedModels(), 8, 8L * ResponsesHttp.MAX_INPUT,
                8L * ResponsesHttp.MAX_OUTPUT, ORIGINAL.micros() - PARENT_ACTUAL.micros(), link);
        snapshot(directory, CHILD_APPROVAL, CHILD_JOURNAL, childApproval, 2, Map.of(hash("synthetic-unknown-case"), entry("unknown", null)));

        Files.writeString(path(directory, ROOT_GATE), "{\"status\":\"BLOCKED\",\"additionalPaidRequestsAllowed\":false,\"synthetic\":true}");
        Files.writeString(path(directory, CHILD_GATE), "{\"status\":\"BLOCKED\",\"additionalPaidRequestsAllowed\":false,\"synthetic\":true}");
        var rows = new StringBuilder();
        var unknown = new LinkedHashMap<String, Object>();
        unknown.put("state", "UNKNOWN");
        unknown.put("estimatedMicros", null);
        unknown.put("inputTokens", null);
        unknown.put("outputTokens", null);
        unknown.put("heldMicros", ResponsesHttp.UPPER.micros());
        for (int i = 0; i < 8; i++) {
            rows.append(json(Map.of("caseId", "holdout-%02d".formatted(i + 1), "requests", i == 0 ? 1 : 0,
                    "toolReadAttempts", 0, "toolResults", 0, "synthetic", true,
                    "model", i == 0 ? Map.of("code", "MODEL_RESPONSE_FIELDS", "accounting", unknown) : Map.of())))
                    .append('\n');
        }
        Files.writeString(path(directory, OLD_ROWS), rows);
        var hashes = new LinkedHashMap<String, String>();
        for (String key : ANCESTOR_KEYS) hashes.put(key, fileSha(path(directory, key)));
        return Map.copyOf(hashes);
    }

    private static ApprovalJournal.Entry entry(String label, ModelBudget actual) {
        return new ApprovalJournal.Entry(hash("synthetic-fingerprint-" + label), hash("synthetic-root-" + label),
                ResponsesHttp.UPPER, actual, hash("synthetic-proof-" + label), java.util.List.of(hash("synthetic-call-" + label)),
                hash("synthetic-receipt-" + label), actual == null ? null : hash("synthetic-usage-" + label));
    }

    private static String snapshot(Path dir, String approvalKey, String journalKey, LiveApproval approval, int generation,
                                   Map<String, ApprovalJournal.Entry> entries) throws IOException {
        Path journal = path(dir, journalKey);
        String manifest = json(approval);
        Files.writeString(path(dir, approvalKey), manifest);
        String lockId = id(journalKey).toString();
        var state = new ApprovalJournal.State(hash(manifest), LiveApproval.journalScope(approval.mode(), approval.endpoint(), journal),
                lockId, generation, entries);
        String content = json(state);
        String checksum = hash(content);
        Files.writeString(journal, json(Map.of("content", content, "checksum", checksum)));
        Files.writeString(path(dir, journalKey + ".lock"), json(Map.of("lockId", lockId, "generation", generation, "checksum", checksum)));
        return checksum;
    }

    private static UUID id(String label) {
        return UUID.nameUUIDFromBytes(("ax-recovery-loopback-fixture:" + label).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
