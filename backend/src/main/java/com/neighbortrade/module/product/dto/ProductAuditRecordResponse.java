package com.neighbortrade.module.product.dto;

import com.neighbortrade.module.product.entity.AuditDecision;

import java.time.Instant;

public record ProductAuditRecordResponse(
        Long id,
        int auditRound,
        AuditDecision decision,
        String note,
        Long auditorId,
        String auditorDisplayName,
        Instant decidedAt,
        Instant productUpdatedAt
) {
}