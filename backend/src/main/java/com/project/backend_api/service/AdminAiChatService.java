package com.project.backend_api.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.project.backend_api.controller.AdminAiChatController.ChatMessage;
import com.project.backend_api.controller.AdminAiChatController.ChatResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class AdminAiChatService {
    private static final URI RESPONSES_URL = URI.create("https://api.openai.com/v1/responses");
    private static final int MAX_TOTAL_CHARS = 12000;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String model;

    public AdminAiChatService(
            ObjectMapper objectMapper,
            @Value("${OPENAI_API_KEY:}") String apiKey,
            @Value("${OPENAI_MODEL:gpt-6-luna}") String model
    ) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey;
        this.model = model;
    }

    public ChatResponse chat(List<ChatMessage> messages) {
        if (apiKey.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "서버에 OPENAI_API_KEY가 설정되지 않았습니다.");
        }
        int totalChars = 0;
        List<Map<String, String>> input = new ArrayList<>();
        for (ChatMessage message : messages) {
            totalChars += message.content().length();
            input.add(Map.of("role", message.role(), "content", message.content().trim()));
        }
        if (totalChars > MAX_TOTAL_CHARS || !"user".equals(messages.getLast().role())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "대화 내용이 너무 길거나 마지막 메시지가 사용자 질문이 아닙니다.");
        }

        Map<String, Object> payload = Map.of(
                "model", model,
                "instructions", "한국어로 간결하게 답하세요. 장애를 분석할 때는 추정과 확인된 사실을 구분하고, 직접 실행하지 않은 명령이나 검색하지 않은 문서를 확인했다고 주장하지 마세요.",
                "input", input,
                "store", false,
                "reasoning", Map.of("effort", "low"),
                "max_output_tokens", 700
        );
        try {
            String body = objectMapper.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder(RESPONSES_URL)
                    .timeout(Duration.ofSeconds(45))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw upstreamError(response.statusCode(), response.body());
            }
            JsonNode result = objectMapper.readTree(response.body());
            String answer = extractText(result);
            if (!"completed".equals(result.path("status").asText()) || answer.isBlank()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        "AI 응답이 완료되지 않았습니다. 다시 시도해 주세요.");
            }
            JsonNode usage = result.path("usage");
            return new ChatResponse(answer, model, result.path("id").asText(),
                    usage.path("input_tokens").asInt(), usage.path("output_tokens").asInt());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI 응답이 중단되었습니다.");
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "AI 서버에 연결하지 못했습니다.");
        }
    }

    static String extractText(JsonNode response) {
        List<String> text = new ArrayList<>();
        for (JsonNode item : response.path("output")) {
            if ("message".equals(item.path("type").asText())) {
                for (JsonNode content : item.path("content")) {
                    if ("output_text".equals(content.path("type").asText())) {
                        text.add(content.path("text").asText());
                    }
                }
            }
        }
        return String.join("\n", text);
    }

    private ResponseStatusException upstreamError(int status, String body) {
        String code = "";
        try {
            code = objectMapper.readTree(body).path("error").path("code").asText();
        } catch (IOException ignored) {
            // Do not return the upstream body: it may contain credentials or prompt content.
        }
        if (status == 401) {
            return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "OpenAI 키 인증에 실패했습니다. 서버 환경변수를 확인해 주세요.");
        }
        if (status == 429) {
            String message = "credit_balance_exhausted".equals(code)
                    ? "OpenAI API 크레딧이 부족합니다. 결제 잔액을 확인해 주세요."
                    : "OpenAI API 사용 한도에 도달했습니다. 잠시 후 다시 시도해 주세요.";
            return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, message);
        }
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "AI 요청을 처리하지 못했습니다. 서버 설정과 모델 접근 권한을 확인해 주세요.");
    }
}
