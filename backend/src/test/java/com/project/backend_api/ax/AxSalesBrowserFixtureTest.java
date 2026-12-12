package com.project.backend_api.ax;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.ax.enabled=true")
@EnabledIfEnvironmentVariable(named = "AX_M1_BROWSER_FIXTURE_DIR", matches = ".+")
class AxSalesBrowserFixtureTest extends AxTestFixture {

    @Test
    void servesLoopbackFixtureUntilBrowserFinishes() throws Exception {
        Path dir = Path.of(System.getenv("AX_M1_BROWSER_FIXTURE_DIR"));
        Files.createDirectories(dir);
        String email = "ax-browser@example.invalid";
        // This public test identity exists exclusively inside the ephemeral Testcontainers schema.
        user("ROLE_ADMIN", email, "ax-browser-fixture-only");
        LocalDate day = LocalDate.now(AxSalesWorkflow.SEOUL).minusDays(1);
        order("ax-browser-order", day, "09:00:00", "DEMO");
        line("ax-browser-order", 42_500, 2, "PAID");
        Files.writeString(dir.resolve("fixture.json"), mapper.writeValueAsString(Map.of(
                "baseUrl", baseUrl(), "email", email, "day", day.toString())));
        Path success = dir.resolve("browser-pass");
        Instant timeout = Instant.now().plus(Duration.ofMinutes(8));
        while (!Files.exists(success) && Instant.now().isBefore(timeout)) {
            if (Files.exists(dir.resolve("browser-fail"))) {
                break;
            }
            Thread.sleep(500);
        }
        assertTrue(Files.exists(success), "The browser did not report success");
    }
}
