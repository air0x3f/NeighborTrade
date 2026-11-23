package com.neighbortrade.module.product.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

public record ReorderImagesRequest(
        @NotNull
        @Size(min = 1, max = 9)
        List<@Valid @NotNull @Positive Long> imageIds
) {
}