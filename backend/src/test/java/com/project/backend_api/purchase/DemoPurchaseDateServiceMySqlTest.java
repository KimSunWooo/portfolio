package com.project.backend_api.purchase;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Clock;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DemoPurchaseDateServiceMySqlTest {
    @Test
    void movesOnlyOldDemoOrdersAndSecondClickDoesNothing() {
        try (MySQLContainer mysql = new MySQLContainer("mysql:8.4")) {
            mysql.start();
            DriverManagerDataSource dataSource = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            jdbc.execute("""
                    CREATE TABLE purchase_orders (
                      order_key VARCHAR(64) PRIMARY KEY,
                      purchased_at DATETIME(6) NOT NULL,
                      record_source VARCHAR(16) NOT NULL
                    )
                    """);
            jdbc.update("INSERT INTO purchase_orders VALUES ('demo-old', '2026-11-12 16:25:00', 'DEMO')");
            jdbc.update("INSERT INTO purchase_orders VALUES ('demo-current', '2026-12-01 10:00:00', 'DEMO')");
            jdbc.update("INSERT INTO purchase_orders VALUES ('live-old', '2026-11-12 16:25:00', 'LIVE')");
            Clock clock = Clock.fixed(Instant.parse("2026-12-15T04:00:00Z"), PurchaseAnalyticsService.SEOUL);
            DemoPurchaseDateService service = new DemoPurchaseDateService(jdbc, clock);
            TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

            var first = tx.execute(status -> service.rebuildCurrentMonth());
            var second = tx.execute(status -> service.rebuildCurrentMonth());

            assertEquals(1, first.updatedOrders());
            assertFalse(first.alreadyCurrentMonth());
            assertEquals(0, second.updatedOrders());
            assertTrue(second.alreadyCurrentMonth());
            assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM purchase_orders", Integer.class));
            assertEquals("2026-11-12 16:25:00", jdbc.queryForObject(
                    "SELECT DATE_FORMAT(purchased_at, '%Y-%m-%d %H:%i:%s') FROM purchase_orders WHERE order_key='live-old'", String.class));
            assertEquals("2026-12-01 10:00:00", jdbc.queryForObject(
                    "SELECT DATE_FORMAT(purchased_at, '%Y-%m-%d %H:%i:%s') FROM purchase_orders WHERE order_key='demo-current'", String.class));
            assertTrue(jdbc.queryForObject("SELECT DAY(purchased_at) FROM purchase_orders WHERE order_key='demo-old'", Integer.class) <= 15);
        }
    }
}
