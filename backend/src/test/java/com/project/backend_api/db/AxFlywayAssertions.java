package com.project.backend_api.db;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class AxFlywayAssertions {

    private static final List<Migration> HISTORY = List.of(
            sql(1, "cart_sync_requests"),
            javaMigration(2),
            javaMigration(3),
            javaMigration(4),
            sql(5, "messaging_and_purchase_analytics"),
            sql(6, "purchase_orders"),
            sql(7, "purchase_bulk_demo"),
            sql(8, "demo_role"),
            sql(9, "demo_orders"),
            sql(10, "project_revisions"),
            sql(11, "test_payment_claims"),
            sql(12, "ax_sales_m1"),
            sql(13, "ax_intake_m2"),
            sql(14, "ax_model_experiment")
    );

    private AxFlywayAssertions() {}

    static int migrationsThrough(int version) {
        return (int) HISTORY.stream().filter(migration -> migration.version() <= version).count();
    }

    static void assertHistory(Connection connection, boolean baseline, int throughVersion) throws SQLException {
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery("""
                     SELECT version, `type`, script, success, checksum
                     FROM flyway_schema_history ORDER BY installed_rank
                     """)) {
            if (baseline) {
                assertMigration(rows, new Migration(0, "BASELINE", null));
            }
            for (Migration migration : HISTORY) {
                if (migration.version() <= throughVersion) {
                    assertMigration(rows, migration);
                }
            }
            assertFalse(rows.next(), "Unexpected migration history row");
        }
    }

    static void assertAxSchema(Connection connection) throws SQLException {
        // A literal contract for the new tables and all of their columns.
        assertColumns(connection, "ax_goal", "id owner_id policy_epoch template from_day to_day source control version audit_seq created_at deadline_at");
        assertColumns(connection, "ax_task", "id goal_id status attempt_count fence worker_id lease_until next_run_at expires_at error_code");
        assertColumns(connection, "ax_attempt", "task_id attempt_no fence status started_at ended_at error_code");
        assertColumns(connection, "ax_invocation", "id task_id attempt_no kind tool_version status read_session_id args_hash started_at ended_at");
        assertColumns(connection, "ax_artifact", "id task_id invocation_id type schema_version sha256 payload created_at");
        assertColumns(connection, "ax_checkpoint", "task_id phase artifact_id fence sha256 created_at");
        assertColumns(connection, "ax_audit", "goal_id seq actor_id event_type from_status to_status reason target_id digest created_at");
        assertColumns(connection, "ax_command", "id actor_id route resource_key idempotency_key request_hash goal_id response_json created_at expires_at");
        assertColumns(connection, "ax_worker_slot", "id task_id fence");
        assertColumns(connection, "ax_intake_quota", "owner_id");
        assertColumns(connection, "ax_intake", "id owner_id policy_epoch policy_version source_scope state anchor_day version clarification_count from_day to_day source candidate_hash confirmed_hash error_code created_at expires_at purge_at goal_id");
        assertColumns(connection, "ax_intake_receipt", "actor_id route resource_key key_hash request_hash intake_id response_json replay_until result_code expires_at");
        assertColumns(connection, "ax_model_account", "owner_id root_key epoch deadline_ms active dispatch_no cap_calls cap_input cap_output cap_micros spent_calls spent_input spent_output spent_micros held_calls held_input held_output held_micros debt_calls debt_input debt_output debt_micros slot_cap slots");
        assertColumns(connection, "ax_model_dispatch", "owner_id root_key request_key dispatch_no fallback_of request_hash profile_id profile_binding fallback_bindings profile_version price_version policy_version schema_version tool_version fixture_hash routing_reasons epoch state slot_held reserved_calls reserved_input reserved_output reserved_micros actual_calls actual_input actual_output actual_micros resolution proof_key action_hash action_code projected_result created_at");
        assertColumns(connection, "ax_model_no_profile", "owner_id root_key request_key request_hash policy_version schema_version tool_version fixture_hash result_code projection routing_reasons created_at");

        assertIndex(connection, "ax_task", "idx_ax_task_queue", false, "status", "next_run_at", "id");
        assertIndex(connection, "ax_task", "uq_ax_task_root", true, "goal_id");
        assertIndex(connection, "ax_attempt", "uq_ax_attempt_fence", true, "task_id", "fence");
        assertIndex(connection, "ax_command", "uq_ax_command", true, "actor_id", "route", "resource_key", "idempotency_key");
        assertIndex(connection, "ax_intake", "idx_ax_intake_quota", false, "owner_id", "created_at");
        assertIndex(connection, "ax_intake_receipt", "PRIMARY", true, "actor_id", "route", "resource_key", "key_hash");
        assertIndex(connection, "ax_model_dispatch", "PRIMARY", true, "owner_id", "root_key", "request_key");
        assertUniqueColumns(connection, "ax_model_dispatch", "owner_id,root_key,dispatch_no");

        assertForeignKeyColumns(connection, "ax_checkpoint", "ax_artifact", "task_id:task_id,artifact_id:id");
        assertForeignKeyColumns(connection, "ax_checkpoint", "ax_attempt", "task_id:task_id,fence:fence");
        assertForeignKeyColumns(connection, "ax_intake", "ax_goal", "goal_id:id");
        assertForeignKeyColumns(connection, "ax_intake_receipt", "ax_intake", "intake_id:id");
        assertForeignKeyColumns(connection, "ax_model_dispatch", "ax_model_account", "owner_id:owner_id,root_key:root_key");
        assertForeignKeyColumns(connection, "ax_model_dispatch", "ax_model_dispatch", "owner_id:owner_id,root_key:root_key,fallback_of:request_key");

        assertEnforcedChecks(connection, "ax_goal", 2);
        assertEnforcedChecks(connection, "ax_worker_slot", 2);
        assertEnforcedChecks(connection, "ax_intake", 5);
        assertEnforcedChecks(connection, "ax_model_account", 6);
        assertEnforcedChecks(connection, "ax_model_dispatch", 8);
        assertEquals(List.of("1", "2"), strings(connection, "SELECT id FROM ax_worker_slot ORDER BY id"));
    }

    private static void assertMigration(ResultSet rows, Migration migration) throws SQLException {
        assertTrue(rows.next(), "Missing migration version " + migration.version());
        assertEquals(Integer.toString(migration.version()), rows.getString("version"));
        assertEquals(migration.type(), rows.getString("type"));
        assertTrue(rows.getBoolean("success"), "Migration failed: " + migration.version());
        if (migration.script() != null) {
            assertEquals(migration.script(), rows.getString("script"));
            assertNotNull(rows.getObject("checksum"));
        }
    }

    private static void assertColumns(Connection connection, String table, String expected) throws SQLException {
        assertEquals(List.of(expected.split(" ")), strings(connection, """
                SELECT COLUMN_NAME FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?
                ORDER BY ORDINAL_POSITION
                """, table), table);
    }

    private static void assertIndex(Connection connection, String table, String index, boolean unique,
                                    String... columns) throws SQLException {
        var expected = java.util.Arrays.stream(columns)
                .map(column -> (unique ? "0:" : "1:") + column).toList();
        assertEquals(expected, strings(connection, """
                SELECT CONCAT(NON_UNIQUE, ':', COLUMN_NAME) FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND INDEX_NAME = ?
                ORDER BY SEQ_IN_INDEX
                """, table, index), table + "." + index);
    }

    private static void assertUniqueColumns(Connection connection, String table, String columns) throws SQLException {
        assertTrue(strings(connection, """
                SELECT GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX) FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND NON_UNIQUE = 0
                GROUP BY INDEX_NAME
                """, table).contains(columns), table + " missing unique index for " + columns);
    }

    private static void assertForeignKeyColumns(Connection connection, String table, String target,
                                                String columns) throws SQLException {
        assertTrue(strings(connection, """
                SELECT GROUP_CONCAT(CONCAT(COLUMN_NAME, ':', REFERENCED_COLUMN_NAME) ORDER BY ORDINAL_POSITION)
                FROM information_schema.KEY_COLUMN_USAGE
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ?
                AND REFERENCED_TABLE_SCHEMA = DATABASE() AND REFERENCED_TABLE_NAME = ?
                GROUP BY CONSTRAINT_NAME
                """, table, target).contains(columns), table + " missing foreign key to " + target + " on " + columns);
    }

    private static void assertEnforcedChecks(Connection connection, String table, int count) throws SQLException {
        assertEquals(List.of(Integer.toString(count)), strings(connection, """
                SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
                WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND CONSTRAINT_TYPE = 'CHECK' AND ENFORCED = 'YES'
                """, table), table + " enforced checks");
    }

    private static List<String> strings(Connection connection, String sql, String... parameters) throws SQLException {
        var values = new ArrayList<String>();
        try (var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setString(i + 1, parameters[i]);
            }
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    values.add(rows.getString(1));
                }
            }
        }
        return values;
    }

    private static Migration sql(int version, String name) {
        return new Migration(version, "SQL", "V" + version + "__" + name + ".sql");
    }

    private static Migration javaMigration(int version) {
        return new Migration(version, "JDBC", null);
    }

    private record Migration(int version, String type, String script) {}
}
