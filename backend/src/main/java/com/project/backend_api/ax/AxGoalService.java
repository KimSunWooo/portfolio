package com.project.backend_api.ax;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static com.project.backend_api.ax.AxStore.*;
import static com.project.backend_api.ax.AxTypes.*;

@Service
@ConditionalOnProperty(name = "app.ax.enabled", havingValue = "true")
class AxGoalService {
    private static final String GOAL_WITH_TASK = """
            SELECT g.*, t.id AS task_id, t.status AS task_status, t.error_code AS task_error
            FROM ax_goal g JOIN ax_task t ON g.id = t.goal_id
            """;

    private final AxStore store;
    private final AxAccess access;
    private final AxJson json;
    private final AxRuntime runtime;
    private final AxSalesWorkflow sales;
    private final AxCursor cursors;

    AxGoalService(AxStore store, AxAccess access, AxJson json, AxRuntime runtime, AxSalesWorkflow sales, AxCursor cursors) {
        this.store = store;
        this.access = access;
        this.json = json;
        this.runtime = runtime;
        this.sales = sales;
        this.cursors = cursors;
    }

    Created create(CreateRequest request, String key) {
        return store.tx(() -> {
            AxAccess.Actor actor = access.requireAdmin();
            LocalDateTime now = store.now();
            if (request == null || !TEMPLATE.equals(request.template())) {
                throw error(HttpStatus.UNPROCESSABLE_ENTITY, "UNSUPPORTED_TEMPLATE");
            }
            Parameters input = request.parameters();
            sales.validateInput(input, instant(now).atZone(AxSalesWorkflow.SEOUL).toLocalDate());
            int seconds = request.limits() == null || request.limits().deadlineSeconds() == null
                    ? DEFAULT_DEADLINE_SECONDS : request.limits().deadlineSeconds();
            if (seconds < 1 || seconds > DEFAULT_DEADLINE_SECONDS || (request.limits() != null
                    && request.limits().maxModelCalls() != null && request.limits().maxModelCalls() != 0)) {
                throw error(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_LIMITS");
            }

            String hash = AxJson.hash(json.write(new CreateRequest(TEMPLATE, input, new Limits(seconds, 0))));
            CommandRow command = command(actor.id(), "CREATE", "CREATE", key, hash, now);
            if (command.response() != null) {
                owned(actor, command.goalId(), false);
                return json.read(command.response(), Created.class);
            }
            var response = createInCurrentTransaction(actor, input, seconds, hash, now);
            finishCommand(command.id(), response.goalId(), response);
            return response;
        });
    }

    Created createInCurrentTransaction(AxAccess.Actor actor, Parameters input, int seconds, String hash,
                                       LocalDateTime now) {
        if (!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("AX goal creation requires a transaction");
        }
        sales.validateInput(input, instant(now).atZone(AxSalesWorkflow.SEOUL).toLocalDate());
        String goalId = id();
        String taskId = id();
        LocalDateTime deadline = now.plusSeconds(seconds);
        store.jdbc.update("""
                INSERT INTO ax_goal(id, owner_id, policy_epoch, template, from_day, to_day, source, version,
                                    created_at, deadline_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?)
                """, goalId, actor.id(), actor.epoch(), TEMPLATE, input.from(), input.to(), input.source().name(),
                now, deadline);
        store.jdbc.update("""
                INSERT INTO ax_task(id, goal_id, status, next_run_at, expires_at)
                VALUES (?, ?, 'READY', ?, ?)
                """, taskId, goalId, now, deadline);
        store.audit(goalId, actor.id(), "GOAL_CREATED", null, Status.READY, null, taskId, hash, now);
        return new Created(goalId, taskId, Status.READY, 1);
    }

    CommandAccepted control(String goalId, CommandRequest request, String key) {
        return store.tx(() -> {
            AxAccess.Actor actor = access.requireAdmin();
            requireId(goalId);
            if (request == null || request.action() == null || request.expectedVersion() == null
                    || request.expectedVersion() < 1) {
                throw error(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_COMMAND");
            }
            LocalDateTime now = store.now();
            String hash = AxJson.hash(json.write(request));
            CommandRow command = command(actor.id(), "CONTROL", goalId, key, hash, now);
            Goal goal = owned(actor, goalId, true);
            if (command.response() != null) {
                return json.read(command.response(), CommandAccepted.class);
            }
            Task task = store.task(goalId, true);
            if (goal.version() != request.expectedVersion()) {
                throw error(HttpStatus.CONFLICT, "STALE_VERSION");
            }
            now = store.now();
            if (task.status().terminal() || !goal.deadline().isAfter(now)) {
                throw error(HttpStatus.CONFLICT, "INVALID_STATE");
            }
            Control control = runtime.applyControl(goal, task, request.action(), actor.id(), now);
            var response = new CommandAccepted(command.id(), control);
            finishCommand(command.id(), goalId, response);
            return response;
        });
    }

    GoalView detail(String id) {
        return store.tx(() -> {
            AxAccess.Actor actor = access.requireAdmin();
            requireId(id);
            GoalView goal = one(store.jdbc.query(GOAL_WITH_TASK + " WHERE g.id = ? AND g.owner_id = ?",
                    AxGoalService::view, id, actor.id()));
            if (goal == null) {
                throw notFound();
            }
            if (!AxAccess.matches(actor, goal.epoch())) {
                throw AxAccess.denied();
            }
            return goal;
        });
    }

    Page<GoalView> list(Status status, String template, LocalDate from, LocalDate to, String cursor, Integer limit) {
        return store.tx(() -> {
            AxAccess.Actor actor = access.requireAdmin();
            if ((template != null && !TEMPLATE.equals(template)) || (from != null && to != null && from.isAfter(to))
                    || (to != null && to.getYear() >= 9999)) {
                throw error(HttpStatus.BAD_REQUEST, "INVALID_FILTER");
            }
            int size = size(limit);
            var scope = new AxCursor.Scope(actor.id(), actor.epoch(), "goals", null, null,
                    json.write(new GoalFilters(status, template, from, to)), "createdAt:desc,id:desc", size);
            LocalDateTime now = store.now();
            var query = new StringBuilder(GOAL_WITH_TASK).append(" WHERE g.owner_id = ? AND g.policy_epoch = ?");
            var args = new ArrayList<Object>(List.of(actor.id(), actor.epoch()));
            if (status != null) {
                query.append(" AND t.status = ?");
                args.add(status.name());
            }
            if (template != null) {
                query.append(" AND g.template = ?");
                args.add(template);
            }
            if (from != null) {
                query.append(" AND g.created_at >= ?");
                args.add(seoulStart(from));
            }
            if (to != null) {
                query.append(" AND g.created_at < ?");
                args.add(seoulStart(to.plusDays(1)));
            }
            if (cursor != null) {
                AxCursor.Key decoded = cursors.verify(cursor, scope, now);
                query.append(" AND (g.created_at < ? OR (g.created_at = ? AND g.id < ?))");
                args.addAll(List.of(decoded.at(), decoded.at(), decoded.id()));
            }
            query.append(" ORDER BY g.created_at DESC, g.id DESC LIMIT ?");
            args.add(size + 1);
            List<GoalView> rows = store.jdbc.query(query.toString(), AxGoalService::view, args.toArray());
            GoalView last = rows.size() > size ? rows.get(size - 1) : null;
            String next = last == null ? null : cursors.issue(scope,
                    new AxCursor.Key(0, LocalDateTime.ofInstant(last.createdAt(), java.time.ZoneOffset.UTC), last.goalId()),
                    now);
            return new Page<>(rows.subList(0, Math.min(size, rows.size())), next);
        });
    }

    TaskPage tasks(String goalId, String parentId, Long graphVersion, String cursor, Integer limit) {
        return store.tx(() -> {
            owned(access.requireAdmin(), goalId, false);
            size(limit);
            if (graphVersion != null && graphVersion != GRAPH_VERSION) {
                throw error(HttpStatus.CONFLICT, "STALE_GRAPH");
            }
            noCursor(cursor);
            Task task = store.task(goalId, false);
            if (parentId != null && !task.id().equals(parentId)) {
                throw notFound();
            }
            var root = new TaskView(task.id(), null, TEMPLATE, task.status(), 0, 1, task.attemptNo(), task.error());
            return new TaskPage(GRAPH_VERSION, parentId == null ? List.of(root) : List.of(), null);
        });
    }

    Events events(String goalId, long after, Integer limit) {
        return store.tx(() -> {
            owned(access.requireAdmin(), goalId, false);
            if (after < 0) {
                throw error(HttpStatus.BAD_REQUEST, "INVALID_CURSOR");
            }
            var rows = store.jdbc.query("""
                    SELECT seq,event_type,from_status,to_status,reason,created_at
                    FROM ax_audit WHERE goal_id = ? AND seq > ? ORDER BY seq LIMIT ?
                    """, (rs, row) -> new Event(rs.getLong("seq"), rs.getString("event_type"),
                    rs.getString("from_status"), rs.getString("to_status"), rs.getString("reason"),
                    instant(time(rs, "created_at"))), goalId, after, size(limit));
            return new Events(rows, rows.isEmpty() ? after : rows.getLast().seq());
        });
    }

    Page<ArtifactView> results(String goalId, String cursor, Integer limit) {
        return store.tx(() -> {
            Goal goal = owned(access.requireAdmin(), goalId, false);
            size(limit);
            noCursor(cursor);
            Task task = store.task(goalId, false);
            if (task.status() != Status.SUCCEEDED) {
                return new Page<>(List.of(), null);
            }
            return new Page<>(List.of(artifactView(goal, task, store.checkpoint(task, Kind.REPORT_RENDER))), null);
        });
    }

    ArtifactView artifact(String goalId, String artifactId) {
        return store.tx(() -> {
            Goal goal = owned(access.requireAdmin(), goalId, false);
            requireId(artifactId);
            Task task = store.task(goalId, false);
            Artifact artifact = store.artifact(task, artifactId);
            if (task.status() != Status.SUCCEEDED || artifact == null) {
                throw notFound();
            }
            return artifactView(goal, task, artifact);
        });
    }

    Page<InvocationView> invocations(String goalId, String taskId, String cursor, Integer limit) {
        return store.tx(() -> {
            AxAccess.Actor actor = access.requireAdmin();
            owned(actor, goalId, false);
            Task task = store.task(goalId, false);
            if (!task.id().equals(taskId)) {
                throw notFound();
            }
            int size = size(limit);
            var scope = new AxCursor.Scope(actor.id(), actor.epoch(), "invocations", goalId, taskId, "",
                    "attemptNo:asc,startedAt:asc,id:asc", size);
            LocalDateTime now = store.now();
            var query = new StringBuilder("""
                    SELECT id,attempt_no,kind,tool_version,status,args_hash,started_at,ended_at
                    FROM ax_invocation WHERE task_id = ?
                    """);
            var args = new ArrayList<Object>(List.of(taskId));
            if (cursor != null) {
                AxCursor.Key after = cursors.verify(cursor, scope, now);
                query.append(" AND (attempt_no, started_at, id) > (?, ?, ?)");
                args.addAll(List.of(after.attempt(), after.at(), after.id()));
            }
            query.append(" ORDER BY attempt_no, started_at, id LIMIT ?");
            args.add(size + 1);
            var rows = store.jdbc.query(query.toString(), (rs, row) -> new InvocationView(
                    rs.getString("id"), rs.getInt("attempt_no"), Kind.valueOf(rs.getString("kind")),
                    rs.getString("tool_version"), rs.getString("status"), rs.getString("args_hash"),
                    instant(time(rs, "started_at")), instant(time(rs, "ended_at"))), args.toArray());
            InvocationView last = rows.size() > size ? rows.get(size - 1) : null;
            String next = last == null ? null : cursors.issue(scope, new AxCursor.Key(last.attemptNo(),
                    LocalDateTime.ofInstant(last.startedAt(), java.time.ZoneOffset.UTC), last.invocationId()), now);
            return new Page<>(rows.subList(0, Math.min(size, rows.size())), next);
        });
    }

    private ArtifactView artifactView(Goal goal, Task task, Artifact artifact) {
        try {
            Object payload = sales.verifyArtifact(goal, task, artifact);
            return new ArtifactView(artifact.id(), artifact.taskId(), artifact.type(), artifact.version(),
                    artifact.hash(), instant(artifact.createdAt()), payload);
        } catch (AxSalesWorkflow.IntegrityFailure failure) {
            throw error(HttpStatus.CONFLICT, "ARTIFACT_INTEGRITY");
        }
    }

    private Goal owned(AxAccess.Actor actor, String goalId, boolean lock) {
        requireId(goalId);
        Goal goal = store.goal(goalId, lock);
        if (goal == null || goal.ownerId() != actor.id()) {
            throw notFound();
        }
        if (!AxAccess.matches(actor, goal.epoch())) {
            throw AxAccess.denied();
        }
        return goal;
    }

    private CommandRow command(long actor, String route, String resource, String key, String hash, LocalDateTime now) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,128}")) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY");
        }
        store.jdbc.update("""
                INSERT INTO ax_command(id, actor_id, route, resource_key, idempotency_key, request_hash, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE id = ax_command.id
                """, id(), actor, route, resource, key, hash, now, now.plusDays(30));
        CommandRow row = store.jdbc.queryForObject("""
                SELECT id,request_hash,goal_id,response_json FROM ax_command
                WHERE actor_id = ? AND route = ? AND resource_key = ? AND idempotency_key = ? FOR UPDATE
                """, (rs, index) -> new CommandRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)),
                actor, route, resource, key);
        if (row == null || !hash.equals(row.hash())) {
            throw error(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT");
        }
        return row;
    }

    private void finishCommand(String id, String goalId, Object response) {
        store.jdbc.update("UPDATE ax_command SET goal_id = ?, response_json = ? WHERE id = ?",
                goalId, json.write(response), id);
    }

    private static GoalView view(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        Goal goal = mapGoal(rs, row);
        Status status = Status.valueOf(rs.getString("task_status"));
        return new GoalView(goal.id(), rs.getString("task_id"), goal.template(), goal.parameters(), status,
                status, goal.control(),
                goal.version(), GRAPH_VERSION, 1, instant(goal.createdAt()), instant(goal.deadline()), goal.epoch(),
                new Totals(0, 0, 0, 0), rs.getString("task_error"));
    }

    private static LocalDateTime seoulStart(LocalDate date) {
        return LocalDateTime.ofInstant(date.atStartOfDay(AxSalesWorkflow.SEOUL).toInstant(), java.time.ZoneOffset.UTC);
    }

    private static void noCursor(String cursor) {
        if (cursor != null) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_CURSOR");
        }
    }

    private static int size(Integer size) {
        if (size != null && (size < 1 || size > 50)) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_LIMIT");
        }
        return size == null ? 20 : size;
    }

    private static boolean validId(String value) {
        return value != null && value.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    }

    private static void requireId(String value) {
        if (!validId(value)) {
            throw notFound();
        }
    }

    private static ResponseStatusException notFound() {
        return error(HttpStatus.NOT_FOUND, "AX_NOT_FOUND");
    }

    static ResponseStatusException error(HttpStatus status, String code) {
        return new ResponseStatusException(status, code);
    }

    private record CommandRow(String id, String hash, String goalId, String response) {}
    private record GoalFilters(Status status, String template, LocalDate from, LocalDate to) {}
}
