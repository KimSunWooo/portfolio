package com.project.backend_api.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminAiKnowledgeServiceMySqlTest {
    @Test
    void operationalContextUsesAllowlistedReadOnlyFields() {
        try (MySQLContainer mysql = new MySQLContainer("mysql:8.4")) {
            mysql.start();
            JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                    mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword()));
            jdbc.execute("CREATE TABLE purchase_orders (order_key VARCHAR(64), purchased_at DATETIME, record_source VARCHAR(16))");
            jdbc.execute("CREATE TABLE purchase_lines (id INT, order_key VARCHAR(64), product_name VARCHAR(120), quantity INT, line_amount INT, line_status VARCHAR(16))");
            jdbc.execute("CREATE TABLE products (id INT, name VARCHAR(150), category VARCHAR(50), status VARCHAR(20), stock INT, price INT)");
            jdbc.execute("CREATE TABLE users (id BIGINT, name VARCHAR(50), role VARCHAR(20), order_count INT, total_spent BIGINT, created_at DATETIME, password VARCHAR(255), email VARCHAR(100))");
            jdbc.execute("CREATE TABLE community_posts (id INT, category VARCHAR(20), title VARCHAR(255), created_at DATETIME)");
            jdbc.execute("CREATE TABLE payment_histories (status VARCHAR(20), amount BIGINT, created_at DATETIME, payment_key VARCHAR(255))");
            jdbc.execute("CREATE TABLE projects (id INT, title VARCHAR(150), tech_stack VARCHAR(255), status VARCHAR(20), github_url VARCHAR(255), project_url VARCHAR(255), description TEXT, draft_description TEXT, is_featured BOOLEAN, sort_order INT)");
            jdbc.update("INSERT INTO purchase_orders VALUES ('demo-test-order', NOW(), 'DEMO')");
            jdbc.update("INSERT INTO purchase_lines VALUES (1, 'demo-test-order', 'Lipstick', 2, 24000, 'PAID')");
            jdbc.update("INSERT INTO payment_histories VALUES ('DONE', 24000, NOW(), 'should-never-leave-payment')");
            jdbc.update("INSERT INTO projects VALUES (1, 'Storefront', 'Next.js', 'COMPLETED', NULL, NULL, 'public description', 'private draft', TRUE, 1)");
            jdbc.update("INSERT INTO products VALUES (1, 'Lipstick', 'LIP', 'SALE', 4, 12000)");
            jdbc.update("INSERT INTO products VALUES (2, 'Hidden', 'LIP', 'DISCONTINUED', 0, 12000)");
            jdbc.update("INSERT INTO users VALUES (7, '김고객', 'ROLE_USER', 2, 24000, NOW(), 'should-never-leave-db', 'secret@example.com')");
            jdbc.update("INSERT INTO community_posts VALUES (3, 'NOTICE', '배송 안내', NOW())");

            String facts = new AdminAiKnowledgeService(jdbc, "main").search("운영 현황 회원 #7 상품 #1 게시판 결제 이력 주문번호 demo-test-order").context();
            assertTrue(facts.contains("김고객"));
            assertTrue(facts.contains("Lipstick"));
            assertTrue(facts.contains("재고 5개 이하 1종"));
            int storedStock = jdbc.queryForObject("SELECT stock FROM products WHERE id=1", Integer.class);
            assertTrue(facts.contains("#1 Lipstick / DB 재고 " + storedStock + "개"));
            assertFalse(facts.contains("#2 Hidden"));
            assertTrue(facts.contains("배송 안내"));
            assertTrue(facts.contains("demo-test-order"));
            assertTrue(facts.contains("DONE / 1건 / 영수증 금액 합계 24000원"));
            assertTrue(facts.contains("Storefront"));
            assertFalse(facts.contains("private draft"));
            assertFalse(facts.contains("should-never-leave-payment"));
            assertFalse(facts.contains("should-never-leave-db"));
            assertFalse(facts.contains("secret@example.com"));
        }
    }
    @Test
    void purchaseWindowChangesAtSeoulMidnightAndUsesTheSameBoundsForTotalsAndRows() {
        try (MySQLContainer mysql = new MySQLContainer("mysql:8.4")) {
            mysql.start();
            JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                    mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword()));
            jdbc.execute("CREATE TABLE purchase_orders (order_key VARCHAR(64) PRIMARY KEY, purchased_at DATETIME(6), record_source VARCHAR(16))");
            jdbc.execute("CREATE TABLE purchase_lines (order_key VARCHAR(64), quantity INT, line_amount INT, line_status VARCHAR(16))");
            jdbc.update("""
                    INSERT INTO purchase_orders VALUES
                    ('before-window', '2026-03-01 23:59:59.999999', 'DEMO'),
                    ('day-one', '2026-03-02 00:00:00.000000', 'DEMO'),
                    ('month-end', '2026-03-31 23:59:59.999999', 'DEMO'),
                    ('new-month', '2026-04-01 00:00:00.000000', 'LIVE'),
                    ('after-window', '2026-04-02 00:00:00.000000', 'LIVE')
                    """);
            jdbc.update("""
                    INSERT INTO purchase_lines VALUES ('before-window', 1, 100, 'PAID'),
                    ('day-one', 1, 100, 'PAID'), ('month-end', 2, 220, 'PAID'),
                    ('month-end', 7, 700, 'CANCELLED'), ('new-month', 3, 330, 'PAID'),
                    ('after-window', 1, 100, 'PAID')
                    """);
            var service = new AdminAiKnowledgeService(jdbc, "main");
            var before = service.search("최근 30일 구매 요약",
                    Clock.fixed(Instant.parse("2026-03-31T14:59:59Z"), ZoneOffset.UTC));
            var after = service.search("최근 30일 구매 요약",
                    Clock.fixed(Instant.parse("2026-03-31T15:00:00Z"), ZoneOffset.UTC));

            assertEquals("2026-03-02 ~ 2026-03-31 (Asia/Seoul)", before.purchases().period());
            assertTrue(before.context().contains("from_inclusive='2026-03-02' to_inclusive='2026-03-31'"));
            assertTrue(before.context().contains("주문 수: 2, 판매 수량: 3, 판매금액(원): 320"));
            assertTrue(before.context().contains("주문 day-one"));
            assertTrue(before.context().contains("주문 month-end"));
            assertFalse(before.context().contains("주문 before-window"));
            assertFalse(before.context().contains("주문 new-month"));

            assertEquals("2026-03-03 ~ 2026-04-01 (Asia/Seoul)", after.purchases().period());
            assertTrue(after.context().contains("from_inclusive='2026-03-03' to_inclusive='2026-04-01'"));
            assertTrue(after.context().contains("주문 수: 2, 판매 수량: 5, 판매금액(원): 550"));
            assertTrue(after.context().contains("DEMO / 주문 수: 1, 판매 수량: 2, 판매금액(원): 220"));
            assertTrue(after.context().contains("LIVE / 주문 수: 1, 판매 수량: 3, 판매금액(원): 330"));
            assertTrue(after.context().contains("주문 new-month"));
            assertFalse(after.context().contains("주문 day-one"));
            assertFalse(after.context().contains("주문 after-window"));
        }
    }

}
