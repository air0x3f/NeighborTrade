package com.neighbortrade.module.reservation.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.reservation.service.CancellationService;
import com.neighbortrade.module.reservation.dto.CancellationResponse;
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
public class CancellationController {
    private final CancellationService service;
    public CancellationController(CancellationService service) { this.service=service; }

    @PostMapping("/reservations/{reservationId}/cancellation-requests")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<CancellationResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long reservationId, @Valid @RequestBody CreateRequest request) {
        return ApiResponse.success(service.create(user,reservationId,request.reason()));
    }

    @GetMapping("/reservations/{reservationId}/cancellation-requests")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ApiResponse<List<CancellationResponse>> list(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long reservationId) { return ApiResponse.success(service.list(user,reservationId)); }

    @GetMapping("/cancellation-requests/{id}")
    @PreAuthorize("hasAnyRole('USER','ADMIN')")
    public ApiResponse<CancellationResponse> detail(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long id) { return ApiResponse.success(service.detail(user,id)); }

    @PostMapping("/cancellation-requests/{id}/approve")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<CancellationResponse> approve(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long id, @Valid @RequestBody(required=false) Resolution request) {
        return ApiResponse.success(service.resolve(user,id,"APPROVED",request==null?null:request.note()));
    }

    @PostMapping("/cancellation-requests/{id}/reject")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<CancellationResponse> reject(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long id, @Valid @RequestBody(required=false) Resolution request) {
        return ApiResponse.success(service.resolve(user,id,"REJECTED",request==null?null:request.note()));
    }

    @PostMapping("/cancellation-requests/{id}/withdraw")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<CancellationResponse> withdraw(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable Long id, @Valid @RequestBody(required=false) Resolution request) {
        return ApiResponse.success(service.resolve(user,id,"WITHDRAWN",request==null?null:request.note()));
    }
    public record CreateRequest(@NotBlank @Size(max=1000) String reason) { }
    public record Resolution(@Size(max=1000) String note) { }
}
