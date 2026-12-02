package com.project.backend_api.purchase;

import com.project.backend_api.controller.AdminAiChatController;
import com.project.backend_api.controller.AdminAiChatController.ChatMessage;
import com.project.backend_api.controller.AdminAiChatController.ChatResponse;
import com.project.backend_api.domain.user.UserRole;
import com.project.backend_api.repository.UserRepository;
import com.project.backend_api.security.JwtAuthenticationFilter;
import com.project.backend_api.security.JwtTokenProvider;
import com.project.backend_api.security.SecurityConfig;
import com.project.backend_api.service.AdminAiChatService;
import com.project.backend_api.service.AdminAiConversationStore;
import com.project.backend_api.support.SimpleCacheTestConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(
        controllers = {
                AdminAiChatController.class,
                PurchaseAnalyticsController.class,
                DemoPurchaseAnalyticsAccessTest.ProbeController.class
        },
        excludeAutoConfiguration = {
                SecurityAutoConfiguration.class,
                UserDetailsServiceAutoConfiguration.class
        }
)
@AutoConfigureMockMvc
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        JwtTokenProvider.class,
        SimpleCacheTestConfiguration.class,
        DemoPurchaseAnalyticsAccessTest.StubAnalytics.class,
        DemoPurchaseAnalyticsAccessTest.ProbeController.class,
        PurchaseAnalyticsQueryParser.class
})
@TestPropertySource(properties = "jwt.secret=test-secret-test-secret-test-secret-test")
class DemoPurchaseAnalyticsAccessTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JwtTokenProvider jwtTokenProvider;
    @Autowired
    private AtomicReference<String> lastRecordSource;
    @MockitoBean
    private AdminAiConversationStore aiConversations;
    @MockitoBean
    private UserRepository users;

    @Test
    void demoCanReadSampleAnalyticsButNotLiveOrMemberOrWrites() throws Exception {
        String demo = jwtTokenProvider.createAccessToken("demo@example.com", "ROLE_DEMO");

        mockMvc.perform(get("/api/admin/purchase-analytics")
                        .param("from", "2026-10-01")
                        .param("to", "2026-10-31")
                        .param("recordSource", "LIVE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataBasis").value("DATABASE"));
        assertEquals("DEMO", lastRecordSource.get());

        mockMvc.perform(get("/api/admin/purchase-analytics")
                        .param("from", "2026-10-01")
                        .param("to", "2026-10-31")
                        .param("recordSource", "ALL")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + demo))
                .andExpect(status().isOk());
        assertEquals("DEMO", lastRecordSource.get());

        mockMvc.perform(get("/api/admin/purchase-analytics/filters")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + demo))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recordSources", contains("DEMO")))
                .andExpect(jsonPath("$.recordSources", not(contains("LIVE"))))
                .andExpect(jsonPath("$.recordSources", not(contains("ALL"))));

        mockMvc.perform(get("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + demo))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + demo))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/purchase-analytics/rebuild-demo-dates")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + demo))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminStillReadsRequestedSourceAndCanOpenMemberList() throws Exception {
        String admin = jwtTokenProvider.createAccessToken("admin@example.com", "ROLE_ADMIN");

        mockMvc.perform(get("/api/admin/purchase-analytics")
                        .param("from", "2026-10-01")
                        .param("to", "2026-10-31")
                        .param("recordSource", "LIVE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isOk());
        assertEquals("LIVE", lastRecordSource.get());

        mockMvc.perform(get("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin))
                .andExpect(status().isOk());
    }

    @Test
    void adminAiChatUsesVerifiedAccountIdAndRejectsDemo() throws Exception {
        String chat = "/api/admin/ai-chat";
        String first = "Bearer " + jwtTokenProvider.createAccessToken("first@example.com", "ROLE_ADMIN");
        String second = "Bearer " + jwtTokenProvider.createAccessToken("second@example.com", "ROLE_ADMIN");
        String demo = "Bearer " + jwtTokenProvider.createAccessToken("demo@example.com", "ROLE_DEMO");

        when(users.findIdByEmailAndRole("first@example.com", UserRole.ROLE_ADMIN)).thenReturn(Optional.of(41L));
        when(users.findIdByEmailAndRole("second@example.com", UserRole.ROLE_ADMIN)).thenReturn(Optional.of(42L));
        var question = new ChatMessage("user", "재고 현황");
        var answer = new ChatResponse("확인했습니다.", "test", "test-response", 1, 2, List.of(), List.of());
        var empty = new AdminAiConversationStore.Snapshot(List.of(), null);
        when(aiConversations.remember(eq(41L), eq(question), any())).thenReturn(answer);
        when(aiConversations.history(41L)).thenReturn(
                new AdminAiConversationStore.Snapshot(List.of(question, new ChatMessage("assistant", answer.answer())), answer),
                empty);
        when(aiConversations.history(42L)).thenReturn(empty);
        mockMvc.perform(post(chat).header(HttpHeaders.AUTHORIZATION, first)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"messages":[{"role":"user","content":"재고 현황"}],"remember":true}
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(get(chat).header(HttpHeaders.AUTHORIZATION, first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages[0].content").value("재고 현황"))
                .andExpect(jsonPath("$.messages[1].content").value("확인했습니다."));
        mockMvc.perform(get(chat).header(HttpHeaders.AUTHORIZATION, second))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages").isEmpty());
        mockMvc.perform(get(chat).header(HttpHeaders.AUTHORIZATION, demo))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(chat).header(HttpHeaders.AUTHORIZATION, demo))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(chat).header(HttpHeaders.AUTHORIZATION, first))
                .andExpect(status().isNoContent());
        verify(aiConversations).clear(41L);
        mockMvc.perform(get(chat).header(HttpHeaders.AUTHORIZATION, first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages").isEmpty());
    }

    @Test
    void statelessAiChatBypassesStorageAndMissingAdminCannotReadHistory() throws Exception {
        String chat = "/api/admin/ai-chat";
        String admin = "Bearer " + jwtTokenProvider.createAccessToken("missing@example.com", "ROLE_ADMIN");
        mockMvc.perform(post(chat).header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"messages":[{"role":"user","content":"재고 현황"}],"remember":false}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseId").value("test-response"));
        verifyNoInteractions(users, aiConversations);

        mockMvc.perform(get(chat).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(status().isForbidden());
        verifyNoInteractions(aiConversations);
    }

    @TestConfiguration
    static class StubAnalytics {
        @Bean
        AdminAiChatService adminAiChatService() {
            return new AdminAiChatService("", "test", null, null, null) {
                @Override
                public ChatResponse chat(List<ChatMessage> messages) {
                    return new ChatResponse("확인했습니다.", "test", "test-response", 1, 2, List.of(), List.of());
                }
            };
        }

        @Bean
        DemoPurchaseDateService demoPurchaseDateService() {
            return new DemoPurchaseDateService(null);
        }

        @Bean
        AtomicReference<String> lastRecordSource() {
            return new AtomicReference<>();
        }

        @Bean
        PurchaseAnalyticsService purchaseAnalyticsService(AtomicReference<String> lastRecordSource) {
            return new PurchaseAnalyticsService(null) {
                @Override
                public PurchaseAnalyticsResponse query(PurchaseAnalyticsQuery query) {
                    PurchaseAnalyticsService.validate(query);
                    lastRecordSource.set(query.recordSource());
                    return PurchaseAnalyticsResponse.of(
                            query,
                            java.time.LocalDateTime.of(2026, 10, 29, 12, 0),
                            new PurchaseAnalyticsService.Aggregate(
                                    0, 0, 0, 0, 0, 0, 0, List.of(), 0, 0, 0, List.of(), List.of(), List.of(), List.of(), List.of()),
                            true);
                }

                @Override
                public FilterOptions filterOptions(boolean demoOnly) {
                    List<String> sources = demoOnly ? List.of("DEMO") : new ArrayList<>(RECORD_SOURCES);
                    return new FilterOptions(List.of(), List.of(), AGE_BANDS, sources);
                }
            };
        }
    }

    @RestController
    static class ProbeController {
        @GetMapping("/api/admin/users")
        String users() {
            return "users";
        }

        @PostMapping("/api/admin/products")
        String createProduct() {
            return "created";
        }
    }
}
