package com.neighbortrade.module.product.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.product.dto.CreateProductRequest;
import com.neighbortrade.module.product.dto.ProductOwnerResponse;
import com.neighbortrade.module.product.dto.UpdateProductRequest;
import com.neighbortrade.module.product.service.ProductManagementService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/products")
public class ProductManagementController {

    private final ProductManagementService productManagementService;

    public ProductManagementController(ProductManagementService productManagementService) {
        this.productManagementService = productManagementService;
    }

    @PostMapping
    @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('USER')")
    public ResponseEntity<ApiResponse<ProductOwnerResponse>> create(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody CreateProductRequest request) {
        ProductOwnerResponse response = productManagementService.create(principal, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response));
    }

    @PutMapping("/{productId}")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<ProductOwnerResponse> update(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId,
            @Valid @RequestBody UpdateProductRequest request) {
        return ApiResponse.success(productManagementService.update(principal, productId, request));
    }
}
