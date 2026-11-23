package com.neighbortrade.module.review.dto;

import java.math.BigDecimal;

/** Public aggregate only; averageRating is null when no valid completed-transaction reviews exist. */
public record ReviewSummaryResponse(Long userId, long totalCount, BigDecimal averageRating,
        long oneStarCount, long twoStarCount, long threeStarCount, long fourStarCount, long fiveStarCount) { }
