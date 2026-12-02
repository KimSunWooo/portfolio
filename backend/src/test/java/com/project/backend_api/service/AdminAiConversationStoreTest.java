package com.project.backend_api.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project.backend_api.controller.AdminAiChatController.ChatMessage;
import com.project.backend_api.controller.AdminAiChatController.ChatResponse;
import com.project.backend_api.controller.AdminAiChatController.ChatSource;
import com.project.backend_api.service.AdminAiConversationStore.Snapshot;
import com.project.backend_api.service.AdminAiKnowledgeService.CodeSource;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminAiConversationStoreTest {
    private static final String SNAPSHOT_KEY = "ai:conversation:v1:{41}:snapshot";
    private static final String LEASE_KEY = "ai:conversation:v1:{41}:lease";
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final AdminAiConversationStore store = new AdminAiConversationStore(redis, "7d", "120s");

    @Test
    void selectsNewestCompletePairsInOrderWithinMessageLimit() {
        List<ChatMessage> history = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            history.add(user("question " + i));
            history.add(assistant("answer " + i));
        }
        var question = user("follow-up");
        var input = AdminAiConversationStore.context(new Snapshot(history, null), question);

        assertThat(input.subList(0, 8)).containsExactlyElementsOf(history.subList(4, 12));
        assertThat(input).hasSize(9).last().isEqualTo(question);
    }

    @Test
    void preservesOrderAddsCurrentQuestionAndStopsAtCharacterLimit() {
        var earlier = user("x".repeat(2_001));
        var earlierAnswer = assistant("y".repeat(2_000));
        var latest = user("a".repeat(4_000));
        var latestAnswer = assistant("b".repeat(4_000));
        var question = user("c".repeat(4_000));
        var input = AdminAiConversationStore.context(
                new Snapshot(List.of(earlier, earlierAnswer, latest, latestAnswer), null), question);

        assertThat(input).containsExactly(latest, latestAnswer, question);
        assertThat(input.stream().mapToInt(message -> message.content().length()).sum()).isEqualTo(12_000);
    }

    @Test
    @SuppressWarnings("unchecked")
    void serializesOnlyRedactedTypedDataAndSetsTtlOnCommit() throws Exception {
        List<String> keys = List.of(SNAPSHOT_KEY, LEASE_KEY);
        when(redis.execute(any(RedisScript.class), eq(keys), anyString(), eq("120000"))).thenReturn("");
        when(redis.execute(any(RedisScript.class), eq(keys), anyString(), anyString(), eq("604800000"), eq("0")))
                .thenAnswer(call -> {
                    String payload = call.getArgument(3, String.class);
                    assertThat(payload).doesNotContain("my-password", "sk-examplekey123", "eyJhbGci.example.signature",
                            "900101-1234567", "@class", "java.util");
                    Snapshot parsed = new ObjectMapper().readValue(payload, Snapshot.class);
                    assertThat(parsed.messages()).containsExactly(
                            user("비밀번호=[REDACTED]"), assistant("[REDACTED_JWT] [REDACTED_KEY]"));
                    assertThat(parsed.lastCall().sources()).containsExactly(new ChatSource(17, "[REDACTED_ID]", "/community/17"));
                    assertThat(parsed.lastCall().codeSources()).containsExactly(new CodeSource("README.md", "https://example.test/README.md"));
                    return 1L;
                });
        var answer = store.remember(41L, user("비밀번호=my-password"), input ->
                new ChatResponse("eyJhbGci.example.signature sk-examplekey123", "test-model", "response-1", 3, 5,
                        List.of(new ChatSource(17, "900101-1234567", "/community/17")),
                        List.of(new CodeSource("README.md", "https://example.test/README.md"))));
        assertThat(answer.responseId()).isEqualTo("response-1");
        assertThat(answer.inputTokens()).isEqualTo(3);
        assertThat(answer.outputTokens()).isEqualTo(5);
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisFailuresReturnSafeServiceUnavailableAndNeverCallModel() {
        when(redis.execute(any(RedisScript.class), eq(List.of(SNAPSHOT_KEY, LEASE_KEY)), anyString(), anyString()))
                .thenThrow(new RedisConnectionFailureException("internal redis address with secret"));
        when(redis.delete(List.of(SNAPSHOT_KEY, LEASE_KEY))).thenThrow(new RedisConnectionFailureException("secret"));
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(SNAPSHOT_KEY)).thenThrow(new RedisConnectionFailureException("secret"));

        for (Runnable operation : List.<Runnable>of(
                () -> store.remember(41L, user("question"), input -> { throw new AssertionError("model called"); }),
                () -> store.history(41L), () -> store.clear(41L))) {
            var error = assertThrows(ResponseStatusException.class, operation::run);
            assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(error.getMessage()).doesNotContain("secret", "address");
            assertThat(error.getCause()).isNull();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void corruptStoredJsonIsReportedAsUnavailable() {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(SNAPSHOT_KEY)).thenReturn("{ invalid");

        var error = assertThrows(ResponseStatusException.class, () -> store.history(41L));
        assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void validatesPositiveRetentionAndLease() {
        assertThatThrownBy(() -> new AdminAiConversationStore(redis, "0s", "120s"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ttl");
        assertThatThrownBy(() -> new AdminAiConversationStore(redis, "7d", "-1s"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("lease");
    }

    private static ChatMessage user(String content) {
        return new ChatMessage("user", content);
    }

    private static ChatMessage assistant(String content) {
        return new ChatMessage("assistant", content);
    }
}
