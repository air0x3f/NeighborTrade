package com.neighbortrade.module.review.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.module.review.dto.CreateReviewRequest;
import com.neighbortrade.module.review.dto.ReviewResponse;
import com.neighbortrade.module.review.dto.ReviewSummaryResponse;
import com.neighbortrade.module.review.service.ReviewService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api")
public class ReviewController {
    private final ReviewService service;
    public ReviewController(ReviewService service) { this.service = service; }
    @PostMapping("/reservations/{reservationId}/reviews")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<ReviewResponse> create(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable Long reservationId,
            @Valid @RequestBody CreateReviewRequest request) {
        return ApiResponse.success(service.create(actor, reservationId, request.rating(), request.content()));
    }
    @GetMapping("/reservations/{reservationId}/reviews")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<List<ReviewResponse>> forReservation(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable Long reservationId) {
        return ApiResponse.success(service.forReservation(actor, reservationId));
    }
    @GetMapping("/my/reviews")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<PageResponse<ReviewResponse>> mine(@AuthenticationPrincipal AuthenticatedUser actor,
            @RequestParam(defaultValue = "RECEIVED") String direction, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(service.mine(actor, direction, page, size));
    }
    @GetMapping("/users/{userId}/review-summary")
    public ApiResponse<ReviewSummaryResponse> summary(@PathVariable Long userId) { return ApiResponse.success(service.summary(userId)); }
}
