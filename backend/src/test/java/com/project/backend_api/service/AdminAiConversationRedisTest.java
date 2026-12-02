package com.project.backend_api.service;

import com.project.backend_api.controller.AdminAiChatController.ChatMessage;
import com.project.backend_api.controller.AdminAiChatController.ChatResponse;
import com.project.backend_api.controller.AdminAiChatController.ChatSource;
import com.project.backend_api.service.AdminAiKnowledgeService.CodeSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.GenericContainer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AdminAiConversationRedisTest {
    private static GenericContainer<?> container;
    private static String host;
    private static int port;
    private static LettuceConnectionFactory blue;
    private static LettuceConnectionFactory green;

    @BeforeAll
    static void connectIsolatedRedis() {
        String localPort = System.getenv("AI_TEST_REDIS_PORT");
        if (localPort == null) {
            container = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
            container.start();
            host = container.getHost();
            port = container.getMappedPort(6379);
        } else {
            // Opt-in for a dedicated loopback Redis on a host without Docker.
            host = "127.0.0.1";
            port = Integer.parseInt(localPort);
        }
        blue = factory(Duration.ofSeconds(2));
        green = factory(Duration.ofSeconds(2));
    }

    @AfterAll
    static void close() {
        if (blue != null) blue.destroy();
        if (green != null) green.destroy();
        if (container != null) container.stop();
    }

    @Test
    void separateClientsAndFreshInstanceRestoreHistoryAndAllResponseMetadata() {
        var first = store(blue);
        var second = store(green);
        first.clear(101);
        first.clear(102);
        first.remember(101, user("첫 질문"), input -> {
            assertThat(input).containsExactly(user("첫 질문"));
            return answer("첫 응답");
        });
        assertThat(second.history(101)).isEqualTo(first.history(101));
        assertThat(second.history(102).messages()).isEmpty();
        second.remember(102, user("다른 계정"), input -> answer("다른 응답"));
        second.remember(101, user("후속 질문"), input -> {
            assertThat(input).containsExactly(user("첫 질문"), assistant("첫 응답"), user("후속 질문"));
            return answer("후속 응답");
        });

        var replacement = factory(Duration.ofSeconds(2));
        try {
            var history = store(replacement).history(101);
            assertThat(history.messages()).containsExactly(
                    user("첫 질문"), assistant("첫 응답"), user("후속 질문"), assistant("후속 응답"));
            assertThat(history.lastCall()).isEqualTo(answer("후속 응답"));
        } finally {
            replacement.destroy();
        }
        first.clear(101);
        assertThat(second.history(101).lastCall()).isNull();
        assertThat(second.history(102).messages()).containsExactly(user("다른 계정"), assistant("다른 응답"));
    }

    @Test
    void retainsNewestTwentyCompleteTurns() {
        var first = store(blue);
        first.clear(201);
        for (int i = 0; i < 25; i++) {
            int number = i;
            first.remember(201, user("question " + number), input -> answer("answer " + number));
        }

        var history = store(green).history(201);
        assertThat(history.messages()).hasSize(40);
        for (int i = 0; i < 20; i++) {
            assertThat(history.messages().subList(i * 2, i * 2 + 2))
                    .containsExactly(user("question " + (i + 5)), assistant("answer " + (i + 5)));
        }
        assertThat(history.lastCall()).isEqualTo(answer("answer 24"));
    }

    @Test
    void rejectsOverlappingRequestBeforeCallingModelThenAllowsRetryWithUpdatedContext() throws Exception {
        var first = store(blue);
        var second = store(green);
        first.clear(301);
        var entered = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var running = pool.submit(() -> first.remember(301, user("first"), input -> {
                entered.countDown();
                awaitLatch(finish);
                return answer("first answer");
            }));
            try {
                awaitLatch(entered);
                var conflict = assertThrows(ResponseStatusException.class,
                        () -> second.remember(301, user("overlap"), input -> { throw new AssertionError("second model call"); }));
                assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                assertThat(second.history(301).messages()).isEmpty();
            } finally {
                finish.countDown();
            }
            running.get(5, TimeUnit.SECONDS);
        }

        second.remember(301, user("retry"), input -> {
            assertThat(input).containsExactly(user("first"), assistant("first answer"), user("retry"));
            return answer("retry answer");
        });
        assertThat(first.history(301).messages())
                .containsExactly(user("first"), assistant("first answer"), user("retry"), assistant("retry answer"));
    }

    @Test
    void clearInvalidatesPendingResponseAndStaleReleaseCannotDeleteNewOwnersLease() {
        var first = store(blue);
        var second = store(green);
        first.clear(401);
        first.remember(401, user("old history"), input -> answer("old history response"));
        var oldEntered = new CountDownLatch(1);
        var newEntered = new CountDownLatch(1);
        var finishOld = new CountDownLatch(1);
        var finishNew = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var old = pool.submit(() -> assertThrows(ResponseStatusException.class,
                    () -> first.remember(401, user("old request"), input -> {
                        oldEntered.countDown();
                        awaitLatch(finishOld);
                        return answer("must be discarded");
                    })));
            try {
                awaitLatch(oldEntered);
                second.clear(401);
                assertThat(first.history(401).messages()).isEmpty();
                var fresh = pool.submit(() -> second.remember(401, user("new request"), input -> {
                    assertThat(input).containsExactly(user("new request"));
                    newEntered.countDown();
                    awaitLatch(finishNew);
                    return answer("new answer");
                }));
                awaitLatch(newEntered);
                finishOld.countDown();
                assertThat(old.get(5, TimeUnit.SECONDS).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                assertThat(first.history(401).messages()).isEmpty();
                finishNew.countDown();
                fresh.get(5, TimeUnit.SECONDS);
            } catch (Exception failure) {
                throw new AssertionError("concurrent calls did not finish", failure);
            } finally {
                finishOld.countDown();
                finishNew.countDown();
            }
        }
        assertThat(first.history(401).messages()).containsExactly(user("new request"), assistant("new answer"));
    }

    @Test
    void expiredLeaseRejectsLateWriteAndAllowsNewTurnAfterOwnerDisappears() {
        var first = new AdminAiConversationStore(template(blue), "1m", "200ms");
        var second = store(green);
        first.clear(501);
        var expired = assertThrows(ResponseStatusException.class, () -> first.remember(501, user("slow"), input -> {
            await().atMost(Duration.ofSeconds(3)).until(() -> !template(green).hasKey("ai:conversation:v1:{501}:lease"));
            second.remember(501, user("new owner"), next -> answer("new value"));
            return answer("expired");
        }));
        assertThat(expired.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(first.history(501).messages()).containsExactly(user("new owner"), assistant("new value"));
    }

    @Test
    void successfulWritesRenewTtlAndReadsOrFailedCallsDoNot() {
        var client = template(blue);
        var first = new AdminAiConversationStore(client, "2s", "120s");
        var second = store(green);
        first.clear(601);
        String key = "ai:conversation:v1:{601}:snapshot";
        first.remember(601, user("first"), input -> answer("answer 1"));
        await().atMost(Duration.ofSeconds(3)).until(() -> client.getExpire(key, TimeUnit.MILLISECONDS) < 1_200);

        long beforeRead = client.getExpire(key, TimeUnit.MILLISECONDS);
        assertThat(second.history(601).lastCall()).isEqualTo(answer("answer 1"));
        assertThrows(IllegalStateException.class, () -> first.remember(601, user("failure"), input -> {
            throw new IllegalStateException("model failed");
        }));
        assertThat(client.getExpire(key, TimeUnit.MILLISECONDS)).isLessThanOrEqualTo(beforeRead);
        assertThat(client.hasKey("ai:conversation:v1:{601}:lease")).isFalse();

        first.remember(601, user("second"), input -> answer("answer 2"));
        assertThat(client.getExpire(key, TimeUnit.MILLISECONDS)).isBetween(1_300L, 2_000L);
        await().atMost(Duration.ofSeconds(4)).until(() -> second.history(601).messages().isEmpty());
        assertThat(second.history(601).lastCall()).isNull();
    }

    @Test
    void snapshotExpiringWhileModelIsRunningCannotRestoreOldHistory() {
        var first = new AdminAiConversationStore(template(blue), "1s", "120s");
        var second = store(green);
        first.clear(701);
        first.remember(701, user("expiring"), input -> answer("expiring answer"));
        var expired = assertThrows(ResponseStatusException.class, () -> first.remember(701, user("follow-up"), input -> {
            assertThat(input).containsExactly(user("expiring"), assistant("expiring answer"), user("follow-up"));
            await().atMost(Duration.ofSeconds(3)).until(() -> second.history(701).messages().isEmpty());
            return answer("late response");
        }));
        assertThat(expired.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(second.history(701).messages()).isEmpty();
        assertThat(second.history(701).lastCall()).isNull();
    }

    @Test
    void commandTimeoutReturnsUnavailableAndConnectionRecoversWithoutFallback() {
        var connection = factory(Duration.ofMillis(200));
        try {
            var first = store(connection);
            first.clear(801);
            first.remember(801, user("persisted"), input -> answer("persisted answer"));
            try (var control = green.getConnection()) {
                control.execute("CLIENT", "PAUSE".getBytes(StandardCharsets.UTF_8),
                        "1200".getBytes(StandardCharsets.UTF_8), "ALL".getBytes(StandardCharsets.UTF_8));
            }
            var unavailable = assertThrows(ResponseStatusException.class, () -> first.history(801));
            assertThat(unavailable.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            var rejected = assertThrows(ResponseStatusException.class, () -> first.remember(
                    801, user("during failure"), input -> { throw new AssertionError("model called"); }));
            assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);

            await().atMost(Duration.ofSeconds(4)).ignoreException(ResponseStatusException.class)
                    .untilAsserted(() -> assertThat(first.history(801).messages())
                            .containsExactly(user("persisted"), assistant("persisted answer")));
            // A command sent before a timeout can still execute on Redis, including BEGIN.
            // Clear that uncertain lease on this fixture account and verify that writes work after recovery.
            first.clear(801);
            first.remember(801, user("after recovery"), input -> answer("ok"));
            assertThat(store(green).history(801).lastCall()).isEqualTo(answer("ok"));
        } finally {
            connection.destroy();
        }
    }

    private static LettuceConnectionFactory factory(Duration timeout) {
        var options = LettuceClientConfiguration.builder().commandTimeout(timeout).build();
        var factory = new LettuceConnectionFactory(new RedisStandaloneConfiguration(host, port), options);
        factory.afterPropertiesSet();
        return factory;
    }

    private static StringRedisTemplate template(LettuceConnectionFactory connection) {
        return new StringRedisTemplate(connection);
    }

    private static AdminAiConversationStore store(LettuceConnectionFactory connection) {
        return new AdminAiConversationStore(template(connection), "7d", "120s");
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    private static ChatMessage user(String message) {
        return new ChatMessage("user", message);
    }

    private static ChatMessage assistant(String message) {
        return new ChatMessage("assistant", message);
    }

    private static ChatResponse answer(String message) {
        return new ChatResponse(message, "verify-model", "response-id", 15, 6,
                List.of(new ChatSource(12, "TECH fixture", "/community/12")),
                List.of(new CodeSource("README.md", "https://github.com/example/test/blob/main/README.md")));
    }
}
