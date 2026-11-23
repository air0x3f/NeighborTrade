package com.neighbortrade.module.admin.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.product.dto.ForceDelistRequest;
import com.neighbortrade.module.product.dto.ProductWorkflowResponse;
import com.neighbortrade.module.product.service.ProductLifecycleService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/products/{productId}")
@PreAuthorize("hasRole('ADMIN')")
public class AdminProductController {

    private final ProductLifecycleService productLifecycleService;

    public AdminProductController(ProductLifecycleService productLifecycleService) {
        this.productLifecycleService = productLifecycleService;
    }

    @PostMapping("/force-delist")
    public ApiResponse<ProductWorkflowResponse> forceDelist(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId,
            @Valid @RequestBody ForceDelistRequest request) {
        return ApiResponse.success(productLifecycleService.forceDelist(
                principal, productId, request.reason()));
    }
}
