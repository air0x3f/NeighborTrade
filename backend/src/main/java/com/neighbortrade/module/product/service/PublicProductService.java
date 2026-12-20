package com.neighbortrade.module.product.service;

import com.neighbortrade.module.product.domain.PublicProductQuery;
import com.neighbortrade.module.product.domain.AvailabilityFilter;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.product.domain.ProductStatePolicy;
import com.neighbortrade.module.product.domain.ProductVisibilityPolicy;
import com.neighbortrade.module.product.dto.CategorySummary;
import com.neighbortrade.module.product.dto.PublicProductDetailResponse;
import com.neighbortrade.module.product.dto.PublicProductImageResponse;
import com.neighbortrade.module.product.dto.PublicProductSummaryResponse;
import com.neighbortrade.module.product.dto.PublicSellerSummary;
import com.neighbortrade.module.product.entity.Availability;
import com.neighbortrade.module.product.entity.ConditionCode;
import com.neighbortrade.module.product.repository.ProductImageRepository;
import com.neighbortrade.module.product.repository.ProductReadRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class PublicProductService {

    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_KEYWORD_LENGTH = 100;
    private static final Set<String> SORTS = Set.of("newest", "oldest", "price_asc", "price_desc");

    private final ProductReadRepository productReadRepository;
    private final ProductImageRepository productImageRepository;
    private final CategoryService categoryService;
    private final ProductVisibilityPolicy visibilityPolicy;
    private final ProductStatePolicy statePolicy;

    public PublicProductService(ProductReadRepository productReadRepository,
                                ProductImageRepository productImageRepository,
                                CategoryService categoryService,
                                ProductVisibilityPolicy visibilityPolicy,
                                ProductStatePolicy statePolicy) {
        this.productReadRepository = productReadRepository;
        this.productImageRepository = productImageRepository;
        this.categoryService = categoryService;
        this.visibilityPolicy = visibilityPolicy;
        this.statePolicy = statePolicy;
    }

    @Transactional(readOnly = true)
    public PageResponse<PublicProductSummaryResponse> list(int page,
                                                           int size,
                                                           String keyword,
                                                           Long categoryId,
                                                           String provinceCode,
                                                           String cityCode,
                                                           String conditionCode,
                                                           String availability,
                                                           String sort) {
        return list(page,size,keyword,categoryId,provinceCode,cityCode,conditionCode,availability,sort,null);
    }
    @Transactional(readOnly=true)
    public PageResponse<PublicProductSummaryResponse> list(int page,int size,String keyword,Long categoryId,String provinceCode,String cityCode,String conditionCode,String availability,String sort,String intentType) {
        return list(page, size, keyword, categoryId, provinceCode, cityCode, conditionCode,
                availability, sort, intentType, null, null);
    }

    @Transactional(readOnly = true)
    public PageResponse<PublicProductSummaryResponse> list(
            int page, int size, String keyword, Long categoryId, String provinceCode, String cityCode,
            String conditionCode, String availability, String sort, String intentType,
            Long sellerId, Long excludeProductId) {
        return list(page, size, keyword, categoryId, provinceCode, cityCode, conditionCode, availability,
                sort, intentType, sellerId, excludeProductId, null, null, null);
    }

    private static java.math.BigDecimal amount(String value) {
        if (value == null) return null;
        if (!value.matches("[0-9]{1,8}(\\.[0-9]{1,2})?")) throw validation("Invalid price");
        return new java.math.BigDecimal(value);
    }

    @Transactional(readOnly = true)
    public PageResponse<PublicProductSummaryResponse> list(
            int page, int size, String keyword, Long categoryId, String provinceCode, String cityCode,
            String conditionCode, String availability, String sort, String intentType,
            Long sellerId, Long excludeProductId, String minPrice, String maxPrice, Integer publishedDays) {
        return browse(page,size,keyword,categoryId,provinceCode,cityCode,conditionCode,availability,sort,intentType,
                sellerId,excludeProductId,minPrice,maxPrice,publishedDays,false);
    }

    @Transactional(readOnly = true)
    public PageResponse<PublicProductSummaryResponse> browse(
            int page, int size, String keyword, Long categoryId, String provinceCode, String cityCode,
            String conditionCode, String availability, String sort, String intentType,
            Long sellerId, Long excludeProductId, String minPrice, String maxPrice, Integer publishedDays, boolean storefront) {
        return browse(page,size,keyword,categoryId,provinceCode,cityCode,conditionCode,availability,sort,intentType,
                sellerId,excludeProductId,minPrice,maxPrice,publishedDays,storefront,false);
    }

    @Transactional(readOnly = true)
    public PageResponse<PublicProductSummaryResponse> browse(
            int page, int size, String keyword, Long categoryId, String provinceCode, String cityCode,
            String conditionCode, String availability, String sort, String intentType,
            Long sellerId, Long excludeProductId, String minPrice, String maxPrice, Integer publishedDays, boolean storefront, boolean negotiable) {
        return browse(page,size,keyword,categoryId,provinceCode,cityCode,conditionCode,availability,sort,intentType,
                sellerId,excludeProductId,minPrice,maxPrice,publishedDays,storefront,negotiable,null);
    }

    @Transactional(readOnly = true)
    public PageResponse<PublicProductSummaryResponse> browse(
            int page, int size, String keyword, Long categoryId, String provinceCode, String cityCode,
            String conditionCode, String availability, String sort, String intentType,
            Long sellerId, Long excludeProductId, String minPrice, String maxPrice, Integer publishedDays, boolean storefront, boolean negotiable, String deliveryMode) {
        if(deliveryMode!=null && !java.util.Set.of("MEET","MAIL","ANY").contains(deliveryMode)) throw validation("Invalid delivery mode");
        var low = amount(minPrice);
        var high = amount(maxPrice);
        if (low != null && high != null && low.compareTo(high) > 0) throw validation("Invalid price range");
        if (publishedDays != null && !Set.of(1,3,7,30).contains(publishedDays)) throw validation("Invalid days");
        if (sellerId != null && sellerId <= 0) throw validation("sellerId must be positive");
        if (excludeProductId != null && (sellerId == null || excludeProductId <= 0)) {
            throw validation("excludeProductId requires a seller and a positive product id");
        }
        if(intentType!=null && !Set.of("SALE","GIFT","EXCHANGE").contains(intentType))throw validation("Invalid intentType");
        if (page < 0) {
            throw validation("page must be greater than or equal to 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw validation("size must be between 1 and " + MAX_PAGE_SIZE);
        }
        String normalizedKeyword = normalizeKeyword(keyword);
        String normalizedProvince = normalizeRegionCode(provinceCode, "provinceCode");
        String normalizedCity = normalizeRegionCode(cityCode, "cityCode");
        String normalizedCondition = normalizeCondition(conditionCode);
        AvailabilityFilter filter = AvailabilityFilter.from(availability)
                .orElseThrow(() -> validation("availability must be FREE, RESERVED or ALL"));
        String normalizedSort = sort == null || sort.isBlank()
                ? "newest"
                : sort.trim().toLowerCase(Locale.ROOT);
        if (!SORTS.contains(normalizedSort)) {
            throw validation("sort must be newest, oldest, price_asc or price_desc");
        }
        if (categoryId != null && categoryId <= 0) {
            throw validation("categoryId must be positive");
        }

        if (sellerId != null && !storefront) {
            size = Math.min(size, 6);
            normalizedSort = "newest";
        }
        Set<Long> publicCategoryIds = categoryService.getPublicCategoryIds();
        if (categoryId != null && !publicCategoryIds.contains(categoryId)) {
            return PageResponse.of(List.of(), page, size, 0);
        }

        PublicProductQuery query = new PublicProductQuery(
                page,
                size,
                normalizedKeyword,
                categoryId,
                normalizedProvince,
                normalizedCity,
                normalizedCondition,
                filter,
                normalizedSort, intentType, sellerId, excludeProductId, low, high, publishedDays, negotiable, deliveryMode);
        return productReadRepository.findPublicPage(query, publicCategoryIds);
    }

    @Transactional(readOnly = true)
    public PublicProductDetailResponse detail(Long productId) {
        if (productId == null || productId <= 0) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        ProductReadRepository.ProductDetailRow row = productReadRepository.findDetail(productId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        Set<Long> publicCategoryIds = categoryService.getPublicCategoryIds();
        boolean categoryPublic = row.categoryActive() && publicCategoryIds.contains(row.categoryId());
        boolean visible = visibilityPolicy.isPubliclyVisible(
                new ProductVisibilityPolicy.ProductVisibilitySnapshot(
                        row.auditStatus(),
                        row.listingStatus(),
                        row.sellerStatus(),
                        categoryPublic,
                        row.hasCompletedReservation()));
        if (!visible) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }

        List<PublicProductImageResponse> images = productImageRepository
                .findByProductIdOrderBySortOrderAscIdAsc(productId)
                .stream()
                .map(image -> new PublicProductImageResponse(
                        image.getId(),
                        imageUrl(productId, image.getId()),
                        image.getMimeType(),
                        image.getWidthPx(),
                        image.getHeightPx(),
                        image.getSortOrder(),
                        image.isCover()))
                .toList();

        Availability availability = statePolicy.availability(row.hasActiveReservation());
        var stats = productReadRepository.findSellerStats(row.sellerId());
        return new PublicProductDetailResponse(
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
                images,
                row.publishedAt(),
                availability, row.intentType(), row.exchangeTerms(),
                stats.completedCount(), stats.averageRating(), stats.positiveRate(),productReadRepository.pricing(row.id(), false));
    }

    private static String normalizeKeyword(String keyword) {
        if (keyword == null) {
            return null;
        }
        String value = keyword.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (value.length() > MAX_KEYWORD_LENGTH) {
            throw validation("keyword must not exceed " + MAX_KEYWORD_LENGTH + " characters");
        }
        return value;
    }

    private static String normalizeRegionCode(String code, String field) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String value = code.trim();
        if (!value.matches("\\d{6}")) {
            throw validation(field + " must be a 6-digit code");
        }
        return value;
    }

    private static String normalizeCondition(String condition) {
        if (condition == null || condition.isBlank()) {
            return null;
        }
        return ConditionCode.from(condition)
                .map(Enum::name)
                .orElseThrow(() -> validation("conditionCode is invalid"));
    }

    private static ApiException validation(String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, message);
    }

    private static String imageUrl(Long productId, Long imageId) {
        return "/api/products/" + productId + "/images/" + imageId;
    }
}