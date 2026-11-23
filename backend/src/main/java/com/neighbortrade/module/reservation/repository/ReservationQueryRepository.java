package com.neighbortrade.module.reservation.repository;

import com.neighbortrade.common.api.PageResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class ReservationQueryRepository {

    private final JdbcTemplate jdbcTemplate;

    public ReservationQueryRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<ReservationSummaryRow> findSummary(Long reservationId) {
        List<ReservationSummaryRow> rows = jdbcTemplate.query("""
                SELECT r.id, r.product_id, r.buyer_id, r.seller_id, r.status,
                       r.request_message, r.response_message, r.respond_by_at,
                       r.responded_at, r.accepted_at, r.closed_at, r.close_reason,
                       r.created_at,
                       b.display_name AS buyer_display_name,
                       s.display_name AS seller_display_name,
                       snap.title AS snapshot_title,
                       snap.price AS snapshot_price
                FROM reservations r
                JOIN users b ON b.id = r.buyer_id
                JOIN users s ON s.id = r.seller_id
                JOIN reservation_snapshots snap ON snap.reservation_id = r.id
                WHERE r.id = ?
                """, this::mapSummary, reservationId);
        return rows.stream().findFirst();
    }

    public Optional<SnapshotRow> findSnapshot(Long reservationId) {
        List<SnapshotRow> rows = jdbcTemplate.query("""
                SELECT intent_type,exchange_terms,id, reservation_id, product_id, seller_id, category_name,
                       title, description, price, condition_code, defects,
                       usage_description, repair_history, province_code, city_code,
                       district_code, location_text, captured_at
                FROM reservation_snapshots
                WHERE reservation_id = ?
                """, (rs, rowNum) -> new SnapshotRow(
                rs.getLong("id"),
                rs.getLong("reservation_id"),
                rs.getLong("product_id"),
                rs.getLong("seller_id"),
                rs.getString("category_name"),
                rs.getString("title"),
                rs.getString("description"),
                rs.getBigDecimal("price"),
                rs.getString("condition_code"),
                rs.getString("defects"),
                rs.getString("usage_description"),
                rs.getString("repair_history"),
                rs.getString("province_code"),
                rs.getString("city_code"),
                rs.getString("district_code"),
                rs.getString("location_text"),
                rs.getObject("captured_at", LocalDateTime.class), rs.getString("intent_type"),rs.getString("exchange_terms")), reservationId);
        return rows.stream().findFirst();
    }

    public List<ImageRow> findImages(Long snapshotId) {
        return jdbcTemplate.query("""
                SELECT id, mime_type, file_size_bytes, width_px, height_px, sort_order
                FROM reservation_snapshot_images
                WHERE snapshot_id = ?
                ORDER BY sort_order ASC, id ASC
                """, (rs, rowNum) -> new ImageRow(
                rs.getLong("id"),
                rs.getString("mime_type"),
                rs.getLong("file_size_bytes"),
                rs.getObject("width_px", Integer.class),
                rs.getObject("height_px", Integer.class),
                rs.getInt("sort_order")), snapshotId);
    }

    public Optional<SnapshotImageRow> findSnapshotImage(Long reservationId, Long imageId) {
        List<SnapshotImageRow> rows = jdbcTemplate.query("""
                SELECT si.id, si.storage_provider, si.bucket_name, si.object_key,
                       si.mime_type, si.file_size_bytes, si.width_px, si.height_px,
                       si.sort_order, s.reservation_id, r.buyer_id, r.seller_id
                FROM reservation_snapshot_images si
                JOIN reservation_snapshots s ON s.id = si.snapshot_id
                JOIN reservations r ON r.id = s.reservation_id
                WHERE si.id = ? AND s.reservation_id = ?
                """, (rs, rowNum) -> new SnapshotImageRow(
                rs.getLong("id"),
                rs.getString("storage_provider"),
                rs.getString("bucket_name"),
                rs.getString("object_key"),
                rs.getString("mime_type"),
                rs.getLong("file_size_bytes"),
                rs.getObject("width_px", Integer.class),
                rs.getObject("height_px", Integer.class),
                rs.getInt("sort_order"),
                rs.getLong("reservation_id"),
                rs.getLong("buyer_id"),
                rs.getLong("seller_id")), imageId, reservationId);
        return rows.stream().findFirst();
    }

    public PageResponse<ReservationSummaryRow> findMyPage(Long actorId,
                                                          String role,
                                                          String status,
                                                          int page,
                                                          int size) {
        StringBuilder where = new StringBuilder("""
                FROM reservations r
                JOIN users b ON b.id = r.buyer_id
                JOIN users s ON s.id = r.seller_id
                JOIN reservation_snapshots snap ON snap.reservation_id = r.id
                WHERE (r.buyer_id = ? OR r.seller_id = ?)
                AND NOT EXISTS (SELECT 1 FROM reservation_bundle_items item WHERE item.reservation_id=r.id AND item.bundle_id<>r.id)
                """);
        List<Object> args = new java.util.ArrayList<>();
        args.add(actorId);
        args.add(actorId);
        if ("BUYER".equals(role)) {
            where.append(" AND r.buyer_id = ?");
            args.add(actorId);
        } else if ("SELLER".equals(role)) {
            where.append(" AND r.seller_id = ?");
            args.add(actorId);
        }
        if (status != null && !status.isBlank()) {
            where.append(" AND r.status = ?");
            args.add(status);
        }

        Long total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) " + where, Long.class, args.toArray());
        long totalElements = total == null ? 0 : total;
        if (totalElements == 0) {
            return PageResponse.of(List.of(), page, size, 0);
        }

        args.add(size);
        args.add((long) page * size);
        List<ReservationSummaryRow> content = jdbcTemplate.query("""
                SELECT r.id, r.product_id, r.buyer_id, r.seller_id, r.status,
                       r.request_message, r.response_message, r.respond_by_at,
                       r.responded_at, r.accepted_at, r.closed_at, r.close_reason,
                       r.created_at,
                       b.display_name AS buyer_display_name,
                       s.display_name AS seller_display_name,
                       snap.title AS snapshot_title,
                       snap.price AS snapshot_price
                """ + where + " ORDER BY r.created_at DESC, r.id DESC LIMIT ? OFFSET ?",
                this::mapSummary, args.toArray());
        return PageResponse.of(content, page, size, totalElements);
    }

    private ReservationSummaryRow mapSummary(ResultSet rs, int rowNum) throws SQLException {
        return new ReservationSummaryRow(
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
                rs.getString("buyer_display_name"),
                rs.getString("seller_display_name"),
                rs.getString("snapshot_title"),
                rs.getBigDecimal("snapshot_price"));
    }

    public record ReservationSummaryRow(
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
            String buyerDisplayName,
            String sellerDisplayName,
            String snapshotTitle,
            BigDecimal snapshotPrice
    ) {
    }

    public record SnapshotRow(
            Long id,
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
            String locationText,
            LocalDateTime capturedAt
    ,
        String intentType, String exchangeTerms
) {
    public SnapshotRow(Long id, Long reservationId, Long productId, Long sellerId, String categoryName, String title, String description, BigDecimal price, String conditionCode, String defects, String usageDescription, String repairHistory, String provinceCode, String cityCode, String districtCode, String locationText, LocalDateTime capturedAt) { this(id, reservationId, productId, sellerId, categoryName, title, description, price, conditionCode, defects, usageDescription, repairHistory, provinceCode, cityCode, districtCode, locationText, capturedAt, "SALE", null); }

    }

    public record ImageRow(
            Long id,
            String mimeType,
            long fileSizeBytes,
            Integer widthPx,
            Integer heightPx,
            int sortOrder
    ) {
    }

    public record SnapshotImageRow(
            Long id,
            String storageProvider,
            String bucketName,
            String objectKey,
            String mimeType,
            long fileSizeBytes,
            Integer widthPx,
            Integer heightPx,
            int sortOrder,
            Long reservationId,
            Long buyerId,
            Long sellerId
    ) {
    }
}
