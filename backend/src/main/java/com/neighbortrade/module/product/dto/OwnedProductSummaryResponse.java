package com.neighbortrade.module.product.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record OwnedProductSummaryResponse(Long id, String title, BigDecimal price, String categoryName,
        String auditStatus, String listingStatus, String availability, String coverPreviewUrl,
        Instant createdAt, Instant updatedAt) { }
