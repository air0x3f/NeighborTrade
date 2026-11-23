package com.neighbortrade.module.reservation.dto;

public record ReservationImageResponse(
        Long id,
        String url,
        String mimeType,
        long fileSizeBytes,
        Integer widthPx,
        Integer heightPx,
        int sortOrder
) {
}