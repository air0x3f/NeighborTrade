package com.neighbortrade.common.id;

import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Small single-node Snowflake-style generator. The database does not use
 * AUTO_INCREMENT, so application-generated positive BIGINT ids are required.
 *
 * <p>The generator is initialized from the persisted audit_logs high-water mark
 * before business requests are served. Without initialization {@link #nextId()}
 * fails closed, so a restart can never silently reuse the in-memory sequence.</p>
 *
 * <p>One worker id is sufficient for this single-instance skeleton; a
 * multi-instance deployment must assign distinct worker ids.</p>
 */
@Component
public class SnowflakeIdGenerator {

    private static final long EPOCH_MILLIS = 1704067200000L; // 2024-01-01T00:00:00Z
    private static final long WORKER_ID = 1L;
    private static final long WORKER_ID_BITS = 10L;
    private static final long SEQUENCE_BITS = 12L;
    private static final long SEQUENCE_MASK = (1L << SEQUENCE_BITS) - 1;
    private static final long WORKER_MASK = (1L << WORKER_ID_BITS) - 1;

    private final Clock clock;
    private long lastTimestamp = -1L;
    private long sequence = 0L;
    private boolean initialized;

    public SnowflakeIdGenerator() {
        this(Clock.systemUTC());
    }

    SnowflakeIdGenerator(Clock clock) {
        this.clock = clock;
    }

    /**
     * Restores the generator from the largest existing audit_logs id.
     *
     * <p>If the persisted timestamp is in the future, initialization fails
     * closed. If it equals the current millisecond, the next id continues after
     * the already used sequence.</p>
     */
    public synchronized void initialize(long maxExistingId) {
        if (initialized) {
            throw new IllegalStateException("Snowflake generator is already initialized");
        }
        if (maxExistingId <= 0) {
            lastTimestamp = -1L;
            sequence = 0L;
            initialized = true;
            return;
        }

        long persistedTimestamp = (maxExistingId >>> (WORKER_ID_BITS + SEQUENCE_BITS)) + EPOCH_MILLIS;
        long persistedWorker = (maxExistingId >>> SEQUENCE_BITS) & WORKER_MASK;
        long persistedSequence = maxExistingId & SEQUENCE_MASK;
        if (persistedWorker != WORKER_ID) {
            throw new IllegalStateException(
                    "Persisted id belongs to an unsupported Snowflake worker: " + persistedWorker);
        }

        long now = clock.millis();
        if (now < persistedTimestamp) {
            throw new IllegalStateException(
                    "System clock is earlier than the persisted Snowflake high-water mark");
        }
        lastTimestamp = persistedTimestamp;
        sequence = persistedSequence;
        initialized = true;
    }

    public synchronized boolean isInitialized() {
        return initialized;
    }

    public synchronized long nextId() {
        if (!initialized) {
            throw new IllegalStateException("Snowflake generator is not initialized");
        }

        long timestamp = clock.millis();
        if (timestamp < lastTimestamp) {
            throw new IllegalStateException("Clock moved backwards; refusing to generate an id");
        }
        if (timestamp == lastTimestamp) {
            sequence = (sequence + 1) & SEQUENCE_MASK;
            if (sequence == 0) {
                timestamp = waitForNextMillis(lastTimestamp);
            }
        } else {
            sequence = 0L;
        }

        lastTimestamp = timestamp;
        long id = ((timestamp - EPOCH_MILLIS) << (WORKER_ID_BITS + SEQUENCE_BITS))
                | (WORKER_ID << SEQUENCE_BITS)
                | sequence;
        if (id <= 0) {
            throw new IllegalStateException("Generated a non-positive id");
        }
        return id;
    }

    private long waitForNextMillis(long previous) {
        long timestamp = clock.millis();
        while (timestamp <= previous) {
            Thread.onSpinWait();
            timestamp = clock.millis();
        }
        return timestamp;
    }
}