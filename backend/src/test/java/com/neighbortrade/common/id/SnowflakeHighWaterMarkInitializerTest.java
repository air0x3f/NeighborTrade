package com.neighbortrade.common.id;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationInitializer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class SnowflakeHighWaterMarkInitializerTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SnowflakeIdGenerator currentGenerator;

    @Test
    void nonAuditTableHighWaterIsIncluded() {
        long userId = currentGenerator.nextId();
        long auditId = currentGenerator.nextId();
        long productId = currentGenerator.nextId();
        try {
            insertUser(userId);
            insertAudit(auditId, productId);
            insertProduct(productId, userId);

            SnowflakeIdGenerator restored = generatorAfterOneSecond();
            initializer(restored, jdbcTemplate).initialize();

            assertThat(restored.nextId()).isGreaterThan(Math.max(auditId, productId));
        } finally {
            cleanup(auditId, null, null, productId, userId);
        }
    }

    @Test
    void globalHighWaterIsTheMaximumAcrossThreeOrMoreTables() {
        long auditId = currentGenerator.nextId();
        long userId = currentGenerator.nextId();
        long productId = currentGenerator.nextId();
        long imageId = currentGenerator.nextId();
        try {
            insertUser(userId);
            insertAudit(auditId, productId);
            insertProduct(productId, userId);
            insertImage(imageId, productId);

            SnowflakeIdGenerator restored = generatorAfterOneSecond();
            initializer(restored, jdbcTemplate).initialize();

            long expectedHighWater = Math.max(Math.max(auditId, userId), Math.max(productId, imageId));
            assertThat(restored.nextId()).isGreaterThan(expectedHighWater);
        } finally {
            cleanup(auditId, null, imageId, productId, userId);
        }
    }

    @Test
    void emptyTablesDoNotTurnANonZeroHighWaterIntoZero() {
        long userId = currentGenerator.nextId();
        try {
            insertUser(userId);

            SnowflakeIdGenerator restored = generatorAfterOneSecond();
            initializer(restored, jdbcTemplate).initialize();

            long next = restored.nextId();
            assertThat(restored.isInitialized()).isTrue();
            assertThat(next).isGreaterThan(userId).isPositive();
        } finally {
            cleanup(null, null, null, null, userId);
        }
    }

    @Test
    void queryFailureDoesNotAllowUninitializedGeneration() {
        SnowflakeIdGenerator restored = new SnowflakeIdGenerator(
                Clock.fixed(Instant.now().plusSeconds(1), ZoneOffset.UTC));
        JdbcTemplate failingJdbc = mock(JdbcTemplate.class);
        when(failingJdbc.queryForObject(anyString(), eq(Long.class)))
                .thenThrow(new DataAccessResourceFailureException("forced high-water query failure"));

        assertThatThrownBy(() -> initializer(restored, failingJdbc).initialize())
                .isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(restored.isInitialized()).isFalse();
        assertThatThrownBy(restored::nextId)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not initialized");
    }

    @Test
    void crossModuleIdsRemainUniqueAfterRestartRestoration() {
        long userId = currentGenerator.nextId();
        long productId = currentGenerator.nextId();
        long imageId = currentGenerator.nextId();
        long auditRecordId = currentGenerator.nextId();
        long logId = currentGenerator.nextId();
        try {
            insertUser(userId);
            insertProduct(productId, userId);
            insertImage(imageId, productId);
            insertProductAudit(auditRecordId, productId, userId);
            insertAudit(logId, productId);

            SnowflakeIdGenerator restored = generatorAfterOneSecond();
            initializer(restored, jdbcTemplate).initialize();
            long next = restored.nextId();

            assertThat(next).isGreaterThan(Math.max(
                    Math.max(userId, productId),
                    Math.max(Math.max(imageId, auditRecordId), logId)));
        } finally {
            cleanup(logId, auditRecordId, imageId, productId, userId);
        }
    }

    private SnowflakeHighWaterMarkInitializer initializer(SnowflakeIdGenerator generator,
                                                           JdbcTemplate jdbcTemplate) {
        ObjectProvider<FlywayMigrationInitializer> emptyProvider =
                new DefaultListableBeanFactory().getBeanProvider(FlywayMigrationInitializer.class);
        return new SnowflakeHighWaterMarkInitializer(generator, jdbcTemplate, emptyProvider);
    }

    private static SnowflakeIdGenerator generatorAfterOneSecond() {
        return new SnowflakeIdGenerator(Clock.fixed(Instant.now().plusSeconds(1), ZoneOffset.UTC));
    }

    private void insertUser(long id) {
        jdbcTemplate.update("""
                INSERT INTO users (id, username, email, password_hash, display_name, status)
                VALUES (?, ?, ?, 'fixture-hash', 'High Water User', 'ACTIVE')
                """, id, "snow_" + id, "snow_" + id + "@example.com");
    }

    private void insertProduct(long id, long sellerId) {
        Long categoryId = jdbcTemplate.queryForObject(
                "SELECT id FROM categories WHERE is_active = 1 ORDER BY id LIMIT 1", Long.class);
        jdbcTemplate.update("""
                INSERT INTO products
                    (id, seller_id, category_id, title, description, price, condition_code,
                     province_code, city_code, district_code, location_text)
                VALUES (?, ?, ?, ?, 'fixture product', 10.00, 'GOOD',
                        '110000', '110100', '110101', 'fixture location')
                """, id, sellerId, categoryId, "High Water Product " + id);
    }

    private void insertImage(long id, long productId) {
        jdbcTemplate.update("""
                INSERT INTO product_images
                    (id, product_id, storage_provider, object_key, mime_type, file_size_bytes,
                     sort_order, is_cover)
                VALUES (?, ?, 'LOCAL', ?, 'image/png', 1, 0, 0)
                """, id, productId, "high-water/" + UUID.randomUUID() + ".png");
    }

    private void insertProductAudit(long id, long productId, long auditorId) {
        jdbcTemplate.update("""
                INSERT INTO product_audits
                    (id, product_id, auditor_id, audit_round, decision, product_updated_at)
                VALUES (?, ?, ?, 1, 'APPROVED', CURRENT_TIMESTAMP(3))
                """, id, productId, auditorId);
    }

    private void insertAudit(long id, long productId) {
        jdbcTemplate.update("""
                INSERT INTO audit_logs
                    (id, actor_type, actor_id, action_type, business_type, business_id, summary)
                VALUES (?, 'SYSTEM', NULL, 'TEST_HIGH_WATER', 'PRODUCT', ?, 'high-water test')
                """, id, productId);
    }

    private void cleanup(Long auditLogId, Long productAuditId, Long imageId,
                         Long productId, Long userId) {
        if (auditLogId != null) {
            jdbcTemplate.update("DELETE FROM audit_logs WHERE id = ?", auditLogId);
        }
        if (productAuditId != null) {
            jdbcTemplate.update("DELETE FROM product_audits WHERE id = ?", productAuditId);
        }
        if (imageId != null) {
            jdbcTemplate.update("DELETE FROM product_images WHERE id = ?", imageId);
        }
        if (productId != null) {
            jdbcTemplate.update("DELETE FROM products WHERE id = ?", productId);
        }
        if (userId != null) {
            jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
        }
    }
}