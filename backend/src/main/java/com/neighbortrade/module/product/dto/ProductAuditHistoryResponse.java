package com.neighbortrade.module.product.dto;

import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ListingStatus;

import java.time.Instant;
import java.util.List;

public record ProductAuditHistoryResponse(
        Long productId,
        AuditStatus auditStatus,
        ListingStatus listingStatus,
        boolean submitted,
        Instant submittedAt,
        List<ProductAuditRecordResponse> history
) {
}