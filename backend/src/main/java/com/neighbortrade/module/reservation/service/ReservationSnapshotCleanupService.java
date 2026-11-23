package com.neighbortrade.module.reservation.service;

import com.neighbortrade.module.product.service.ProductImageStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.util.List;

/**
 * Compensates object-store copies when the reservation transaction rolls back.
 * It checks the committed snapshot rows before deleting so a committed object
 * is never removed accidentally.
 */
@Service
public class ReservationSnapshotCleanupService {

    private static final Logger log = LoggerFactory.getLogger(ReservationSnapshotCleanupService.class);

    private final JdbcTemplate jdbcTemplate;
    private final ProductImageStorage imageStorage;

    public ReservationSnapshotCleanupService(JdbcTemplate jdbcTemplate,
                                             ProductImageStorage imageStorage) {
        this.jdbcTemplate = jdbcTemplate;
        this.imageStorage = imageStorage;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void cleanupIfUnreferenced(List<String> objectKeys) {
        if (objectKeys == null || objectKeys.isEmpty()) {
            return;
        }
        for (String objectKey : objectKeys) {
            try {
                Integer references = jdbcTemplate.queryForObject(
                        "SELECT (SELECT COUNT(*) FROM reservation_snapshot_images WHERE object_key=?) + (SELECT COUNT(*) FROM exchange_snapshot_images WHERE object_key=?)",
                        Integer.class, objectKey, objectKey);
                if (references != null && references > 0) {
                    continue;
                }
                imageStorage.delete(objectKey);
            } catch (IOException | RuntimeException ex) {
                log.error("Could not clean up reservation snapshot object {}", objectKey, ex);
            }
        }
    }
}