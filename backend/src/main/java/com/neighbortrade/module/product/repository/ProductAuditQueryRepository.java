package com.neighbortrade.module.product.repository;

import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.module.product.dto.AuditorProductSummaryResponse;
import com.neighbortrade.module.product.dto.ProductAuditRecordResponse;
import com.neighbortrade.module.product.entity.AuditDecision;
import com.neighbortrade.module.product.entity.ConditionCode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/**
 * Submission and decision read/write operations. Submissions are represented by
 * the existing append-only audit_logs table because product_audits only stores
 * final APPROVED/REJECTED decisions.
 */
@Repository
public class ProductAuditQueryRepository {

    private static final String SUBMITTED_ACTION = "PRODUCT_SUBMITTED_FOR_AUDIT";

    private final JdbcTemplate jdbcTemplate;

    public ProductAuditQueryRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * The lifecycle is determined from the audit_logs event stream, not from a
     * submission timestamp compared with product_audits.decided_at.
     *
     * <p>The audited Snowflake id is the authoritative lifecycle order. The
     * current generator is synchronized single-node and produces monotonically
     * increasing ids; see the workflow document for the multi-instance
     * limitation. created_at is retained for display/audit only and must not
     * decide which lifecycle event is latest.</p>
     */
    public boolean hasOpenSubmission(Long productId) {
        return latestLifecycleAction(productId)
                .map(SUBMITTED_ACTION::equals)
                .orElse(false);
    }

    public Optional<String> latestLifecycleAction(Long productId) {
        List<String> actions = jdbcTemplate.query("""
                SELECT event.action_type
                FROM audit_logs event
                WHERE event.business_type = 'PRODUCT'
                  AND event.business_id = ?
                  AND event.action_type IN (
                      'PRODUCT_SUBMITTED_FOR_AUDIT',
                      'PRODUCT_AUDIT_APPROVED',
                      'PRODUCT_AUDIT_REJECTED'
                  )
                ORDER BY event.id DESC
                LIMIT 1
                """, (rs, rowNum) -> rs.getString("action_type"), productId);
        return actions.stream().findFirst();
    }

    public Optional<LocalDateTime> latestSubmissionAt(Long productId) {
        List<LocalDateTime> values = jdbcTemplate.query("""
                SELECT created_at
                FROM audit_logs
                WHERE business_type = 'PRODUCT'
                  AND business_id = ?
                  AND action_type = ?
                ORDER BY id DESC
                LIMIT 1
                """, (rs, rowNum) -> rs.getObject(1, LocalDateTime.class),
                productId, SUBMITTED_ACTION);
        return values.stream().filter(value -> value != null).findFirst();
    }

    public int nextAuditRound(Long productId) {
        Integer max = jdbcTemplate.queryForObject("""
                SELECT COALESCE(MAX(audit_round), 0)
                FROM product_audits
                WHERE product_id = ?
                """, Integer.class, productId);
        return (max == null ? 0 : max) + 1;
    }

    public void insertDecision(Long id,
                               Long productId,
                               Long auditorId,
                               int auditRound,
                               AuditDecision decision,
                               String note,
                               LocalDateTime productUpdatedAt) {
        jdbcTemplate.update("""
                INSERT INTO product_audits
                    (id, product_id, auditor_id, audit_round, decision, audit_note,
                     product_updated_at, decided_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, UTC_TIMESTAMP(3))
                """, id, productId, auditorId, auditRound, decision.name(), note,
                Timestamp.valueOf(productUpdatedAt));
    }

    public List<ProductAuditRecordResponse> findHistory(Long productId) {
        return jdbcTemplate.query("""
                SELECT pa.id, pa.audit_round, pa.decision, pa.audit_note,
                       pa.auditor_id, u.display_name AS auditor_display_name,
                       pa.decided_at, pa.product_updated_at
                FROM product_audits pa
                JOIN users u ON u.id = pa.auditor_id
                WHERE pa.product_id = ?
                ORDER BY pa.audit_round DESC, pa.id DESC
                """, (rs, rowNum) -> new ProductAuditRecordResponse(
                rs.getLong("id"),
                rs.getInt("audit_round"),
                AuditDecision.valueOf(rs.getString("decision")),
                rs.getString("audit_note"),
                rs.getLong("auditor_id"),
                rs.getString("auditor_display_name"),
                toInstant(rs.getObject("decided_at", LocalDateTime.class)),
                toInstant(rs.getObject("product_updated_at", LocalDateTime.class))), productId);
    }

    public PageResponse<AuditorProductSummaryResponse> findPendingPage(int page, int size, String sort) {
        String order = "oldest".equals(sort)
                ? "sub.submitted_event_id ASC, p.id ASC"
                : "sub.submitted_event_id DESC, p.id DESC";
        long total = countPending();
        if (total == 0) {
            return PageResponse.of(List.of(), page, size, 0);
        }
        List<AuditorProductSummaryResponse> content = jdbcTemplate.query("""
                SELECT p.id, p.title, p.price, p.condition_code,
                       p.category_id, c.name AS category_name,
                       s.display_name AS seller_display_name,
                       submitted_event.created_at AS submitted_at,
                       (SELECT COUNT(*) FROM product_images pi WHERE pi.product_id = p.id) AS image_count,
                       (SELECT pi.id FROM product_images pi
                        WHERE pi.product_id = p.id AND pi.is_cover = 1
                        LIMIT 1) AS cover_image_id
                FROM products p
                JOIN users s ON s.id = p.seller_id
                JOIN categories c ON c.id = p.category_id
                JOIN (SELECT business_id, MAX(id) AS submitted_event_id
                      FROM audit_logs
                      WHERE business_type = 'PRODUCT'
                        AND action_type = ?
                      GROUP BY business_id) sub ON sub.business_id = p.id
                LEFT JOIN audit_logs submitted_event ON submitted_event.id = sub.submitted_event_id
                WHERE p.audit_status = 'PENDING'
                  AND p.listing_status IN ('DRAFT', 'DELISTED')
                  AND (
                      SELECT event.action_type
                      FROM audit_logs event
                      WHERE event.business_type = 'PRODUCT'
                        AND event.business_id = p.id
                        AND event.action_type IN (
                            'PRODUCT_SUBMITTED_FOR_AUDIT',
                            'PRODUCT_AUDIT_APPROVED',
                            'PRODUCT_AUDIT_REJECTED'
                        )
                      ORDER BY event.id DESC
                      LIMIT 1
                  ) = 'PRODUCT_SUBMITTED_FOR_AUDIT'
                ORDER BY %s
                LIMIT ? OFFSET ?
                """.formatted(order), (rs, rowNum) -> mapAuditorSummary(rs),
                SUBMITTED_ACTION, size, (long) page * size);
        return PageResponse.of(content, page, size, total);
    }

    private long countPending() {
        Long total = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM products p
                JOIN (SELECT business_id, MAX(id) AS submitted_event_id
                      FROM audit_logs
                      WHERE business_type = 'PRODUCT'
                        AND action_type = ?
                      GROUP BY business_id) sub ON sub.business_id = p.id
                WHERE p.audit_status = 'PENDING'
                  AND p.listing_status IN ('DRAFT', 'DELISTED')
                  AND (
                      SELECT event.action_type
                      FROM audit_logs event
                      WHERE event.business_type = 'PRODUCT'
                        AND event.business_id = p.id
                        AND event.action_type IN (
                            'PRODUCT_SUBMITTED_FOR_AUDIT',
                            'PRODUCT_AUDIT_APPROVED',
                            'PRODUCT_AUDIT_REJECTED'
                        )
                      ORDER BY event.id DESC
                      LIMIT 1
                  ) = 'PRODUCT_SUBMITTED_FOR_AUDIT'
                """, Long.class, SUBMITTED_ACTION);
        return total == null ? 0 : total;
    }

    private static AuditorProductSummaryResponse mapAuditorSummary(ResultSet rs) throws SQLException {
        Long productId = rs.getLong("id");
        Long coverImageId = rs.getObject("cover_image_id", Long.class);
        String preview = coverImageId == null ? null
                : "/api/auditor/products/" + productId + "/images/" + coverImageId + "/content";
        return new AuditorProductSummaryResponse(
                productId,
                rs.getString("title"),
                rs.getBigDecimal("price"),
                ConditionCode.valueOf(rs.getString("condition_code")),
                rs.getLong("category_id"),
                rs.getString("category_name"),
                rs.getString("seller_display_name"),
                toInstant(rs.getObject("submitted_at", LocalDateTime.class)),
                rs.getInt("image_count"),
                coverImageId,
                preview);
    }

    private static java.time.Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}