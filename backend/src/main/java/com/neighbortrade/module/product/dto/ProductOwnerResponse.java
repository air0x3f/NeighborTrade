package com.neighbortrade.module.product.dto;

import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.Availability;
import com.neighbortrade.module.product.entity.ConditionCode;
import com.neighbortrade.module.product.entity.ListingStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Owner-facing management projection. Contains workflow statuses needed by the
 * owner, but no password, JWT, audit-note or other internal credential data.
 */
public record ProductOwnerResponse(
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
        AuditStatus auditStatus,
        ListingStatus listingStatus,
        Availability availability,
        Instant publishedAt,
        Instant createdAt,
        Instant updatedAt,
        List<PublicProductImageResponse> images
,
        String intentType, String exchangeTerms,
        java.util.Map<String,Object> pricing
) {
    public ProductOwnerResponse(Long id, String title, String description, BigDecimal price, ConditionCode conditionCode, String defects, String usageDescription, String repairHistory, String provinceCode, String cityCode, String districtCode, String locationText, CategorySummary category, PublicSellerSummary seller, AuditStatus auditStatus, ListingStatus listingStatus, Availability availability, Instant publishedAt, Instant createdAt, Instant updatedAt, List<PublicProductImageResponse> images , String intentType, String exchangeTerms) {
        this(id, title, description, price, conditionCode, defects, usageDescription, repairHistory, provinceCode, cityCode, districtCode, locationText, category, seller, auditStatus, listingStatus, availability, publishedAt, createdAt, updatedAt, images, intentType, exchangeTerms, java.util.Map.of());
    }

    public ProductOwnerResponse(Long id, String title, String description, BigDecimal price, ConditionCode conditionCode, String defects, String usageDescription, String repairHistory, String provinceCode, String cityCode, String districtCode, String locationText, CategorySummary category, PublicSellerSummary seller, AuditStatus auditStatus, ListingStatus listingStatus, Availability availability, Instant publishedAt, Instant createdAt, Instant updatedAt, List<PublicProductImageResponse> images) { this(id, title, description, price, conditionCode, defects, usageDescription, repairHistory, provinceCode, cityCode, districtCode, locationText, category, seller, auditStatus, listingStatus, availability, publishedAt, createdAt, updatedAt, images, "SALE", null); }

}