package com.neighbortrade.module.review.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateReviewRequest(
        @NotNull @Min(1) @Max(5) @JsonDeserialize(using = ReviewRatingDeserializer.class) Integer rating,
        @Size(max = 2000) String content
) { }
