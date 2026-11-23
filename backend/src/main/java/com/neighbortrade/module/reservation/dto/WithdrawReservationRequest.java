package com.neighbortrade.module.reservation.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public record WithdrawReservationRequest(
        @NotBlank @Size(max = 1000)
        String reason
) {
}