package com.neighbortrade.module.product.service;

import com.neighbortrade.module.product.repository.ProductImageWriteRepository;
import com.neighbortrade.module.product.repository.ProductWriteRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;

/**
 * Deletes a physical image only after verifying, under the product row lock,
 * that no committed product_images row still references the object. This also
 * prevents an old rollback cleanup from deleting a file that a retry has just
 * reused.
 */
@Service
public class ProductImageCleanupService {

    private static final Logger log = LoggerFactory.getLogger(ProductImageCleanupService.class);

    private final ProductWriteRepository productWriteRepository;
    private final ProductImageWriteRepository imageWriteRepository;
    private final ProductImageStorage imageStorage;
    private final AuditLogService auditLogService;

    public ProductImageCleanupService(ProductWriteRepository productWriteRepository,
                                      ProductImageWriteRepository imageWriteRepository,
                                      ProductImageStorage imageStorage,
                                      AuditLogService auditLogService) {
        this.productWriteRepository = productWriteRepository;
        this.imageWriteRepository = imageWriteRepository;
        this.imageStorage = imageStorage;
        this.auditLogService = auditLogService;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deleteIfUnreferenced(Long actorId, Long productId, String objectKey, String reason) {
        try {
            if (productWriteRepository.lockById(productId).isEmpty()) {
                log.warn("Image cleanup skipped because product {} no longer exists; object {}",
                        productId, objectKey);
                return;
            }
            if (imageWriteRepository.countByObjectKey(productId, objectKey) > 0) {
                return;
            }
            imageStorage.delete(objectKey);
        } catch (PessimisticLockingFailureException | QueryTimeoutException ex) {
            // Deadlocks and lock-wait timeouts must never be swallowed, even in
            // post-commit cleanup. Propagate so the caller/container sees them.
            throw ex;
        } catch (IOException | RuntimeException ex) {
            String summary = "result=FAILED; objectKey=" + objectKey + "; reason=" + reason;
            try {
                auditLogService.recordImageCleanupFailure(actorId, productId, summary);
            } catch (RuntimeException auditFailure) {
                log.error("Image cleanup audit failed for product {} object {}", productId, objectKey,
                        auditFailure);
            }
            log.error("Image cleanup failed for product {} object {}", productId, objectKey, ex);
        }
    }
}