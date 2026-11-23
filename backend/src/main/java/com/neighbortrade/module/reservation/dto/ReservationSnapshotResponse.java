package com.neighbortrade.module.reservation.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record ReservationSnapshotResponse(
        Long id,
        Long productId,
        Long sellerId,
        String categoryName,
        String title,
        String description,
        BigDecimal price,
        String conditionCode,
        String defects,
        String usageDescription,
        String repairHistory,
        String provinceCode,
        String cityCode,
        String districtCode,
        String locationText,
        Instant capturedAt,
        List<ReservationImageResponse> images
,
        String intentType, String exchangeTerms
) {
    public ReservationSnapshotResponse(Long id, Long productId, Long sellerId, String categoryName, String title, String description, BigDecimal price, String conditionCode, String defects, String usageDescription, String repairHistory, String provinceCode, String cityCode, String districtCode, String locationText, Instant capturedAt, List<ReservationImageResponse> images) { this(id, productId, sellerId, categoryName, title, description, price, conditionCode, defects, usageDescription, repairHistory, provinceCode, cityCode, districtCode, locationText, capturedAt, images, "SALE", null); }

}