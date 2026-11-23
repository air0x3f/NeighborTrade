package com.neighbortrade.module.reservation.service;

import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;

import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReservationTransactionRetryTest {

    @Test
    void retriesMysqlDeadlock1213AndSecondAttemptSucceeds() {
        AtomicInteger calls = new AtomicInteger();
        String result = ReservationTransactionRetry.execute(() -> {
            if (calls.incrementAndGet() == 1) {
                throw new DeadlockLoserDataAccessException(
                        "deadlock", new SQLException("deadlock", "40001", 1213));
            }
            return "success";
        });

        assertThat(result).isEqualTo("success");
        assertThat(calls).hasValue(2);
    }

    @Test
    void retriesLockWaitTimeout1205AndSecondAttemptSucceeds() {
        AtomicInteger calls = new AtomicInteger();
        String result = ReservationTransactionRetry.execute(() -> {
            if (calls.incrementAndGet() == 1) {
                throw new CannotAcquireLockException(
                        "lock timeout", new SQLException("lock timeout", "HY000", 1205));
            }
            return "success";
        });

        assertThat(result).isEqualTo("success");
        assertThat(calls).hasValue(2);
    }

    @Test
    void stopsAfterThreeAttemptsAndRethrowsTheLastFailure() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> ReservationTransactionRetry.execute(() -> {
            calls.incrementAndGet();
            throw new DeadlockLoserDataAccessException(
                    "deadlock", new SQLException("deadlock", "40001", 1213));
        })).isInstanceOf(DeadlockLoserDataAccessException.class);

        assertThat(calls).hasValue(ReservationTransactionRetry.MAX_ATTEMPTS);
    }

    @Test
    void doesNotRetryOrdinaryBusinessOrConstraintFailures() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> ReservationTransactionRetry.execute(() -> {
            calls.incrementAndGet();
            throw new IllegalArgumentException("business rule");
        })).isInstanceOf(IllegalArgumentException.class);

        assertThat(calls).hasValue(1);
        assertThat(ReservationTransactionRetry.isRetryableLockFailure(
                new SQLException("duplicate", "23000", 1062))).isFalse();
        assertThat(ReservationTransactionRetry.isRetryableLockFailure(
                new IllegalArgumentException("validation"))).isFalse();
    }
}