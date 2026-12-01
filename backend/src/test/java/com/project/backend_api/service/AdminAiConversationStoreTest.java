package com.project.backend_api.service;

import com.project.backend_api.controller.AdminAiChatController.ChatMessage;
import com.project.backend_api.controller.AdminAiChatController.ChatResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminAiConversationStoreTest {
    @Test
    void isolatesAccountsAndClearsOnlyTheSelectedConversation() {
        var store = new AdminAiConversationStore();
        var answer = new ChatResponse("답변", "test", "id", 1, 2, List.of(), List.of());
        store.conversation("a@example.com").append(new ChatMessage("user", "주민번호 900101-1234567"), answer);

        assertEquals(2, store.conversation("a@example.com").snapshot().messages().size());
        assertEquals("주민번호 [REDACTED_ID]", store.conversation("a@example.com").snapshot().messages().getFirst().content());
        assertTrue(store.history("b@example.com").messages().isEmpty());
        store.clear("a@example.com");
        assertTrue(store.history("a@example.com").messages().isEmpty());
    }
}
