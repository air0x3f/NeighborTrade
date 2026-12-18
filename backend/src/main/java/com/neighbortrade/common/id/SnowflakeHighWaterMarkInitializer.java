package com.neighbortrade.common.id;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationInitializer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Initializes the in-memory Snowflake state from the database before the
 * application starts serving requests. Flyway is forced to initialize first so
 * this query cannot run against an unmigrated schema.
 */
@Component
public class SnowflakeHighWaterMarkInitializer {

    private static final Logger log = LoggerFactory.getLogger(SnowflakeHighWaterMarkInitializer.class);

    /*
     * Every application-generated BIGINT primary key in V1-V7 is included,
     * including tables whose business modules are not implemented yet. Fixed
     * base-data ids (roles, categories), composite keys, UUID object keys and
     * foreign-key references are deliberately excluded.
     */
    private static final String GLOBAL_HIGH_WATER_MARK_SQL = """
            SELECT COALESCE(MAX(high_water), 0)
            FROM (
                SELECT MAX(id) AS high_water FROM users
                UNION ALL SELECT MAX(id) FROM avatar_versions
                UNION ALL SELECT MAX(id) FROM products
                UNION ALL SELECT MAX(id) FROM product_images
                UNION ALL SELECT MAX(id) FROM product_audits
                UNION ALL SELECT MAX(id) FROM audit_logs
                UNION ALL SELECT MAX(id) FROM cancellation_case_links
                UNION ALL SELECT MAX(id) FROM case_statements
                UNION ALL SELECT MAX(id) FROM case_contact_records
                UNION ALL SELECT MAX(id) FROM reservation_resolutions
                UNION ALL SELECT MAX(id) FROM business_calendar_releases
                UNION ALL SELECT MAX(id) FROM governance_windows
                UNION ALL SELECT MAX(id) FROM governance_window_events
                UNION ALL SELECT MAX(id) FROM governance_outcomes
                UNION ALL SELECT MAX(id) FROM exchange_proposals
                UNION ALL SELECT MAX(id) FROM exchange_snapshots
                UNION ALL SELECT MAX(id) FROM exchange_snapshot_images
                UNION ALL SELECT MAX(id) FROM reservations
                UNION ALL SELECT MAX(id) FROM reservation_snapshots
                UNION ALL SELECT MAX(id) FROM reservation_snapshot_images
                UNION ALL SELECT MAX(id) FROM trade_arrangements
                UNION ALL SELECT MAX(id) FROM reservation_waitlist
                UNION ALL SELECT MAX(id) FROM trade_handover_events
                UNION ALL SELECT MAX(id) FROM cancellation_requests
                UNION ALL SELECT MAX(id) FROM reviews
                UNION ALL SELECT MAX(id) FROM dispute_cases
                UNION ALL SELECT MAX(id) FROM evidences
                UNION ALL SELECT MAX(id) FROM case_decisions
                UNION ALL SELECT MAX(id) FROM evidence_links
                UNION ALL SELECT MAX(id) FROM appeals
                UNION ALL SELECT MAX(id) FROM reexaminations
                UNION ALL SELECT MAX(id) FROM punishments
                UNION ALL SELECT MAX(id) FROM punishment_approvals
                UNION ALL SELECT MAX(id) FROM punishment_suspension_requests
                UNION ALL SELECT MAX(id) FROM punishment_action_logs
                UNION ALL SELECT MAX(id) FROM account_association_cases
                UNION ALL SELECT MAX(id) FROM account_association_appeals
                UNION ALL SELECT MAX(id) FROM account_association_reexaminations
                UNION ALL SELECT MAX(id) FROM notifications
                UNION ALL SELECT MAX(id) FROM notification_delivery_attempts
                UNION ALL SELECT MAX(id) FROM case_deadlines
                UNION ALL SELECT MAX(id) FROM scheduled_tasks
                UNION ALL SELECT MAX(id) FROM chat_threads
                UNION ALL SELECT MAX(id) FROM chat_messages
                UNION ALL SELECT MAX(id) FROM chat_events
                UNION ALL SELECT MAX(id) FROM chat_reports
                UNION ALL SELECT MAX(id) FROM chat_records
                UNION ALL SELECT MAX(id) FROM chat_audit
            ) all_snowflake_ids
            """;

    private final SnowflakeIdGenerator idGenerator;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectProvider<FlywayMigrationInitializer> flywayInitializer;

    public SnowflakeHighWaterMarkInitializer(SnowflakeIdGenerator idGenerator,
                                             JdbcTemplate jdbcTemplate,
                                             ObjectProvider<FlywayMigrationInitializer> flywayInitializer) {
        this.idGenerator = idGenerator;
        this.jdbcTemplate = jdbcTemplate;
        this.flywayInitializer = flywayInitializer;
    }

    @PostConstruct
    public void initialize() {
        // Force the Flyway initializer bean to be fully initialized before the
        // high-water mark is read. When Flyway is disabled this provider is
        // empty; the test/production schema is then expected to be migrated.
        flywayInitializer.ifAvailable(initializer -> {
            // Intentionally empty: obtaining the bean runs the migration.
        });

        Long maxId = jdbcTemplate.queryForObject(GLOBAL_HIGH_WATER_MARK_SQL, Long.class);
        long highWaterMark = maxId == null ? 0L : maxId;
        idGenerator.initialize(highWaterMark);
        log.info("Snowflake generator restored from global high-water mark {}", highWaterMark);
    }
}
