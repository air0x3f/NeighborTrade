package com.neighbortrade.module.reservation.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record ReservationSummaryResponse(
        Long id,
        Long productId,
        Long buyerId,
        Long sellerId,
        String buyerDisplayName,
        String sellerDisplayName,
        String status,
        String productTitle,
        BigDecimal productPrice,
        Instant createdAt,
        Instant respondByAt,
        Instant acceptedAt,
        Instant closedAt
) {
}