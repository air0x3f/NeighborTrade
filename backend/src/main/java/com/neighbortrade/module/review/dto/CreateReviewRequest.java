package com.neighbortrade.module.review.dto;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateReviewRequest(
        @NotNull @Min(1) @Max(5) @JsonDeserialize(using = ReviewRatingDeserializer.class) Integer rating,
        @Size(max = 2000) String content,
        @Min(1) @Max(5) @JsonDeserialize(using = ReviewRatingDeserializer.class) Integer accuracy,
        @Min(1) @Max(5) @JsonDeserialize(using = ReviewRatingDeserializer.class) Integer conditionMatch,
        @Min(1) @Max(5) @JsonDeserialize(using = ReviewRatingDeserializer.class) Integer communication,
        @Min(1) @Max(5) @JsonDeserialize(using = ReviewRatingDeserializer.class) Integer punctuality,
        @Min(1) @Max(5) @JsonDeserialize(using = ReviewRatingDeserializer.class) Integer fulfillment,
        @Size(max=5) java.util.List<@NotNull String> tags, Boolean anonymous, Boolean publicBody
) {
    public CreateReviewRequest(Integer rating,String content){
        this(rating,content,null,null,null,null,null,null,null,null);
    }
}
