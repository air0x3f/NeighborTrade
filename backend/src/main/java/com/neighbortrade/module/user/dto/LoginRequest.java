package com.neighbortrade.module.user.dto;

import com.neighbortrade.module.user.validation.ValidPassword;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank
        @Size(max = 254)
        String identifier,

        @NotBlank
        @ValidPassword
        String password
) {
}