package com.neighbortrade.module.product.dto;

import com.neighbortrade.module.product.entity.AuditStatus;
import com.neighbortrade.module.product.entity.ListingStatus;

import java.time.Instant;

public record ProductWorkflowResponse(
        Long productId,
        AuditStatus auditStatus,
        ListingStatus listingStatus,
        Instant publishedAt,
        Instant delistedAt
) {
}