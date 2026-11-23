package com.neighbortrade.module.reservation.dto;

import java.time.Instant;

public record ReservationDetailResponse(
        ReservationSummaryResponse summary,
        String requestMessage,
        String responseMessage,
        String closeReason,
        Instant respondedAt,
        ReservationSnapshotResponse snapshot
) {
}