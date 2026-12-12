package com.project.backend_api.ax;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class AxIntakeMigrationTest {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4");

    @Test
    void upgradesAnAppliedV12WithoutChangingItsChecksumOrExistingGoal() {
        var source = new DriverManagerDataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        Flyway.configure().dataSource(source).baselineOnMigrate(true).baselineVersion("0")
                .target("12").load().migrate();
        var jdbc = new JdbcTemplate(source);
        Integer v12 = jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='12'", Integer.class);
        assertNotNull(v12);
        String existing = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO ax_goal(id,owner_id,policy_epoch,template,from_day,to_day,source,created_at,deadline_at)
                VALUES (?,123,0,'SALES_REPORT_V1','2026-01-01','2026-01-01','DEMO',
                        UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)+INTERVAL 90 SECOND)
                """, existing);

        var upgraded = Flyway.configure().dataSource(source).target("13").load();
        assertEquals(1, upgraded.migrate().migrationsExecuted);
        assertEquals("13", upgraded.info().current().getVersion().getVersion());
        upgraded.validate();
        assertEquals(v12, jdbc.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='12'", Integer.class));
        assertEquals(existing, jdbc.queryForObject("SELECT id FROM ax_goal WHERE owner_id=123", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM ax_intake", Integer.class));
    }
}
