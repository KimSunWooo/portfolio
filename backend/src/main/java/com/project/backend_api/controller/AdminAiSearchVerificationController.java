package com.project.backend_api.controller;

import com.project.backend_api.domain.user.UserRole;
import com.project.backend_api.repository.UserRepository;
import com.project.backend_api.service.TechRetrievalService;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.security.Principal;

@RestController
@Profile("verify & !prod")
@RequestMapping("/api/admin/ai-search/evaluate")
public class AdminAiSearchVerificationController {
    private final TechRetrievalService search;
    private final UserRepository users;

    public AdminAiSearchVerificationController(TechRetrievalService search, UserRepository users) {
        this.search = search;
        this.users = users;
    }

    @PostMapping
    public TechRetrievalService.Evaluation evaluate(@RequestBody Query input, Principal principal) {
        try {
            users.findIdByEmailAndRole(principal.getName(), UserRole.ROLE_ADMIN)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        } catch (DataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Authorization database unavailable");
        }
        return search.evaluate(input.query(), input.mode(), Boolean.TRUE.equals(input.diagnostics()));
    }

    public record Query(String query, String mode, Boolean diagnostics) { }
}
