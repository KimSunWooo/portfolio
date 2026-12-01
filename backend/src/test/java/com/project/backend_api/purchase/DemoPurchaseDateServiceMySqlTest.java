package com.project.backend_api.purchase;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoPurchaseDateServiceMySqlTest {
    @Test
    void redistributesOnlySyntheticDemoOrdersWithinLastYearAndIsIdempotent() {
        try (MySQLContainer mysql = new MySQLContainer("mysql:8.4")) {
            mysql.start();
            DriverManagerDataSource dataSource = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            jdbc.execute("""
                    CREATE TABLE purchase_orders (
                      order_key VARCHAR(64) PRIMARY KEY,
                      purchased_at DATETIME(6) NOT NULL,
                      record_source VARCHAR(16) NOT NULL,
                      seed_batch_id VARCHAR(48) NULL
                    )
                    """);
            jdbc.execute("CREATE TABLE products (id INT PRIMARY KEY, stock INT, status VARCHAR(16))");
            jdbc.execute("CREATE TABLE purchase_lines (order_key VARCHAR(64), product_id INT, quantity INT, line_status VARCHAR(16))");
            jdbc.update("INSERT INTO products VALUES (8, 90, 'SALE'), (9, 100, 'STOP')");
            for (int i = 0; i < 120; i++) {
                jdbc.update("INSERT INTO purchase_orders VALUES (?, '2026-11-12 16:25:00', 'DEMO', 'batch-one')",
                        "bulk-" + i);
            }
            jdbc.update("INSERT INTO purchase_orders VALUES ('demo-purchase-legacy', '2025-01-01 10:00:00', 'DEMO', NULL)");
            jdbc.update("INSERT INTO purchase_orders VALUES ('demo-user-checkout', '2026-12-01 10:00:00', 'DEMO', NULL)");
            jdbc.update("INSERT INTO purchase_orders VALUES ('live-sale', '2026-11-12 16:25:00', 'LIVE', NULL)");
            jdbc.update("INSERT INTO purchase_lines VALUES ('bulk-1', 8, 2, 'PAID')");
            jdbc.update("INSERT INTO purchase_lines VALUES ('demo-user-checkout', 8, 2, 'PAID')");
            jdbc.update("INSERT INTO purchase_lines VALUES ('live-sale', 8, 1, 'PAID')");
            jdbc.update("INSERT INTO purchase_lines VALUES ('bulk-2', 8, 30, 'CANCELLED')");

            Clock clock = Clock.fixed(Instant.parse("2026-12-15T04:00:00Z"), PurchaseAnalyticsService.SEOUL);
            DemoPurchaseDateService service = new DemoPurchaseDateService(jdbc, clock);
            TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

            tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

            var first = tx.execute(status -> service.rebuildLastYear());
            var second = tx.execute(status -> service.rebuildLastYear());

            assertEquals(122, first.totalDemoOrders());
            assertEquals(121, first.eligibleOrders());
            assertEquals(121, first.updatedOrders());
            assertEquals(1, first.updatedStocks());
            assertFalse(first.alreadyDistributed());
            assertEquals(0, second.updatedOrders());
            assertEquals(0, second.updatedStocks());
            assertTrue(second.alreadyDistributed());
            assertEquals(DemoPurchaseDateService.generatedStock(8, 5), jdbc.queryForObject(
                    "SELECT stock FROM products WHERE id=8", Integer.class));
            assertEquals(100, jdbc.queryForObject("SELECT stock FROM products WHERE id=9", Integer.class));
            assertEquals("2025-12-16", first.from());
            assertEquals("2026-12-15", first.to());
            assertEquals("2026-12-01 10:00:00", jdbc.queryForObject(
                    "SELECT DATE_FORMAT(purchased_at, '%Y-%m-%d %H:%i:%s') FROM purchase_orders WHERE order_key='demo-user-checkout'", String.class));
            assertEquals("2026-11-12 16:25:00", jdbc.queryForObject(
                    "SELECT DATE_FORMAT(purchased_at, '%Y-%m-%d %H:%i:%s') FROM purchase_orders WHERE order_key='live-sale'", String.class));
            assertEquals(121, jdbc.queryForObject("""
                    SELECT COUNT(*) FROM purchase_orders
                    WHERE record_source='DEMO' AND (seed_batch_id IS NOT NULL OR order_key LIKE 'demo-purchase-%')
                      AND purchased_at >= '2025-12-16' AND purchased_at < '2026-12-16'
                    """, Integer.class));
            assertTrue(jdbc.queryForObject("""
                    SELECT COUNT(DISTINCT DATE_FORMAT(purchased_at, '%Y-%m')) FROM purchase_orders
                    WHERE seed_batch_id IS NOT NULL
                    """, Integer.class) >= 8);
        }
    }

    @Test
    void stableDistributionNeverSchedulesFutureTodayHours() {
        LocalDate today = LocalDate.of(2026, 12, 15);
        for (int i = 0; i < 500; i++) {
            LocalDateTime value = DemoPurchaseDateService.distributedAt("test-" + i, today);
            assertFalse(value.toLocalDate().isBefore(today.minusDays(364)));
            assertFalse(value.toLocalDate().isAfter(today));
            if (value.toLocalDate().equals(today)) assertEquals(0, value.getHour());
            assertEquals(value, DemoPurchaseDateService.distributedAt("test-" + i, today));
        }
    }

    @Test
    void salesReduceStockWithinTheRequestedBounds() {
        for (int productId = 1; productId <= 120; productId++) {
            int opening = DemoPurchaseDateService.generatedStock(productId, 0);
            assertTrue(opening >= 1 && opening <= 60);
            assertEquals(Math.max(1, opening - 3), DemoPurchaseDateService.generatedStock(productId, 3));
            assertEquals(1, DemoPurchaseDateService.generatedStock(productId, Long.MAX_VALUE));
        }
    }
}
