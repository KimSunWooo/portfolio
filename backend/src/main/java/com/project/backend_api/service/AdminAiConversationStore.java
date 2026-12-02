package com.project.backend_api.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.project.backend_api.controller.AdminAiChatController.ChatMessage;
import com.project.backend_api.controller.AdminAiChatController.ChatResponse;
import com.project.backend_api.controller.AdminAiChatController.ChatSource;
import com.project.backend_api.service.AdminAiKnowledgeService.CodeSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

@Component
public class AdminAiConversationStore {
    private static final Logger log = LoggerFactory.getLogger(AdminAiConversationStore.class);
    private static final int MAX_MESSAGES = 40;
    private static final int MAX_CONTEXT_MESSAGES = 10;
    private static final Snapshot EMPTY = new Snapshot(List.of(), null);

    // Read the snapshot only after claiming the lease, in the same Redis operation.
    private static final RedisScript<String> BEGIN = RedisScript.of("""
            if not redis.call('SET', KEYS[2], ARGV[1], 'NX', 'PX', ARGV[2]) then
              return nil
            end
            return redis.call('GET', KEYS[1]) or ''
            """, String.class);
    private static final RedisScript<Long> SAVE = RedisScript.of("""
            if redis.call('GET', KEYS[2]) ~= ARGV[1] then return 0 end
            if ARGV[4] == '1' and redis.call('EXISTS', KEYS[1]) == 0 then return 0 end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            redis.call('DEL', KEYS[2])
            return 1
            """, Long.class);
    private static final RedisScript<Long> RELEASE = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            return redis.call('DEL', KEYS[1])
            """, Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper json = new ObjectMapper();
    private final String retentionMillis;
    private final String leaseMillis;

    public AdminAiConversationStore(
            StringRedisTemplate redis,
            @Value("${app.ai.conversation.ttl}") String retention,
            @Value("${app.ai.conversation.lease}") String lease
    ) {
        this.redis = redis;
        this.retentionMillis = positiveMillis(retention, "ttl");
        this.leaseMillis = positiveMillis(lease, "lease");
    }

    public Snapshot history(long accountId) {
        String value = redisCall(() -> redis.opsForValue().get(keys(accountId).getFirst()));
        return value == null ? EMPTY : decode(value);
    }

    public void clear(long accountId) {
        // Single DEL invalidates any in-flight owner and clears the history atomically.
        redisCall(() -> redis.delete(keys(accountId)));
    }

    public ChatResponse remember(long accountId, ChatMessage question, Function<List<ChatMessage>, ChatResponse> reply) {
        List<String> keys = keys(accountId);
        String owner = UUID.randomUUID().toString();
        String previous = redisCall(() -> redis.execute(BEGIN, keys, owner, leaseMillis));
        if (previous == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "이 계정의 이전 AI 요청이 처리 중입니다. 완료된 후 다시 보내 주세요.");
        }

        try {
            Snapshot snapshot = previous.isEmpty() ? EMPTY : decode(previous);
            ChatResponse response = redact(reply.apply(context(snapshot, question)));
            List<ChatMessage> messages = new ArrayList<>(snapshot.messages());
            messages.add(new ChatMessage("user", AiInputRedactor.redact(question.content())));
            messages.add(new ChatMessage("assistant", response.answer()));
            int first = Math.max(0, messages.size() - MAX_MESSAGES);
            String value = encode(new Snapshot(List.copyOf(messages.subList(first, messages.size())), response));
            Long saved = redisCall(() -> redis.execute(SAVE, keys, owner, value, retentionMillis,
                    previous.isEmpty() ? "0" : "1"));
            if (!Long.valueOf(1).equals(saved)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "대화가 초기화되었거나 보관 시간이 지났습니다. 기록을 다시 불러온 뒤 질문을 보내 주세요.");
            }
            return response;
        } catch (RuntimeException failure) {
            try {
                redis.execute(RELEASE, List.of(keys.getLast()), owner);
            } catch (DataAccessException releaseFailure) {
                // The lease has its own TTL. Preserve the original failure.
                log.warn("AI conversation lease release failed ({})", releaseFailure.getClass().getSimpleName());
            }
            throw failure;
        }
    }

    static List<ChatMessage> context(Snapshot snapshot, ChatMessage question) {
        List<ChatMessage> messages = snapshot.messages();
        int remaining = AdminAiChatService.MAX_TOTAL_CHARS - question.content().length();
        int first = messages.size();
        while (first >= 2 && messages.size() - first + 2 < MAX_CONTEXT_MESSAGES) {
            int turnLength = messages.get(first - 2).content().length() + messages.get(first - 1).content().length();
            if (turnLength > remaining) break;
            remaining -= turnLength;
            first -= 2;
        }
        List<ChatMessage> result = new ArrayList<>(messages.subList(first, messages.size()));
        result.add(question);
        return result;
    }

    private static List<String> keys(long accountId) {
        String prefix = "ai:conversation:v1:{" + accountId + "}:";
        return List.of(prefix + "snapshot", prefix + "lease");
    }

    private static String positiveMillis(String configured, String property) {
        Duration duration = DurationStyle.detectAndParse(configured);
        if (duration.toMillis() <= 0) {
            throw new IllegalArgumentException("app.ai.conversation." + property + " must be at least 1ms");
        }
        return Long.toString(duration.toMillis());
    }

    private Snapshot decode(String value) {
        try {
            return json.readValue(value, Snapshot.class);
        } catch (JsonProcessingException failure) {
            throw unavailable(failure);
        }
    }

    private String encode(Snapshot snapshot) {
        try {
            return json.writeValueAsString(snapshot);
        } catch (JsonProcessingException failure) {
            throw unavailable(failure);
        }
    }

    private static <T> T redisCall(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (DataAccessException failure) {
            throw unavailable(failure);
        }
    }

    private static ResponseStatusException unavailable(Exception failure) {
        log.warn("AI conversation storage operation failed ({})", failure.getClass().getSimpleName());
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "대화 저장소에 일시적으로 접근할 수 없습니다. 잠시 후 기록을 확인해 주세요.");
    }

    private static ChatResponse redact(ChatResponse response) {
        return new ChatResponse(AiInputRedactor.redact(response.answer()), AiInputRedactor.redact(response.model()),
                AiInputRedactor.redact(response.responseId()), response.inputTokens(), response.outputTokens(),
                response.sources().stream().map(source -> new ChatSource(source.id(),
                        AiInputRedactor.redact(source.title()), AiInputRedactor.redact(source.url()))).toList(),
                response.codeSources().stream().map(source -> new CodeSource(
                        AiInputRedactor.redact(source.path()), AiInputRedactor.redact(source.url()))).toList());
    }

    public record Snapshot(List<ChatMessage> messages, ChatResponse lastCall) { }
}
