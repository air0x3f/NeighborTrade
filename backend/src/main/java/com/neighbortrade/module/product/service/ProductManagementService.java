package com.neighbortrade.module.product.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.module.product.dto.OwnedProductSummaryResponse;
import com.neighbortrade.module.product.repository.OwnerProductQueryRepository;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.common.id.SnowflakeIdGenerator;
import com.neighbortrade.module.product.domain.ProductStatePolicy;
import com.neighbortrade.module.product.dto.CategorySummary;
import com.neighbortrade.module.product.dto.CreateProductRequest;
import com.neighbortrade.module.product.dto.ProductOwnerResponse;
import com.neighbortrade.module.product.dto.PublicProductImageResponse;
import com.neighbortrade.module.product.dto.PublicSellerSummary;
import com.neighbortrade.module.product.dto.UpdateProductRequest;
import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ConditionCode;
import com.neighbortrade.module.product.entity.ListingStatus;
import com.neighbortrade.module.product.entity.Product;
import com.neighbortrade.module.product.repository.ProductAuditQueryRepository;
import com.neighbortrade.module.product.repository.ProductImageRepository;
import com.neighbortrade.module.product.repository.ProductReadRepository;
import com.neighbortrade.module.product.repository.ProductRepository;
import com.neighbortrade.module.product.repository.ProductWriteRepository;
import com.neighbortrade.module.product.repository.ReservationOccupancyRepository;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
public class ProductManagementService {

    private static final ZoneOffset DB_ZONE = ZoneOffset.UTC;

    private final ProductRepository productRepository;
    private final ProductWriteRepository productWriteRepository;
    private final ProductImageRepository productImageRepository;
    private final ProductReadRepository productReadRepository;
    private final ProductAuditQueryRepository productAuditQueryRepository;
    private final ReservationOccupancyRepository reservationOccupancyRepository;
    private final CategoryService categoryService;
    private final ProductStatePolicy statePolicy;
    private final AuditLogService auditLogService;
    private final SnowflakeIdGenerator idGenerator;
    private final OwnerProductQueryRepository ownerQuery;

    public ProductManagementService(ProductRepository productRepository,
                                    ProductWriteRepository productWriteRepository,
                                    ProductImageRepository productImageRepository,
                                    ProductReadRepository productReadRepository,
                                    ProductAuditQueryRepository productAuditQueryRepository,
                                    ReservationOccupancyRepository reservationOccupancyRepository,
                                    CategoryService categoryService,
                                    ProductStatePolicy statePolicy,
                                    AuditLogService auditLogService,
                                    SnowflakeIdGenerator idGenerator, OwnerProductQueryRepository ownerQuery) {
        this.productRepository = productRepository;
        this.productWriteRepository = productWriteRepository;
        this.productImageRepository = productImageRepository;
        this.productReadRepository = productReadRepository;
        this.productAuditQueryRepository = productAuditQueryRepository;
        this.reservationOccupancyRepository = reservationOccupancyRepository;
        this.categoryService = categoryService;
        this.statePolicy = statePolicy;
        this.auditLogService = auditLogService;
        this.idGenerator = idGenerator;
        this.ownerQuery = ownerQuery;
    }

    @Transactional(readOnly = true)
    public PageResponse<OwnedProductSummaryResponse> mine(AuthenticatedUser actor, int page, int size) {
        if (actor == null) throw new ApiException(ErrorCode.UNAUTHORIZED);
        if (page < 0 || size < 1 || size > 50) throw new ApiException(ErrorCode.VALIDATION_ERROR);
        return ownerQuery.page(actor.id(), page, size);
    }

    @Transactional
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'LISTING')")
    public ProductOwnerResponse create(AuthenticatedUser actor, CreateProductRequest request) {
        validatePublicCategory(request.categoryId());

        var intent=com.neighbortrade.module.product.domain.TradeIntent.validate(request.intentType(),request.exchangeTerms(),request.price());
        Product product = new Product();
        product.setIntentType(intent.type());product.setExchangeTerms(intent.terms());
        product.setId(idGenerator.nextId());
        product.setSellerId(actor.id());
        applyContent(product, request.categoryId(), request.title(), request.description(),
                request.price(), request.conditionCode(), request.defects(),
                request.usageDescription(), request.repairHistory(), request.provinceCode(),
                request.cityCode(), request.districtCode(), request.locationText());
        // Initial state is owned by the product workflow, never by request JSON.
        product.setAuditStatus(AuditStatus.PENDING);
        product.setListingStatus(ListingStatus.DRAFT);
        product.setPublishedAt(null);
        product.setDelistedAt(null);

        productRepository.saveAndFlush(product);
        productWriteRepository.assignSpace(product.getId(),actor.id(),request.spaceId(),request.membersOnly(),request.graduationUntil());
        productWriteRepository.configure(product.getId(),request.negotiable(),request.bundleOffer(),request.minOffer(),request.offerNote(),intent.type(),request.price(),request.deliveryMode());
        auditLogService.recordProductCreated(actor.id(), product.getId(),
                "result=SUCCESS; product created; auditStatus=PENDING; listingStatus=DRAFT");
        return ownerResponse(product.getId());
    }

    @Transactional
    @org.springframework.security.access.prepost.PreAuthorize("@accountAccessService.requireCapability(#p0, 'LISTING')")
    public ProductOwnerResponse update(AuthenticatedUser actor, Long productId, UpdateProductRequest request) {
        ProductWriteRepository.LockedProduct current = productWriteRepository.lockById(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (!Objects.equals(current.sellerId(), actor.id())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not own this product");
        }
        if (productAuditQueryRepository.hasOpenSubmission(productId)) {
            throw new ApiException(ErrorCode.PRODUCT_AUDIT_LOCKED);
        }

        // Product lock is held before this current read. This is the shared
        // products -> reservations protocol; no reservation lock is needed for
        // a write that is rejected when any active reservation exists.
        if (reservationOccupancyRepository.hasActiveReservation(productId)) {
            throw new ApiException(ErrorCode.PRODUCT_RESERVED);
        }

        validateEditableState(current);
        validatePublicCategory(request.categoryId());

        Instant actualUpdatedAt = toInstant(current.updatedAt());
        Instant expectedUpdatedAt = request.expectedUpdatedAt().truncatedTo(ChronoUnit.MILLIS);
        if (!expectedUpdatedAt.equals(actualUpdatedAt)) {
            throw new ApiException(ErrorCode.PRODUCT_VERSION_CONFLICT);
        }

        var intent=com.neighbortrade.module.product.domain.TradeIntent.validate(request.intentType(),request.exchangeTerms(),request.price());
        List<String> changedFields = changedFields(current, request);
        var oldIntent=productReadRepository.internalDetail(productId).orElseThrow();
        if(!Objects.equals(oldIntent.intentType(),intent.type()))changedFields.add("intentType");
        if(!Objects.equals(oldIntent.exchangeTerms(),intent.terms()))changedFields.add("exchangeTerms");
        AuditStatus previousAudit = current.auditStatus();
        AuditStatus nextAudit = previousAudit == AuditStatus.APPROVED
                ? AuditStatus.PENDING
                : previousAudit;

        productWriteRepository.updateContent(
                current,
                request.categoryId(),
                request.title().trim(),
                request.description(),
                request.price(),
                request.conditionCode(),
                normalizeOptional(request.defects()),
                normalizeOptional(request.usageDescription()),
                normalizeOptional(request.repairHistory()),
                request.provinceCode(),
                request.cityCode(),
                request.districtCode(),
                request.locationText().trim(),
                nextAudit, intent.type(), intent.terms());
        productWriteRepository.assignSpace(productId,actor.id(),request.spaceId(),request.membersOnly(),request.graduationUntil());
        productWriteRepository.configure(productId,request.negotiable(),request.bundleOffer(),request.minOffer(),request.offerNote(),intent.type(),request.price(),request.deliveryMode());

        String auditTransition = previousAudit + " -> " + nextAudit;
        String summary = "result=SUCCESS; product updated; changed=" + changedFields
                + "; auditStatus=" + auditTransition;
        auditLogService.recordProductUpdated(actor.id(), productId, summary);
        return ownerResponse(productId);
    }

    @Transactional(readOnly = true)
    public ProductOwnerResponse getMine(AuthenticatedUser actor, Long productId) {
        ProductReadRepository.ProductDetailRow row = productReadRepository.internalDetail(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (!Objects.equals(row.sellerId(), actor.id())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not own this product");
        }
        return ownerResponse(row);
    }

    private void validateEditableState(ProductWriteRepository.LockedProduct product) {
        if (product.listingStatus() == ListingStatus.SOLD) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT, "SOLD products cannot be edited");
        }
        if (product.listingStatus() == ListingStatus.LISTED) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT,
                    "A listed product must be delisted before editing");
        }
        if (!statePolicy.isEditable(product.listingStatus())) {
            throw new ApiException(ErrorCode.PRODUCT_STATE_CONFLICT);
        }
    }

    private void validatePublicCategory(Long categoryId) {
        Set<Long> publicCategoryIds = categoryService.getPublicCategoryIds();
        if (!publicCategoryIds.contains(categoryId)) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "categoryId must identify an active public category");
        }
    }

    private void applyContent(Product product,
                              Long categoryId,
                              String title,
                              String description,
                              java.math.BigDecimal price,
                              ConditionCode conditionCode,
                              String defects,
                              String usageDescription,
                              String repairHistory,
                              String provinceCode,
                              String cityCode,
                              String districtCode,
                              String locationText) {
        product.setCategoryId(categoryId);
        product.setTitle(title.trim());
        product.setDescription(description);
        product.setPrice(price);
        product.setConditionCode(conditionCode);
        product.setDefects(normalizeOptional(defects));
        product.setUsageDescription(normalizeOptional(usageDescription));
        product.setRepairHistory(normalizeOptional(repairHistory));
        product.setProvinceCode(provinceCode);
        product.setCityCode(cityCode);
        product.setDistrictCode(districtCode);
        product.setLocationText(locationText.trim());
    }

    private List<String> changedFields(ProductWriteRepository.LockedProduct product,
                                       UpdateProductRequest request) {
        List<String> changed = new ArrayList<>();
        if (!Objects.equals(product.categoryId(), request.categoryId())) {
            changed.add("categoryId");
        }
        if (!Objects.equals(product.title(), request.title().trim())) {
            changed.add("title");
        }
        if (!Objects.equals(product.description(), request.description())) {
            changed.add("description");
        }
        if (product.price() == null || product.price().compareTo(request.price()) != 0) {
            changed.add("price");
        }
        if (product.conditionCode() != request.conditionCode()) {
            changed.add("conditionCode");
        }
        if (!Objects.equals(product.defects(), normalizeOptional(request.defects()))) {
            changed.add("defects");
        }
        if (!Objects.equals(product.usageDescription(), normalizeOptional(request.usageDescription()))) {
            changed.add("usageDescription");
        }
        if (!Objects.equals(product.repairHistory(), normalizeOptional(request.repairHistory()))) {
            changed.add("repairHistory");
        }
        if (!Objects.equals(product.provinceCode(), request.provinceCode())) {
            changed.add("provinceCode");
        }
        if (!Objects.equals(product.cityCode(), request.cityCode())) {
            changed.add("cityCode");
        }
        if (!Objects.equals(product.districtCode(), request.districtCode())) {
            changed.add("districtCode");
        }
        if (!Objects.equals(product.locationText(), request.locationText().trim())) {
            changed.add("locationText");
        }
        return changed;
    }

    private ProductOwnerResponse ownerResponse(Long productId) {
        ProductReadRepository.ProductDetailRow row = productReadRepository.internalDetail(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        return ownerResponse(row);
    }

    private ProductOwnerResponse ownerResponse(ProductReadRepository.ProductDetailRow row) {
        List<PublicProductImageResponse> images = productImageRepository
                .findByProductIdOrderBySortOrderAscIdAsc(row.id())
                .stream()
                .map(image -> new PublicProductImageResponse(
                        image.getId(),
                        "/api/products/" + row.id() + "/images/" + image.getId(),
                        image.getMimeType(),
                        image.getWidthPx(),
                        image.getHeightPx(),
                        image.getSortOrder(),
                        image.isCover()))
                .toList();

        return new ProductOwnerResponse(
                row.id(),
                row.title(),
                row.description(),
                row.price(),
                row.conditionCode(),
                row.defects(),
                row.usageDescription(),
                row.repairHistory(),
                row.provinceCode(),
                row.cityCode(),
                row.districtCode(),
                row.locationText(),
                new CategorySummary(row.categoryId(), row.categoryCode(), row.categoryName()),
                new PublicSellerSummary(row.sellerId(), row.sellerDisplayName()),
                row.auditStatus(),
                row.listingStatus(),
                statePolicy.availability(row.hasActiveReservation()),
                toInstant(row.publishedAt()),
                toInstant(row.createdAt()),
                toInstant(row.updatedAt()),
                images, row.intentType(),row.exchangeTerms(),productReadRepository.pricing(row.id(),true));
    }

    private static String normalizeOptional(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(DB_ZONE).truncatedTo(ChronoUnit.MILLIS);
    }
}
