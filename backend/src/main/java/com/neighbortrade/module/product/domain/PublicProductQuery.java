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
        String sort
,
        String intentType
) {
    public PublicProductQuery(int page, int size, String keyword, Long categoryId, String provinceCode, String cityCode, String conditionCode, AvailabilityFilter availability, String sort) { this(page, size, keyword, categoryId, provinceCode, cityCode, conditionCode, availability, sort, null); }

}
