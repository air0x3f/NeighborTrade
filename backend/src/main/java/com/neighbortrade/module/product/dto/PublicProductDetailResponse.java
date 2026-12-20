package com.neighbortrade.module.product.dto;

import com.neighbortrade.module.product.entity.Availability;
import com.neighbortrade.module.product.entity.ConditionCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record PublicProductDetailResponse(
        Long id,
        String title,
        String description,
        BigDecimal price,
        ConditionCode conditionCode,
        String defects,
        String usageDescription,
        String repairHistory,
        String provinceCode,
        String cityCode,
        String districtCode,
        String locationText,
        CategorySummary category,
        PublicSellerSummary seller,
        List<PublicProductImageResponse> images,
        LocalDateTime publishedAt,
        Availability availability,
        String intentType, String exchangeTerms,
        long sellerCompletedCount,
        BigDecimal sellerAverageRating,
        Integer sellerPositiveRate,
        java.util.Map<String,Object> pricing
) {
    public PublicProductDetailResponse(Long id, String title, String description, BigDecimal price, ConditionCode conditionCode, String defects, String usageDescription, String repairHistory, String provinceCode, String cityCode, String districtCode, String locationText, CategorySummary category, PublicSellerSummary seller, List<PublicProductImageResponse> images, LocalDateTime publishedAt, Availability availability, String intentType, String exchangeTerms, long sellerCompletedCount, BigDecimal sellerAverageRating, Integer sellerPositiveRate) {
        this(id, title, description, price, conditionCode, defects, usageDescription, repairHistory, provinceCode, cityCode, districtCode, locationText, category, seller, images, publishedAt, availability, intentType, exchangeTerms, sellerCompletedCount, sellerAverageRating, sellerPositiveRate, java.util.Map.of());
    }

    public PublicProductDetailResponse(
                Long id, String title, String description, BigDecimal price, ConditionCode conditionCode, String defects,
                String usageDescription, String repairHistory, String provinceCode, String cityCode,
                String districtCode, String locationText, CategorySummary category,
                PublicSellerSummary seller, List<PublicProductImageResponse> images,
                LocalDateTime publishedAt, Availability availability, String intentType,
                String exchangeTerms) {
        this(
                id, title, description, price, conditionCode, defects, usageDescription, repairHistory, provinceCode,
                cityCode, districtCode, locationText, category, seller, images, publishedAt, availability,
                intentType, exchangeTerms, 0L, null, null);
    }

    public PublicProductDetailResponse(Long id, String title, String description, BigDecimal price, ConditionCode conditionCode, String defects, String usageDescription, String repairHistory, String provinceCode, String cityCode, String districtCode, String locationText, CategorySummary category, PublicSellerSummary seller, List<PublicProductImageResponse> images, LocalDateTime publishedAt, Availability availability) { this(id, title, description, price, conditionCode, defects, usageDescription, repairHistory, provinceCode, cityCode, districtCode, locationText, category, seller, images, publishedAt, availability, "SALE", null); }

}