package com.neighbortrade.module.product;

import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.common.contract.ReservationStatus;
import com.neighbortrade.module.user.entity.UserStatus;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Test-only fixture. It uses JdbcTemplate deliberately so tests exercise the
 * real MySQL schema and constraints rather than an in-memory substitute.
 */
final class ProductTestFixture {

    private final JdbcTemplate jdbcTemplate;
    private final SnowflakeIdGenerator idGenerator;

    ProductTestFixture(JdbcTemplate jdbcTemplate, SnowflakeIdGenerator idGenerator) {
        this.jdbcTemplate = jdbcTemplate;
        this.idGenerator = idGenerator;
    }

    long createUser(UserStatus status) {
        long id = idGenerator.nextId();
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        jdbcTemplate.update("""
                INSERT INTO users
                    (id, username, email, password_hash, display_name, status)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id, "fixture_" + suffix, "fixture_" + suffix + "@example.com",
                "fixture-hash", "Fixture User", status.name());
        return id;
    }

    long createCategory(Long parentId, String code, int sortOrder, boolean active) {
        long id = idGenerator.nextId();
        jdbcTemplate.update("""
                INSERT INTO categories
                    (id, parent_id, category_code, name, description, sort_order, is_active)
                VALUES (?, ?, ?, ?, NULL, ?, ?)
                """, id, parentId, code, "Fixture " + code, sortOrder, active ? 1 : 0);
        return id;
    }

    long createProduct(long sellerId,
                       long categoryId,
                       String title,
                       AuditStatus auditStatus,
                       ListingStatus listingStatus) {
        long id = idGenerator.nextId();
        jdbcTemplate.update("""
                INSERT INTO products
                    (id, seller_id, category_id, title, description, price, condition_code,
                     defects, usage_description, repair_history, province_code, city_code,
                     district_code, location_text, audit_status, listing_status, published_at)
                VALUES (?, ?, ?, ?, ?, ?, 'GOOD', 'minor wear', 'used for one year',
                        NULL, '310000', '310100', '310101', 'Shanghai',
                        ?, ?, UTC_TIMESTAMP(3))
                """, id, sellerId, categoryId, title,
                "A complete fixture description for " + title,
                new BigDecimal("88.50"), auditStatus.name(), listingStatus.name());
        return id;
    }

    long createReservation(long productId,
                           long buyerId,
                           long sellerId,
                           ReservationStatus status) {
        long id = idGenerator.nextId();
        jdbcTemplate.update("""
                INSERT INTO reservations
                    (id, product_id, buyer_id, seller_id, status, respond_by_at, closed_at)
                VALUES (?, ?, ?, ?, ?,
                        DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 1 DAY),
                        CASE WHEN ? IN ('REJECTED','EXPIRED','CANCELLED','COMPLETED','FORCE_TERMINATED')
                             THEN UTC_TIMESTAMP(3) ELSE NULL END)
                """, id, productId, buyerId, sellerId, status.name(), status.name());
        return id;
    }

    long createImage(long productId, String objectKey, String mimeType, boolean cover) {
        return createImage(productId, objectKey, mimeType, cover, 0);
    }

    long createImage(long productId, String objectKey, String mimeType, boolean cover, int sortOrder) {
        long id = idGenerator.nextId();
        jdbcTemplate.update("""
                INSERT INTO product_images
                    (id, product_id, storage_provider, bucket_name, object_key,
                     original_filename, mime_type, file_size_bytes, width_px, height_px,
                     sort_order, is_cover)
                VALUES (?, ?, 'LOCAL', NULL, ?, 'fixture.png', ?, 12, 2, 3, ?, ?)
                """, id, productId, objectKey, mimeType, sortOrder, cover ? 1 : 0);
        return id;
    }
}