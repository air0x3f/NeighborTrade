package com.neighbortrade.common.id;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SnowflakeIdGeneratorTest {

    private static final long EPOCH = 1704067200000L;
    private static final long NOW = 1_800_000_000_000L;

    @Test
    void restoresFromAnOlderHighWaterMarkAndGeneratesALargerId() {
        MutableClock clock = new MutableClock(NOW);
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(clock);
        long previous = idFor(NOW - 1_000, 7);

        generator.initialize(previous);
        long next = generator.nextId();

        assertThat(next).isGreaterThan(previous);
        assertThat(generator.isInitialized()).isTrue();
    }

    @Test
    void continuesTheSequenceWhenTheHighWaterMarkIsInTheSameMillisecond() {
        MutableClock clock = new MutableClock(NOW);
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(clock);
        long previous = idFor(NOW, 100);

        generator.initialize(previous);
        long next = generator.nextId();

        assertThat(next).isGreaterThan(previous);
        assertThat(sequenceOf(next)).isEqualTo(101);
    }

    @Test
    void failsClosedWhenTheHighWaterMarkIsInTheFuture() {
        MutableClock clock = new MutableClock(NOW);
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(clock);

        assertThatThrownBy(() -> generator.initialize(idFor(NOW + 1, 1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("earlier than the persisted");
        assertThat(generator.isInitialized()).isFalse();
        assertThatThrownBy(generator::nextId)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not initialized");
    }

    @Test
    void runtimeClockRollbackIsStillRejected() {
        MutableClock clock = new MutableClock(NOW);
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(clock);
        generator.initialize(idFor(NOW - 1, 1));
        generator.nextId();

        clock.setMillis(NOW - 100);
        assertThatThrownBy(generator::nextId)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Clock moved backwards");
    }

    @Test
    void emptyDatabaseInitializationProducesPositiveIds() {
        MutableClock clock = new MutableClock(NOW);
        SnowflakeIdGenerator generator = new SnowflakeIdGenerator(clock);

        generator.initialize(0L);
        long first = generator.nextId();
        long second = generator.nextId();

        assertThat(first).isPositive();
        assertThat(second).isGreaterThan(first);
    }

    private static long idFor(long timestamp, long sequence) {
        return ((timestamp - EPOCH) << 22) | (1L << 12) | sequence;
    }

    private static long sequenceOf(long id) {
        return id & 4095L;
    }

    private static final class MutableClock extends Clock {
        private long millis;

        private MutableClock(long millis) {
            this.millis = millis;
        }

        void setMillis(long millis) {
            this.millis = millis;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }

        @Override
        public long millis() {
            return millis;
        }
    }
}