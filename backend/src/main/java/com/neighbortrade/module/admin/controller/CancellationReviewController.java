package com.neighbortrade.module.admin.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.module.admin.dto.CancellationReviewResponse.*;
import com.neighbortrade.module.admin.service.CancellationReviewService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Observation only: there are deliberately no resolution or forced-cancellation routes. */
@RestController
@RequestMapping("/api/admin/cancellation-reviews")
@PreAuthorize("hasRole('ADMIN')")
public class CancellationReviewController {
    private final CancellationReviewService service;
    public CancellationReviewController(CancellationReviewService service) { this.service=service; }
    @GetMapping public ApiResponse<PageResponse<Summary>> page(@AuthenticationPrincipal AuthenticatedUser actor,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) {
        return ApiResponse.success(service.page(actor,page,size));
    }
    @GetMapping("/{id}") public ApiResponse<Detail> detail(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable Long id) {
        return ApiResponse.success(service.detail(actor,id));
    }
}
