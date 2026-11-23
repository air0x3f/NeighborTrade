package com.neighbortrade.module.product.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.module.product.dto.OwnedProductSummaryResponse;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.security.access.prepost.PreAuthorize;
import com.neighbortrade.module.product.dto.ProductOwnerResponse;
import com.neighbortrade.module.product.service.ProductManagementService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/my/products")
public class MyProductController {

    private final ProductManagementService productManagementService;

    public MyProductController(ProductManagementService productManagementService) {
        this.productManagementService = productManagementService;
    }

    @GetMapping("/{productId}")
    public ApiResponse<ProductOwnerResponse> getMine(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId) {
        return ApiResponse.success(productManagementService.getMine(principal, productId));
    }

    @GetMapping
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<PageResponse<OwnedProductSummaryResponse>> listMine(@AuthenticationPrincipal AuthenticatedUser actor,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(productManagementService.mine(actor, page, size));
    }
}
