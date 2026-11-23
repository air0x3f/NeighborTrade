package com.neighbortrade.module.product.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.product.dto.ProductAuditHistoryResponse;
import com.neighbortrade.module.product.dto.ProductWorkflowResponse;
import com.neighbortrade.module.product.service.ProductAuditService;
import com.neighbortrade.module.product.service.ProductLifecycleService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/my/products/{productId}")
@PreAuthorize("hasRole('USER')")
public class SellerProductWorkflowController {

    private final ProductAuditService productAuditService;
    private final ProductLifecycleService productLifecycleService;

    public SellerProductWorkflowController(ProductAuditService productAuditService,
                                           ProductLifecycleService productLifecycleService) {
        this.productAuditService = productAuditService;
        this.productLifecycleService = productLifecycleService;
    }

    @PostMapping("/submit-audit")
    public ApiResponse<ProductAuditHistoryResponse> submit(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId) {
        return ApiResponse.success(productAuditService.submit(principal, productId));
    }

    @GetMapping("/audit-history")
    public ApiResponse<ProductAuditHistoryResponse> history(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId) {
        return ApiResponse.success(productAuditService.history(principal, productId));
    }

    @PostMapping("/list")
    public ApiResponse<ProductWorkflowResponse> list(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId) {
        return ApiResponse.success(productLifecycleService.list(principal, productId));
    }

    @PostMapping("/delist")
    public ApiResponse<ProductWorkflowResponse> delist(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId) {
        return ApiResponse.success(productLifecycleService.delist(principal, productId));
    }
}