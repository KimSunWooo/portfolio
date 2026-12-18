package com.project.backend_api.ax;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
@EnableScheduling
@ConditionalOnExpression("${app.ax.enabled:false} && ${app.ax.intake-enabled:false}")
class AxIntakeCleanup {
    private static final Logger LOG = LoggerFactory.getLogger(AxIntakeCleanup.class);
    private final AxStore store;
    private final AxAccess access;
    private final AxIntakeService intake;

    AxIntakeCleanup(AxStore store, AxAccess access, AxIntakeService intake) {
        this.store = store;
        this.access = access;
        this.intake = intake;
    }

    @Scheduled(fixedDelayString = "${app.ax.intake-cleanup-delay-ms:60000}",
            initialDelayString = "${app.ax.intake-cleanup-delay-ms:60000}")
    void cleanup() {
        store.tx(() -> store.jdbc.update("""
                DELETE FROM ax_intake_receipt WHERE expires_at <= UTC_TIMESTAMP(6)
                ORDER BY expires_at LIMIT 100
                """));
        store.tx(() -> store.jdbc.update("""
                UPDATE ax_intake_receipt SET response_json = NULL, replay_until = NULL
                WHERE replay_until <= UTC_TIMESTAMP(6) ORDER BY replay_until LIMIT 100
                """));
        store.tx(() -> store.jdbc.update("""
                UPDATE ax_intake SET
                  error_code = CASE WHEN state IN ('CLARIFY','CONFIRMABLE') THEN 'INTAKE_EXPIRED' ELSE error_code END,
                  state = CASE WHEN state IN ('CLARIFY','CONFIRMABLE') THEN 'EXPIRED' ELSE state END,
                  from_day = NULL, to_day = NULL, source = NULL, candidate_hash = NULL, purge_at = NULL
                WHERE purge_at <= UTC_TIMESTAMP(6) ORDER BY purge_at, id LIMIT 100
                """));
        discardRevoked();
        var removable = store.jdbc.queryForList("""
                SELECT i.id FROM ax_intake i
                WHERE i.expires_at <= UTC_TIMESTAMP(6) - INTERVAL 30 DAY AND i.purge_at IS NULL
                  AND NOT EXISTS (SELECT 1 FROM ax_intake_receipt r WHERE r.intake_id = i.id)
                ORDER BY i.expires_at, i.id LIMIT 100
                """, String.class);
        for (String id : removable) {
            store.tx(() -> store.jdbc.update("""
                    DELETE FROM ax_intake WHERE id = ?
                      AND NOT EXISTS (SELECT 1 FROM ax_intake_receipt r WHERE r.intake_id = ax_intake.id)
                    """, id));
        }

        LocalDateTime oldest = store.jdbc.queryForObject("SELECT MIN(purge_at) FROM ax_intake", LocalDateTime.class);
        Long backlog = store.jdbc.queryForObject(
                "SELECT COUNT(*) FROM ax_intake WHERE purge_at <= UTC_TIMESTAMP(6)", Long.class);
        if (backlog != null && backlog > 0) {
            LOG.warn("AX intake purge backlog={} oldestDueUtc={}", backlog, oldest);
        } else {
            LOG.debug("AX intake cleanup backlog={} nextDueUtc={}", backlog, oldest);
        }
    }

    private void discardRevoked() {
        var stale = store.jdbc.query("""
                SELECT i.id, i.owner_id FROM ax_intake i LEFT JOIN users u ON i.owner_id = u.id
                WHERE i.state IN ('CLARIFY','CONFIRMABLE') AND (u.id IS NULL OR u.role <> 'ROLE_ADMIN'
                  OR u.session_epoch <> i.policy_epoch OR i.policy_version <> ? OR i.source_scope <> ?)
                ORDER BY i.expires_at, i.id LIMIT 100
                """, (rs, row) -> new Owner(rs.getString(1), rs.getLong(2)),
                AxIntakeService.POLICY, intake.currentScope());
        for (Owner item : stale) {
            store.tx(() -> {
                var actor = access.current(item.actor(), true);
                return store.jdbc.update("""
                        UPDATE ax_intake SET state = 'REJECTED', error_code = 'POLICY_CHANGED',
                          from_day = NULL, to_day = NULL, source = NULL, candidate_hash = NULL, purge_at = NULL
                        WHERE id = ? AND state IN ('CLARIFY','CONFIRMABLE') AND
                          (? = FALSE OR policy_epoch <> ? OR policy_version <> ? OR source_scope <> ?)
                        """, item.id(), actor != null && actor.admin(), actor == null ? -1 : actor.epoch(),
                        AxIntakeService.POLICY, intake.currentScope());
            });
        }
    }

    private record Owner(String id, long actor) {}
}
