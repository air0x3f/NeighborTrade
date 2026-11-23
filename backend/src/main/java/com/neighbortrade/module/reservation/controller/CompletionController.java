package com.neighbortrade.module.reservation.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.reservation.dto.CompletionResponse;
import com.neighbortrade.module.reservation.service.CompletionService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reservations/{reservationId}/completion-confirmations")
@PreAuthorize("hasRole('USER')")
public class CompletionController {
    private final CompletionService service;
    public CompletionController(CompletionService service) { this.service = service; }
    @GetMapping
    public ApiResponse<CompletionResponse> status(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable Long reservationId) {
        return ApiResponse.success(service.status(actor, reservationId));
    }
    @PostMapping
    public ApiResponse<CompletionResponse> confirm(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable Long reservationId,
            @Valid @RequestBody Confirmation request) {
        return ApiResponse.success(service.confirm(actor, reservationId, request.expectedContext()));
    }
    public record Confirmation(@NotBlank @Size(max = 100) String expectedContext) { }
}
