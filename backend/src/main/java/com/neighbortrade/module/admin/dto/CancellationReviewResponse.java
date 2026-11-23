package com.neighbortrade.module.admin.dto;

import java.time.Instant;
import java.util.List;

/** Read-only governance projection; no private arrangement address/contact fields. */
public final class CancellationReviewResponse {
    private CancellationReviewResponse() { }
    public record Summary(Long id, Long reservationId, Long productId, String productTitle,
            String buyerDisplayName, String sellerDisplayName, String requesterDisplayName,
            String requestReason, Instant deadlineAt, Instant escalatedAt) { }
    public record Notice(Long id, String notificationType, String deliveryStatus,
            Instant sentAt, Integer latestAttemptNo, String latestErrorCode) { }
    public record Task(Long id, Long notificationId, String status, int attemptCount,
            int maxAttempts, String idempotencyKey) { }
    public record Detail(Summary request, List<Notice> notices, List<Task> tasks) { }
}
