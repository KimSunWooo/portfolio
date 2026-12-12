package com.project.backend_api.ax.model;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static com.project.backend_api.ax.model.ModelLedger.Receipt;
import static com.project.backend_api.ax.model.ModelLedger.Resolution;

final class ResponsesMock implements ModelPort {
    static final String SCHEMA_VERSION = "sales-action.v1";
    static final String TOOL_VERSION = "sales-summary.v1";
    static final String TOOL_NAME = "read_sales_summary";
    static final int MAX_RESPONSE_BYTES = 8192;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final Set<String> ARGUMENT_FIELDS = Set.of("source", "from", "to");

    enum Source { DEMO, LIVE }
    record Goal(Source source, LocalDate from, LocalDate to) {
        Goal {
            if (source == null || from == null || to == null || to.isBefore(from) || from.getYear() < 1
                    || to.getYear() > 9999 || from.plusDays(30).isBefore(to)) {
                throw new IllegalArgumentException("MODEL_GOAL_FORMAT");
            }
        }
    }
    record Input(Goal goal, String schemaVersion, String toolVersion, ModelBudget budget,
                 long deadlineEpochMillis, int maxOutput, Map<String, Object> tool) {}
    record Request(String callId, String profileId, Input input) {}
    record Proposal(String callId, Goal goal) {}
    record Reply(Receipt receipt, String body) {
        Reply {
            if (receipt == null || (receipt.resolution() != Resolution.COMPLETED && body != null)) {
                throw new IllegalArgumentException("MOCK_REPLY");
            }
        }

        static Reply completed(String proof, ModelBudget usage, String body) {
            return new Reply(new Receipt(Resolution.COMPLETED, proof, usage), body);
        }
    }
    static final class InvalidProposal extends RuntimeException {
        InvalidProposal(String code) { super(code); }
    }

    private final Function<Request, Reply> transport;

    ResponsesMock(Function<Request, Reply> transport) {
        this.transport = transport;
    }

    @Override
    public Reply propose(Request request) {
        return transport.apply(request);
    }

    static Input input(Goal goal, ModelBudget budget, long deadlineEpochMillis, int maxOutput) {
        Map<String, Object> schema = Map.of(
                "type", "object",
                "required", List.of("source", "from", "to"),
                "additionalProperties", false,
                "properties", Map.of(
                        "source", Map.of("type", "string", "enum", List.of(goal.source().name())),
                        "from", Map.of("type", "string", "format", "date"),
                        "to", Map.of("type", "string", "format", "date")));
        return new Input(goal, SCHEMA_VERSION, TOOL_VERSION, budget, deadlineEpochMillis, maxOutput,
                Map.of("type", "function", "name", TOOL_NAME, "strict", true, "parameters", schema));
    }

    static Proposal validate(Request request, String body) {
        JsonNode root = readObject(body);
        if ("incomplete".equals(string(root, "status"))) throw new InvalidProposal("TRUNCATED");
        if (!"completed".equals(string(root, "status"))) throw new InvalidProposal("UNSUPPORTED_STATUS");
        JsonNode output = root.get("output");
        if (output == null || !output.isArray() || output.size() != 1) {
            throw new InvalidProposal("FUNCTION_CALL_COUNT");
        }
        JsonNode call = output.get(0);
        if ("refusal".equals(string(call, "type")) || ("message".equals(string(call, "type")) && refusal(call))) {
            throw new InvalidProposal("REFUSAL");
        }
        if (!"function_call".equals(string(call, "type"))) throw new InvalidProposal("UNSUPPORTED_OUTPUT");
        exact(root, Set.of("status", "output"));
        exact(call, Set.of("type", "name", "call_id", "arguments"));
        if (!TOOL_NAME.equals(string(call, "name"))) throw new InvalidProposal("TOOL_NOT_ALLOWED");
        if (!request.callId().equals(string(call, "call_id"))) throw new InvalidProposal("CALL_ID_MISMATCH");
        JsonNode arguments = readObject(string(call, "arguments"));
        exact(arguments, ARGUMENT_FIELDS);
        Goal proposed;
        try {
            String from = string(arguments, "from");
            String to = string(arguments, "to");
            if (from == null || to == null || !from.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")
                    || !to.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                throw new IllegalArgumentException("DATE_FORMAT");
            }
            proposed = new Goal(Source.valueOf(string(arguments, "source")), LocalDate.parse(from), LocalDate.parse(to));
        } catch (RuntimeException invalid) {
            throw new InvalidProposal("ARGUMENT_FORMAT");
        }
        if (proposed.source() != request.input().goal().source()) throw new InvalidProposal("SOURCE_MISMATCH");
        if (!request.input().goal().equals(proposed)) throw new InvalidProposal("PERIOD_MISMATCH");
        return new Proposal(request.callId(), proposed);
    }

    static String call(String callId, String tool, String args) {
        return json(Map.of("status", "completed", "output", List.of(Map.of(
                "type", "function_call", "name", tool, "call_id", callId, "arguments", args))));
    }

    static String json(Object value) {
        return JSON.writeValueAsString(value);
    }

    static JsonNode tree(String value) {
        return JSON.readTree(value);
    }

    static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static JsonNode readObject(String json) {
        if (json == null || json.length() > MAX_RESPONSE_BYTES
                || json.getBytes(StandardCharsets.UTF_8).length > MAX_RESPONSE_BYTES) {
            throw new InvalidProposal("RESPONSE_SIZE");
        }
        JsonNode node;
        try {
            node = JSON.readTree(json);
        } catch (RuntimeException invalid) {
            throw new InvalidProposal("INVALID_JSON");
        }
        if (node == null || !node.isObject()) throw new InvalidProposal("OBJECT_REQUIRED");
        return node;
    }

    private static void exact(JsonNode node, Set<String> expected) {
        var fields = new HashSet<String>(node.propertyNames());
        if (!fields.equals(expected)) throw new InvalidProposal("OBJECT_FIELDS");
    }

    private static String string(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isString() ? value.asString() : null;
    }

    private static boolean refusal(JsonNode node) {
        JsonNode parts = node.get("content");
        if (parts == null || !parts.isArray()) return false;
        for (JsonNode part : parts) {
            if ("refusal".equals(string(part, "type"))) return true;
        }
        return false;
    }
}
