package com.project.backend_api.ax.model;

import com.project.backend_api.ax.model.LiveSalesEvaluation.Binding;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Goal;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Projection;
import com.project.backend_api.ax.model.LiveSalesEvaluation.RunContext;

public interface FrozenSalesRead {
    /** Checks current authority and the frozen checkpoint without returning a projection. */
    void verify(RunContext context, Goal goal, Binding binding);

    /** Rechecks authority and the same checkpoint before returning the frozen projection. */
    Projection read(RunContext context, Goal goal, Binding binding);
}
