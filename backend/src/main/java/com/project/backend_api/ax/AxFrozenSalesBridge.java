package com.project.backend_api.ax;

import com.project.backend_api.ax.model.FrozenSalesRead;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Binding;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Goal;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Projection;
import com.project.backend_api.ax.model.LiveSalesEvaluation.RunContext;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.function.Function;

import static com.project.backend_api.ax.AxStore.instant;
import static com.project.backend_api.ax.AxTypes.*;

/** Explicitly assembled by the isolated evaluator. Ordinary AX workers have no model path. */
final class AxFrozenSalesBridge implements FrozenSalesRead {
    private final AxStore store;
    private final AxAccess access;
    private final AxSalesWorkflow sales;
    private final LocalDate referenceDay;

    AxFrozenSalesBridge(AxStore store, AxAccess access, AxSalesWorkflow sales, LocalDate referenceDay) {
        this.store = store;
        this.access = access;
        this.sales = sales;
        this.referenceDay = referenceDay;
    }

    @Override
    public void verify(RunContext context, Goal goal, Binding binding) {
        withCheckpoint(context, goal, binding, snapshot -> null);
    }

    @Override
    public Projection read(RunContext context, Goal goal, Binding binding) {
        return withCheckpoint(context, goal, binding, checkpoint -> {
            MoneySummary summary = checkpoint.snapshot().summary();
            return new Projection(summary.quantity(), summary.salesAmount());
        });
    }

    SalesReport baseline(RunContext context, Goal goal, Binding binding) {
        return withCheckpoint(context, goal, binding, checkpoint -> {
            var report = sales.render(checkpoint.goal(), checkpoint.artifact());
            sales.assertReport(checkpoint.goal(), checkpoint.task(), report);
            return report;
        });
    }

    static Binding binding(String goalId, AxStore.Artifact artifact, SalesSnapshot snapshot) {
        return new Binding(UUID.fromString(goalId), UUID.fromString(artifact.taskId()), UUID.fromString(artifact.id()),
                artifact.version(), artifact.hash(), artifact.checkpointHash(),
                OffsetDateTime.parse(snapshot.asOf()).toInstant());
    }

    private <T> T withCheckpoint(RunContext context, Goal goal, Binding binding, Function<Checkpoint, T> action) {
        return store.tx(() -> {
            // Authority → goal → task uses the same lock order as M1. The transaction ends before any HTTP call.
            var actor = access.current(context.ownerId(), true);
            require(AxAccess.matches(actor, context.epoch()), "EPOCH_REVOKED");
            String goalId = binding.goalId().toString();
            var storedGoal = store.goal(goalId, true);
            require(storedGoal != null && storedGoal.ownerId() == context.ownerId(), "OWNER_MISMATCH");
            require(storedGoal.epoch() == context.epoch(), "EPOCH_REVOKED");
            require(TEMPLATE.equals(storedGoal.template())
                    && storedGoal.parameters().equals(new Parameters(goal.from(), goal.to(),
                            Source.valueOf(goal.source().name()))), "GOAL_MISMATCH");
            sales.validateInput(storedGoal.parameters(), referenceDay);
            checkDeadline(context, storedGoal);
            var task = store.task(goalId, true);
            require(task != null && task.id().equals(binding.taskId().toString())
                    && task.goalId().equals(goalId), "TASK_MISMATCH");
            require(storedGoal.control() == Control.RUN
                    && (task.status() == Status.RUNNING || task.status() == Status.SUCCEEDED), "GOAL_STATE");
            var artifact = store.checkpoint(task, Kind.SALES_SUMMARY);
            require(artifact != null && artifact.id().equals(binding.artifactId().toString())
                    && artifact.taskId().equals(task.id()) && artifact.version() == binding.artifactVersion()
                    && Kind.SALES_SUMMARY.artifactType.equals(artifact.type())
                    && artifact.hash().equals(binding.artifactHash())
                    && artifact.checkpointHash().equals(binding.checkpointHash()), "ARTIFACT_TAMPERED");
            try {
                var snapshot = (SalesSnapshot) sales.verifyArtifact(storedGoal, task, artifact);
                require(binding.asOf().equals(OffsetDateTime.parse(snapshot.asOf()).toInstant()), "ARTIFACT_TAMPERED");
                T result = action.apply(new Checkpoint(storedGoal, task, artifact, snapshot));
                checkDeadline(context, storedGoal);
                return result;
            } catch (AxSalesWorkflow.IntegrityFailure invalid) {
                throw new Rejected("ARTIFACT_TAMPERED");
            }
        });
    }

    private void checkDeadline(RunContext context, AxStore.Goal goal) {
        require(context.deadline().isAfter(instant(store.now()))
                && !context.deadline().isAfter(instant(goal.deadline())), "DEADLINE_EXPIRED");
    }

    private static void require(boolean passed, String code) {
        if (!passed) {
            throw new Rejected(code);
        }
    }

    private record Checkpoint(AxStore.Goal goal, AxStore.Task task, AxStore.Artifact artifact, SalesSnapshot snapshot) {}

    static final class Rejected extends RuntimeException {
        Rejected(String code) {
            super(code);
        }
    }
}
