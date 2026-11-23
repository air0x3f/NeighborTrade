package com.neighbortrade.module.admin.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.module.product.dto.ApproveAuditRequest;
import com.neighbortrade.module.product.dto.AuditorProductDetailResponse;
import com.neighbortrade.module.product.dto.AuditorProductSummaryResponse;
import com.neighbortrade.module.product.dto.ProductAuditHistoryResponse;
import com.neighbortrade.module.product.dto.RejectAuditRequest;
import com.neighbortrade.module.product.service.ProductAuditService;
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
@RequestMapping("/api/auditor/products")
@PreAuthorize("hasAnyRole('AUDITOR','ADMIN')")
public class AuditorProductController {

    private final ProductAuditService productAuditService;

    public AuditorProductController(ProductAuditService productAuditService) {
        this.productAuditService = productAuditService;
    }

    @GetMapping("/pending")
    public ApiResponse<PageResponse<AuditorProductSummaryResponse>> pending(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "oldest") String sort) {
        return ApiResponse.success(productAuditService.pending(principal, page, size, sort));
    }

    @GetMapping("/{productId}")
    public ApiResponse<AuditorProductDetailResponse> detail(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId) {
        return ApiResponse.success(productAuditService.detail(principal, productId));
    }

    @GetMapping("/{productId}/images/{imageId}/content")
    public ResponseEntity<byte[]> image(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId,
            @PathVariable Long imageId) {
        ProductAuditService.ManagedImageContent content =
                productAuditService.imageContent(principal, productId, imageId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.mimeType()))
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .body(content.bytes());
    }

    @PostMapping("/{productId}/approve")
    public ApiResponse<ProductAuditHistoryResponse> approve(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId,
            @Valid @RequestBody(required = false) ApproveAuditRequest request) {
        String note = request == null ? null : request.note();
        return ApiResponse.success(productAuditService.approve(principal, productId, note));
    }

    @PostMapping("/{productId}/reject")
    public ApiResponse<ProductAuditHistoryResponse> reject(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId,
            @Valid @RequestBody RejectAuditRequest request) {
        return ApiResponse.success(productAuditService.reject(principal, productId, request.reason()));
    }
}
