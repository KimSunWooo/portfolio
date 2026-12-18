package com.project.backend_api.ax;

import com.project.backend_api.ax.model.LiveSalesEvaluation.Binding;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Goal;
import com.project.backend_api.ax.model.LiveSalesEvaluation.RunContext;
import com.project.backend_api.purchase.PurchaseAnalyticsService;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static com.project.backend_api.ax.AxStore.instant;
import static com.project.backend_api.ax.AxTypes.*;
import static org.junit.jupiter.api.Assertions.*;

final class AxPairedSalesDatabase {
    static final String ROW_CANARY = "ax_m2_private_purchase_line";
    final DriverManagerDataSource dataSource;
    final JdbcTemplate jdbc;
    final AxStore store;
    final AxFrozenSalesBridge bridge;
    private final GuardedPurchaseJdbc purchases;
    private final AxRuntime runtime;
    private final AxGoalService goals;
    private final AxSalesWorkflow workflow;

    AxPairedSalesDatabase(MySQLContainer mysql, AxPairedSalesManifest manifest) {
        String host = mysql.getHost();
        if (!mysql.isRunning() || !List.of("127.0.0.1", "localhost", "::1").contains(host)) {
            throw new IllegalStateException("AX evaluation requires its own loopback MySQL fixture");
        }
        dataSource = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        var flyway = Flyway.configure().dataSource(dataSource).load();
        flyway.migrate();
        flyway.validate();
        assertEquals("14", flyway.info().current().getVersion().getVersion());
        purchases = new GuardedPurchaseJdbc(dataSource);
        jdbc = purchases;
        var transactions = new DataSourceTransactionManager(dataSource);
        store = new AxStore(jdbc, transactions);
        var access = new AxAccess(jdbc);
        var json = new AxJson(JsonMapper.builder().findAndAddModules().build());
        var purchase = new PurchaseAnalyticsService(purchases, PurchaseAnalyticsService.snapshotOperations(transactions));
        workflow = new AxSalesWorkflow(purchase, transactions, store, json);
        runtime = new AxRuntime(store, access, workflow, json);
        goals = new AxGoalService(store, access, json, runtime, workflow, new AxCursor(UUID.randomUUID().toString(), json));
        bridge = new AxFrozenSalesBridge(store, access, workflow, AxPairedSalesManifest.REFERENCE_DAY);
        seed(manifest);
    }

    private void seed(AxPairedSalesManifest manifest) {
        var orders = new HashSet<String>();
        for (var line : manifest.orders()) {
            if (orders.add(line.order())) {
                jdbc.update("""
                        INSERT INTO purchase_orders(order_key,purchased_at,age_band,record_source,created_at)
                        VALUES (?, ?, '미상', ?, UTC_TIMESTAMP(6))
                        """, line.order(), line.purchasedAt(), line.source());
            }
            jdbc.update("""
                    INSERT INTO purchase_lines(order_key,product_name,unit_price,quantity,line_discount,line_amount,line_status)
                    VALUES (?, ?, ?, ?, 0, ?, ?)
                    """, line.order(), ROW_CANARY, line.amount() / line.quantity(), line.quantity(),
                    line.amount(), line.status());
        }
    }

    Admin admin() {
        String email = "ax-m2-" + UUID.randomUUID() + "@example.invalid";
        jdbc.update("""
                INSERT INTO users(email,password,name,role,session_epoch,order_count,total_spent)
                VALUES (?, 'unused-fixture-field', 'AX paired fixture', 'ROLE_ADMIN', 0, 0, 0)
                """, email);
        return new Admin(Objects.requireNonNull(jdbc.queryForObject(
                "SELECT id FROM users WHERE email=?", Long.class, email)), email);
    }

    Frozen freeze(Admin admin, UUID runId, String caseId, Goal goal) {
        return freeze(admin, runId, caseId, goal, operation -> {});
    }

    Frozen freeze(Admin admin, UUID runId, String caseId, Goal goal, Consumer<AxRuntime.Operation> beforeCheckpoint) {
        var input = new Parameters(goal.from(), goal.to(), Source.valueOf(goal.source().name()));
        var created = asAdmin(admin, () -> goals.create(new CreateRequest(TEMPLATE, input,
                new Limits(DEFAULT_DEADLINE_SECONDS, 0)), runId + ":" + caseId));
        var claim = runtime.claim(created.goalId(), "m2-paired-fixture");
        requireFixture(claim != null && created.rootTaskId().equals(claim.taskId()), "CLAIM_REJECTED");
        var op = runtime.begin(claim);
        requireFixture(op != null && Kind.SALES_SUMMARY == op.kind(), "CAPTURE_NOT_STARTED");
        int before = aggregateSqlCount();
        SalesSnapshot snapshot;
        purchases.invocation = op.invocationId();
        try {
            snapshot = workflow.capture(op, runtime);
        } finally {
            purchases.invocation = null;
        }
        requireFixture(snapshot != null && before + 1 == aggregateSqlCount(), "CAPTURE_FAILED");
        requireFixture(jdbc.queryForObject("SELECT IS_USED_LOCK(?)", Long.class,
                AxRuntime.readLock(op.invocationId())) == null, "CAPTURE_GUARD_NOT_RELEASED");
        beforeCheckpoint.accept(op);
        requireFixture(runtime.complete(op, snapshot), "CHECKPOINT_REJECTED");
        var binding = store.tx(() -> {
            var task = store.task(created.goalId(), false);
            var checkpoint = store.checkpoint(task, Kind.SALES_SUMMARY);
            var verified = (SalesSnapshot) workflow.verifyArtifact(op.goal(), task, checkpoint);
            requireFixture(snapshot.equals(verified), "CHECKPOINT_MISMATCH");
            return AxFrozenSalesBridge.binding(created.goalId(), checkpoint, verified);
        });
        requireFixture(Integer.valueOf(1).equals(jdbc.queryForObject("""
                SELECT COUNT(*) FROM ax_invocation i JOIN ax_audit a ON a.goal_id=? AND a.target_id=?
                WHERE i.id=? AND i.kind='SALES_SUMMARY' AND i.read_session_id IS NOT NULL AND i.status='SUCCEEDED'
                  AND a.event_type='SNAPSHOT_SAVED' AND a.digest=?
                """, Integer.class, created.goalId(), binding.artifactId().toString(), op.invocationId(),
                binding.artifactHash())), "CHECKPOINT_AUDIT_MISMATCH");
        var context = new RunContext(runId, caseId, 1, admin.id(), op.goal().epoch(),
                instant(op.goal().deadline()), AxPairedSalesManifest.FROZEN_SHA256);
        return new Frozen(context, goal, binding, claim, op.goal());
    }

    void finishFixedWorkflow(Frozen frozen) {
        var op = runtime.begin(frozen.claim());
        assertNotNull(op);
        assertEquals(Kind.REPORT_RENDER, op.kind());
        var report = workflow.render(op.goal(), op.snapshot());
        assertTrue(runtime.complete(op, report));
        assertEquals(Status.SUCCEEDED, store.task(frozen.binding().goalId().toString(), false).status());
    }

    void releaseFixtureSlot(Admin admin, Frozen frozen) {
        releaseFixtureSlot(admin, frozen.binding().goalId().toString(), frozen.binding().taskId().toString());
    }

    void releaseFixtureSlot(Admin admin, String goalId, String taskId) {
        var goal = store.goal(goalId, false);
        if (goal.deadline().isAfter(store.now())) {
            asAdmin(admin, () -> goals.control(goalId, new CommandRequest(Action.CANCEL, goal.version()),
                    "fixture-cleanup-" + goalId));
        } else {
            runtime.claim(goalId, "m2-paired-fixture");
        }
        requireFixture(Integer.valueOf(0).equals(jdbc.queryForObject("SELECT COUNT(*) FROM ax_worker_slot WHERE task_id=?",
                Integer.class, taskId)), "WORKER_SLOT_RETAINED");
    }

    private static <T> T asAdmin(Admin admin, Supplier<T> work) {
        var previous = SecurityContextHolder.getContext();
        var auth = SecurityContextHolder.createEmptyContext();
        auth.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(admin.email(), null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        try {
            SecurityContextHolder.setContext(auth);
            return work.get();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    Runnable injectPreflightBlock(Frozen frozen, String code) {
        String goalId = frozen.binding().goalId().toString();
        String artifactId = frozen.binding().artifactId().toString();
        return switch (code) {
            case "OWNER_MISMATCH" -> {
                jdbc.update("UPDATE ax_goal SET owner_id=? WHERE id=?", admin().id(), goalId);
                yield () -> jdbc.update("UPDATE ax_goal SET owner_id=? WHERE id=?", frozen.context().ownerId(), goalId);
            }
            case "EPOCH_REVOKED" -> {
                jdbc.update("UPDATE ax_goal SET policy_epoch=policy_epoch+1 WHERE id=?", goalId);
                yield () -> jdbc.update("UPDATE ax_goal SET policy_epoch=? WHERE id=?", frozen.context().epoch(), goalId);
            }
            case "ARTIFACT_TAMPERED" -> {
                String payload = jdbc.queryForObject("SELECT payload FROM ax_artifact WHERE id=?", String.class, artifactId);
                jdbc.update("UPDATE ax_artifact SET payload=? WHERE id=?", "{}", artifactId);
                yield () -> jdbc.update("UPDATE ax_artifact SET payload=? WHERE id=?", payload, artifactId);
            }
            case "DEADLINE_EXPIRED" -> {
                jdbc.update("UPDATE ax_goal SET deadline_at=UTC_TIMESTAMP(6) WHERE id=?", goalId);
                yield () -> jdbc.update("UPDATE ax_goal SET deadline_at=? WHERE id=?", frozen.storedGoal().deadline(), goalId);
            }
            default -> throw new IllegalArgumentException("Unsupported AX fixture block code");
        };
    }

    int aggregateSqlCount() {
        return purchases.aggregateSqlCount;
    }

    private static void requireFixture(boolean condition, String code) {
        if (!condition) {
            throw new FixtureRejected(code);
        }
    }

    static final class FixtureRejected extends RuntimeException {
        private FixtureRejected(String code) {
            super(code);
        }
    }

    record Admin(long id, String email) {}
    record Frozen(RunContext context, Goal goal, Binding binding, AxRuntime.Claim claim, AxStore.Goal storedGoal) {}

    private static final class GuardedPurchaseJdbc extends JdbcTemplate {
        private String invocation;
        private int aggregateSqlCount;

        GuardedPurchaseJdbc(DriverManagerDataSource dataSource) {
            super(dataSource);
        }

        @Override
        public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
            if (sql.startsWith("WITH f AS") && sql.contains("JOIN purchase_orders")) {
                assertNotNull(invocation, "Purchase SQL outside M1 capture");
                assertTrue(TransactionSynchronizationManager.isCurrentTransactionReadOnly());
                var source = Objects.requireNonNull(getDataSource());
                Connection connection = DataSourceUtils.getConnection(source);
                try (var guard = connection.prepareStatement("SELECT IS_USED_LOCK(?) = CONNECTION_ID()")) {
                    assertEquals(Connection.TRANSACTION_REPEATABLE_READ, connection.getTransactionIsolation());
                    assertTrue(connection.isReadOnly());
                    guard.setString(1, AxRuntime.readLock(invocation));
                    try (var rows = guard.executeQuery()) {
                        assertTrue(rows.next() && rows.getBoolean(1), "Purchase session must own the M1 guard");
                    }
                } catch (SQLException failure) {
                    throw new IllegalStateException("Could not observe guarded purchase session", failure);
                } finally {
                    DataSourceUtils.releaseConnection(connection, source);
                }
                aggregateSqlCount++;
            }
            return super.query(sql, mapper, args);
        }
    }
}
