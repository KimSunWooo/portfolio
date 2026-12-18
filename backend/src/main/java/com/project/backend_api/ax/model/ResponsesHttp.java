package com.project.backend_api.ax.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.NumericNode;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodySubscriber;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

import static com.project.backend_api.ax.model.LiveSalesEvaluation.Goal;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;

final class ResponsesHttp implements ModelPort<Goal, ResponsesHttp.Reply> {
    private static final Logger LOG = LoggerFactory.getLogger(ResponsesHttp.class);
    private static final int MAX_DIAGNOSTIC_FIELDS = 8;
    static final String MODEL = "gpt-6-luna";
    static final String TIER = "default";
    static final String PRICE_VERSION = "openai-standard-2026-12-13";
    static final String ENDPOINT = "https://api.openai.com/v1/responses";
    static final int MAX_OUTPUT = 512;
    static final int MAX_INPUT = 922_000;
    private static final int LONG_CONTEXT_START = 272_000;
    static final ModelBudget UPPER = new ModelBudget(1, MAX_INPUT, MAX_OUTPUT, micros(MAX_INPUT * 250L + MAX_OUTPUT * 750L));
    static final int MAX_HTTP_BYTES = 65_536;

    private static final Set<String> RESPONSE_FIELDS = Set.of("id", "object", "status", "error", "incomplete_details",
            "model", "output", "service_tier", "access_programs", "usage", "tool_usage", "billing", "tools",
            "context_management", "background", "background_options");
    private static final Set<String> SIDE_METADATA = Set.of("created_at", "completed_at", "instructions", "max_output_tokens",
            "max_tool_calls", "output_text", "parallel_tool_calls", "previous_response_id",
            "prompt", "prompt_cache_key", "prompt_cache_retention", "prompt_cache_options", "reasoning",
            "safety_identifier", "store", "temperature", "text", "tool_choice", "top_logprobs", "top_p",
            "truncation", "user", "metadata", "conversation", "expires_at", "image", "input_transformations",
            "moderation", "prompt_cache_diagnostics");
    // Observed compatibility profile for top-level generation metadata only.
    private static final Set<String> OBSERVED_PENALTY_METADATA = Set.of("frequency_penalty", "presence_penalty");
    private static final BigDecimal MAX_PENALTY = BigDecimal.valueOf(2);
    private static final Set<String> CALL_FIELDS = Set.of("type", "name", "arguments", "call_id", "id", "status");
    private static final Set<String> REASONING_FIELDS = Set.of("type", "id", "summary", "content", "encrypted_content", "status");
    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .proxy(ProxySelector.of(null)).followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5)).build();
    private final URI endpoint;
    private final Supplier<String> credentials;
    private final Set<String> allowedServedModels;

    ResponsesHttp(int loopbackPort, Supplier<String> credentials) {
        endpoint = URI.create(LiveSalesEvaluation.loopbackEndpoint(loopbackPort));
        this.credentials = credentials;
        allowedServedModels = Set.of(MODEL);
    }

    ResponsesHttp(Supplier<String> credentials, Set<String> allowedServedModels) {
        endpoint = URI.create(ENDPOINT);
        this.credentials = credentials;
        this.allowedServedModels = Set.copyOf(allowedServedModels);
    }

    record Usage(long input, long output, long cached, long written, long reasoning, long estimatedMicros) {
        ModelBudget actual() { return new ModelBudget(1, input, output, estimatedMicros); }
    }

    record Reply(String code, String responseId, List<String> callIds, String argumentBinding,
                 String servedModel, String servedTier,
                 boolean terminal, Usage usage) {
        static Reply unknown(String code) { return new Reply(code, null, List.of(), null, null, null, false, null); }
        boolean executable() {
            return "PROPOSAL_VALID".equals(code) && usage != null && UPPER.covers(usage.actual());
        }
    }

    @Override
    public Reply propose(Goal goal) {
        return send(goal, prepare(goal));
    }

    HttpRequest prepare(Goal goal) {
        var request = HttpRequest.newBuilder(endpoint).timeout(TIMEOUT)
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .POST(new SinglePublication(body(goal)));
        if (credentials != null) {
            String key = credentials.get();
            LiveApproval.require(key != null && !key.isBlank(), "MODEL_CREDENTIAL_ABSENT");
            request.header("Authorization", "Bearer " + key);
        }
        return request.build();
    }

    Reply send(Goal goal, HttpRequest prepared) {
        CompletableFuture<HttpResponse<byte[]>> pending = null;
        try {
            pending = client.sendAsync(prepared, ignored -> new BoundedBody());
            HttpResponse<byte[]> response = pending.get(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            if (response.statusCode() != 200) return Reply.unknown("MODEL_HTTP_STATUS");
            return parse(goal, response.body(), allowedServedModels);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Reply.unknown("MODEL_TRANSPORT_UNKNOWN");
        } catch (Exception failure) {
            return Reply.unknown("MODEL_TRANSPORT_UNKNOWN");
        } finally {
            if (pending != null && !pending.isDone()) pending.cancel(true);
        }
    }

    static byte[] body(Goal goal) {
        return json(Map.ofEntries(
                Map.entry("model", MODEL), Map.entry("reasoning", Map.of("effort", "low")),
                Map.entry("max_output_tokens", MAX_OUTPUT), Map.entry("store", false),
                Map.entry("service_tier", TIER), Map.entry("parallel_tool_calls", false),
                Map.entry("prompt_cache_options", Map.of("mode", "explicit", "ttl", "30m")),
                Map.entry("tool_choice", Map.of("type", "function", "name", TOOL_NAME)),
                Map.entry("tools", List.of(tool(goal.source().name()))),
                Map.entry("instructions", "Call read_sales_summary once. Copy source, from and to exactly from the given synthetic goal."),
                Map.entry("input", json(Map.of("source", goal.source().name(), "from", goal.from().toString(),
                        "to", goal.to().toString()))))).getBytes(StandardCharsets.UTF_8);
    }

    static Reply parse(Goal goal, byte[] body, Set<String> allowedServedModels) {
        JsonNode root;
        try {
            if (body.length == 0 || body.length > MAX_HTTP_BYTES) return Reply.unknown("MODEL_RESPONSE_SIZE");
            root = treeWithExactDecimals(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body)).toString());
            if (root == null || !root.isObject()) return Reply.unknown("MODEL_RESPONSE_OBJECT");
        } catch (Exception failure) {
            return Reply.unknown("MODEL_RESPONSE_JSON");
        }

        String id = vendorId(root, "id", "resp_");
        String status = string(root, "status");
        boolean terminal = "completed".equals(status) || "incomplete".equals(status) || "failed".equals(status)
                || "cancelled".equals(status);
        if (id == null || !terminal || !"response".equals(string(root, "object"))) {
            return Reply.unknown("MODEL_RESPONSE_STATUS");
        }
        String served = string(root, "model");
        String tier = string(root, "service_tier");
        boolean termsMatch = served != null && allowedServedModels.contains(served) && TIER.equals(tier)
                && standardAccessProgram(root.get("access_programs"));
        boolean supportedEnvelope = supportedEnvelope(root);
        boolean unsupportedItems = unsupportedItems(root.get("output"));
        Usage usage = termsMatch && supportedEnvelope && !unsupportedItems && knownBilling(root.get("billing"))
                && onlyApplicationTool(root.get("tools")) && zeroHostedUsage(root.get("tool_usage"))
                ? usage(root.get("usage"), "completed".equals(status)) : null;
        String code = "PROPOSAL_VALID";
        List<String> callIds = callIds(root);
        String argumentBinding;
        try {
            if (!supportedEnvelope) throw new InvalidProposal("MODEL_RESPONSE_FIELDS");
            JsonNode call = onlyCall(root, status);
            if (vendorId(call, "call_id", "call_") == null) throw new InvalidProposal("MODEL_CALL_ID");
            if (!TOOL_NAME.equals(string(call, "name"))) throw new InvalidProposal("TOOL_NOT_ALLOWED");
            arguments(string(call, "arguments"), goal.source().name(), goal.from(), goal.to());
            argumentBinding = hash("validated-arguments|" + goal);
        } catch (InvalidProposal rejected) {
            code = rejected.getMessage();
            argumentBinding = rejectedArguments(root);
        }
        if (!termsMatch) code = "MODEL_SERVED_TERMS";
        else if (supportedEnvelope && usage == null && !unsupportedItems) code = "MODEL_USAGE_UNKNOWN";
        else if (usage != null && !UPPER.covers(usage.actual())) code = "MODEL_BUDGET_DEBT";
        return new Reply(code, id, callIds, argumentBinding, safeLabel(served), safeLabel(tier), true, usage);
    }

    private static String rejectedArguments(JsonNode root) {
        JsonNode output = root.get("output");
        var fingerprints = new java.util.ArrayList<String>();
        if (output != null && output.isArray()) {
            for (JsonNode item : output) {
                if ("function_call".equals(string(item, "type"))) {
                    fingerprints.add(hash("rejected-call|" + item.get("name") + "|" + item.get("arguments")));
                }
            }
        }
        return hash("rejected-arguments|" + fingerprints);
    }

    private static boolean unsupportedItems(JsonNode output) {
        if (output == null || !output.isArray()) return true;
        var allowed = Set.of("function_call", "message", "refusal", "reasoning");
        for (JsonNode item : output) {
            String type = string(item, "type");
            if (type == null || !allowed.contains(type)) return true;
        }
        return false;
    }

    private static List<String> callIds(JsonNode root) {
        JsonNode output = root.get("output");
        if (output == null || !output.isArray()) return List.of();
        var ids = new java.util.TreeSet<String>();
        for (JsonNode item : output) {
            if ("function_call".equals(string(item, "type"))) {
                String id = vendorId(item, "call_id", "call_");
                if (id != null) ids.add(id);
            }
        }
        return List.copyOf(ids);
    }

    private static boolean supportedEnvelope(JsonNode root) {
        var shape = new ArrayList<String>();
        boolean supported = true;
        for (String field : root.propertyNames()) {
            if (RESPONSE_FIELDS.contains(field) || SIDE_METADATA.contains(field)) continue;
            JsonNode value = root.get(field);
            if (OBSERVED_PENALTY_METADATA.contains(field)) {
                supported &= supportedPenaltyMetadata(value);
                continue;
            }
            describeUnknownField(shape, field, value);
            // A new null placeholder carries neither an instruction nor a charge. Populated additions need review.
            supported &= value.isNull();
        }
        logShape("response", shape);
        // These options were not requested and can change how the response is produced or priced.
        JsonNode background = root.get("background");
        return supported && !nonNull(root, "context_management") && !nonNull(root, "background_options")
                && (background == null || background.isNull() || (background.isBoolean() && !background.asBoolean()));
    }

    private static boolean supportedPenaltyMetadata(JsonNode value) {
        return value.isNull() || (value instanceof NumericNode number && !number.isNaN()
                && number.decimalValue().abs().compareTo(MAX_PENALTY) <= 0);
    }

    private static boolean knownBilling(JsonNode billing) {
        if (billing == null || billing.isNull()) return true;
        try {
            known(billing, Set.of("payer"), "MODEL_BILLING_FIELDS");
            return "developer".equals(string(billing, "payer"));
        } catch (InvalidProposal unknown) {
            return false;
        }
    }

    private static boolean onlyApplicationTool(JsonNode tools) {
        if (tools == null) return true;
        if (!tools.isArray() || tools.size() > 1) return false;
        for (JsonNode tool : tools) {
            if (!"function".equals(string(tool, "type")) || !TOOL_NAME.equals(string(tool, "name"))) return false;
        }
        return true;
    }

    private static JsonNode onlyCall(JsonNode root, String status) {
        if ("incomplete".equals(status)) throw new InvalidProposal("TRUNCATED");
        if (!"completed".equals(status) || nonNull(root, "incomplete_details") || nonNull(root, "error")) {
            throw new InvalidProposal("UNSUPPORTED_STATUS");
        }
        JsonNode output = root.get("output");
        if (output == null || !output.isArray()) throw new InvalidProposal("FUNCTION_CALL_COUNT");
        JsonNode call = null;
        for (JsonNode item : output) {
            String type = string(item, "type");
            if ("reasoning".equals(type)) {
                known(item, REASONING_FIELDS, "MODEL_REASONING_FIELDS");
                checkReasoning(item);
            } else if ("function_call".equals(type)) {
                if (call != null) throw new InvalidProposal("FUNCTION_CALL_COUNT");
                known(item, CALL_FIELDS, "MODEL_FUNCTION_FIELDS");
                if ((nonNull(item, "id") && vendorId(item, "id", "fc_") == null)
                        || (nonNull(item, "status") && !"completed".equals(string(item, "status")))) {
                    throw new InvalidProposal("MODEL_FUNCTION_STATUS");
                }
                call = item;
            } else if ("refusal".equals(type) || ("message".equals(type) && refusal(item))) {
                throw new InvalidProposal("REFUSAL");
            } else {
                throw new InvalidProposal("UNSUPPORTED_OUTPUT");
            }
        }
        if (call == null) throw new InvalidProposal("FUNCTION_CALL_COUNT");
        return call;
    }

    private static void checkReasoning(JsonNode item) {
        if (vendorId(item, "id", "rs_") == null
                || (nonNull(item, "encrypted_content") && string(item, "encrypted_content") == null)
                || (nonNull(item, "status") && !"completed".equals(string(item, "status")))) {
            throw new InvalidProposal("MODEL_REASONING_FIELDS");
        }
        reasoningParts(item.get("summary"), "summary_text");
        reasoningParts(item.get("content"), "reasoning_text");
    }

    private static void reasoningParts(JsonNode parts, String type) {
        if (parts == null || parts.isNull()) return;
        if (!parts.isArray()) throw new InvalidProposal("MODEL_REASONING_FIELDS");
        for (JsonNode part : parts) {
            known(part, Set.of("type", "text"), "MODEL_REASONING_FIELDS");
            if (!type.equals(string(part, "type")) || string(part, "text") == null) {
                throw new InvalidProposal("MODEL_REASONING_FIELDS");
            }
        }
    }

    private static boolean standardAccessProgram(JsonNode program) {
        if (program == null || program.isNull()) return true;
        return program.isObject() && program.propertyNames().equals(Set.of("cyber"))
                && "standard".equals(string(program, "cyber"));
    }

    private static boolean zeroHostedUsage(JsonNode hosted) {
        // The request offers only our application function. The provider can omit this optional object.
        if (hosted == null) return true;
        try {
            exactObject(hosted, Set.of("image_gen", "web_search"));
            JsonNode search = hosted.get("web_search");
            exactObject(search, Set.of("num_requests"));
            if (token(search, "num_requests") != 0) return false;
            JsonNode image = hosted.get("image_gen");
            known(image, Set.of("input_tokens", "input_tokens_details", "output_tokens", "total_tokens",
                    "cached_tokens", "cached_tokens_details", "output_tokens_details"), "MODEL_HOSTED_USAGE_FIELDS");
            if (token(image, "input_tokens") != 0 || token(image, "output_tokens") != 0
                    || token(image, "total_tokens") != 0
                    || (image.has("cached_tokens") && token(image, "cached_tokens") != 0)) return false;
            return zeroParts(image.get("input_tokens_details"), Set.of("image_tokens", "text_tokens"))
                    && (!image.has("output_tokens_details")
                        || zeroParts(image.get("output_tokens_details"), Set.of("image_tokens", "text_tokens")))
                    && (!image.has("cached_tokens_details")
                        || zeroParts(image.get("cached_tokens_details"), Set.of("cached_image_tokens", "cached_text_tokens")));
        } catch (RuntimeException unknown) {
            return false;
        }
    }

    private static boolean zeroParts(JsonNode parts, Set<String> fields) {
        exactObject(parts, fields);
        return fields.stream().allMatch(field -> token(parts, field) == 0);
    }

    private static void exactObject(JsonNode node, Set<String> fields) {
        known(node, fields, "MODEL_HOSTED_USAGE_FIELDS");
        if (!node.propertyNames().equals(fields)) throw new InvalidProposal("MODEL_HOSTED_USAGE_FIELDS");
    }

    private static Usage usage(JsonNode usage, boolean completed) {
        try {
            known(usage, Set.of("input_tokens", "output_tokens", "total_tokens", "input_tokens_details",
                    "output_tokens_details"), "MODEL_USAGE_FIELDS");
            long input = token(usage, "input_tokens");
            long output = token(usage, "output_tokens");
            if (input == 0 || (completed && output == 0)
                    || Math.addExact(input, output) != token(usage, "total_tokens")) return null;
            JsonNode inputs = usage.get("input_tokens_details");
            JsonNode outputs = usage.get("output_tokens_details");
            known(inputs, Set.of("cached_tokens", "cache_write_tokens", "cache_write_tokens_details"), "MODEL_USAGE_FIELDS");
            known(outputs, Set.of("reasoning_tokens"), "MODEL_USAGE_FIELDS");
            long cached = token(inputs, "cached_tokens");
            long written = token(inputs, "cache_write_tokens");
            long reasoning = token(outputs, "reasoning_tokens");
            if (reasoning > output || Math.addExact(cached, written) > input) return null;
            if (written > 0 && !nonNull(inputs, "cache_write_tokens_details")) return null;
            if (nonNull(inputs, "cache_write_tokens_details")) {
                JsonNode writes = inputs.get("cache_write_tokens_details");
                known(writes, Set.of("ttl_12h_tokens", "ttl_30m_tokens"), "MODEL_USAGE_FIELDS");
                if (token(writes, "ttl_12h_tokens") != 0 || token(writes, "ttl_30m_tokens") != written) return null;
            }
            boolean longContext = input > LONG_CONTEXT_START;
            if (longContext && written > 0) return null;
            long estimated = micros(Math.addExact(Math.addExact(
                    Math.multiplyExact(input - cached - written, longContext ? 200 : 100),
                    Math.multiplyExact(cached, longContext ? 20 : 10)), Math.addExact(
                    Math.multiplyExact(written, 125), Math.multiplyExact(output, longContext ? 750 : 500))));
            return new Usage(input, output, cached, written, reasoning, estimated);
        } catch (RuntimeException unknown) {
            return null;
        }
    }

    private static long token(JsonNode node, String name) {
        JsonNode value = node.get(name);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.asLong() < 0) {
            throw new IllegalArgumentException("MODEL_USAGE_NUMBER");
        }
        return value.asLong();
    }

    private static long micros(long thousandths) {
        return Math.addExact(thousandths, 999) / 1000;
    }

    private static String vendorId(JsonNode node, String name, String prefix) {
        String value = string(node, name);
        return value != null && value.startsWith(prefix) && value.length() > prefix.length()
                && value.matches("[A-Za-z0-9_-]{1,128}") ? value : null;
    }

    private static String safeLabel(String value) {
        return value != null && value.matches("[a-z0-9._-]{1,64}") ? value : null;
    }

    private static boolean nonNull(JsonNode node, String name) {
        return node.hasNonNull(name);
    }

    private static void known(JsonNode node, Set<String> fields, String error) {
        if (node == null || !node.isObject()) {
            logShape(error, List.of("object=" + (node == null ? "MISSING" : node.getNodeType().name())));
            throw new InvalidProposal(error);
        }
        if (!fields.containsAll(node.propertyNames())) {
            var shape = new ArrayList<String>();
            for (String field : node.propertyNames()) {
                if (!fields.contains(field)) describeUnknownField(shape, field, node.get(field));
            }
            logShape(error, shape);
            throw new InvalidProposal(error);
        }
    }

    private static void describeUnknownField(List<String> shape, String field, JsonNode value) {
        if (shape.size() < MAX_DIAGNOSTIC_FIELDS) {
            // An arbitrary key may itself contain sensitive text or log delimiters.
            shape.add("sha256:" + hash(field).substring(0, 16) + "=" + value.getNodeType().name());
        }
    }

    private static void logShape(String scope, List<String> shape) {
        if (!shape.isEmpty()) LOG.info("Responses field shape at {} {}", scope, shape);
    }

    private static final class SinglePublication implements HttpRequest.BodyPublisher {
        private final HttpRequest.BodyPublisher delegate;
        private final AtomicBoolean sent = new AtomicBoolean();

        SinglePublication(byte[] body) {
            delegate = HttpRequest.BodyPublishers.ofByteArray(body);
        }

        public long contentLength() { return delegate.contentLength(); }

        public void subscribe(Flow.Subscriber<? super ByteBuffer> subscriber) {
            if (sent.compareAndSet(false, true)) {
                delegate.subscribe(subscriber);
            } else {
                HttpRequest.BodyPublishers.noBody().subscribe(new Flow.Subscriber<>() {
                    public void onSubscribe(Flow.Subscription subscription) {
                        subscriber.onSubscribe(subscription);
                    }
                    public void onNext(ByteBuffer item) {}
                    public void onComplete() { subscriber.onError(new IllegalStateException("MODEL_HTTP_RETRY")); }
                    public void onError(Throwable error) { subscriber.onError(error); }
                });
            }
        }
    }

    private static final class BoundedBody implements BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private Flow.Subscription subscription;

        public CompletionStage<byte[]> getBody() { return result; }

        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(1);
        }

        public void onNext(List<ByteBuffer> items) {
            for (ByteBuffer item : items) {
                if (item.remaining() > MAX_HTTP_BYTES - buffer.size()) {
                    subscription.cancel();
                    result.completeExceptionally(new IllegalArgumentException("MODEL_RESPONSE_SIZE"));
                    return;
                }
                byte[] bytes = new byte[item.remaining()];
                item.get(bytes);
                buffer.writeBytes(bytes);
            }
            subscription.request(1);
        }

        public void onError(Throwable error) { result.completeExceptionally(error); }
        public void onComplete() { result.complete(buffer.toByteArray()); }
    }
}
