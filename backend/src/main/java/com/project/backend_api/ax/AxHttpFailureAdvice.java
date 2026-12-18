package com.project.backend_api.ax;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.sql.SQLException;
import java.sql.SQLTransientException;
import java.time.Instant;

@RestControllerAdvice(assignableTypes = {AxGoalController.class, AxIntakeController.class})
@ConditionalOnProperty(name = "app.ax.enabled", havingValue = "true")
class AxHttpFailureAdvice {
    private static final String UNAVAILABLE = "AX_TEMPORARILY_UNAVAILABLE";

    @ExceptionHandler({TransientDataAccessException.class, DataAccessResourceFailureException.class,
            RecoverableDataAccessException.class, CannotCreateTransactionException.class,
            TransactionTimedOutException.class})
    ResponseEntity<Failure> unavailable() {
        return ResponseEntity.status(503).body(new Failure(Instant.now(), 503, UNAVAILABLE, UNAVAILABLE));
    }

    @ExceptionHandler(TransactionSystemException.class)
    ResponseEntity<Failure> transactionFailure(TransactionSystemException failure) {
        for (Throwable cause = failure.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLTransientException) {
                return unavailable();
            }
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    && (sql.getSQLState().startsWith("08") || sql.getSQLState().startsWith("40"))) {
                return unavailable();
            }
        }
        throw failure;
    }

    record Failure(Instant timestamp, int status, String error, String message) {}
}
