package com.neighbortrade.module.product.service;

import com.neighbortrade.common.id.SnowflakeIdGenerator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the existing V6 audit_logs row inside the caller's product transaction.
 * Auditor actions use actor_type USER because the V6 CHECK constraint has no
 * AUDITOR value; administrator actions use ADMIN.
 */
@Service
public class AuditLogService {

    private static final int MAX_SUMMARY_LENGTH = 2000;

    private final JdbcTemplate jdbcTemplate;
    private final SnowflakeIdGenerator idGenerator;

    public AuditLogService(JdbcTemplate jdbcTemplate, SnowflakeIdGenerator idGenerator) {
        this.jdbcTemplate = jdbcTemplate;
        this.idGenerator = idGenerator;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordProductCreated(Long actorId, Long productId, String summary) {
        record(actorId, "PRODUCT_CREATED", productId, summary);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordProductUpdated(Long actorId, Long productId, String summary) {
        record(actorId, "PRODUCT_UPDATED", productId, summary);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordProductSubmitted(Long actorId, Long productId, String summary) {
        record(actorId, "PRODUCT_SUBMITTED_FOR_AUDIT", productId, summary);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordProductAuditApproved(Long actorId, Long productId, String actorType, String summary) {
        record(actorId, "PRODUCT_AUDIT_APPROVED", productId, actorType, summary);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordProductAuditRejected(Long actorId, Long productId, String actorType, String summary) {
        record(actorId, "PRODUCT_AUDIT_REJECTED", productId, actorType, summary);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordProductListed(Long actorId, Long productId, String summary) {
        record(actorId, "PRODUCT_LISTED", productId, summary);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordProductDelisted(Long actorId, Long productId, String summary) {
        record(actorId, "PRODUCT_DELISTED", productId, summary);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordProductForceDelisted(Long actorId, Long productId, String summary) {
        record(actorId, "PRODUCT_FORCE_DELISTED", productId, "ADMIN", summary);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordProductImageUploaded(Long actorId, Long productId, String summary) {
        record(actorId, "PRODUCT_IMAGE_UPLOADED", productId, summary);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordProductImageDeleted(Long actorId, Long productId, String summary) {
        record(actorId, "PRODUCT_IMAGE_DELETED", productId, summary);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordProductImageReordered(Long actorId, Long productId, String summary) {
        record(actorId, "PRODUCT_IMAGE_REORDERED", productId, summary);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordProductImageCoverChanged(Long actorId, Long productId, String summary) {
        record(actorId, "PRODUCT_IMAGE_COVER_CHANGED", productId, summary);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordReservation(Long actorId, String actionType, Long reservationId, String summary) {
        record(actorId, actionType, reservationId, "USER", "RESERVATION", summary);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordReservationSystem(String actionType, Long reservationId, String summary) {
        record(null, actionType, reservationId, "SYSTEM", "RESERVATION", summary);
    }

    /**
     * Cleanup happens after the product transaction may have completed, so it
     * needs its own transaction. If the database is unavailable this method is
     * allowed to fail; the caller also logs the object key.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordImageCleanupFailure(Long actorId, Long productId, String summary) {
        record(actorId, "PRODUCT_IMAGE_FILE_CLEANUP_FAILED", productId, summary);
    }

    private void record(Long actorId, String actionType, Long productId, String summary) {
        record(actorId, actionType, productId, "USER", "PRODUCT", summary);
    }

    private void record(Long actorId, String actionType, Long businessId, String actorType, String summary) {
        record(actorId, actionType, businessId, actorType, "PRODUCT", summary);
    }

    private void record(Long actorId,
                        String actionType,
                        Long businessId,
                        String actorType,
                        String businessType,
                        String summary) {
        String safeSummary = summary == null ? "" : summary;
        if (safeSummary.length() > MAX_SUMMARY_LENGTH) {
            safeSummary = safeSummary.substring(0, MAX_SUMMARY_LENGTH);
        }
        jdbcTemplate.update("""
                INSERT INTO audit_logs
                    (id, actor_type, actor_id, action_type, business_type, business_id, summary)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, idGenerator.nextId(), actorType, actorId, actionType, businessType,
                businessId, safeSummary);
    }
}