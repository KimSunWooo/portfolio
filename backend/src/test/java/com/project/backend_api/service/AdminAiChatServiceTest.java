package com.project.backend_api.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
