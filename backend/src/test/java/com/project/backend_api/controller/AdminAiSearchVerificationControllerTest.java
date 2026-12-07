package com.project.backend_api.controller;

import com.project.backend_api.domain.user.UserRole;
import com.project.backend_api.repository.UserRepository;
import com.project.backend_api.service.TechRetrievalService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminAiSearchVerificationControllerTest {
    private final UserRepository users = mock(UserRepository.class);
    private final TechRetrievalService search = mock(TechRetrievalService.class);
    private final AdminAiSearchVerificationController controller =
            new AdminAiSearchVerificationController(search, users);
    private final AdminAiSearchVerificationController.Query query =
            new AdminAiSearchVerificationController.Query("403", "hybrid", true);

    @Test
    void databaseUnavailableReturns503WithoutSearching() {
        when(users.findIdByEmailAndRole("admin@example.com", UserRole.ROLE_ADMIN))
                .thenThrow(new DataAccessResourceFailureException("private connection details"));
        var exception = assertThrows(ResponseStatusException.class,
                () -> controller.evaluate(query, () -> "admin@example.com"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        assertFalse(exception.getMessage().contains("private connection details"));
        verifyNoInteractions(search);
    }

    @Test
    void revokedAdminRemainsForbiddenWithoutSearching() {
        when(users.findIdByEmailAndRole("admin@example.com", UserRole.ROLE_ADMIN)).thenReturn(Optional.empty());
        var exception = assertThrows(ResponseStatusException.class,
                () -> controller.evaluate(query, () -> "admin@example.com"));
        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());
        verifyNoInteractions(search);
    }

    @Test
    void diagnosticsAreSerializedOnlyWhenRequested() throws Exception {
        when(users.findIdByEmailAndRole("admin@example.com", UserRole.ROLE_ADMIN)).thenReturn(Optional.of(1L));
        when(search.evaluate("403", "hybrid", false)).thenReturn(new TechRetrievalService.Evaluation(
                "hybrid", "hybrid", List.of(), Map.of(), null, "tech-e5-v1", null));
        var candidate = new TechRetrievalService.CandidateDiagnostic(
                21, 1, TechRetrievalService.CandidateStatus.SOURCE_MISSING);
        var diagnostics = new TechRetrievalService.Diagnostics(List.of(), List.of(), List.of(candidate), 1, 0);
        when(search.evaluate("403", "hybrid", true)).thenReturn(new TechRetrievalService.Evaluation(
                "hybrid", "hybrid", List.of(), Map.of(), null, "tech-e5-v1", diagnostics));
        var mvc = MockMvcBuilders.standaloneSetup(controller).build();
        String path = "/api/admin/ai-search/evaluate";

        mvc.perform(post(path).principal(() -> "admin@example.com").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"query":"403","mode":"hybrid"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.diagnostics").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.fallbackReason").hasJsonPath());
        mvc.perform(post(path).principal(() -> "admin@example.com").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"query":"403","mode":"hybrid","diagnostics":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.diagnostics.vectorCandidates[0].postId").value(21))
                .andExpect(jsonPath("$.diagnostics.vectorCandidates[0].rank").value(1))
                .andExpect(jsonPath("$.diagnostics.vectorCandidates[0].status").value("SOURCE_MISSING"))
                .andExpect(jsonPath("$.diagnostics.vectorCandidates[0].hash").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.diagnostics.query").doesNotHaveJsonPath());
    }
}
