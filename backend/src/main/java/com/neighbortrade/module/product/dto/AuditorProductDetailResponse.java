package com.neighbortrade.module.product.dto;

import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.Availability;
import com.neighbortrade.module.product.entity.ConditionCode;
import com.neighbortrade.module.product.entity.ListingStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record AuditorProductDetailResponse(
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
        boolean submitted,
        Instant submittedAt,
        List<AuditorProductImageResponse> images,
        List<ProductAuditRecordResponse> history
) {
}