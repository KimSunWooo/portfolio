package com.project.backend_api.ax;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

final class AxTypes {

    static final String TEMPLATE = "SALES_REPORT_V1";
    static final long GRAPH_VERSION = 1;
    static final int MAX_ATTEMPTS = 3;
    static final int MAX_READS = 2;
    static final int MAX_INVOCATIONS = 3;
    static final int MAX_WORKERS = 2;
    static final int DEFAULT_DEADLINE_SECONDS = 90;
    static final int LEASE_SECONDS = 15;

    private AxTypes() {}

    enum Source { LIVE, DEMO }
    enum Control { RUN, PAUSING, PAUSED, CANCELLING, CANCELLED;
        boolean draining() { return this == PAUSING || this == CANCELLING; }
    }
    enum Action { PAUSE, RESUME, CANCEL }
    enum Status {
        READY, RUNNING, BACKOFF, SUCCEEDED, FAILED, CANCELLED, EXPIRED;

        boolean terminal() {
            return switch (this) {
                case SUCCEEDED, FAILED, CANCELLED, EXPIRED -> true;
                default -> false;
            };
        }
    }

    enum Kind {
        SALES_SUMMARY("sales_summary:v1", "SALES_SNAPSHOT", "SNAPSHOT_SAVED"),
        REPORT_RENDER("report_render:v1", "SALES_REPORT", "REPORT_VERIFIED");

        final String version;
        final String artifactType;
        final String phase;

        Kind(String version, String artifactType, String phase) {
            this.version = version;
            this.artifactType = artifactType;
            this.phase = phase;
        }
    }

    record Parameters(LocalDate from, LocalDate to, Source source) {
        @JsonAnySetter void rejectUnknown(String name, Object value) { throw unexpectedField(); }
    }

    record Limits(Integer deadlineSeconds, Integer maxModelCalls) {
        @JsonAnySetter void rejectUnknown(String name, Object value) { throw unexpectedField(); }
    }

    record CreateRequest(String template, Parameters parameters, Limits limits) {
        @JsonAnySetter void rejectUnknown(String name, Object value) { throw unexpectedField(); }
    }

    record CommandRequest(Action action, Long expectedVersion) {
        @JsonAnySetter void rejectUnknown(String name, Object value) { throw unexpectedField(); }
    }

    private static IllegalArgumentException unexpectedField() {
        return new IllegalArgumentException("UNSUPPORTED_FIELD");
    }

    record Created(String goalId, String rootTaskId, Status status, long version) {}
    record CommandAccepted(String commandId, Control control) {}
    record Totals(int spent, int held, int debt, int unknown) {}
    record GoalView(String goalId, String rootTaskId, String template, Parameters parameters, Status status,
                    Status taskStatus, Control control, long version, long graphVersion, int activeRevision,
                    Instant createdAt, Instant deadline, int epoch, Totals totals, String errorCode) {}
    record TaskView(String taskId, String parentId, String type, Status status, int depth, int activeRevision,
                    int attemptCount, String errorCode) {}
    record TaskPage(long graphVersion, List<TaskView> items, String nextCursor) {}
    record Page<T>(List<T> items, String nextCursor) {}
    record Event(long seq, String type, String fromStatus, String toStatus, String reason, Instant at) {}
    record Events(List<Event> items, long nextAfter) {}
    record ArtifactView(String artifactId, String taskId, String type, int schemaVersion, String hash,
                        Instant createdAt, Object payload) {}
    record InvocationView(String invocationId, int attemptNo, Kind kind, String toolVersion, String status,
                          String argsHash, Instant startedAt, Instant endedAt) {}

    record MoneySummary(long orderCount, long quantity, String salesAmount, long cancelledQuantity,
                        String cancelledAmount, long refundedQuantity, String refundedAmount) {}
    record Evidence(String artifactId, String hash, String sourceType) {}
    record SalesSnapshot(LocalDate from, LocalDate to, LocalDate rangeEndExclusive, Source source,
                         String timezone, String asOf, String currency, int minorUnit, boolean empty,
                         MoneySummary summary) {}
    record SalesReport(LocalDate from, LocalDate to, LocalDate rangeEndExclusive, Source source,
                       String timezone, String asOf, String currency, int minorUnit, boolean empty,
                       MoneySummary summary, Evidence evidence) {}
}
