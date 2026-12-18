package com.project.backend_api.ax;

import com.project.backend_api.purchase.PurchaseAnalyticsQuery;
import com.project.backend_api.purchase.PurchaseAnalyticsService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

import static com.project.backend_api.ax.AxStore.*;
import static com.project.backend_api.ax.AxTypes.*;

@Component
@ConditionalOnProperty(name = "app.ax.enabled", havingValue = "true")
class AxSalesWorkflow {
    static final java.time.ZoneId SEOUL = PurchaseAnalyticsService.SEOUL;
    private static final String SOURCE_TYPE = "PURCHASE_ANALYTICS";
    private final PurchaseAnalyticsService purchase;
    private final PlatformTransactionManager transactions;
    private final AxStore store;
    private final AxJson json;

    AxSalesWorkflow(PurchaseAnalyticsService purchase, PlatformTransactionManager transactions,
                    AxStore store, AxJson json) {
        this.purchase = purchase;
        this.transactions = transactions;
        this.store = store;
        this.json = json;
    }

    void validateInput(Parameters input, LocalDate today) {
        if (input == null || input.from() == null || input.to() == null || input.source() == null
                || input.from().getYear() < 1000 || input.to().isBefore(input.from())
                || ChronoUnit.DAYS.between(input.from(), input.to()) > 30 || input.to().isAfter(today)) {
            throw AxGoalService.error(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_SALES_PARAMETERS");
        }
    }

    SalesSnapshot capture(AxRuntime.Operation op, AxRuntime runtime) {
        // The nested purchase query joins this read-only REPEATABLE READ transaction.
        var snapshot = new TransactionTemplate(transactions);
        snapshot.setReadOnly(true);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        snapshot.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        snapshot.setTimeout(op.timeoutSeconds());
        return snapshot.execute(ignored -> readOnGuardedSession(op, runtime));
    }

    private SalesSnapshot readOnGuardedSession(AxRuntime.Operation op, AxRuntime runtime) {
        var source = Objects.requireNonNull(store.jdbc.getDataSource());
        Connection connection = DataSourceUtils.getConnection(source);
        String name = AxRuntime.readLock(op.invocationId());
        boolean acquired = false;
        try {
            long session;
            try (var acquire = connection.prepareStatement("SELECT GET_LOCK(?, 0), CONNECTION_ID()")) {
                DataSourceUtils.applyTransactionTimeout(acquire, source);
                acquire.setString(1, name);
                try (var rows = acquire.executeQuery()) {
                    if (!rows.next() || rows.getInt(1) != 1) {
                        return null;
                    }
                    acquired = true;
                    session = rows.getLong(2);
                }
            }
            if (!runtime.admitRead(op, session)) {
                return null;
            }
            return captureSnapshot(op.goal());
        } catch (SQLException failure) {
            // The server might have acquired the lock before the driver lost the response.
            acquired = false;
            throw discardGuardSession(connection, failure);
        } finally {
            try {
                if (acquired) {
                    releaseReadLock(connection, name);
                }
            } finally {
                DataSourceUtils.releaseConnection(connection, source);
            }
        }
    }

    // This statement runs on the query's own session, after the purchase SQL has returned.
    private void releaseReadLock(Connection connection, String name) {
        try (var release = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
            release.setString(1, name);
            try (var rows = release.executeQuery()) {
                if (!rows.next() || rows.getInt(1) != 1) {
                    throw new SQLException("AX read guard release failed");
                }
            }
        } catch (SQLException failure) {
            throw discardGuardSession(connection, failure);
        }
    }

    private static DataAccessResourceFailureException discardGuardSession(Connection connection, SQLException failure) {
        try {
            connection.abort(Runnable::run);
        } catch (SQLException abortFailure) {
            failure.addSuppressed(abortFailure);
        }
        return new DataAccessResourceFailureException("AX read guard unavailable", failure);
    }

    private SalesSnapshot captureSnapshot(Goal goal) {
        Parameters input = goal.parameters();
        var response = purchase.query(new PurchaseAnalyticsQuery(input.from(), input.to(), "DAY", "SALES_AMOUNT",
                1, List.of(), List.of(), List.of(), input.source().name()));
        if (response == null || !response.available() || !"DATABASE".equals(response.dataBasis())
                || !input.from().toString().equals(response.rangeStartInclusive())
                || !input.to().plusDays(1).toString().equals(response.rangeEndExclusive())
                || response.filters() == null || !input.source().name().equals(response.filters().get("recordSource"))
                || response.includesDemoRecords() != (input.source() == Source.DEMO) || response.summary() == null
                || !SEOUL.getId().equals(response.timezone())) {
            throw new IntegrityFailure();
        }
        var raw = response.summary();
        var summary = new MoneySummary(raw.orderCount(), raw.quantity(), Long.toString(raw.salesAmount()),
                raw.cancelledQuantity(), Long.toString(raw.cancelledAmount()),
                raw.refundedQuantity(), Long.toString(raw.refundedAmount()));
        String asOf;
        try {
            asOf = LocalDateTime.parse(response.aggregatedAt()).atZone(SEOUL).toOffsetDateTime().toString();
        } catch (RuntimeException invalidTime) {
            throw new IntegrityFailure();
        }
        var artifact = new SalesSnapshot(input.from(), input.to(), input.to().plusDays(1), input.source(),
                SEOUL.getId(), asOf, "KRW", 0, empty(summary), summary);
        checkSnapshot(goal, artifact);
        return artifact;
    }

    SalesReport render(Goal goal, Artifact stored) {
        SalesSnapshot snapshot = verifiedSnapshot(goal, stored);
        return new SalesReport(snapshot.from(), snapshot.to(), snapshot.rangeEndExclusive(), snapshot.source(),
                snapshot.timezone(), snapshot.asOf(), snapshot.currency(), snapshot.minorUnit(), snapshot.empty(),
                snapshot.summary(), new Evidence(stored.id(), stored.hash(), SOURCE_TYPE));
    }

    Object verifyArtifact(Goal goal, Task task, Artifact artifact) {
        if (artifact == null) {
            throw new IntegrityFailure();
        }
        if (Kind.SALES_SUMMARY.artifactType.equals(artifact.type())) {
            return verifiedSnapshot(goal, artifact);
        }
        requireHash(artifact, Kind.REPORT_RENDER);
        SalesReport report = decode(artifact.payload(), SalesReport.class);
        assertReport(goal, task, report);
        return report;
    }

    void assertReport(Goal goal, Task task, SalesReport report) {
        if (report == null || !report.equals(render(goal, store.checkpoint(task, Kind.SALES_SUMMARY)))) {
            throw new IntegrityFailure();
        }
    }

    void checkSnapshot(Goal goal, SalesSnapshot snapshot) {
        Parameters input = goal.parameters();
        if (snapshot == null || !input.from().equals(snapshot.from()) || !input.to().equals(snapshot.to())
                || !input.to().plusDays(1).equals(snapshot.rangeEndExclusive()) || input.source() != snapshot.source()
                || !SEOUL.getId().equals(snapshot.timezone()) || !"KRW".equals(snapshot.currency())
                || snapshot.minorUnit() != 0 || snapshot.summary() == null) {
            throw new IntegrityFailure();
        }
        try {
            OffsetDateTime at = OffsetDateTime.parse(snapshot.asOf());
            if (!SEOUL.getRules().getOffset(at.toInstant()).equals(at.getOffset())) {
                throw new IntegrityFailure();
            }
            MoneySummary summary = snapshot.summary();
            if (summary.orderCount() < 0 || summary.quantity() < summary.orderCount()
                    || summary.cancelledQuantity() < 0 || summary.refundedQuantity() < 0
                    || snapshot.empty() != empty(summary)
                    || !validMoney(summary.salesAmount()) || !validMoney(summary.cancelledAmount())
                    || !validMoney(summary.refundedAmount())) {
                throw new IntegrityFailure();
            }
        } catch (java.time.DateTimeException | NullPointerException invalid) {
            throw new IntegrityFailure();
        }
    }

    private SalesSnapshot verifiedSnapshot(Goal goal, Artifact artifact) {
        requireHash(artifact, Kind.SALES_SUMMARY);
        SalesSnapshot value = decode(artifact.payload(), SalesSnapshot.class);
        checkSnapshot(goal, value);
        return value;
    }

    private static void requireHash(Artifact artifact, Kind kind) {
        if (artifact == null || artifact.version() != 1 || !kind.artifactType.equals(artifact.type())
                || !artifact.hash().equals(artifact.checkpointHash())
                || !artifact.hash().equals(AxJson.hash(artifact.payload()))) {
            throw new IntegrityFailure();
        }
    }

    private <T> T decode(String payload, Class<T> type) {
        try {
            return json.read(payload, type);
        } catch (RuntimeException invalid) {
            throw new IntegrityFailure();
        }
    }

    private static boolean validMoney(String value) {
        try {
            long amount = Long.parseLong(value);
            return amount >= 0 && Long.toString(amount).equals(value);
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    private static boolean empty(MoneySummary summary) {
        return summary.orderCount() == 0 && summary.quantity() == 0 && "0".equals(summary.salesAmount())
                && summary.cancelledQuantity() == 0 && "0".equals(summary.cancelledAmount())
                && summary.refundedQuantity() == 0 && "0".equals(summary.refundedAmount());
    }

    static final class IntegrityFailure extends RuntimeException {}
}
