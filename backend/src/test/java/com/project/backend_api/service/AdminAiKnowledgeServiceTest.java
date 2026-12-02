package com.project.backend_api.service;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminAiKnowledgeServiceTest {
    @Test
    void limitsSourceRetrievalToPublicDocumentationAndApplicationCode() {
        assertTrue(AdminAiKnowledgeService.allowed("README.md"));
        assertTrue(AdminAiKnowledgeService.allowed("backend/src/main/java/com/project/backend_api/order/DemoOrderService.java"));
        assertFalse(AdminAiKnowledgeService.allowed(".env"));
        assertFalse(AdminAiKnowledgeService.allowed("backend/src/test/java/PasswordTest.java"));
        assertFalse(AdminAiKnowledgeService.allowed("docs/private-credentials.md"));
    }

    @Test
    void returnsAnExcerptAndSourceLineForARelevantIdentifier() {
        String content = "irrelevant line\n".repeat(300)
                + "void rebuildLastYear() {\npassword=\"private words\";\nreturn;\n}";

        var excerpt = AdminAiKnowledgeService.codeExcerpt(content, List.of("rebuildlastyear"));

        assertEquals(301, excerpt.firstLine());
        assertTrue(excerpt.text().contains("301: void rebuildLastYear()"));
        assertFalse(excerpt.text().contains("private words"));
    }
    @Test
    void identifiesDemoOrderCancellationAndAnchorsToTheActualAtomicClaim() throws Exception {
        assertTrue(AdminAiKnowledgeService.isDemoOrderCancellation(
                "현재 프로젝트에서 데모 주문 동시 취소 시 재고 중복 복구를 막는 실제 구현을 코드 파일 경로와 함께 설명해줘."));
        assertFalse(AdminAiKnowledgeService.isDemoOrderCancellation("Kafka 상품 조회 이벤트는 어떻게 처리하나요?"));

        var code = Files.readString(Path.of("src/main/java/com/project/backend_api/order/DemoOrderService.java"));
        var excerpt = AdminAiKnowledgeService.demoCancelExcerpt(code);
        assertTrue(code.lines().skip(excerpt.firstLine() - 1L).findFirst().orElseThrow().contains("stock_restored = 0"));
        assertTrue(excerpt.text().contains("restoreStock(productId, colorId, quantity)"));
    }

}
