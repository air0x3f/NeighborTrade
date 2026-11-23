package com.neighbortrade.module.reservation.dto;

import java.time.Instant;

/** Public cancellation contract. Times are UTC instants and persistence records never escape the service. */
public record CancellationResponse(
        Long id,
        Long reservationId,
        Long requestedBy,
        String status,
        String requestReason,
        Long noticeNotificationId,
        Instant noticeSentAt,
        Instant deadlineAt,
        Instant reminded24hAt,
        Instant reminded40hAt,
        Instant escalatedAt,
        Long respondedBy,
        Instant respondedAt,
        Instant withdrawnAt,
        String resolutionNote,
        Instant createdAt
) { }
