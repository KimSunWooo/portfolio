package com.project.backend_api.ax.intake;

import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Set;

public final class AxIntakePayload {
    private static final int MAX_BODY_BYTES = 2048;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private AxIntakePayload() {}

    public static String create(HttpServletRequest request) throws IOException {
        JsonNode body = read(request);
        only(body, Set.of("text"));
        return AxIntakeSyntax.normalize(requiredText(body, "text"));
    }

    public static Clarification clarify(HttpServletRequest request) throws IOException {
        JsonNode body = read(request);
        only(body, Set.of("version", "fields"));
        JsonNode fields = body.path("fields");
        only(fields, Set.of("from", "to", "source"));
        if (fields.isEmpty()) {
            throw invalid();
        }
        String source = fields.has("source") ? requiredText(fields, "source") : null;
        if (source != null && !source.matches("[A-Z]{1,12}")) {
            throw invalid();
        }
        return new Clarification(version(body), date(fields, "from"), date(fields, "to"), source);
    }

    public static Confirmation confirm(HttpServletRequest request) throws IOException {
        JsonNode body = read(request);
        only(body, Set.of("version", "candidateHash"));
        String hash = requiredText(body, "candidateHash");
        if (!hash.matches("[0-9a-f]{64}")) {
            throw invalid();
        }
        return new Confirmation(version(body), hash);
    }

    private static JsonNode read(HttpServletRequest request) throws IOException {
        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
            throw invalid();
        }
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            throw invalid();
        }
        try {
            var chars = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body));
            return JSON.readTree(chars.toString());
        } catch (CharacterCodingException | tools.jackson.core.JacksonException failure) {
            // Parser failures may include raw JSON fragments. Return a stable code without the cause.
            throw invalid();
        }
    }

    private static long version(JsonNode object) {
        JsonNode value = object.path("version");
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 1) {
            throw invalid();
        }
        return value.longValue();
    }

    private static LocalDate date(JsonNode object, String name) {
        if (!object.has(name)) {
            return null;
        }
        String value = requiredText(object, name);
        if (!value.matches("\\d{4}-\\d{2}-\\d{2}")) {
            throw invalid();
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException failure) {
            throw invalid();
        }
    }

    private static void only(JsonNode object, Set<String> names) {
        if (object == null || !object.isObject() || !names.containsAll(object.propertyNames())) {
            throw invalid();
        }
    }

    private static String requiredText(JsonNode object, String name) {
        JsonNode value = object.path(name);
        if (!value.isString()) {
            throw invalid();
        }
        return value.asString();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("INVALID_INTAKE_REQUEST");
    }

    public record Clarification(long version, LocalDate from, LocalDate to, String source) {}
    public record Confirmation(long version, String candidateHash) {}
}
