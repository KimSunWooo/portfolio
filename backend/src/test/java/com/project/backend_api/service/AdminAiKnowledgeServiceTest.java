package com.project.backend_api.service;

import org.junit.jupiter.api.Test;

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
}
