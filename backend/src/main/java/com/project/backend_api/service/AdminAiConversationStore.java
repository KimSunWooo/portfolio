package com.project.backend_api.service;

import com.project.backend_api.controller.AdminAiChatController.ChatMessage;
import com.project.backend_api.controller.AdminAiChatController.ChatResponse;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** Per-account, per-server conversation. Nothing is persisted or shared across server restarts. */
@Component
public class AdminAiConversationStore {
    private static final int MAX_MESSAGES = 40;
    private final ConcurrentHashMap<String, Conversation> conversations = new ConcurrentHashMap<>();

    public Conversation conversation(String account) {
        return conversations.computeIfAbsent(account, ignored -> new Conversation());
    }

    public Snapshot history(String account) {
        Conversation conversation = conversations.get(account);
        return conversation == null ? new Snapshot(List.of(), null) : conversation.snapshot();
    }

    public void clear(String account) {
        conversations.remove(account);
    }

    public static final class Conversation {
        private final List<ChatMessage> messages = new ArrayList<>();
        private ChatResponse lastCall;

        public synchronized Snapshot snapshot() {
            return new Snapshot(List.copyOf(messages), lastCall);
        }

        public synchronized List<ChatMessage> context(ChatMessage question) {
            List<ChatMessage> input = new ArrayList<>();
            int remaining = 12000 - question.content().length();
            for (int i = messages.size() - 1; i >= 0 && input.size() < 9; i--) {
                ChatMessage previous = messages.get(i);
                if (previous.content().length() > remaining) break;
                input.add(0, previous);
                remaining -= previous.content().length();
            }
            input.add(question);
            return input;
        }

        public synchronized void append(ChatMessage question, ChatResponse response) {
            messages.add(new ChatMessage("user", AiInputRedactor.redact(question.content())));
            messages.add(new ChatMessage("assistant", response.answer()));
            if (messages.size() > MAX_MESSAGES) messages.subList(0, messages.size() - MAX_MESSAGES).clear();
            lastCall = response;
        }
    }

    public record Snapshot(List<ChatMessage> messages, ChatResponse lastCall) { }
}
