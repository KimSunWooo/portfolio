package com.project.backend_api.ax;

import com.project.backend_api.ax.intake.AxIntakePayload;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.time.Instant;

@RestController
@RequestMapping("/api/admin/ax/goal-intakes")
@ConditionalOnExpression("${app.ax.enabled:false} && ${app.ax.intake-enabled:false}")
class AxIntakeController {
    private static final String KEY = "Idempotency-Key";
    private final AxIntakeService service;

    AxIntakeController(AxIntakeService service) {
        this.service = service;
    }

    @PostMapping(consumes = "application/json")
    ResponseEntity<?> create(HttpServletRequest request, @RequestHeader(value = KEY, required = false) String key)
            throws IOException {
        return response(service.create(AxIntakePayload.create(request), key));
    }

    @GetMapping("/{intakeId}")
    ResponseEntity<?> get(@PathVariable String intakeId) {
        return response(service.get(intakeId));
    }

    @PostMapping(value = "/{intakeId}/clarifications", consumes = "application/json")
    ResponseEntity<?> clarify(@PathVariable String intakeId, HttpServletRequest request,
                              @RequestHeader(value = KEY, required = false) String key) throws IOException {
        return response(service.clarify(intakeId, AxIntakePayload.clarify(request), key));
    }

    @PostMapping(value = "/{intakeId}/confirm", consumes = "application/json")
    ResponseEntity<?> confirm(@PathVariable String intakeId, HttpServletRequest request,
                              @RequestHeader(value = KEY, required = false) String key) throws IOException {
        return response(service.confirm(intakeId, AxIntakePayload.confirm(request), key));
    }

    @ExceptionHandler({IllegalArgumentException.class, IOException.class})
    ResponseEntity<?> malformed(Exception failure) {
        String code = "SENSITIVE_INPUT".equals(failure.getMessage()) ? "SENSITIVE_INPUT"
                : "INVALID_INTAKE_TEXT".equals(failure.getMessage()) ? "INVALID_INTAKE_TEXT" : "INVALID_INTAKE_REQUEST";
        return response(AxIntakeService.Result.failure(HttpStatus.BAD_REQUEST, code));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> requestFailure(ResponseStatusException failure) {
        return response(AxIntakeService.Result.failure(HttpStatus.valueOf(failure.getStatusCode().value()),
                failure.getReason()));
    }

    private static ResponseEntity<?> response(AxIntakeService.Result result) {
        Object body = result.code() == null ? result.body() : new AxHttpFailureAdvice.Failure(
                Instant.now(), result.status().value(), result.status().getReasonPhrase(), result.code());
        return ResponseEntity.status(result.status()).cacheControl(CacheControl.noStore()).body(body);
    }
}
