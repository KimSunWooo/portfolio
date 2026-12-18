package com.project.backend_api.ax;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

import static com.project.backend_api.ax.AxTypes.*;

@RestController
@RequestMapping("/api/admin/ax/goals")
@ConditionalOnProperty(name = "app.ax.enabled", havingValue = "true")
class AxGoalController {
    private final AxGoalService goals;

    AxGoalController(AxGoalService goals) {
        this.goals = goals;
    }

    @PostMapping
    ResponseEntity<Created> create(@RequestBody CreateRequest request,
                                   @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        return ResponseEntity.accepted().body(goals.create(request, key));
    }

    @GetMapping
    Page<GoalView> list(@RequestParam(required = false) Status status, @RequestParam(required = false) String template,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                        @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
        return goals.list(status, template, from, to, cursor, limit);
    }

    @GetMapping("/{goalId}")
    GoalView detail(@PathVariable String goalId) {
        return goals.detail(goalId);
    }

    @GetMapping("/{goalId}/tasks")
    TaskPage tasks(@PathVariable String goalId, @RequestParam(required = false) String parentId,
                   @RequestParam(required = false) Long graphVersion, @RequestParam(required = false) String cursor,
                   @RequestParam(required = false) Integer limit) {
        return goals.tasks(goalId, parentId, graphVersion, cursor, limit);
    }

    @GetMapping("/{goalId}/events")
    Events events(@PathVariable String goalId, @RequestParam(defaultValue = "0") long after,
                  @RequestParam(required = false) Integer limit) {
        return goals.events(goalId, after, limit);
    }

    @GetMapping("/{goalId}/results")
    Page<ArtifactView> results(@PathVariable String goalId, @RequestParam(required = false) String cursor,
                               @RequestParam(required = false) Integer limit) {
        return goals.results(goalId, cursor, limit);
    }

    @GetMapping("/{goalId}/artifacts/{artifactId}")
    ArtifactView artifact(@PathVariable String goalId, @PathVariable String artifactId) {
        return goals.artifact(goalId, artifactId);
    }

    @GetMapping("/{goalId}/tasks/{taskId}/invocations")
    Page<InvocationView> invocations(@PathVariable String goalId, @PathVariable String taskId,
                                     @RequestParam(required = false) String cursor,
                                     @RequestParam(required = false) Integer limit) {
        return goals.invocations(goalId, taskId, cursor, limit);
    }

    @PostMapping("/{goalId}/commands")
    ResponseEntity<CommandAccepted> command(@PathVariable String goalId, @RequestBody CommandRequest request,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        return ResponseEntity.accepted().body(goals.control(goalId, request, key));
    }
}
