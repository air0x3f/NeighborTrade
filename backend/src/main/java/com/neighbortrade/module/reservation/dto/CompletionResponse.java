package com.neighbortrade.module.reservation.dto;

import java.time.Instant;

/** A client echoes confirmationContext; it is a version guard, not an authentication secret. */
public record CompletionResponse(
        Long reservationId, String reservationStatus, String productStatus,
        Long effectiveArrangementId, String confirmationContext,
        Instant buyerConfirmedAt, Instant sellerConfirmedAt, Instant completedAt,
        boolean canConfirm, String blockReason
) { }
