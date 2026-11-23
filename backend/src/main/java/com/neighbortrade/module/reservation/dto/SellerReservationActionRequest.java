package com.neighbortrade.module.reservation.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SellerReservationActionRequest(
        @Size(max = 1000)
        String message
) {
}