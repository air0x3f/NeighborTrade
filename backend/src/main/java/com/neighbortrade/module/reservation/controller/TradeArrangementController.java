package com.neighbortrade.module.reservation.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.reservation.dto.CreateTradeArrangementRequest;
import com.neighbortrade.module.reservation.dto.TradeArrangementResponse;
import com.neighbortrade.module.reservation.service.TradeArrangementService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api")
@PreAuthorize("hasRole('USER')")
public class TradeArrangementController {
    private final TradeArrangementService service;
    public TradeArrangementController(TradeArrangementService service) { this.service = service; }

    @PostMapping("/reservations/{reservationId}/trade-arrangements")
    public ApiResponse<TradeArrangementResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long reservationId, @Valid @RequestBody CreateTradeArrangementRequest request) {
        return ApiResponse.success(service.create(user, reservationId, request));
    }

    @GetMapping("/reservations/{reservationId}/trade-arrangements")
    public ApiResponse<List<TradeArrangementResponse>> history(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long reservationId) { return ApiResponse.success(service.history(user, reservationId)); }

    @GetMapping("/trade-arrangements/{id}")
    public ApiResponse<TradeArrangementResponse> detail(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long id) { return ApiResponse.success(service.detail(user, id)); }

    @PostMapping("/trade-arrangements/{id}/confirm")
    public ApiResponse<TradeArrangementResponse> confirm(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long id) { return ApiResponse.success(service.confirm(user, id)); }

    @PostMapping("/trade-arrangements/{id}/reject")
    public ApiResponse<TradeArrangementResponse> reject(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long id, @Valid @RequestBody Rejection request) {
        return ApiResponse.success(service.reject(user, id, request.reason()));
    }

    public record Rejection(@NotBlank @Size(max = 1000) String reason) { }
}
