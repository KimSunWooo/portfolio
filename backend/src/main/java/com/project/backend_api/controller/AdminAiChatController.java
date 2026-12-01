package com.project.backend_api.controller;

import com.project.backend_api.service.AdminAiChatService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin/ai-chat")
public class AdminAiChatController {
    private final AdminAiChatService chatService;

    public AdminAiChatController(AdminAiChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping
    public ChatResponse chat(@Valid @RequestBody ChatRequest request) {
        return chatService.chat(request.messages());
    }

    public record ChatRequest(@NotEmpty @Size(max = 10) List<@Valid ChatMessage> messages) {
    }

    public record ChatMessage(
            @NotNull @Pattern(regexp = "user|assistant") String role,
            @NotBlank @Size(max = 4000) String content
    ) {
    }

    public record ChatResponse(String answer, String model, String responseId, int inputTokens, int outputTokens,
                               List<ChatSource> sources) {
    }

    public record ChatSource(Integer id, String title, String url) {
    }
}
