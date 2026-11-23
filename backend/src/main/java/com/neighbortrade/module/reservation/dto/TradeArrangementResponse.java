package com.neighbortrade.module.reservation.dto;

import java.time.Instant;

/** Participant-only contract. Sensitive address/contact values never appear in public product APIs. */
public record TradeArrangementResponse(
        Long id, Long reservationId, int versionNo, String status,
        String tradeMethod, Instant handoverAt, String handoverLocation,
        String shippingAddress, String contactNote, String importantTerms, String notes,
        boolean keyChange, Long createdBy,
        Instant buyerConfirmedAt, Instant sellerConfirmedAt, Instant confirmedAt,
        Instant supersededAt, String rejectionReason, Instant createdAt, Instant updatedAt,
        Instant handoverEndAt
) { }
