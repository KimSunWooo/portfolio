package com.project.backend_api.service;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;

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
            jdbc.update("INSERT INTO users VALUES (7, '김고객', 'ROLE_USER', 2, 24000, NOW(), 'should-never-leave-db', 'secret@example.com')");
            jdbc.update("INSERT INTO community_posts VALUES (3, 'NOTICE', '배송 안내', NOW())");

            String facts = new AdminAiKnowledgeService(jdbc, "main").search("운영 현황 회원 #7 상품 #1 게시판 결제 이력 주문번호 demo-test-order").context();
            assertTrue(facts.contains("김고객"));
            assertTrue(facts.contains("Lipstick"));
            assertTrue(facts.contains("재고 5개 이하 1종"));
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
}
