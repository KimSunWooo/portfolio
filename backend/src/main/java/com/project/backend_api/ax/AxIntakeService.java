package com.project.backend_api.ax;

import com.project.backend_api.ax.intake.AxIntakeMac;
import com.project.backend_api.ax.intake.AxIntakePayload.Clarification;
import com.project.backend_api.ax.intake.AxIntakePayload.Confirmation;
import com.project.backend_api.ax.intake.AxIntakeSyntax;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

import static com.project.backend_api.ax.AxStore.*;
import static com.project.backend_api.ax.AxTypes.*;

@Service
@ConditionalOnExpression("${app.ax.enabled:false} && ${app.ax.intake-enabled:false}")
class AxIntakeService {
    static final String POLICY = "sales-intake:v1";
    private static final int MAX_CLARIFICATIONS = 3;
    private static final int REQUESTS_PER_MINUTE = 10;

    private final AxStore store;
    private final AxAccess access;
    private final AxGoalService goals;
    private final AxJson json;
    private final AxIntakeMac mac;
    private final int scope;

    AxIntakeService(AxStore store, AxAccess access, AxGoalService goals, AxJson json,
                    @Value("${app.ax.intake-signing-key}") String key,
                    @Value("${app.ax.intake-sources:LIVE,DEMO}") String sources) {
        this.store = store;
        this.access = access;
        this.goals = goals;
        this.json = json;
        this.mac = new AxIntakeMac(key);
        this.scope = parseScope(sources);
    }

    Result create(String text, String key) {
        return store.tx(() -> {
            var actor = access.currentRequestActor();
            if (actor == null) {
                return Result.accessDenied();
            }
            if (actor.admin()) {
                lockQuota(actor.id());
            }
            var command = new Command(actor.id(), Route.CREATE, "CREATE", keyHash(key), mac.command("CREATE", text));
            removeExpiredReceipt(command);
            var previous = findReceipt(command);
            if (previous != null) {
                Intake intake = find(previous.intakeId(), actor.id());
                return replay(command, previous, intake, actor, store.now());
            }
            if (!actor.admin()) {
                return Result.accessDenied();
            }
            var now = store.now();
            Long recent = store.jdbc.queryForObject("""
                    SELECT COUNT(*) FROM ax_intake WHERE owner_id = ? AND created_at > ?
                    """, Long.class, actor.id(), now.minusMinutes(1));
            if (recent != null && recent >= REQUESTS_PER_MINUTE) {
                return Result.failure(HttpStatus.TOO_MANY_REQUESTS, "INTAKE_RATE_LIMIT");
            }
            Intake intake = newIntake(actor, text, now);
            store.jdbc.update("""
                    INSERT INTO ax_intake (id, owner_id, policy_epoch, policy_version, source_scope, state,
                      anchor_day, version, from_day, to_day, source, candidate_hash, error_code,
                      created_at, expires_at, purge_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, intake.id(), actor.id(), intake.epoch(), intake.policy(), intake.scope(), intake.state().name(),
                    intake.anchor(), intake.version(), from(intake.candidate()), to(intake.candidate()),
                    source(intake.candidate()), intake.hash(), intake.error(), now, intake.expiresAt(),
                    intake.expiresAt());
            Result result = intake.state() == State.REJECTED ? rejection(intake.error())
                    : Result.success(HttpStatus.CREATED, view(intake));
            insertReceipt(command, now);
            saveReceipt(command, intake, result);
            return result;
        });
    }

    Result get(String id) {
        return store.tx(() -> {
            var actor = access.currentRequestActor();
            if (actor == null) {
                return Result.accessDenied();
            }
            Intake intake = find(id, actor.id());
            Result invalid = guard(intake, actor, store.now());
            return invalid == null ? Result.success(HttpStatus.OK, view(intake)) : invalid;
        });
    }

    Result clarify(String id, Clarification input, String key) {
        return mutate(id, Route.CLARIFY, input, key, (intake, actor) -> {
            if (intake.version() != input.version()) {
                return stale();
            }
            if (intake.clarifications() >= MAX_CLARIFICATIONS) {
                return rejection("CLARIFICATION_LIMIT");
            }
            if (intake.state() != State.CLARIFY) {
                return stale();
            }
            Candidate previous = intake.candidate();
            if ((input.from() != null && previous.from() != null) || (input.to() != null && previous.to() != null)
                    || (input.source() != null && previous.source() != null)) {
                return rejection("INVALID_CLARIFICATION_FIELDS");
            }
            Source source = previous.source();
            if (input.source() != null) {
                source = source(input.source(), scope);
                if (source == null) {
                    return rejection("SCOPE_DENIED");
                }
            }
            var candidate = new Candidate(TEMPLATE, input.from() == null ? previous.from() : input.from(),
                    input.to() == null ? previous.to() : input.to(), source);
            if (!validDates(candidate, intake.anchor())) {
                return rejection("INVALID_SALES_PARAMETERS");
            }
            Intake revised = withCandidate(intake, candidate, intake.version() + 1, intake.clarifications() + 1);
            store.jdbc.update("""
                    UPDATE ax_intake SET state = ?, version = ?, clarification_count = ?, from_day = ?, to_day = ?,
                      source = ?, candidate_hash = ? WHERE id = ?
                    """, revised.state().name(), revised.version(), revised.clarifications(), candidate.from(),
                    candidate.to(), source(candidate), revised.hash(), id);
            return Result.success(HttpStatus.OK, view(revised));
        });
    }

    Result confirm(String id, Confirmation input, String key) {
        return mutate(id, Route.CONFIRM, input, key, (intake, actor) -> {
            String hash = intake.state() == State.CONFIRMED ? intake.confirmedHash() : intake.hash();
            if (input.version() != intake.version() || !AxIntakeMac.equal(hash, input.candidateHash())) {
                return stale();
            }
            if (intake.state() == State.CONFIRMED) {
                return acknowledged(goalReceipt(intake));
            }
            if (intake.state() != State.CONFIRMABLE) {
                return stale();
            }
            Candidate candidate = intake.candidate();
            if (candidate == null || !missing(candidate).isEmpty()
                    || !AxIntakeMac.equal(hash, candidateHash(intake, candidate, intake.version()))) {
                return stale();
            }
            var now = store.now();
            if (!intake.expiresAt().isAfter(now)) {
                discard(intake, State.EXPIRED, "INTAKE_EXPIRED");
                return expired();
            }
            if (!validDates(candidate, intake.anchor()) || source(candidate.source().name(), scope) == null) {
                return policyChanged(intake);
            }
            Created created = goals.createInCurrentTransaction(actor,
                    new Parameters(candidate.from(), candidate.to(), candidate.source()),
                    DEFAULT_DEADLINE_SECONDS, hash, now);
            store.jdbc.update("UPDATE ax_intake SET state = 'CONFIRMED', goal_id = ?, confirmed_hash = ? WHERE id = ?",
                    created.goalId(), hash, id);
            return acknowledged(created);
        });
    }

    private Result mutate(String id, Route route, Object input, String key,
                          BiFunction<Intake, AxAccess.Actor, Result> action) {
        return store.tx(() -> {
            var actor = access.currentRequestActor();
            if (actor == null) {
                return Result.accessDenied();
            }
            if (!validId(id)) {
                return notFound(actor);
            }
            var now = store.now();
            var command = new Command(actor.id(), route, id, keyHash(key), mac.command(route.name(), json.write(input)));
            removeExpiredReceipt(command);
            insertReceipt(command, now);
            Receipt receipt = findReceipt(command);
            Intake intake = find(id, actor.id());
            now = store.now();
            if (receipt.intakeId() != null) {
                return replay(command, receipt, intake, actor, now);
            }
            Result invalid = guard(intake, actor, now);
            Result result = invalid == null ? action.apply(intake, actor) : invalid;
            // Confirm rechecks expiry and policy after acquiring the locks. These failures have
            // the same retention behavior as a failed guard.
            if (invalid != null || result.status() == HttpStatus.GONE || "POLICY_CHANGED".equals(result.code())) {
                deleteReceipt(command);
            } else {
                saveReceipt(command, intake, result);
            }
            return result;
        });
    }

    private Result guard(Intake intake, AxAccess.Actor actor, LocalDateTime now) {
        if (intake == null) {
            return notFound(actor);
        }
        boolean pending = intake.state() == State.CLARIFY || intake.state() == State.CONFIRMABLE;
        if (!actor.admin()) {
            if (pending) {
                discard(intake, State.REJECTED, "POLICY_CHANGED");
            }
            return Result.accessDenied();
        }
        if (actor.epoch() != intake.epoch() || !POLICY.equals(intake.policy()) || scope != intake.scope()
                || "POLICY_CHANGED".equals(intake.error())) {
            return policyChanged(intake);
        }
        if (intake.state() == State.EXPIRED || (pending && !intake.expiresAt().isAfter(now))) {
            if (pending) {
                discard(intake, State.EXPIRED, "INTAKE_EXPIRED");
            }
            return expired();
        }
        return null;
    }

    private Result replay(Command command, Receipt receipt, Intake intake, AxAccess.Actor actor, LocalDateTime now) {
        Result invalid = guard(intake, actor, now);
        if (invalid != null) {
            return invalid;
        }
        if (receipt.resultCode() != null && !intake.expiresAt().isAfter(now)) {
            return expired();
        }
        if (!AxIntakeMac.equal(receipt.requestHash(), command.requestHash())) {
            return Result.failure(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT");
        }
        if (receipt.resultCode() != null) {
            return rejection(receipt.resultCode());
        }
        if (command.route() == Route.CONFIRM) {
            return acknowledged(goalReceipt(intake));
        }
        HttpStatus status = command.route() == Route.CREATE ? HttpStatus.CREATED : HttpStatus.OK;
        if (receipt.response() != null && intake.expiresAt().isAfter(now)) {
            return Result.success(status, json.read(receipt.response(), View.class));
        }
        return Result.success(status, view(intake));
    }

    private Intake newIntake(AxAccess.Actor actor, String text, LocalDateTime now) {
        LocalDate anchor = instant(now).atZone(AxSalesWorkflow.SEOUL).toLocalDate();
        AxIntakeSyntax.Parsed parsed;
        try {
            parsed = AxIntakeSyntax.parse(text, anchor, scope);
        } catch (IllegalArgumentException invalidDates) {
            parsed = new AxIntakeSyntax.Parsed(null, null, null, "INVALID_SALES_PARAMETERS");
        }
        var candidate = new Candidate(TEMPLATE, parsed.from(), parsed.to(), source(parsed.source(), scope));
        String error = parsed.errorCode();
        if (error == null && !validDates(candidate, anchor)) {
            error = "INVALID_SALES_PARAMETERS";
        }
        var initial = new Intake(id(), actor.id(), actor.epoch(), POLICY, scope, State.REJECTED, anchor,
                1, 0, null, null, null, now.plusMinutes(15), null, error);
        return error == null ? withCandidate(initial, candidate, 1, 0) : initial;
    }

    private Intake withCandidate(Intake intake, Candidate candidate, long version, int count) {
        boolean complete = missing(candidate).isEmpty();
        String hash = complete ? candidateHash(intake, candidate, version) : null;
        return new Intake(intake.id(), intake.owner(), intake.epoch(), intake.policy(), intake.scope(),
                complete ? State.CONFIRMABLE : State.CLARIFY, intake.anchor(), version, count, candidate,
                hash, null, intake.expiresAt(), null, null);
    }

    private String candidateHash(Intake intake, Candidate candidate, long version) {
        return mac.candidate(json.write(new HashInput(intake.id(), intake.owner(), intake.epoch(), intake.policy(),
                intake.scope(), intake.anchor(), version, candidate, DEFAULT_DEADLINE_SECONDS, 0)));
    }

    private Intake find(String id, long owner) {
        if (!validId(id)) {
            return null;
        }
        return one(store.jdbc.query("SELECT * FROM ax_intake WHERE id = ? AND owner_id = ? FOR UPDATE",
                AxIntakeService::map, id, owner));
    }

    private static Intake map(ResultSet rs, int row) throws SQLException {
        State state = State.valueOf(rs.getString("state"));
        LocalDate from = rs.getObject("from_day", LocalDate.class);
        LocalDate to = rs.getObject("to_day", LocalDate.class);
        String source = rs.getString("source");
        Candidate candidate = state == State.CLARIFY || from != null || to != null || source != null
                ? new Candidate(TEMPLATE, from, to, source == null ? null : Source.valueOf(source)) : null;
        return new Intake(rs.getString("id"), rs.getLong("owner_id"), rs.getInt("policy_epoch"),
                rs.getString("policy_version"), rs.getInt("source_scope"), state, rs.getObject("anchor_day", LocalDate.class),
                rs.getLong("version"), rs.getInt("clarification_count"), candidate, rs.getString("candidate_hash"),
                rs.getString("confirmed_hash"), time(rs, "expires_at"), rs.getString("goal_id"), rs.getString("error_code"));
    }

    private void lockQuota(long owner) {
        store.jdbc.update("INSERT INTO ax_intake_quota (owner_id) VALUES (?) ON DUPLICATE KEY UPDATE owner_id = owner_id", owner);
    }

    private void insertReceipt(Command command, LocalDateTime now) {
        store.jdbc.update("""
                INSERT INTO ax_intake_receipt (actor_id, route, resource_key, key_hash, request_hash, expires_at)
                VALUES (?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE key_hash = ax_intake_receipt.key_hash
                """, command.actor(), command.route().name(), command.resource(), command.keyHash(),
                command.requestHash(), now.plusDays(30));
    }

    private void removeExpiredReceipt(Command command) {
        store.jdbc.update("""
                DELETE FROM ax_intake_receipt WHERE actor_id = ? AND route = ? AND resource_key = ?
                  AND key_hash = ? AND expires_at <= UTC_TIMESTAMP(6)
                """, command.actor(), command.route().name(), command.resource(), command.keyHash());
    }

    private Receipt findReceipt(Command command) {
        return one(store.jdbc.query("""
                SELECT request_hash, intake_id, response_json, result_code FROM ax_intake_receipt
                WHERE actor_id = ? AND route = ? AND resource_key = ? AND key_hash = ? FOR UPDATE
                """, (rs, row) -> new Receipt(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)),
                command.actor(), command.route().name(), command.resource(), command.keyHash()));
    }

    private void saveReceipt(Command command, Intake intake, Result result) {
        String snapshot = result.body() instanceof View ? json.write(result.body()) : null;
        store.jdbc.update("""
                UPDATE ax_intake_receipt SET intake_id = ?, response_json = ?, replay_until = ?, result_code = ?
                WHERE actor_id = ? AND route = ? AND resource_key = ? AND key_hash = ?
                """, intake.id(), snapshot, snapshot == null ? null : intake.expiresAt(), result.code(),
                command.actor(), command.route().name(), command.resource(), command.keyHash());
    }

    private void deleteReceipt(Command command) {
        store.jdbc.update("""
                DELETE FROM ax_intake_receipt WHERE actor_id = ? AND route = ? AND resource_key = ? AND key_hash = ?
                """, command.actor(), command.route().name(), command.resource(), command.keyHash());
    }

    private void discard(Intake intake, State state, String code) {
        store.jdbc.update("""
                UPDATE ax_intake SET state = ?, error_code = ?, from_day = NULL, to_day = NULL,
                  source = NULL, candidate_hash = NULL, purge_at = NULL WHERE id = ?
                """, state.name(), code, intake.id());
    }

    private Result policyChanged(Intake intake) {
        if (intake.state() == State.CLARIFY || intake.state() == State.CONFIRMABLE) {
            discard(intake, State.REJECTED, "POLICY_CHANGED");
        }
        return Result.failure(HttpStatus.CONFLICT, "POLICY_CHANGED");
    }

    private Created goalReceipt(Intake intake) {
        // Reconstruct only the original ACK from immutable goal/root identifiers, never from current status.
        Task task = store.task(intake.goalId(), false);
        if (task == null) {
            throw new IllegalStateException("AX intake goal receipt missing");
        }
        return new Created(intake.goalId(), task.id(), Status.READY, 1);
    }

    private String keyHash(String key) {
        if (key == null || !key.matches("[A-Za-z0-9._:-]{1,128}")) {
            throw AxGoalService.error(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY");
        }
        return mac.command("KEY", key);
    }

    private static boolean validId(String id) {
        return id != null && id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    }

    private static boolean validDates(Candidate candidate, LocalDate anchor) {
        return validDay(candidate.from(), anchor) && validDay(candidate.to(), anchor)
                && (candidate.from() == null || candidate.to() == null || (!candidate.to().isBefore(candidate.from())
                && ChronoUnit.DAYS.between(candidate.from(), candidate.to()) <= 30));
    }

    private static boolean validDay(LocalDate day, LocalDate anchor) {
        return day == null || (day.getYear() >= 1000 && !day.isAfter(anchor));
    }

    private static Source source(String name, int scope) {
        if ("LIVE".equals(name) && (scope & 1) != 0) {
            return Source.LIVE;
        }
        return "DEMO".equals(name) && (scope & 2) != 0 ? Source.DEMO : null;
    }

    private static int parseScope(String sources) {
        return switch (sources) {
            case "LIVE" -> 1;
            case "DEMO" -> 2;
            case "LIVE,DEMO", "DEMO,LIVE" -> 3;
            default -> throw new IllegalArgumentException("Invalid AX intake source scope");
        };
    }

    int currentScope() {
        return scope;
    }

    private static LocalDate from(Candidate value) { return value == null ? null : value.from(); }
    private static LocalDate to(Candidate value) { return value == null ? null : value.to(); }
    private static String source(Candidate value) {
        return value == null || value.source() == null ? null : value.source().name();
    }

    private static List<String> missing(Candidate candidate) {
        if (candidate == null) {
            return List.of();
        }
        var fields = new ArrayList<String>(3);
        if (candidate.from() == null) fields.add("from");
        if (candidate.to() == null) fields.add("to");
        if (candidate.source() == null) fields.add("source");
        return fields;
    }

    private static View view(Intake intake) {
        return new View(intake.id(), intake.state(), intake.version(), missing(intake.candidate()), intake.candidate(),
                intake.hash(), instant(intake.expiresAt()), intake.anchor(), intake.clarifications(), intake.goalId(),
                intake.error());
    }

    private static Result rejection(String code) {
        HttpStatus status = switch (code) {
            case "UNSUPPORTED_INTENT", "INVALID_SALES_PARAMETERS" -> HttpStatus.UNPROCESSABLE_ENTITY;
            case "SCOPE_DENIED" -> HttpStatus.FORBIDDEN;
            case "INVALID_CLARIFICATION_FIELDS" -> HttpStatus.BAD_REQUEST;
            case "STALE_CANDIDATE" -> HttpStatus.CONFLICT;
            case "CLARIFICATION_LIMIT" -> HttpStatus.TOO_MANY_REQUESTS;
            default -> throw new IllegalStateException("Unknown AX intake rejection");
        };
        return Result.failure(status, code);
    }

    private static Result acknowledged(Created receipt) {
        return Result.success(HttpStatus.ACCEPTED, receipt);
    }

    private static Result stale() { return rejection("STALE_CANDIDATE"); }
    private static Result expired() { return Result.failure(HttpStatus.GONE, "INTAKE_EXPIRED"); }
    private static Result notFound(AxAccess.Actor actor) {
        return actor.admin() ? Result.failure(HttpStatus.NOT_FOUND, "AX_NOT_FOUND") : Result.accessDenied();
    }

    enum State { CLARIFY, CONFIRMABLE, CONFIRMED, REJECTED, EXPIRED }
    private enum Route { CREATE, CLARIFY, CONFIRM }

    record Result(HttpStatus status, Object body, String code) {
        static Result success(HttpStatus status, Object body) {
            return new Result(status, body, null);
        }

        static Result failure(HttpStatus status, String code) {
            return new Result(status, null, code);
        }

        static Result accessDenied() { return failure(HttpStatus.FORBIDDEN, "AX_ACCESS_DENIED"); }
    }

    record Candidate(String template, LocalDate from, LocalDate to, Source source) {}
    record View(String intakeId, State state, long version, List<String> missing, Candidate typedCandidate,
                String candidateHash, Instant expiresAt, LocalDate serverAnchorDate, int clarificationCount,
                String goalId, String errorCode) {}
    private record Intake(String id, long owner, int epoch, String policy, int scope, State state, LocalDate anchor,
                          long version, int clarifications, Candidate candidate, String hash, String confirmedHash,
                          LocalDateTime expiresAt, String goalId, String error) {}
    private record Command(long actor, Route route, String resource, String keyHash, String requestHash) {}
    private record Receipt(String requestHash, String intakeId, String response, String resultCode) {}
    private record HashInput(String id, long owner, int epoch, String policy, int scope, LocalDate anchor,
                             long version, Candidate candidate, int deadlineSeconds, int modelCalls) {}
}
