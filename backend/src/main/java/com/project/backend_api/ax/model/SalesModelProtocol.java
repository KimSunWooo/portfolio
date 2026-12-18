package com.project.backend_api.ax.model;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.cfg.JsonNodeFeature;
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

final class SalesModelProtocol {
    private SalesModelProtocol() {}

    static final String SCHEMA_VERSION = "sales-action.v1";
    static final String TOOL_VERSION = "sales-summary.v1";
    static final String TOOL_NAME = "read_sales_summary";
    static final int MAX_RESPONSE_BYTES = 8192;
    private static final JsonMapper JSON = JsonMapper.builder(JsonFactory.builder().streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(24).maxStringLength(65_536).build()).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final ObjectReader EXACT_DECIMAL_TREE = JSON.reader().with(JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private static final Set<String> ARGUMENT_FIELDS = Set.of("source", "from", "to");

    static final class InvalidProposal extends RuntimeException {
        InvalidProposal(String code) { super(code); }
    }

    static Map<String, Object> tool(String source) {
        Map<String, Object> schema = Map.of(
                "type", "object",
                "required", List.of("source", "from", "to"),
                "additionalProperties", false,
                "properties", Map.of(
                        "source", Map.of("type", "string", "enum", List.of(source)),
                        "from", Map.of("type", "string", "format", "date"),
                        "to", Map.of("type", "string", "format", "date")));
        return Map.of("type", "function", "name", TOOL_NAME, "strict", true, "parameters", schema);
    }

    static void arguments(String raw, String source, LocalDate from, LocalDate to) {
        JsonNode arguments = readObject(raw);
        exact(arguments, ARGUMENT_FIELDS);
        String proposedSource = string(arguments, "source");
        LocalDate proposedFrom;
        LocalDate proposedTo;
        try {
            proposedFrom = date(string(arguments, "from"));
            proposedTo = date(string(arguments, "to"));
            if (!Set.of("DEMO", "LIVE").contains(proposedSource) || proposedFrom.getYear() < 1
                    || proposedTo.isBefore(proposedFrom) || proposedFrom.plusDays(30).isBefore(proposedTo)) {
                throw new IllegalArgumentException("FORMAT");
            }
        } catch (RuntimeException invalid) {
            throw new InvalidProposal("ARGUMENT_FORMAT");
        }
        if (!source.equals(proposedSource)) throw new InvalidProposal("SOURCE_MISMATCH");
        if (!from.equals(proposedFrom) || !to.equals(proposedTo)) throw new InvalidProposal("PERIOD_MISMATCH");
    }

    private static LocalDate date(String value) {
        if (value == null || !value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            throw new IllegalArgumentException("DATE_FORMAT");
        }
        return LocalDate.parse(value);
    }

    static String json(Object value) {
        return JSON.writeValueAsString(value);
    }

    static <T> T decode(String value, Class<T> type) {
        return JSON.readValue(value, type);
    }

    static JsonNode tree(String value) {
        return JSON.readTree(value);
    }

    static JsonNode treeWithExactDecimals(String value) {
        return EXACT_DECIMAL_TREE.readTree(value);
    }

    static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static JsonNode readObject(String json) {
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

    static void exact(JsonNode node, Set<String> expected) {
        var fields = new HashSet<String>(node.propertyNames());
        if (!fields.equals(expected)) throw new InvalidProposal("OBJECT_FIELDS");
    }

    static String string(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && value.isString() ? value.asString() : null;
    }

    static boolean refusal(JsonNode node) {
        JsonNode parts = node.get("content");
        if (parts == null || !parts.isArray()) return false;
        for (JsonNode part : parts) {
            if ("refusal".equals(string(part, "type"))) return true;
        }
        return false;
    }
}
