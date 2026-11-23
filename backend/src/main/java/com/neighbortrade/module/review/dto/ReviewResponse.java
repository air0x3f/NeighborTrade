package com.neighbortrade.module.review.dto;

import java.time.Instant;

/** Restricted to the transaction participants or the current user's own sent/received history. */
public record ReviewResponse(Long id, Long reservationId, Long reviewerId, Long revieweeId,
                             int rating, String content, Instant createdAt) { }
