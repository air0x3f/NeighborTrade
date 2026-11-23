package com.neighbortrade.module.reservation.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.reservation.dto.ReservationDetailResponse;
import com.neighbortrade.module.reservation.dto.SellerReservationActionRequest;
import com.neighbortrade.module.reservation.service.ReservationService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seller/reservations/{reservationId}")
@PreAuthorize("hasRole('USER')")
public class SellerReservationController {

    private final ReservationService reservationService;

    public SellerReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @PostMapping("/accept")
    public ApiResponse<ReservationDetailResponse> accept(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long reservationId,
            @RequestBody(required = false) SellerReservationActionRequest request) {
        return ApiResponse.success(reservationService.accept(
                principal, reservationId, request == null ? null : request.message()));
    }

    @PostMapping("/reject")
    public ApiResponse<ReservationDetailResponse> reject(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long reservationId,
            @RequestBody(required = false) SellerReservationActionRequest request) {
        return ApiResponse.success(reservationService.reject(
                principal, reservationId, request == null ? null : request.message()));
    }
}