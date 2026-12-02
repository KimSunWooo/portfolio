package com.project.backend_api.controller;

import com.project.backend_api.domain.user.UserRole;
import com.project.backend_api.repository.UserRepository;
import com.project.backend_api.service.AdminAiChatService;
import com.project.backend_api.service.AdminAiConversationStore;
import com.project.backend_api.service.AdminAiKnowledgeService.CodeSource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/admin/ai-chat")
public class AdminAiChatController {
    private final AdminAiChatService chatService;
    private final AdminAiConversationStore conversations;
    private final UserRepository users;

    public AdminAiChatController(
            AdminAiChatService chatService, AdminAiConversationStore conversations, UserRepository users
    ) {
        this.chatService = chatService;
        this.conversations = conversations;
        this.users = users;
    }

    @PostMapping
    public ChatResponse chat(@Valid @RequestBody ChatRequest request, Principal principal) {
        if (!request.remember()) return chatService.chat(request.messages());
        if (request.messages().size() != 1 || !"user".equals(request.messages().getFirst().role())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "저장 대화에는 한 개의 사용자 질문만 보내 주세요.");
        }
        return conversations.remember(accountId(principal), request.messages().getFirst(), chatService::chat);
    }

    @GetMapping
    public AdminAiConversationStore.Snapshot history(Principal principal) {
        return conversations.history(accountId(principal));
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(Principal principal) {
        conversations.clear(accountId(principal));
    }

    private long accountId(Principal principal) {
        return users.findIdByEmailAndRole(principal.getName(), UserRole.ROLE_ADMIN)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자 계정을 확인할 수 없습니다."));
    }

    public record ChatRequest(@NotEmpty @Size(max = 10) List<@NotNull @Valid ChatMessage> messages, boolean remember) {
    }

    public record ChatMessage(
            @NotNull @Pattern(regexp = "user|assistant") String role,
            @NotBlank @Size(max = 4000) String content
    ) {
    }

    public record ChatResponse(String answer, String model, String responseId, int inputTokens, int outputTokens,
                               List<ChatSource> sources, List<CodeSource> codeSources) {
    }

    public record ChatSource(Integer id, String title, String url) {
    }
}
