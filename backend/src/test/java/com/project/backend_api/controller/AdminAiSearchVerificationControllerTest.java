package com.project.backend_api.controller;

import com.project.backend_api.domain.user.UserRole;
import com.project.backend_api.repository.UserRepository;
import com.project.backend_api.service.TechRetrievalService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminAiSearchVerificationControllerTest {
    private final UserRepository users = mock(UserRepository.class);
    private final TechRetrievalService search = mock(TechRetrievalService.class);
    private final AdminAiSearchVerificationController controller =
            new AdminAiSearchVerificationController(search, users);
    private final AdminAiSearchVerificationController.Query query =
            new AdminAiSearchVerificationController.Query("403", "hybrid");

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
}
