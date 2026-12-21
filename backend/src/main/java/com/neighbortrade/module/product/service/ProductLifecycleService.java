package com.neighbortrade.module.product.service;

import com.neighbortrade.module.product.engagement.ProductPriceAlerts;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.product.dto.ProductWorkflowResponse;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.module.product.repository.ProductReadRepository;
import com.neighbortrade.module.product.repository.ProductWriteRepository;
import com.neighbortrade.module.product.repository.ReservationOccupancyRepository;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Service
public class ProductLifecycleService {

    private static final ZoneOffset DB_ZONE = ZoneOffset.UTC;

    private final ProductWriteRepository productWriteRepository;
    private final ProductReadRepository productReadRepository;
    private final ReservationOccupancyRepository reservationOccupancyRepository;
    private final ProductReviewValidationService reviewValidationService;
    private final AuditLogService auditLogService;
    private final com.neighbortrade.module.product.engagement.SocialNotices social;
    private final ProductPriceAlerts priceAlerts;

    public ProductLifecycleService(ProductWriteRepository productWriteRepository,
                                   ProductReadRepository productReadRepository,
                                   ReservationOccupancyRepository reservationOccupancyRepository,
                                   ProductReviewValidationService reviewValidationService,
                                   AuditLogService auditLogService, ProductPriceAlerts priceAlerts, com.neighbortrade.module.product.engagement.SocialNotices social) {
        this.social=social;
        this.priceAlerts = priceAlerts;
        this.productWriteRepository = productWriteRepository;
        this.productReadRepository = productReadRepository;
        this.reservationOccupancyRepository = reservationOccupancyRepository;
        this.reviewValidationService = reviewValidationService;
        this.auditLogService = auditLogService;
    }

    @Transactional
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'LISTING')")
    public ProductWorkflowResponse list(AuthenticatedUser actor, Long productId) {
        ProductWriteRepository.LockedProduct product = lockOwned(actor, productId);
        if (product.listingStatus() == ListingStatus.SOLD) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT, "SOLD products cannot be listed");
        }
        if (product.listingStatus() == ListingStatus.LISTED) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT, "Product is already listed");
        }
        if (product.auditStatus() != AuditStatus.APPROVED) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT,
                    "Product must be approved before listing");
        }
        if (product.listingStatus() != ListingStatus.DRAFT
                && product.listingStatus() != ListingStatus.DELISTED) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT,
                    "Product listing status does not allow listing");
        }
        if (reservationOccupancyRepository.hasActiveReservation(productId)) {
            throw new ApiException(ErrorCode.PRODUCT_RESERVED);
        }
        reviewValidationService.validateForListing(product);

        productWriteRepository.listProduct(productId);
        priceAlerts.listed(productId);
        social.listed(productId);
        auditLogService.recordProductListed(actor.id(), productId,
                "result=SUCCESS; listingStatus=LISTED; previous=" + product.listingStatus());
        return workflowResponse(productId);
    }

    @Transactional
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'LISTING')")
    public ProductWorkflowResponse delist(AuthenticatedUser actor, Long productId) {
        ProductWriteRepository.LockedProduct product = lockOwned(actor, productId);
        if (product.listingStatus() == ListingStatus.SOLD) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT, "SOLD products cannot be delisted");
        }
        if (product.auditStatus() != AuditStatus.APPROVED) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT,
                    "Only approved products can be delisted");
        }
        if (product.listingStatus() != ListingStatus.LISTED) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT, "Product is not listed");
        }
        if (reservationOccupancyRepository.hasActiveReservation(productId)) {
            throw new ApiException(ErrorCode.PRODUCT_RESERVED);
        }

        productWriteRepository.delistProduct(productId);
        auditLogService.recordProductDelisted(actor.id(), productId,
                "result=SUCCESS; listingStatus=DELISTED; previous=LISTED");
        return workflowResponse(productId);
    }

    @Transactional
    public ProductWorkflowResponse forceDelist(AuthenticatedUser actor, Long productId, String reason) {
        if (actor == null || !actor.roles().contains("ADMIN")) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
        String safeReason = normalizeReason(reason);
        ProductWriteRepository.LockedProduct product = productWriteRepository.lockById(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (product.listingStatus() == ListingStatus.SOLD) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT, "SOLD products cannot be delisted");
        }
        if (product.listingStatus() != ListingStatus.LISTED) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT, "Product is not listed");
        }
        if (reservationOccupancyRepository.hasActiveReservation(productId)) {
            throw new ApiException(ErrorCode.PRODUCT_RESERVED);
        }

        productWriteRepository.delistProduct(productId);
        auditLogService.recordProductForceDelisted(actor.id(), productId,
                "result=SUCCESS; listingStatus=DELISTED; previous=LISTED; reason=" + safeReason);
        return workflowResponse(productId);
    }

    private ProductWriteRepository.LockedProduct lockOwned(AuthenticatedUser actor, Long productId) {
        ProductWriteRepository.LockedProduct product = productWriteRepository.lockById(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (!Objects.equals(product.sellerId(), actor.id())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not own this product");
        }
        return product;
    }

    private ProductWorkflowResponse workflowResponse(Long productId) {
        ProductReadRepository.ProductDetailRow row = productReadRepository.internalDetail(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        return new ProductWorkflowResponse(
                row.id(),
                row.auditStatus(),
                row.listingStatus(),
                toInstant(row.publishedAt()),
                toInstant(row.delistedAt()));
    }

    private static String normalizeReason(String reason) {
        if (reason == null || reason.trim().isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "force-delist reason is required");
        }
        String trimmed = reason.trim();
        if (trimmed.length() > 1000) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "reason must not exceed 1000 characters");
        }
        return trimmed;
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(DB_ZONE).truncatedTo(ChronoUnit.MILLIS);
    }
}