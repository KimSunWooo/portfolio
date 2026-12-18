package com.project.backend_api.ax;

import com.project.backend_api.security.JwtTokenProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.UUID;

@Testcontainers
@TestPropertySource(properties = {
        "spring.profiles.active=ax-test",
        "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.baseline-on-migrate=true",
        "spring.flyway.baseline-version=0",
        "app.notification.password-changed.enabled=false",
        "app.analytics.product-detail-read.enabled=false",
        "app.ai.enabled=false",
        "app.cors.allowed-origins=http://127.0.0.1:3105,http://localhost:3105",
        "server.address=127.0.0.1"
})
abstract class AxTestFixture {
    private static final String SIGNING_FIXTURE = UUID.randomUUID().toString().repeat(2);
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void isolatedServices(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("jwt.secret", () -> SIGNING_FIXTURE);
        registry.add("toss.secret-key", () -> "ax-fixture");
        registry.add("cloud.aws.credentials.access-key", () -> "ax-fixture");
        registry.add("cloud.aws.credentials.secret-key", () -> "ax-fixture");
        registry.add("cloud.aws.s3.bucket", () -> "ax-fixture");
        registry.add("cloud.aws.region.static", () -> "ap-northeast-2");
        registry.add("spring.mail.password", () -> "ax-fixture");
    }

    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired JwtTokenProvider tokens;
    @Autowired JsonMapper mapper;

    String baseUrl() {
        return "http://127.0.0.1:" + port;
    }

    FixtureUser user(String role) {
        return user(role, "ax-" + UUID.randomUUID() + "@example.invalid", UUID.randomUUID().toString());
    }

    FixtureUser user(String role, String email, String password) {
        jdbc.update("""
                INSERT INTO users(email,password,name,role,session_epoch,order_count,total_spent)
                VALUES (?, ?, 'AX fixture', ?, 0, 0, 0)
                """, email, encoder.encode(password), role);
        Long id = jdbc.queryForObject("SELECT id FROM users WHERE email=?", Long.class, email);
        return new FixtureUser(id, email, tokens.createAccessToken(email, role));
    }

    void order(String key, LocalDate date, String time, String source) {
        jdbc.update("""
                INSERT INTO purchase_orders(order_key,purchased_at,age_band,record_source,created_at)
                VALUES (?, ?, '미상', ?, UTC_TIMESTAMP(6))
                """, key, date + " " + time, source);
    }

    void line(String key, int amount, int quantity, String status) {
        jdbc.update("""
                INSERT INTO purchase_lines(order_key,product_name,unit_price,quantity,line_discount,line_amount,line_status)
                VALUES (?, 'AX fixture', ?, ?, 0, ?, ?)
                """, key, amount / quantity, quantity, amount, status);
    }

    record FixtureUser(long id, String email, String bearer) {}
}
