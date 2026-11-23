package com.neighbortrade.module.user.dto;

import com.neighbortrade.module.user.validation.ValidPassword;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank
        @Size(min = 3, max = 50)
        @Pattern(regexp = "^[A-Za-z0-9_]+$", message = "username may contain only letters, digits and underscore")
        String username,

        @Email
        @Size(max = 254)
        String email,

        @Pattern(regexp = "^$|^\\+?[0-9]{6,20}$", message = "phone format is invalid")
        String phone,

        @NotBlank
        @ValidPassword
        String password,

        @NotBlank
        @Size(max = 100)
        String displayName
) {
}