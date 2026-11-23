package com.neighbortrade.module.reservation.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.reservation.dto.CreateReservationRequest;
import com.neighbortrade.module.reservation.dto.ReservationDetailResponse;
import com.neighbortrade.module.reservation.dto.ReservationSummaryResponse;
import com.neighbortrade.module.reservation.dto.WithdrawReservationRequest;
import com.neighbortrade.module.reservation.service.ReservationService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ReservationController {

    private final ReservationService reservationService;

    public ReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @PostMapping("/reservations")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<ReservationDetailResponse> create(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody CreateReservationRequest request) {
        return ApiResponse.success(reservationService.create(
                principal, request.productId(), request.requestMessage()));
    }

    @GetMapping("/reservations/{reservationId}")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ApiResponse<ReservationDetailResponse> detail(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long reservationId) {
        return ApiResponse.success(reservationService.detail(principal, reservationId));
    }

    @GetMapping("/reservations/{reservationId}/snapshot-images/{imageId}/content")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ResponseEntity<byte[]> snapshotImage(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long reservationId,
            @PathVariable Long imageId) {
        ReservationService.SnapshotImageContent content =
                reservationService.snapshotImage(principal, reservationId, imageId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.mimeType()))
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .contentLength(content.bytes().length)
                .body(content.bytes());
    }

    @GetMapping("/my/reservations")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<PageResponse<ReservationSummaryResponse>> mine(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String status) {
        if (page < 0) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "page must not be negative");
        }
        if (size < 1 || size > 100) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "size must be between 1 and 100");
        }
        return ApiResponse.success(reservationService.myReservations(
                principal, role, status, page, size));
    }

    @PostMapping("/reservations/{reservationId}/withdraw")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<ReservationDetailResponse> withdraw(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long reservationId,
            @Valid @RequestBody WithdrawReservationRequest request) {
        return ApiResponse.success(reservationService.withdraw(
                principal, reservationId, request.reason()));
    }
}