package com.neighbortrade.module.product.dto;

import com.neighbortrade.module.product.entity.ConditionCode;

import java.math.BigDecimal;
import java.time.Instant;

public record AuditorProductSummaryResponse(
        Long id,
        String title,
        BigDecimal price,
        ConditionCode conditionCode,
        Long categoryId,
        String categoryName,
        String sellerDisplayName,
        Instant submittedAt,
        int imageCount,
        Long coverImageId,
        String coverPreviewUrl
) {
}