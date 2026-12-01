package com.project.backend_api.order;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OrderRecommendationControllerMySqlTest {
    @Test
    void separatesSyntheticSalesAndRealCheckoutStockWhileFilteringPaidLines() {
        try (MySQLContainer mysql = new MySQLContainer("mysql:8.4")) {
            mysql.start();
            DriverManagerDataSource ds = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
            JdbcTemplate jdbc = new JdbcTemplate(ds);
            jdbc.execute("CREATE TABLE products (id INT PRIMARY KEY, name VARCHAR(120), stock INT, status VARCHAR(16))");
            jdbc.execute("CREATE TABLE purchase_orders (order_key VARCHAR(64) PRIMARY KEY, purchased_at DATETIME, record_source VARCHAR(16), seed_batch_id VARCHAR(48))");
            jdbc.execute("CREATE TABLE purchase_lines (order_key VARCHAR(64), product_id INT, quantity INT, line_status VARCHAR(16))");
            jdbc.update("INSERT INTO products VALUES (1, 'test item', 40, 'SALE')");
            String today = LocalDate.now(ZoneId.of("Asia/Seoul")).toString();
            String older = LocalDate.now(ZoneId.of("Asia/Seoul")).minusDays(400).toString();
            jdbc.update("INSERT INTO purchase_orders VALUES ('seed-now', ?, 'DEMO', 'bulk')", today);
            jdbc.update("INSERT INTO purchase_orders VALUES ('seed-old', ?, 'DEMO', 'bulk')", older);
            jdbc.update("INSERT INTO purchase_orders VALUES ('demo-checkout', ?, 'DEMO', NULL)", today);
            jdbc.update("INSERT INTO purchase_orders VALUES ('live-now', ?, 'LIVE', NULL)", today);
            jdbc.update("INSERT INTO purchase_lines VALUES ('seed-now', 1, 15, 'PAID')");
            jdbc.update("INSERT INTO purchase_lines VALUES ('seed-old', 1, 6, 'PAID')");
            jdbc.update("INSERT INTO purchase_lines VALUES ('seed-now', NULL, 20, 'PAID')");
            jdbc.update("INSERT INTO purchase_lines VALUES ('seed-now', 1, 99, 'CANCELLED')");
            jdbc.update("INSERT INTO purchase_lines VALUES ('demo-checkout', 1, 5, 'PAID')");
            jdbc.update("INSERT INTO purchase_lines VALUES ('live-now', 1, 4, 'PAID')");

            OrderRecommendationController controller = new OrderRecommendationController(jdbc);
            var demo = controller.recommendations("DEMO", 30, 7, 7).products().getFirst();
            var live = controller.recommendations("LIVE", 30, 7, 7).products().getFirst();

            assertEquals(20, demo.soldQuantity());
            assertEquals(21, demo.seededSoldQuantity());
            assertEquals(19, demo.scenarioStock());
            assertEquals(40, demo.systemStock());
            assertEquals(4, live.soldQuantity());
            assertEquals(40, live.scenarioStock());
        }
    }
}
