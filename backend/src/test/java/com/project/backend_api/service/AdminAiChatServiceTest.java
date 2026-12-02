package com.project.backend_api.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project.backend_api.controller.AdminAiChatController.ChatMessage;
import com.project.backend_api.service.TechPostSearchService.Reference;
import com.project.backend_api.service.AdminAiKnowledgeService.PurchaseSummary;
import com.project.backend_api.service.AdminAiKnowledgeService.PurchaseTotals;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.LocalDate;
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
    @Test
    void purchaseAnswerUsesServerDatesAndTotalsWhenModelConflicts() {
        var summary = new PurchaseSummary(LocalDate.parse("2026-11-03"), LocalDate.parse("2026-12-02"),
                List.of(new PurchaseTotals("DEMO", 2, 3, BigDecimal.valueOf(12000))));
        for (String wrongPeriod : List.of("2026-11-01 ~ 2026-11-30", "11월 1일부터 11월 30일까지",
                "2026. 11. 01. – 2026. 11. 30.")) {
            String answer = AdminAiChatService.formatPurchaseAnswer("최근 30일 구매 집계", summary, wrongPeriod);
            assertTrue(answer.contains("2026-11-03 ~ 2026-12-02 (Asia/Seoul)"), answer);
            assertTrue(answer.contains("DEMO / 주문 수: 2"), answer);
            assertFalse(answer.contains(wrongPeriod), answer);
        }
        String answer = AdminAiChatService.formatPurchaseAnswer("최근 30일 구매 집계", summary,
                "기간은 [PURCHASE_PERIOD_30D]입니다. 주문 수는 2건입니다.");
        assertTrue(answer.contains("주문 수는 2건입니다."));
        assertFalse(answer.contains("[PURCHASE_PERIOD_30D]"));
    }

    @Test
    void techContextPrefersAppliedSectionOverLongIncidentDescription() {
        String content = "### 문제 발생\n" + "문제와 원인 설명 ".repeat(230) + """

                ### 해결방법 도출
                전역 인증 스토어 전면 변경을 검토했다.
                ### 적용 내용
                guestCart 키를 통일한다.
                API 호출 전에 isAccessTokenValid 또는 silentRefresh 성공을 확인한다.
                ### 검증 결과
                과거 검증 결과다.
                """;
        var reference = new Reference(7, "장바구니 403", "RESOLVED", "JWT", "403", "삭제 실패", content);
        String context = AdminAiChatService.referenceContext(List.of(reference));
        assertTrue(context.contains("[TECH:7]"));
        assertTrue(context.contains("guestCart"));
        assertTrue(context.contains("silentRefresh"));
        assertFalse(context.contains("전역 인증 스토어 전면 변경을 검토했다."));
        assertFalse(context.contains("과거 검증 결과다."));
    }
}
