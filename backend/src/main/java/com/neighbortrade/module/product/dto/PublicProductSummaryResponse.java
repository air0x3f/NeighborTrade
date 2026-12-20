package com.neighbortrade.module.product.dto;

import com.neighbortrade.module.product.entity.Availability;
import com.neighbortrade.module.product.entity.ConditionCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record PublicProductSummaryResponse(
        Long id,
        String title,
        String descriptionSummary,
        BigDecimal price,
        ConditionCode conditionCode,
        String defectsSummary,
        String provinceCode,
        String cityCode,
        String districtCode,
        String locationText,
        Long categoryId,
        String categoryName,
        Long coverImageId,
        String coverImageUrl,
        Integer coverWidthPx,
        Integer coverHeightPx,
        LocalDateTime publishedAt,
        Availability availability,
        String intentType, String exchangeTerms,
        long sellerCompletedCount,
        BigDecimal sellerAverageRating,
        Integer sellerPositiveRate,
        boolean negotiable, boolean bundleOffer, long tradeVersion
) {
    public PublicProductSummaryResponse(Long id, String title, String descriptionSummary, BigDecimal price, ConditionCode conditionCode, String defectsSummary, String provinceCode, String cityCode, String districtCode, String locationText, Long categoryId, String categoryName, Long coverImageId, String coverImageUrl, Integer coverWidthPx, Integer coverHeightPx, LocalDateTime publishedAt, Availability availability, String intentType, String exchangeTerms, long sellerCompletedCount, BigDecimal sellerAverageRating, Integer sellerPositiveRate) {
        this(id, title, descriptionSummary, price, conditionCode, defectsSummary, provinceCode, cityCode, districtCode, locationText, categoryId, categoryName, coverImageId, coverImageUrl, coverWidthPx, coverHeightPx, publishedAt, availability, intentType, exchangeTerms, sellerCompletedCount, sellerAverageRating, sellerPositiveRate, false,false,1);
    }

    public PublicProductSummaryResponse(
                Long id, String title, String descriptionSummary, BigDecimal price, ConditionCode conditionCode,
                String defectsSummary, String provinceCode, String cityCode, String districtCode,
                String locationText, Long categoryId, String categoryName, Long coverImageId,
                String coverImageUrl, Integer coverWidthPx, Integer coverHeightPx,
                LocalDateTime publishedAt, Availability availability, String intentType,
                String exchangeTerms) {
        this(
                id, title, descriptionSummary, price, conditionCode, defectsSummary, provinceCode, cityCode, districtCode,
                locationText, categoryId, categoryName, coverImageId, coverImageUrl, coverWidthPx,
                coverHeightPx, publishedAt, availability, intentType, exchangeTerms, 0L, null, null);
    }

    public PublicProductSummaryResponse(Long id, String title, String descriptionSummary, BigDecimal price, ConditionCode conditionCode, String defectsSummary, String provinceCode, String cityCode, String districtCode, String locationText, Long categoryId, String categoryName, Long coverImageId, String coverImageUrl, Integer coverWidthPx, Integer coverHeightPx, LocalDateTime publishedAt, Availability availability) { this(id, title, descriptionSummary, price, conditionCode, defectsSummary, provinceCode, cityCode, districtCode, locationText, categoryId, categoryName, coverImageId, coverImageUrl, coverWidthPx, coverHeightPx, publishedAt, availability, "SALE", null); }

}