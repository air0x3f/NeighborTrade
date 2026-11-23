package com.neighbortrade.module.reservation.service;

import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;

import java.sql.SQLException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.function.Supplier;

/**
 * Bounded retry for MySQL deadlock (1213) and lock-wait-timeout (1205)
 * failures. Each supplier invocation in ReservationService opens a fresh
 * TransactionTemplate transaction, so a failed transaction is never reused.
 */
public final class ReservationTransactionRetry {

    static final int MAX_ATTEMPTS = 3;
    private static final Logger log=LoggerFactory.getLogger(ReservationTransactionRetry.class);

    private ReservationTransactionRetry() {
    }

    public static <T> T execute(Supplier<T> operation) {
        for (int attempt = 1; ; attempt++) {
            try {
                return operation.get();
            } catch (RuntimeException ex) {
                if (!isRetryableLockFailure(ex) || attempt >= MAX_ATTEMPTS) {
                    throw ex;
                }
                int mysqlCode=0;
                for (Throwable cause=ex; cause!=null; cause=cause.getCause()) {
                    if (cause instanceof SQLException sql) { mysqlCode=sql.getErrorCode(); break; }
                }
                log.warn("Retrying transaction after MySQL error {} (attempt {} of {})",mysqlCode,attempt,MAX_ATTEMPTS);
            }
        }
    }

    static boolean isRetryableLockFailure(Throwable failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current instanceof SQLException sqlException) {
                int errorCode = sqlException.getErrorCode();
                if (errorCode == 1213 || errorCode == 1205) {
                    return true;
                }
            }
            // Spring translates both codes to these two exception types. Do not
            // retry the broader PessimisticLockingFailureException category,
            // because it can also represent non-retryable lock failures.
            if (current instanceof DeadlockLoserDataAccessException
                    || current instanceof CannotAcquireLockException) {
                return true;
            }
        }
        return false;
    }
}
