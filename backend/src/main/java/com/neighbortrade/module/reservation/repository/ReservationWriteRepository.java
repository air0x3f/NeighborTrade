package com.neighbortrade.module.reservation.repository;
import com.neighbortrade.common.contract.Delivery;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class ReservationWriteRepository {

    // All product locks are already held by the creator. Freeze every leg before commit.
    public void freezeDelivery(List<Long> legs) {
        String marks = String.join(",", java.util.Collections.nCopies(legs.size(),"?"));
        var modes = jdbcTemplate.queryForList("SELECT p.delivery_mode FROM reservations r JOIN products p ON p.id=r.product_id WHERE r.id IN ("+marks+")",String.class,legs.toArray());
        if(modes.size()!=legs.size()) throw new IllegalStateException("Missing trade leg");
        Delivery constraint=Delivery.any();
        for(String mode:modes) constraint=constraint.and(mode);
        for(long leg:legs) jdbcTemplate.update("UPDATE reservations SET delivery_mode=?,delivery_unknown=? WHERE id=?",constraint.mode(),constraint.unknown(),leg);
    }

    public Delivery delivery(long id) {
        return jdbcTemplate.queryForObject("SELECT delivery_mode,delivery_unknown FROM reservations WHERE id=?",
            (rs,n)->new Delivery(java.util.Objects.toString(rs.getString(1),"ANY"),rs.getBoolean(2)),id);
    }

    private final JdbcTemplate jdbcTemplate;

    public ReservationWriteRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<ReservationRow> findById(Long reservationId) {
        List<ReservationRow> rows = jdbcTemplate.query("""
                SELECT id, product_id, buyer_id, seller_id, status,
                       request_message, response_message,
                       respond_by_at, responded_at, accepted_at, closed_at, close_reason,
                       created_at, updated_at
                FROM reservations
                WHERE id = ?
                """, this::map, reservationId);
        return rows.stream().findFirst();
    }

    public Optional<ReservationRow> lockById(Long reservationId) {
        List<ReservationRow> rows = jdbcTemplate.query("""
                SELECT id, product_id, buyer_id, seller_id, status,
                       request_message, response_message,
                       respond_by_at, responded_at, accepted_at, closed_at, close_reason,
                       created_at, updated_at
                FROM reservations
                WHERE id = ?
                FOR UPDATE
                """, this::map, reservationId);
        return rows.stream().findFirst();
    }

    public boolean hasActiveReservation(Long productId) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM reservations
                WHERE product_id = ?
                  AND status IN ('PENDING','ACCEPTED','CANCEL_PENDING','PLATFORM_REVIEW')
                """, Integer.class, productId);
        return count != null && count > 0;
    }

    public void insert(Long id,
                       Long productId,
                       Long buyerId,
                       Long sellerId,
                       String requestMessage,
                       LocalDateTime respondByAt) {
        jdbcTemplate.update("""
                INSERT INTO reservations
                    (id, product_id, buyer_id, seller_id, status, request_message,
                     respond_by_at)
                VALUES (?, ?, ?, ?, 'PENDING', ?, ?)
                """, id, productId, buyerId, sellerId, requestMessage, respondByAt);
        advanceVersion(productId);
    }

    public void insertAgreed(long id,long product,long buyer,long seller,LocalDateTime respondBy) {
        jdbcTemplate.update("""
                INSERT INTO reservations(id,product_id,buyer_id,seller_id,status,respond_by_at,responded_at,accepted_at)
                VALUES(?,?,?,?,'ACCEPTED',?,UTC_TIMESTAMP(3),UTC_TIMESTAMP(3))
                """,id,product,buyer,seller,respondBy);
        advanceVersion(product);
    }

    private void advanceVersion(long product) {
        requireOne(jdbcTemplate.update("UPDATE products SET trade_version=trade_version+1 WHERE id=?",product));
    }

    public void insertSnapshot(Long id,
                               Long reservationId,
                               Long productId,
                               Long sellerId,
                               String categoryName,
                               String title,
                               String description,
                               BigDecimal price,
                               String conditionCode,
                               String defects,
                               String usageDescription,
                               String repairHistory,
                               String provinceCode,
                               String cityCode,
                               String districtCode,
                               String locationText) {
        jdbcTemplate.update("""
                INSERT INTO reservation_snapshots
                    (id, reservation_id, product_id, seller_id, category_name, title,
                     description, price, condition_code, defects, usage_description,
                     repair_history, province_code, city_code, district_code, location_text)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, reservationId, productId, sellerId, categoryName, title,
                description, price, conditionCode, defects, usageDescription,
                repairHistory, provinceCode, cityCode, districtCode, locationText);
    }

    public void captureSnapshotIntent(Long snapshot,Long product) {
        int changed=jdbcTemplate.update("UPDATE reservation_snapshots s JOIN products p ON p.id=? SET s.intent_type=p.intent_type,s.exchange_terms=p.exchange_terms WHERE s.id=?",product,snapshot);requireOne(changed);
    }
    public void insertSnapshotImage(Long id,
                                    Long snapshotId,
                                    String storageProvider,
                                    String objectKey,
                                    String mimeType,
                                    long fileSizeBytes,
                                    Integer widthPx,
                                    Integer heightPx,
                                    int sortOrder) {
        jdbcTemplate.update("""
                INSERT INTO reservation_snapshot_images
                    (id, snapshot_id, storage_provider, bucket_name, object_key,
                     mime_type, file_size_bytes, width_px, height_px, sort_order)
                VALUES (?, ?, ?, NULL, ?, ?, ?, ?, ?, ?)
                """, id, snapshotId, storageProvider, objectKey, mimeType,
                fileSizeBytes, widthPx, heightPx, sortOrder);
    }

    public void accept(Long reservationId, String responseMessage) {
        int updated = jdbcTemplate.update("""
                UPDATE reservations
                SET status = 'ACCEPTED',
                    response_message = ?,
                    responded_at = UTC_TIMESTAMP(3),
                    accepted_at = UTC_TIMESTAMP(3),
                    updated_at = UTC_TIMESTAMP(3)
                WHERE id = ? AND status = 'PENDING'
                """, responseMessage, reservationId);
        requireOne(updated);
    }

    public void reject(Long reservationId, String responseMessage, String closeReason) {
        int updated = jdbcTemplate.update("""
                UPDATE reservations
                SET status = 'REJECTED',
                    response_message = ?,
                    responded_at = UTC_TIMESTAMP(3),
                    closed_at = UTC_TIMESTAMP(3),
                    close_reason = ?,
                    updated_at = UTC_TIMESTAMP(3)
                WHERE id = ? AND status = 'PENDING'
                """, responseMessage, closeReason, reservationId);
        requireOne(updated);
    }

    public void withdraw(Long reservationId, String closeReason) {
        int updated = jdbcTemplate.update("""
                UPDATE reservations
                SET status = 'CANCELLED',
                    closed_at = UTC_TIMESTAMP(3),
                    close_reason = ?,
                    updated_at = UTC_TIMESTAMP(3)
                WHERE id = ? AND status = 'PENDING'
                """, closeReason, reservationId);
        requireOne(updated);
    }

    public void expire(Long reservationId, String closeReason) {
        int updated = jdbcTemplate.update("""
                UPDATE reservations
                SET status = 'EXPIRED',
                    closed_at = UTC_TIMESTAMP(3),
                    close_reason = ?,
                    updated_at = UTC_TIMESTAMP(3)
                WHERE id = ? AND status = 'PENDING'
                """, closeReason, reservationId);
        requireOne(updated);
    }

    public void complete(Long reservationId) {
        requireOne(jdbcTemplate.update("""
                UPDATE reservations SET status='COMPLETED',closed_at=UTC_TIMESTAMP(3),
                    close_reason='双方确认交易完成',updated_at=UTC_TIMESTAMP(3)
                WHERE id=? AND status='ACCEPTED'
                """, reservationId));
    }

    private ReservationRow map(ResultSet rs, int rowNum) throws SQLException {
        return new ReservationRow(
                rs.getLong("id"),
                rs.getLong("product_id"),
                rs.getLong("buyer_id"),
                rs.getLong("seller_id"),
                rs.getString("status"),
                rs.getString("request_message"),
                rs.getString("response_message"),
                rs.getObject("respond_by_at", LocalDateTime.class),
                rs.getObject("responded_at", LocalDateTime.class),
                rs.getObject("accepted_at", LocalDateTime.class),
                rs.getObject("closed_at", LocalDateTime.class),
                rs.getString("close_reason"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class));
    }

    private static void requireOne(int updated) {
        if (updated != 1) {
            throw new IllegalStateException("Expected exactly one reservation row update");
        }
    }

    public record ReservationRow(
            Long id,
            Long productId,
            Long buyerId,
            Long sellerId,
            String status,
            String requestMessage,
            String responseMessage,
            LocalDateTime respondByAt,
            LocalDateTime respondedAt,
            LocalDateTime acceptedAt,
            LocalDateTime closedAt,
            String closeReason,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }
}
