package com.neighbortrade.module.product.domain;

/**
 * Validated, immutable query used by the public product read repository.
 */
public record PublicProductQuery(
        int page,
        int size,
        String keyword,
        Long categoryId,
        String provinceCode,
        String cityCode,
        String conditionCode,
        AvailabilityFilter availability,
        String sort,
        String intentType,
        Long sellerId,
        Long excludeProductId,
        java.math.BigDecimal minPrice,
        java.math.BigDecimal maxPrice,
        Integer publishedDays
) {
    public PublicProductQuery(int page, int size, String keyword, Long categoryId, String provinceCode,
                              String cityCode, String conditionCode, AvailabilityFilter availability,
                              String sort, String intentType, Long sellerId, Long excludeProductId) {
        this(page, size, keyword, categoryId, provinceCode, cityCode, conditionCode, availability,
                sort, intentType, sellerId, excludeProductId, null, null, null);
    }
    public PublicProductQuery(int page, int size, String keyword, Long categoryId, String provinceCode,
                              String cityCode, String conditionCode, AvailabilityFilter availability,
                              String sort, String intentType) {
        this(page, size, keyword, categoryId, provinceCode, cityCode, conditionCode,
                availability, sort, intentType, null, null);
    }

    public PublicProductQuery(int page, int size, String keyword, Long categoryId, String provinceCode, String cityCode, String conditionCode, AvailabilityFilter availability, String sort) { this(page, size, keyword, categoryId, provinceCode, cityCode, conditionCode, availability, sort, null); }

}
