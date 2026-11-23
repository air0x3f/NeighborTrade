package com.neighbortrade.module.reservation.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CreateReservationRequest(
        @NotNull @Positive
        Long productId,

        @Size(max = 1000)
        String requestMessage
) {
}