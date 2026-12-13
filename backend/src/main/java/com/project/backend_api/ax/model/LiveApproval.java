package com.project.backend_api.ax.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static com.project.backend_api.ax.model.LiveSalesEvaluation.*;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;

record LiveApproval(String approvalId, String issuanceId, String runId, String endpoint, String region, String mode,
                    String journal, String hostHash, long ownerId, int epoch, long expiresAt, long priceExpiresAt,
                    String priceVersion, String profileVersion, String schemaVersion, String toolVersion,
                    String fixtureHash, Map<String, ApprovedGoal> cases, Set<String> servedModels,
                    int maxCalls, long maxInput, long maxOutput, long maxMicros,
                    @JsonInclude(JsonInclude.Include.NON_NULL) LiveContinuation.Link continuation) {
    static final String PROFILE_VERSION = "luna-low-standard-30m-v1";
    static final String LOOPBACK = "LOOPBACK";
    static final String UNVERIFIED = "UNVERIFIED";
    static final String CONTINUATION = "CONTINUATION";
    static final String LOOPBACK_CONTINUATION = "LOOPBACK_CONTINUATION";
    static final String REGION = "global";
    static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    record ApprovedGoal(String source, String from, String to) {
        static ApprovedGoal of(Goal goal) {
            return new ApprovedGoal(goal.source().name(), goal.from().toString(), goal.to().toString());
        }

        Goal goal() {
            return new Goal(Source.valueOf(source), LocalDate.parse(from), LocalDate.parse(to));
        }
    }

    LiveApproval {
        UUID.fromString(approvalId);
        UUID.fromString(issuanceId);
        boolean successor = CONTINUATION.equals(mode) || LOOPBACK_CONTINUATION.equals(mode);
        boolean local = LOOPBACK.equals(mode) || LOOPBACK_CONTINUATION.equals(mode);
        require(successor == (continuation != null), "MODEL_APPROVAL_SCOPE");
        if (successor) UUID.fromString(runId);
        if (!local) {
            UUID.fromString(runId);
            require((UNVERIFIED.equals(mode) || successor) && ResponsesHttp.ENDPOINT.equals(endpoint) && REGION.equals(region),
                    "MODEL_APPROVAL_SCOPE");
        } else {
            require((successor || runId == null) && endpoint.matches("http://127[.]0[.]0[.]1:[0-9]{1,5}/v1/responses")
                    && LOOPBACK.equals(region) && Set.of(ResponsesHttp.MODEL).equals(servedModels),
                    "MODEL_APPROVAL_SCOPE");
        }
        require(isHash(hostHash) && isHash(fixtureHash) && ownerId > 0 && epoch >= 0
                && expiresAt > 0 && priceExpiresAt >= expiresAt && ResponsesHttp.PRICE_VERSION.equals(priceVersion)
                && PROFILE_VERSION.equals(profileVersion) && SCHEMA_VERSION.equals(schemaVersion)
                && TOOL_VERSION.equals(toolVersion) && Path.of(journal).isAbsolute(), "MODEL_APPROVAL_SCOPE");
        require(maxCalls >= 1 && maxCalls <= 24 && maxInput >= 1
                && maxInput <= 24L * ResponsesHttp.MAX_INPUT && maxOutput >= 1
                && maxOutput <= 24L * ResponsesHttp.MAX_OUTPUT && maxMicros >= 1 && maxMicros <= (local ? 1_000_000 : 500_000),
                "MODEL_APPROVAL_CAP");
        require(cases != null && !cases.isEmpty() && cases.size() <= 24
                && servedModels != null && !servedModels.isEmpty() && servedModels.size() <= 24,
                "MODEL_APPROVAL_SCOPE");
        for (var entry : cases.entrySet()) {
            require(entry.getKey().matches("[A-Za-z0-9_-]{1,64}"), "MODEL_APPROVAL_CASE");
            Goal goal = entry.getValue().goal();
            require(goal.from().getYear() >= 1000 && goal.to().getYear() <= 9999
                    && !goal.from().plusDays(30).isBefore(goal.to()), "MODEL_APPROVAL_CASE");
        }
        for (String model : servedModels) {
            require(model.matches("gpt-6-luna(?:-[0-9]{4}-[0-9]{2}-[0-9]{2})?"), "MODEL_APPROVAL_MODEL");
        }
        cases = Map.copyOf(cases);
        servedModels = Set.copyOf(servedModels);
    }

    static LiveApproval create(String approvalId, String runId, String endpoint, String mode,
                               Path journal, long owner, int epoch, Instant expiry, Instant priceExpiry,
                               String fixtureHash, Map<String, Goal> goals, Set<String> models, int calls,
                               long input, long output, long micros) {
        var cases = new TreeMap<String, ApprovedGoal>();
        goals.forEach((key, goal) -> cases.put(key, ApprovedGoal.of(goal)));
        return new LiveApproval(approvalId, UUID.randomUUID().toString(), runId, endpoint, LOOPBACK.equals(mode) ? LOOPBACK : REGION,
                mode, ApprovalJournal.path(journal).toString(), currentHostHash(), owner, epoch, expiry.toEpochMilli(),
                priceExpiry.toEpochMilli(), ResponsesHttp.PRICE_VERSION, PROFILE_VERSION, SCHEMA_VERSION, TOOL_VERSION,
                fixtureHash, cases, models, calls, input, output, micros, null);
    }

    record Loaded(LiveApproval approval, String digest) {}

    static Loaded load(Path file, Path journal, String endpoint, String mode, String expectedDigest) {
        try {
            byte[] content = ApprovalJournal.readFile(ApprovalJournal.path(file));
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(content)).toString();
            String digest = hash(text);
            require(LOOPBACK.equals(mode) || (isHash(expectedDigest) && expectedDigest.equals(digest)),
                    "MODEL_APPROVAL_DIGEST");
            LiveApproval approval = decode(text, LiveApproval.class);
            require(mode.equals(approval.mode()) && endpoint.equals(approval.endpoint())
                    && ApprovalJournal.path(journal).toString().equals(approval.journal())
                    && currentHostHash().equals(approval.hostHash()), "MODEL_APPROVAL_SCOPE");
            return new Loaded(approval, digest);
        } catch (IOException | RuntimeException failure) {
            if (failure instanceof Rejected rejected) throw rejected;
            throw new Rejected("MODEL_APPROVAL_FILE");
        }
    }

    void check(RunContext context, Goal goal, Instant current) {
        require(context.ownerId() == ownerId && context.epoch() == epoch && context.repetition() == 1
                && (runId == null || context.runId().toString().equals(runId))
                && fixtureHash.equals(context.fixtureHash()) && current.isBefore(context.deadline())
                && current.toEpochMilli() < expiresAt && current.toEpochMilli() < priceExpiresAt
                && Objects.equals(cases.get(context.caseId()), ApprovedGoal.of(goal))
                && !goal.to().isAfter(current.atZone(SEOUL).toLocalDate()), "MODEL_APPROVAL_SCOPE");
    }

    ModelBudget cap() { return new ModelBudget(maxCalls, maxInput, maxOutput, maxMicros); }

    static String journalScope(String mode, String endpoint, Path path) {
        return hash("live-journal-scope|" + mode + "|" + endpoint + "|" + currentHostHash() + "|" + path);
    }

    private static String currentHostHash() {
        try {
            String machine = Files.readString(Path.of("/etc/machine-id")).strip();
            require(machine.matches("[0-9a-f]{32}"), "MODEL_APPROVAL_HOST");
            return hash("approval-host|" + machine);
        } catch (IOException failure) {
            throw new Rejected("MODEL_APPROVAL_HOST");
        }
    }

    static void require(boolean condition, String code) {
        if (!condition) throw new Rejected(code);
    }

    static final class Rejected extends RuntimeException {
        Rejected(String code) { super(code); }
    }
}
