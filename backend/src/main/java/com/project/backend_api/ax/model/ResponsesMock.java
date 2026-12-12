package com.project.backend_api.ax.model;

import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static com.project.backend_api.ax.model.ModelLedger.Receipt;
import static com.project.backend_api.ax.model.ModelLedger.Resolution;
import static com.project.backend_api.ax.model.SalesModelProtocol.*;

final class ResponsesMock implements ModelPort<ResponsesMock.Request, ResponsesMock.Reply> {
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
    private final Function<Request, Reply> transport;

    ResponsesMock(Function<Request, Reply> transport) {
        this.transport = transport;
    }

    @Override
    public Reply propose(Request request) {
        return transport.apply(request);
    }

    static Input input(Goal goal, ModelBudget budget, long deadlineEpochMillis, int maxOutput) {
        return new Input(goal, SCHEMA_VERSION, TOOL_VERSION, budget, deadlineEpochMillis, maxOutput, tool(goal.source().name()));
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
        Goal goal = request.input().goal();
        arguments(string(call, "arguments"), goal.source().name(), goal.from(), goal.to());
        return new Proposal(request.callId(), goal);
    }

    static String call(String callId, String tool, String args) {
        return json(Map.of("status", "completed", "output", List.of(Map.of(
                "type", "function_call", "name", tool, "call_id", callId, "arguments", args))));
    }

}
