package com.project.backend_api.ax;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static com.project.backend_api.ax.AxTypes.*;

@Component
@ConditionalOnProperty(name = "app.ax.enabled", havingValue = "true")
class AxStore {
    final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    AxStore(JdbcTemplate jdbc, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactions);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.tx.setTimeout(5);
    }

    <T> T tx(Supplier<T> work) {
        return tx.execute(ignored -> work.get());
    }

    LocalDateTime now() {
        return jdbc.queryForObject("SELECT UTC_TIMESTAMP(6)", LocalDateTime.class);
    }

    static String id() {
        return UUID.randomUUID().toString();
    }

    Long owner(String goalId) {
        return one(jdbc.query("SELECT owner_id FROM ax_goal WHERE id = ?", (rs, row) -> rs.getLong(1), goalId));
    }

    Goal goal(String goalId, boolean lock) {
        return one(jdbc.query("SELECT * FROM ax_goal WHERE id = ?" + (lock ? " FOR UPDATE" : ""),
                AxStore::mapGoal, goalId));
    }

    Task task(String goalId, boolean lock) {
        return one(jdbc.query("SELECT * FROM ax_task WHERE goal_id = ?" + (lock ? " FOR UPDATE" : ""),
                AxStore::mapTask, goalId));
    }

    static Goal mapGoal(ResultSet rs, int row) throws SQLException {
        return new Goal(rs.getString("id"), rs.getLong("owner_id"), rs.getInt("policy_epoch"), rs.getString("template"),
                new Parameters(rs.getObject("from_day", LocalDate.class), rs.getObject("to_day", LocalDate.class),
                        Source.valueOf(rs.getString("source"))),
                Control.valueOf(rs.getString("control")), rs.getLong("version"),
                time(rs, "created_at"), time(rs, "deadline_at"));
    }

    static Task mapTask(ResultSet rs, int row) throws SQLException {
        return new Task(rs.getString("id"), rs.getString("goal_id"), Status.valueOf(rs.getString("status")),
                rs.getInt("attempt_count"), rs.getLong("fence"), rs.getString("worker_id"),
                time(rs, "lease_until"), time(rs, "next_run_at"), rs.getString("error_code"));
    }

    List<String> candidates(int limit) {
        // Only hints. Claims recheck each root under the policy, goal and task locks.
        return jdbc.queryForList("""
                SELECT goal_id FROM (
                    (SELECT goal_id, 0 AS priority, expires_at AS due FROM ax_task
                     WHERE expires_at <= UTC_TIMESTAMP(6) ORDER BY expires_at, id LIMIT ?)
                    UNION ALL
                    (SELECT goal_id, 1, lease_until FROM ax_task
                     WHERE status = 'RUNNING' AND lease_until <= UTC_TIMESTAMP(6)
                     ORDER BY lease_until, id LIMIT ?)
                    UNION ALL
                    (SELECT goal_id, 2, next_run_at FROM ax_task
                     WHERE status IN ('READY','BACKOFF') AND next_run_at <= UTC_TIMESTAMP(6)
                     ORDER BY next_run_at, id LIMIT ?)
                    UNION ALL
                    (SELECT goal_id, 1, next_run_at FROM ax_task
                     WHERE status = 'RUNNING' AND next_run_at <= UTC_TIMESTAMP(6)
                     ORDER BY next_run_at, id LIMIT ?)
                ) candidates ORDER BY priority, due, goal_id LIMIT ?
                """, String.class, limit, limit, limit, limit, limit);
    }

    void audit(String goalId, Long actor, String type, Status from, Status to, String reason,
               String target, String digest, LocalDateTime now) {
        jdbc.update("UPDATE ax_goal SET audit_seq = audit_seq + 1, version = version + 1 WHERE id = ?", goalId);
        jdbc.update("""
                INSERT INTO ax_audit(goal_id, seq, actor_id, event_type, from_status, to_status, reason,
                                     target_id, digest, created_at)
                SELECT id, audit_seq, ?, ?, ?, ?, ?, ?, ?, ? FROM ax_goal WHERE id = ?
                """, actor, type, from == null ? null : from.name(), to.name(), reason, target, digest, now, goalId);
    }

    Artifact checkpoint(Task task, Kind kind) {
        return one(jdbc.query("""
                SELECT a.*, c.sha256 AS checkpoint_hash FROM ax_checkpoint c
                JOIN ax_artifact a ON a.task_id = c.task_id AND a.id = c.artifact_id
                WHERE c.task_id = ? AND c.phase = ?
                """, AxStore::mapArtifact, task.id(), kind.phase));
    }

    Artifact artifact(Task task, String artifactId) {
        return one(jdbc.query("""
                SELECT a.*, c.sha256 AS checkpoint_hash FROM ax_artifact a
                JOIN ax_checkpoint c ON c.task_id = a.task_id AND c.artifact_id = a.id
                WHERE a.task_id = ? AND a.id = ?
                """, AxStore::mapArtifact, task.id(), artifactId));
    }

    private static Artifact mapArtifact(ResultSet rs, int row) throws SQLException {
        return new Artifact(rs.getString("id"), rs.getString("task_id"), rs.getString("type"),
                rs.getInt("schema_version"), rs.getString("sha256"), rs.getString("checkpoint_hash"),
                rs.getString("payload"), time(rs, "created_at"));
    }

    static LocalDateTime time(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, LocalDateTime.class);
    }

    static Instant instant(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }

    static <T> T one(List<T> rows) {
        return rows.isEmpty() ? null : rows.getFirst();
    }

    record Goal(String id, long ownerId, int epoch, String template, Parameters parameters, Control control,
                long version, LocalDateTime createdAt, LocalDateTime deadline) {}

    record Task(String id, String goalId, Status status, int attemptNo, long fence, String workerId,
                LocalDateTime leaseUntil, LocalDateTime nextRunAt, String error) {}

    record Artifact(String id, String taskId, String type, int version, String hash, String checkpointHash,
                    String payload, LocalDateTime createdAt) {}
}
