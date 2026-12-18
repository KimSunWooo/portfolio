package com.project.backend_api.ax.model;

record ModelBudget(long calls, long inputTokens, long outputTokens, long micros) {
    static final ModelBudget ZERO = new ModelBudget(0, 0, 0, 0);

    ModelBudget {
        if (calls < 0 || inputTokens < 0 || outputTokens < 0 || micros < 0) {
            throw new IllegalArgumentException("NEGATIVE_MODEL_BUDGET");
        }
    }

    boolean covers(ModelBudget other) {
        return calls >= other.calls && inputTokens >= other.inputTokens
                && outputTokens >= other.outputTokens && micros >= other.micros;
    }

    ModelBudget plus(ModelBudget other) {
        return new ModelBudget(Math.addExact(calls, other.calls), Math.addExact(inputTokens, other.inputTokens),
                Math.addExact(outputTokens, other.outputTokens), Math.addExact(micros, other.micros));
    }

    ModelBudget minus(ModelBudget other) {
        return new ModelBudget(calls - other.calls, inputTokens - other.inputTokens,
                outputTokens - other.outputTokens, micros - other.micros);
    }

    ModelBudget min(ModelBudget other) {
        return new ModelBudget(Math.min(calls, other.calls), Math.min(inputTokens, other.inputTokens),
                Math.min(outputTokens, other.outputTokens), Math.min(micros, other.micros));
    }

    ModelBudget remainingAfter(ModelBudget used) {
        return covers(used) ? minus(used) : ZERO;
    }
}
