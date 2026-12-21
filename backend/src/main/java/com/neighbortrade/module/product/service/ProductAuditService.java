package com.neighbortrade.module.product.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.product.domain.ProductStatePolicy;
import com.neighbortrade.module.product.dto.AuditorProductDetailResponse;
import com.neighbortrade.module.product.dto.AuditorProductImageResponse;
import com.neighbortrade.module.product.dto.AuditorProductSummaryResponse;
import com.neighbortrade.module.product.dto.CategorySummary;
import com.neighbortrade.module.product.dto.ProductAuditHistoryResponse;
import com.neighbortrade.module.product.dto.ProductAuditRecordResponse;
import com.neighbortrade.module.product.dto.PublicSellerSummary;
import com.neighbortrade.module.product.entity.AuditDecision;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.module.product.entity.ProductImage;
import com.neighbortrade.module.product.repository.ProductAuditQueryRepository;
import com.neighbortrade.module.product.repository.ProductImageRepository;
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
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
public class ProductAuditService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final ZoneOffset DB_ZONE = ZoneOffset.UTC;

    private final ProductWriteRepository productWriteRepository;
    private final ProductAuditQueryRepository auditQueryRepository;
    private final ProductReviewValidationService reviewValidationService;
    private final ReservationOccupancyRepository reservationOccupancyRepository;
    private final ProductReadRepository productReadRepository;
    private final ProductImageRepository productImageRepository;
    private final ProductImageStorage imageStorage;
    private final ProductStatePolicy statePolicy;
    private final AuditLogService auditLogService;
    private final SnowflakeIdGenerator idGenerator;

    public ProductAuditService(ProductWriteRepository productWriteRepository,
                               ProductAuditQueryRepository auditQueryRepository,
                               ProductReviewValidationService reviewValidationService,
                               ReservationOccupancyRepository reservationOccupancyRepository,
                               ProductReadRepository productReadRepository,
                               ProductImageRepository productImageRepository,
                               ProductImageStorage imageStorage,
                               ProductStatePolicy statePolicy,
                               AuditLogService auditLogService,
                               SnowflakeIdGenerator idGenerator) {
        this.productWriteRepository = productWriteRepository;
        this.auditQueryRepository = auditQueryRepository;
        this.reviewValidationService = reviewValidationService;
        this.reservationOccupancyRepository = reservationOccupancyRepository;
        this.productReadRepository = productReadRepository;
        this.productImageRepository = productImageRepository;
        this.imageStorage = imageStorage;
        this.statePolicy = statePolicy;
        this.auditLogService = auditLogService;
        this.idGenerator = idGenerator;
    }

    @Transactional
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'LISTING')")
    public ProductAuditHistoryResponse submit(AuthenticatedUser actor, Long productId) {
        ProductWriteRepository.LockedProduct product = lockOwned(actor, productId);
        if (product.auditStatus() == AuditStatus.APPROVED) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT,
                    "Approved products do not need a new audit submission");
        }
        if (product.listingStatus() == ListingStatus.LISTED
                || product.listingStatus() == ListingStatus.SOLD) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT,
                    "Only DRAFT or DELISTED products can be submitted for audit");
        }
        if (reservationOccupancyRepository.hasActiveReservation(productId)) {
            throw new ApiException(ErrorCode.PRODUCT_RESERVED);
        }
        if (auditQueryRepository.hasOpenSubmission(productId)) {
            throw new ApiException(ErrorCode.PRODUCT_ALREADY_SUBMITTED);
        }

        reviewValidationService.validateForSubmission(product);
        productWriteRepository.updateAuditStatus(productId, AuditStatus.PENDING);
        auditLogService.recordProductSubmitted(actor.id(), productId,
                "result=SUCCESS; auditStatus=PENDING; listingStatus=" + product.listingStatus());
        return historyResponse(productId);
    }

    @Transactional(readOnly = true)
    public ProductAuditHistoryResponse history(AuthenticatedUser actor, Long productId) {
        ProductReadRepository.ProductDetailRow product = productReadRepository.internalDetail(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (!Objects.equals(product.sellerId(), actor.id())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not own this product");
        }
        return historyResponse(productId);
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditorProductSummaryResponse> pending(AuthenticatedUser actor,
                                                               int page,
                                                               int size,
                                                               String sort) {
        requireAuditor(actor);
        if (page < 0) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "page must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "size must be between 1 and " + MAX_PAGE_SIZE);
        }
        String normalizedSort = sort == null || sort.isBlank()
                ? "oldest"
                : sort.trim().toLowerCase(Locale.ROOT);
        if (!"oldest".equals(normalizedSort) && !"newest".equals(normalizedSort)) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "sort must be oldest or newest");
        }
        return auditQueryRepository.findPendingPage(page, size, normalizedSort);
    }

    @Transactional(readOnly = true)
    public AuditorProductDetailResponse detail(AuthenticatedUser actor, Long productId) {
        requireAuditor(actor);
        if (!auditQueryRepository.hasOpenSubmission(productId)) {
            throw new ApiException(ErrorCode.NOT_FOUND, "Product is not awaiting audit");
        }
        ProductReadRepository.ProductDetailRow product = productReadRepository.internalDetail(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        List<AuditorProductImageResponse> images = productImageRepository
                .findByProductIdOrderBySortOrderAscIdAsc(productId)
                .stream()
                .map(image -> imageResponse(productId, image))
                .toList();
        return new AuditorProductDetailResponse(
                product.id(),
                product.title(),
                product.description(),
                product.price(),
                product.conditionCode(),
                product.defects(),
                product.usageDescription(),
                product.repairHistory(),
                product.provinceCode(),
                product.cityCode(),
                product.districtCode(),
                product.locationText(),
                new CategorySummary(product.categoryId(), product.categoryCode(), product.categoryName()),
                new PublicSellerSummary(product.sellerId(), product.sellerDisplayName()),
                product.auditStatus(),
                product.listingStatus(),
                statePolicy.availability(product.hasActiveReservation()),
                true,
                auditQueryRepository.latestSubmissionAt(productId).map(ProductAuditService::toInstant).orElse(null),
                images,
                auditQueryRepository.findHistory(productId));
    }

    @Transactional
    public ProductAuditHistoryResponse approve(AuthenticatedUser actor, Long productId, String note) {
        requireAuditor(actor);
        return decide(actor, productId, AuditDecision.APPROVED, normalize(note, 1000));
    }

    @Transactional
    public ProductAuditHistoryResponse reject(AuthenticatedUser actor, Long productId, String reason) {
        requireAuditor(actor);
        String safeReason = normalize(reason, 1000);
        if (safeReason == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "rejection reason is required");
        }
        return decide(actor, productId, AuditDecision.REJECTED, safeReason);
    }

    @Transactional(readOnly = true)
    public ManagedImageContent imageContent(AuthenticatedUser actor, Long productId, Long imageId) {
        requireAuditor(actor);
        if (!auditQueryRepository.hasOpenSubmission(productId)) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        ProductImage image = productImageRepository.findByIdAndProductId(imageId, productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        ProductImageStorage.StoredImageContent stored = imageStorage
                .load(image.getStorageProvider(), image.getBucketName(), image.getObjectKey())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        String detected = ImageFormatDetector.detect(stored.bytes())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (image.getMimeType() == null
                || !detected.equalsIgnoreCase(image.getMimeType().trim())) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        return new ManagedImageContent(stored.bytes(), detected);
    }

    private ProductAuditHistoryResponse decide(AuthenticatedUser actor,
                                               Long productId,
                                               AuditDecision decision,
                                               String note) {
        ProductWriteRepository.LockedProduct product = productWriteRepository.lockById(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (Objects.equals(actor.id(), product.sellerId())) {
            throw new ApiException(ErrorCode.PRODUCT_SELF_REVIEW_NOT_ALLOWED);
        }
        if (!auditQueryRepository.hasOpenSubmission(productId)) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT,
                    "Product is not awaiting audit");
        }
        if (product.auditStatus() != AuditStatus.PENDING) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT,
                    "Product audit status is not PENDING");
        }
        if (product.listingStatus() != ListingStatus.DRAFT
                && product.listingStatus() != ListingStatus.DELISTED) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT,
                    "Product listing status does not allow audit");
        }
        if (reservationOccupancyRepository.hasActiveReservation(productId)) {
            throw new ApiException(ErrorCode.PRODUCT_RESERVED);
        }
        if (decision == AuditDecision.APPROVED) {
            reviewValidationService.validateForSubmission(product);
        }

        int round = auditQueryRepository.nextAuditRound(productId);
        auditQueryRepository.insertDecision(
                idGenerator.nextId(), productId, actor.id(), round, decision,
                note, product.updatedAt());
        AuditStatus nextStatus = decision == AuditDecision.APPROVED
                ? AuditStatus.APPROVED
                : AuditStatus.REJECTED;
        productWriteRepository.updateAuditStatus(productId, nextStatus);

        String actorType = isAdmin(actor) ? "ADMIN" : "USER";
        String summary = "result=SUCCESS; decision=" + decision
                + "; auditRound=" + round
                + (note == null ? "" : "; note=" + note);
        if (decision == AuditDecision.APPROVED) {
            auditLogService.recordProductAuditApproved(actor.id(), productId, actorType, summary);
        } else {
            auditLogService.recordProductAuditRejected(actor.id(), productId, actorType, summary);
        }
        return historyResponse(productId);
    }

    private ProductAuditHistoryResponse historyResponse(Long productId) {
        ProductReadRepository.ProductDetailRow product = productReadRepository.internalDetail(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        List<ProductAuditRecordResponse> history = auditQueryRepository.findHistory(productId);
        boolean submitted = auditQueryRepository.hasOpenSubmission(productId);
        return new ProductAuditHistoryResponse(
                productId,
                product.auditStatus(),
                product.listingStatus(),
                submitted,
                auditQueryRepository.latestSubmissionAt(productId)
                        .map(ProductAuditService::toInstant).orElse(null),
                history);
    }

    private ProductWriteRepository.LockedProduct lockOwned(AuthenticatedUser actor, Long productId) {
        ProductWriteRepository.LockedProduct product = productWriteRepository.lockById(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (!Objects.equals(product.sellerId(), actor.id())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not own this product");
        }
        return product;
    }

    private static void requireAuditor(AuthenticatedUser actor) {
        if (actor == null || (!actor.roles().contains("AUDITOR") && !actor.roles().contains("ADMIN"))) {
            throw new ApiException(ErrorCode.FORBIDDEN);
        }
    }

    private static boolean isAdmin(AuthenticatedUser actor) {
        return actor.roles().contains("ADMIN");
    }

    private static AuditorProductImageResponse imageResponse(Long productId, ProductImage image) {
        return new AuditorProductImageResponse(
                image.getId(),
                "/api/auditor/products/" + productId + "/images/" + image.getId() + "/content",
                image.getMimeType(),
                image.getWidthPx(),
                image.getHeightPx(),
                image.getSortOrder(),
                image.isCover());
    }

    private static String normalize(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLength) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "text must not exceed " + maxLength + " characters");
        }
        return trimmed;
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(DB_ZONE).truncatedTo(ChronoUnit.MILLIS);
    }

    public record ManagedImageContent(byte[] bytes, String mimeType) {
    }
}