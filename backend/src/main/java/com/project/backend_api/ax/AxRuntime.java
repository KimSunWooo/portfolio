package com.project.backend_api.ax;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;

import java.time.LocalDateTime;
import java.util.concurrent.ThreadLocalRandom;

import static com.project.backend_api.ax.AxStore.*;
import static com.project.backend_api.ax.AxTypes.*;

@Component
@ConditionalOnProperty(name = "app.ax.enabled", havingValue = "true")
class AxRuntime {
    private final AxStore store;
    private final AxAccess access;
    private final AxSalesWorkflow sales;
    private final AxJson json;

    AxRuntime(AxStore store, AxAccess access, AxSalesWorkflow sales, AxJson json) {
        this.store = store;
        this.access = access;
        this.sales = sales;
        this.json = json;
    }

    Claim claim(String goalId, String workerId) {
        return store.tx(() -> {
            Locked root = lock(goalId);
            if (root == null || root.task().status().terminal()) {
                return null;
            }
            Goal goal = root.goal();
            Task task = root.task();
            LocalDateTime now = store.now();
            if (goal.control().draining()) {
                if (!hasActiveRead(task)) {
                    settleControl(goal, task, goal.control() == Control.PAUSING ? Action.PAUSE : Action.CANCEL,
                            null, now);
                }
                return null;
            }
            if (closeIfForbidden(root, now) || goal.control() != Control.RUN) {
                return null;
            }
            if (task.status() == Status.RUNNING) {
                if (!task.leaseUntil().isAfter(now) && !hasActiveRead(task)) {
                    retry(root, now, "LEASE_EXPIRED", "ABANDONED");
                }
                return null;
            }
            if (task.nextRunAt() == null || task.nextRunAt().isAfter(now)) {
                return null;
            }
            if (task.attemptNo() >= MAX_ATTEMPTS) {
                close(root, Status.FAILED, "ATTEMPT_LIMIT", now);
                return null;
            }
            Integer slot = one(store.jdbc.queryForList("""
                    SELECT id FROM ax_worker_slot WHERE task_id IS NULL ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED
                    """, Integer.class));
            if (slot == null) {
                return null;
            }
            long fence = task.fence() + 1;
            int attempt = task.attemptNo() + 1;
            LocalDateTime lease = now.plusSeconds(LEASE_SECONDS);
            if (goal.deadline().isBefore(lease)) {
                lease = goal.deadline();
            }
            int changed = store.jdbc.update("""
                    UPDATE ax_task SET status='RUNNING', attempt_count=?, fence=?, worker_id=?, lease_until=?,
                                       next_run_at=NULL, error_code=NULL
                    WHERE id=? AND status=? AND fence=?
                    """, attempt, fence, workerId, lease, task.id(), task.status().name(), task.fence());
            if (changed != 1) {
                return null;
            }
            store.jdbc.update("""
                    INSERT INTO ax_attempt(task_id, attempt_no, fence, status, started_at)
                    VALUES (?, ?, ?, 'RUNNING', ?)
                    """, task.id(), attempt, fence, now);
            if (store.jdbc.update("UPDATE ax_worker_slot SET task_id=?, fence=? WHERE id=? AND task_id IS NULL",
                    task.id(), fence, slot) != 1) {
                throw new IllegalStateException("AX slot reservation lost");
            }
            store.audit(goal.id(), null, "TASK_CLAIMED", task.status(), Status.RUNNING, null, task.id(), null, now);
            return new Claim(goal.id(), task.id(), attempt, fence, workerId);
        });
    }

    Operation begin(Claim claim) {
        return store.tx(() -> {
            Locked root = lock(claim.goalId());
            LocalDateTime now = store.now();
            if (!valid(root, claim, now)) {
                return null;
            }
            Task task = root.task();
            long nanos = java.time.Duration.between(now, task.leaseUntil()).toNanos();
            int timeout = (int) Math.min(3, Math.ceilDiv(nanos, 1_000_000_000L));
            Artifact snapshot = store.checkpoint(task, Kind.SALES_SUMMARY);
            Kind kind = snapshot == null ? Kind.SALES_SUMMARY : Kind.REPORT_RENDER;
            int sent = countInvocations(task, null);
            if (sent >= MAX_INVOCATIONS || (kind == Kind.SALES_SUMMARY && countInvocations(task, kind) >= MAX_READS)) {
                close(root, Status.FAILED, "TOOL_LIMIT", now);
                return null;
            }
            Integer started = store.jdbc.queryForObject("""
                    SELECT COUNT(*) FROM ax_invocation WHERE task_id = ? AND attempt_no = ? AND kind = ?
                    """, Integer.class, task.id(), claim.attemptNo(), kind.name());
            if (started != null && started > 0) {
                return null;
            }
            String invocationId = id();
            String argsHash = snapshot == null ? AxJson.hash(json.write(root.goal().parameters())) : snapshot.hash();
            store.jdbc.update("""
                    INSERT INTO ax_invocation(id,task_id,attempt_no,kind,tool_version,status,args_hash,started_at)
                    VALUES (?, ?, ?, ?, ?, 'RUNNING', ?, ?)
                    """, invocationId, task.id(), claim.attemptNo(), kind.name(), kind.version, argsHash, now);
            return new Operation(claim, root.goal(), kind, invocationId, snapshot, timeout);
        });
    }

    boolean admitRead(Operation op, long sessionId) {
        if (op.kind() != Kind.SALES_SUMMARY) {
            return false;
        }
        return store.tx(() -> {
            Claim claim = op.claim();
            Locked root = lock(claim.goalId());
            if (!valid(root, claim, store.now()) || !guardOwned(op.invocationId(), sessionId)) {
                return false;
            }
            return store.jdbc.update("""
                    UPDATE ax_invocation SET read_session_id=? WHERE id=? AND task_id=? AND attempt_no=?
                      AND kind='SALES_SUMMARY' AND status='RUNNING' AND read_session_id IS NULL
                    """, sessionId, op.invocationId(), claim.taskId(), claim.attemptNo()) == 1;
        });
    }

    private boolean guardOwned(String invocationId, long sessionId) {
        Long owner = store.jdbc.queryForObject("SELECT IS_USED_LOCK(?)", Long.class, readLock(invocationId));
        return owner != null && owner == sessionId;
    }

    private boolean hasActiveRead(Task task) {
        if (task.status() != Status.RUNNING) {
            return false;
        }
        String active = one(store.jdbc.queryForList("""
                SELECT id FROM ax_invocation WHERE task_id=? AND attempt_no=?
                    AND kind='SALES_SUMMARY' AND status='RUNNING' AND read_session_id IS NOT NULL
                    AND IS_USED_LOCK(CONCAT('ax:sales:', id)) = read_session_id
                """, String.class, task.id(), task.attemptNo()));
        return active != null;
    }

    static String readLock(String invocationId) {
        return "ax:sales:" + invocationId;
    }

    boolean complete(Operation operation, Object output) {
        return store.tx(() -> {
            Claim claim = operation.claim();
            Locked root = lock(claim.goalId());
            LocalDateTime now = store.now();
            if (!valid(root, claim, now)) {
                return false;
            }
            Task task = root.task();
            Kind kind = operation.kind();
            if (hasActiveRead(task)) {
                return false;
            }
            Artifact existing = store.checkpoint(task, kind);
            if (existing != null) {
                return existing.hash().equals(AxJson.hash(json.write(output)));
            }
            if (kind == Kind.SALES_SUMMARY && output instanceof SalesSnapshot snapshot) {
                sales.checkSnapshot(root.goal(), snapshot);
            } else if (kind == Kind.REPORT_RENDER && output instanceof SalesReport report) {
                sales.assertReport(root.goal(), task, report);
            } else {
                throw new AxSalesWorkflow.IntegrityFailure();
            }
            String payload = json.write(output);
            String hash = AxJson.hash(payload);
            if (store.jdbc.update("""
                    UPDATE ax_invocation SET status='SUCCEEDED', ended_at=?
                    WHERE id=? AND task_id=? AND attempt_no=? AND kind=? AND status='RUNNING'
                      AND (kind <> 'SALES_SUMMARY' OR read_session_id IS NOT NULL)
                      AND UTC_TIMESTAMP(6) < LEAST(?, ?)
                    """, now, operation.invocationId(), task.id(), claim.attemptNo(), kind.name(),
                    task.leaseUntil(), root.goal().deadline()) != 1) {
                return false;
            }
            String artifactId = id();
            store.jdbc.update("""
                    INSERT INTO ax_artifact(id,task_id,invocation_id,type,schema_version,sha256,payload,created_at)
                    VALUES (?, ?, ?, ?, 1, ?, ?, ?)
                    """, artifactId, task.id(), operation.invocationId(), kind.artifactType, hash, payload, now);
            store.jdbc.update("""
                    INSERT INTO ax_checkpoint(task_id,phase,artifact_id,fence,sha256,created_at) VALUES (?, ?, ?, ?, ?, ?)
                    """, task.id(), kind.phase, artifactId, task.fence(), hash, now);
            Status next = Status.RUNNING;
            if (kind == Kind.REPORT_RENDER) {
                next = Status.SUCCEEDED;
                finishAttempt(task, "SUCCEEDED", null, now);
                saveTask(task, next, null, null, null);
            }
            store.audit(root.goal().id(), null, kind.phase, task.status(), next, null, artifactId, hash, now);
            return true;
        });
    }

    void failed(Claim claim, RuntimeException error) {
        store.tx(() -> {
            Locked root = lock(claim.goalId());
            LocalDateTime now = store.now();
            if (!valid(root, claim, now) || hasActiveRead(root.task())) {
                return null;
            }
            if (error instanceof AxSalesWorkflow.IntegrityFailure) {
                close(root, Status.FAILED, "ARTIFACT_INTEGRITY", now);
            } else if (error instanceof DataAccessException || error instanceof TransactionException) {
                retry(root, now, "TOOL_TEMPORARY_FAILURE", "FAILED");
            } else {
                close(root, Status.FAILED, "WORKFLOW_FAILURE", now);
            }
            return null;
        });
    }

    Control applyControl(Goal goal, Task task, Action action, long actor, LocalDateTime now) {
        if (goal.control() == Control.CANCELLING) {
            throw AxGoalService.error(HttpStatus.CONFLICT, "INVALID_STATE");
        }
        if (action == Action.PAUSE) {
            requireControl(goal, Control.RUN);
        } else if (action == Action.RESUME) {
            requireControl(goal, Control.PAUSED);
        }
        if (action != Action.RESUME && hasActiveRead(task)) {
            Control draining = action == Action.PAUSE ? Control.PAUSING : Control.CANCELLING;
            store.jdbc.update("UPDATE ax_goal SET control=? WHERE id=?", draining.name(), goal.id());
            store.jdbc.update("UPDATE ax_task SET next_run_at=? WHERE id=?", now, task.id());
            store.audit(goal.id(), actor, "GOAL_" + draining.name(), task.status(), task.status(),
                    null, task.id(), null, now);
            return draining;
        }
        return settleControl(goal, task, action, actor, now);
    }

    private Control settleControl(Goal goal, Task task, Action action, Long actor, LocalDateTime now) {
        Control control;
        Status next;
        switch (action) {
            case PAUSE -> {
                finishAttempt(task, "ABANDONED", "PAUSED", now);
                next = Status.READY;
                control = Control.PAUSED;
                saveTask(task, next, null, task.error(), goal.deadline());
            }
            case RESUME -> {
                next = Status.READY;
                control = Control.RUN;
                saveTask(task, next, now, null, goal.deadline());
            }
            case CANCEL -> {
                next = Status.CANCELLED;
                control = Control.CANCELLED;
                finishAttempt(task, "ABANDONED", "CANCELLED", now);
                saveTask(task, next, null, "CANCELLED", null);
            }
            default -> throw new IllegalStateException("Unknown AX command");
        }
        store.jdbc.update("UPDATE ax_goal SET control=? WHERE id=?", control.name(), goal.id());
        String event = switch (action) {
            case PAUSE -> "GOAL_PAUSED";
            case RESUME -> "GOAL_RESUMED";
            case CANCEL -> "GOAL_CANCELLED";
        };
        store.audit(goal.id(), actor, event, task.status(), next, null, task.id(), null, now);
        return control;
    }

    private Locked lock(String goalId) {
        Long owner = store.owner(goalId);
        if (owner == null) {
            return null;
        }
        AxAccess.Actor actor = access.current(owner, true);
        Goal goal = store.goal(goalId, true);
        return new Locked(goal, store.task(goalId, true), actor);
    }

    private boolean valid(Locked root, Claim claim, LocalDateTime now) {
        if (root == null || root.task().status() != Status.RUNNING) {
            return false;
        }
        Task task = root.task();
        if (task.fence() != claim.fence() || task.attemptNo() != claim.attemptNo() || !task.id().equals(claim.taskId())
                || !claim.workerId().equals(task.workerId()) || root.goal().control() != Control.RUN
                || closeIfForbidden(root, now)) {
            return false;
        }
        return task.leaseUntil().isAfter(now);
    }

    private boolean closeIfForbidden(Locked root, LocalDateTime now) {
        if (!AxAccess.matches(root.actor(), root.goal().epoch())) {
            if (!hasActiveRead(root.task())) {
                close(root, Status.FAILED, "PERMISSION_REVOKED", now);
            }
            return true;
        }
        if (!root.goal().deadline().isAfter(now)) {
            if (!hasActiveRead(root.task())) {
                close(root, Status.EXPIRED, "DEADLINE", now);
            }
            return true;
        }
        return false;
    }

    private void retry(Locked root, LocalDateTime now, String reason, String attemptState) {
        Task task = root.task();
        boolean hasSnapshot = store.checkpoint(task, Kind.SALES_SUMMARY) != null;
        LocalDateTime next = now.plusNanos(((250L << (task.attemptNo() - 1))
                + ThreadLocalRandom.current().nextLong(251)) * 1_000_000);
        Status state = Status.BACKOFF;
        String error = reason;
        if (!next.isBefore(root.goal().deadline())) {
            state = Status.EXPIRED;
            error = "DEADLINE";
        } else if (task.attemptNo() >= MAX_ATTEMPTS) {
            state = Status.FAILED;
            error = "ATTEMPT_LIMIT";
        } else if (countInvocations(task, null) >= MAX_INVOCATIONS
                || (!hasSnapshot && countInvocations(task, Kind.SALES_SUMMARY) >= MAX_READS)) {
            state = Status.FAILED;
            error = "TOOL_LIMIT";
        }
        finishAttempt(task, attemptState, reason, now);
        saveTask(task, state, state.terminal() ? null : next, error, state.terminal() ? null : root.goal().deadline());
        store.audit(root.goal().id(), null, "ATTEMPT_ENDED", task.status(), state, error, task.id(), null, now);
    }

    private int countInvocations(Task task, Kind kind) {
        Integer count = kind == null
                ? store.jdbc.queryForObject("SELECT COUNT(*) FROM ax_invocation WHERE task_id=?", Integer.class, task.id())
                : store.jdbc.queryForObject("SELECT COUNT(*) FROM ax_invocation WHERE task_id=? AND kind=?",
                    Integer.class, task.id(), kind.name());
        return count == null ? 0 : count;
    }

    private void close(Locked root, Status status, String reason, LocalDateTime now) {
        Task task = root.task();
        finishAttempt(task, "FAILED", reason, now);
        saveTask(task, status, null, reason, null);
        store.audit(root.goal().id(), null, "TASK_ENDED", task.status(), status, reason, task.id(), null, now);
    }

    private void finishAttempt(Task task, String status, String reason, LocalDateTime now) {
        if (task.status() != Status.RUNNING) {
            return;
        }
        store.jdbc.update("""
                UPDATE ax_invocation SET status=?, ended_at=?
                WHERE task_id=? AND attempt_no=? AND status='RUNNING'
                """, status, now, task.id(), task.attemptNo());
        store.jdbc.update("""
                UPDATE ax_attempt SET status=?, ended_at=?, error_code=?
                WHERE task_id=? AND attempt_no=? AND fence=? AND status='RUNNING'
                """, status, now, reason, task.id(), task.attemptNo(), task.fence());
        store.jdbc.update("UPDATE ax_worker_slot SET task_id=NULL,fence=NULL WHERE task_id=? AND fence=?",
                task.id(), task.fence());
    }

    private void saveTask(Task task, Status status, LocalDateTime next, String error, LocalDateTime expiry) {
        int changed = store.jdbc.update("""
                UPDATE ax_task SET status=?, error_code=?, next_run_at=?, expires_at=?,
                                   fence=fence+1,worker_id=NULL,lease_until=NULL WHERE id=? AND fence=?
                """, status.name(), error, next, expiry, task.id(), task.fence());
        if (changed != 1) {
            throw new IllegalStateException("AX task fence changed while locked");
        }
    }

    private static void requireControl(Goal goal, Control required) {
        if (goal.control() != required) {
            throw AxGoalService.error(HttpStatus.CONFLICT, "INVALID_STATE");
        }
    }

    record Claim(String goalId, String taskId, int attemptNo, long fence, String workerId) {}
    record Operation(Claim claim, Goal goal, Kind kind, String invocationId, Artifact snapshot, int timeoutSeconds) {}
    private record Locked(Goal goal, Task task, AxAccess.Actor actor) {}
}
