package com.project.backend_api.ax.model;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.project.backend_api.ax.model.LiveSalesEvaluation.*;
import static com.project.backend_api.ax.model.ResponsesHttp.MODEL;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;
import static org.junit.jupiter.api.Assertions.*;

class AxLiveResponsesContractTest {
    static final Goal GOAL = new Goal(Source.DEMO, LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 4));
    static final Set<String> MODELS = Set.of(MODEL);

    @Test
    void requestOnlyExposesApprovedGoalAndPublicToolContract() {
        var request = tree(new String(ResponsesHttp.body(GOAL), StandardCharsets.UTF_8));
        assertEquals(Set.of("model", "reasoning", "max_output_tokens", "store", "service_tier",
                "parallel_tool_calls", "prompt_cache_options", "tool_choice", "tools", "instructions", "input"),
                request.propertyNames());
        assertEquals(MODEL, request.get("model").asString());
        assertEquals("low", request.at("/reasoning/effort").asString());
        assertEquals("default", request.get("service_tier").asString());
        assertEquals(512, request.get("max_output_tokens").asInt());
        assertFalse(request.get("store").asBoolean());
        assertFalse(request.get("parallel_tool_calls").asBoolean());
        assertEquals(tree("{\"mode\":\"explicit\",\"ttl\":\"30m\"}"), request.get("prompt_cache_options"));
        assertEquals(tree(args(GOAL)), tree(request.get("input").asString()));
        assertEquals(1, request.get("tools").size());
        assertEquals(TOOL_NAME, request.at("/tool_choice/name").asString());
        assertTrue(request.at("/tools/0/strict").asBoolean());
        assertFalse(request.at("/tools/0/parameters/additionalProperties").asBoolean());
    }

    @Test
    void bindsProviderIdsAndSeparatesCostFromProposalEligibility() {
        ObjectNode root = response("resp_vendor", "call_vendor", GOAL);
        var reply = parse(root);
        assertTrue(reply.executable());
        assertEquals("resp_vendor", reply.responseId());
        assertEquals(List.of("call_vendor"), reply.callIds());
        assertEquals(new ResponsesHttp.Usage(100, 40, 20, 10, 12, 29), reply.usage());

        ((ObjectNode) root.at("/output/1")).put("arguments", args(new Goal(Source.LIVE, GOAL.from(), GOAL.to())));
        reply = parse(root);
        assertEquals("SOURCE_MISMATCH", reply.code());
        assertFalse(reply.executable());
        assertNotNull(reply.usage());
        assertEquals(List.of("call_vendor"), reply.callIds());
        String firstRejection = reply.argumentBinding();
        ((ObjectNode) root.at("/output/1")).put("arguments", args(new Goal(Source.LIVE, GOAL.from(), GOAL.from())));
        assertEquals("SOURCE_MISMATCH", parse(root).code());
        assertNotEquals(firstRejection, parse(root).argumentBinding());

        root.put("model", "gpt-6-luna-2030-03-01");
        reply = parse(root);
        assertEquals("MODEL_SERVED_TERMS", reply.code());
        assertTrue(reply.terminal());
        assertNull(reply.usage());
    }

    @Test
    void statusRefusalUnknownOutputAndDuplicateCallsDoNotExecute() {
        ObjectNode root = response("resp_vendor", "call_vendor", GOAL);
        root.put("status", "incomplete");
        assertEquals("TRUNCATED", parse(root).code());
        assertNotNull(parse(root).usage());
        root.put("status", "completed");
        var output = (ArrayNode) root.get("output");
        output.add(tree("{\"type\":\"message\",\"content\":[{\"type\":\"refusal\",\"refusal\":\"private\"}]}"));
        assertEquals("REFUSAL", parse(root).code());
        output.remove(2);
        output.add(tree("{\"type\":\"unknown_tool_call\"}"));
        assertEquals("UNSUPPORTED_OUTPUT", parse(root).code());
        assertNull(parse(root).usage());
        output.remove(2);
        output.add(tree(json(call("call_second", GOAL))));
        assertEquals("FUNCTION_CALL_COUNT", parse(root).code());
        assertEquals(Set.of("call_vendor", "call_second"), Set.copyOf(parse(root).callIds()));
        output.remove(2);
        ((ObjectNode) root.at("/output/1")).put("arguments", args(GOAL).replace("{", "{\"private\":1,"));
        assertEquals("OBJECT_FIELDS", parse(root).code());
    }

    @Test
    void ambiguousUsageAndUnparseableTransportNeverAuthorizeTool() {
        ObjectNode root = response("resp_vendor", "call_vendor", GOAL);
        ((ObjectNode) root.at("/usage/input_tokens_details")).remove("cache_write_tokens");
        var unknown = parse(root);
        assertEquals("MODEL_USAGE_UNKNOWN", unknown.code());
        assertTrue(unknown.terminal());
        assertNull(unknown.usage());

        String body = response("resp_vendor", "call_vendor", GOAL).toString();
        assertUnknown(body.replace("\"object\"", "\"object\":\"response\",\"object\"").getBytes(StandardCharsets.UTF_8));
        assertUnknown((body + "{}").getBytes(StandardCharsets.UTF_8));
        assertUnknown(body.substring(0, body.length() / 2).getBytes(StandardCharsets.UTF_8));
        assertUnknown(("{\"n\":" + "[".repeat(30) + "0" + "]".repeat(30) + "}").getBytes(StandardCharsets.UTF_8));
        assertUnknown(new byte[]{(byte) 0xc0, (byte) 0xaf});
        assertUnknown(new byte[ResponsesHttp.MAX_HTTP_BYTES + 1]);
    }

    @Test
    void officialSideMetadataDoesNotChangeTheProposalAndOnlyCompleteZeroHostedUsageSettles() {
        ObjectNode root = response("resp_vendor", "call_vendor", GOAL);
        root.putNull("access_programs");
        root.set("prompt_cache_diagnostics", tree("{\"cache_missed_tokens\":0,\"type\":\"cache_miss\"}"));
        assertTrue(parse(root).executable());
        root.set("tool_usage", tree(zeroHostedUsage()));
        assertTrue(parse(root).executable());

        ((ObjectNode) root.at("/tool_usage/web_search")).put("num_requests", 1);
        assertUsageUnknown(root);
        root.set("tool_usage", tree("{\"web_search\":{\"num_requests\":0}}"));
        assertUsageUnknown(root);
        root.set("tool_usage", tree(zeroHostedUsage().replace("\"image_tokens\":0", "\"image_tokens\":1")));
        assertUsageUnknown(root);
        root.putNull("tool_usage");
        assertUsageUnknown(root);

        root.remove("tool_usage");
        root.set("access_programs", tree("{\"cyber\":\"daybreak_blue\"}"));
        assertEquals("MODEL_SERVED_TERMS", parse(root).code());
        assertNull(parse(root).usage());
    }

    @Test
    void completedCallCannotBeSettledAtZeroOrChargeUnconfirmedCacheRetention() {
        ObjectNode root = response("resp_vendor", "call_vendor", GOAL);
        ObjectNode usage = (ObjectNode) root.get("usage");
        usage.put("input_tokens", 0).put("output_tokens", 0).put("total_tokens", 0);
        usage.set("input_tokens_details", tree("{\"cached_tokens\":0,\"cache_write_tokens\":0}"));
        usage.set("output_tokens_details", tree("{\"reasoning_tokens\":0}"));
        assertUsageUnknown(root);
        usage.put("input_tokens", 100).put("total_tokens", 100);
        assertUsageUnknown(root);
        usage.put("output_tokens", 40).put("total_tokens", 140);
        ((ObjectNode) usage.get("input_tokens_details")).put("cache_write_tokens", 20);
        assertUsageUnknown(root);
        ((ObjectNode) usage.get("input_tokens_details")).set("cache_write_tokens_details",
                tree("{\"ttl_12h_tokens\":20,\"ttl_30m_tokens\":0}"));
        assertUsageUnknown(root);
    }

    static String zeroHostedUsage() {
        return json(Map.of("image_gen", Map.of("input_tokens", 0, "output_tokens", 0, "total_tokens", 0,
                        "input_tokens_details", Map.of("text_tokens", 0, "image_tokens", 0),
                        "output_tokens_details", Map.of("text_tokens", 0, "image_tokens", 0)),
                "web_search", Map.of("num_requests", 0)));
    }

    private static void assertUsageUnknown(ObjectNode root) {
        var reply = parse(root);
        assertEquals("MODEL_USAGE_UNKNOWN", reply.code());
        assertTrue(reply.terminal());
        assertNull(reply.usage());
        assertFalse(reply.executable());
    }

    private static void assertUnknown(byte[] bytes) {
        var rejected = ResponsesHttp.parse(GOAL, bytes, MODELS);
        assertFalse(rejected.executable());
        assertFalse(rejected.terminal());
        assertNull(rejected.usage());
    }

    private static ResponsesHttp.Reply parse(ObjectNode root) {
        return ResponsesHttp.parse(GOAL, root.toString().getBytes(StandardCharsets.UTF_8), MODELS);
    }

    static ObjectNode response(String responseId, String callId, Goal goal) {
        return (ObjectNode) tree(json(Map.of(
                "id", responseId, "object", "response", "status", "completed", "model", MODEL, "service_tier", "default",
                "metadata", Map.of("noise", "private_metadata_canary"),
                "output", List.of(Map.of("type", "reasoning", "id", "rs_vendor", "summary",
                        List.of(Map.of("type", "summary_text", "text", "private_reasoning_canary"))), call(callId, goal)),
                "usage", Map.of("input_tokens", 100, "output_tokens", 40, "total_tokens", 140,
                        "input_tokens_details", Map.of("cached_tokens", 20, "cache_write_tokens", 10,
                                "cache_write_tokens_details", Map.of("ttl_12h_tokens", 0, "ttl_30m_tokens", 10)),
                        "output_tokens_details", Map.of("reasoning_tokens", 12)))));
    }

    private static Map<String, String> call(String callId, Goal goal) {
        return Map.of("type", "function_call", "id", "fc_vendor", "status", "completed", "name", TOOL_NAME,
                "call_id", callId, "arguments", args(goal));
    }

    private static String args(Goal goal) {
        return json(Map.of("source", goal.source().name(), "from", goal.from().toString(), "to", goal.to().toString()));
    }
}
