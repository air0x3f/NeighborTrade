package com.neighbortrade.module.product.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ForceDelistRequest(
        @NotBlank @Size(max = 1000) String reason
) {
}