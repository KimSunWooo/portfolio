package com.project.backend_api.purchase;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PurchaseOrderDetailControllerMySqlTest {
    @Test
    void detailRowsMatchPaidOrderQuantitiesAndFollowTheSameFilters() {
        try (MySQLContainer mysql = new MySQLContainer("mysql:8.4")) {
            mysql.start();
            var dataSource = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            jdbc.execute("""
                    CREATE TABLE purchase_orders (order_key VARCHAR(64) PRIMARY KEY, purchased_at DATETIME,
                      record_source VARCHAR(16), age_band VARCHAR(16), age_at_purchase INT)
                    """);
            jdbc.execute("""
                    CREATE TABLE purchase_lines (id BIGINT PRIMARY KEY AUTO_INCREMENT, order_key VARCHAR(64),
                      product_name VARCHAR(120), category_name VARCHAR(64), quantity INT,
                      line_amount INT, line_status VARCHAR(16))
                    """);
            jdbc.update("INSERT INTO purchase_orders VALUES ('demo-1', '2026-12-01 10:00:00', 'DEMO', '20대', 27)");
            jdbc.update("INSERT INTO purchase_orders VALUES ('live-1', '2026-12-01 11:00:00', 'LIVE', '30대', 35)");
            jdbc.update("INSERT INTO purchase_lines (order_key, product_name, category_name, quantity, line_amount, line_status) VALUES ('demo-1', 'Lip', 'LIP', 2, 10000, 'PAID')");
            jdbc.update("INSERT INTO purchase_lines (order_key, product_name, category_name, quantity, line_amount, line_status) VALUES ('demo-1', 'Cancelled', 'LIP', 9, 90000, 'CANCELLED')");
            jdbc.update("INSERT INTO purchase_lines (order_key, product_name, category_name, quantity, line_amount, line_status) VALUES ('live-1', 'Skin', 'SKIN', 3, 20000, 'PAID')");
            var details = new PurchaseOrderDetailController(jdbc);
            var from = LocalDate.of(2026, 12, 1);
            var all = details.orders(from, from, "ALL", null, null, null, 0, 10);
            assertEquals(2, all.total());
            assertEquals("live-1", all.rows().getFirst().orderKey());
            assertEquals(2, all.rows().get(1).quantity());
            assertEquals(10000, all.rows().get(1).salesAmount());
            var filtered = details.orders(from, from, "DEMO", java.util.List.of("Lip"),
                    java.util.List.of("LIP"), java.util.List.of("20대"), 0, 10);
            assertEquals(1, filtered.total());
            assertEquals("demo-1", filtered.rows().getFirst().orderKey());
            assertEquals(0, details.orders(from, from, "DEMO", java.util.List.of("Skin"),
                    null, null, 0, 10).total());
        }
    }
}
