package com.neighbortrade.module.notification.dto;

import java.time.Instant;

public record NotificationResponse(
        Long id,
        String notificationType,
        String title,
        String content,
        String businessType,
        @io.swagger.v3.oas.annotations.media.Schema(nullable=true) Long businessId,
        String deliveryStatus,
        Instant sentAt,
        Instant readAt,
        Instant createdAt
) {
}
