package com.project.backend_api.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project.backend_api.controller.AdminAiChatController.ChatMessage;
import com.project.backend_api.service.TechPostSearchService.Reference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

class AdminAiChatServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void readsVisibleAnswerAfterReasoningItemWithoutLeakingEncryptedContent() throws Exception {
        String response = """
                {
                  "output": [
                    {"type": "reasoning", "content": [], "encrypted_content": "private-reasoning"},
                    {"type": "message", "content": [
                      {"type": "output_text", "text": "API connection succeeded."}
                    ]}
                  ]
                }
                """;

        assertEquals("API connection succeeded.",
                AdminAiChatService.extractText(mapper.readTree(response)));
    }

    @Test
    void returnsLinksOnlyForActuallyRetrievedAndCitedPosts() {
        Reference retrieved = new Reference(17, "장바구니 403", "RESOLVED", "Spring Boot", "403", "로그인 후", "수정");

        var sources = AdminAiChatService.citedSources(List.of(retrieved),
                "관련 기록 [TECH:17]을 확인하세요. [TECH:999]도 참고하세요.");

        assertEquals(1, sources.size());
        assertEquals("/community/17", sources.getFirst().url());
    }

    @Test
    void masksTokensAndCookiesBeforeSendingTextToModel() {
        String raw = "Cookie: refreshToken=eyJhbGci.eyJzdWI.signature\nOPENAI_API_KEY=sk-proj-example123\n주민번호 900101-1234567\n비밀번호: secret123";
        String redacted = AiInputRedactor.redact(raw);

        assertFalse(redacted.contains("eyJhbGci"));
        assertFalse(redacted.contains("sk-proj-example123"));
        assertFalse(redacted.contains("900101-1234567"));
        assertFalse(redacted.contains("secret123"));
        assertTrue(redacted.contains("[REDACTED]"));
    }

    @Test
    void blocksCredentialLiteralsBeforeRetrievingDataOrCallingTheModel() {
        var chat = new AdminAiChatService("", "test", null, null, null);
        for (String message : List.of(
                "{\"password\": \"multiple secret words\"}",
                "주민등록번호 900101-1234567",
                "token=opaque-example",
                "Authorization: Bearer opaque-example",
                "github_pat_example")) {
            var failure = assertThrows(ResponseStatusException.class,
                    () -> chat.chat(List.of(new ChatMessage("user", message))));
            assertEquals(HttpStatus.BAD_REQUEST, failure.getStatusCode());
        }
        assertEquals("토큰 만료 오류는 어떻게 확인하나요?", AiInputRedactor.redact("토큰 만료 오류는 어떻게 확인하나요?"));
    }
}
