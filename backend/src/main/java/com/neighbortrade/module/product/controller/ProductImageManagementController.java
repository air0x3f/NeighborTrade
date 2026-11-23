package com.neighbortrade.module.product.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.product.dto.ManagedProductImageResponse;
import com.neighbortrade.module.product.dto.ReorderImagesRequest;
import com.neighbortrade.module.product.service.ProductImageManagementService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/my/products/{productId}/images")
@PreAuthorize("hasRole('USER')")
public class ProductImageManagementController {

    private final ProductImageManagementService imageManagementService;

    public ProductImageManagementController(ProductImageManagementService imageManagementService) {
        this.imageManagementService = imageManagementService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @io.swagger.v3.oas.annotations.responses.ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="201",description="新图片已上传",useReturnTypeSchema=true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="200",description="同一幂等键和内容的重放",useReturnTypeSchema=true)
    })
    public ResponseEntity<ApiResponse<ManagedProductImageResponse>> upload(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestParam("file") MultipartFile file) {
        ProductImageManagementService.UploadResult result =
                imageManagementService.upload(principal, productId, idempotencyKey, file);
        return ResponseEntity.status(result.idempotentReplay() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(ApiResponse.success(result.image()));
    }

    @GetMapping("/{imageId}/content")
    public ResponseEntity<byte[]> preview(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId,
            @PathVariable Long imageId) {
        ProductImageManagementService.ManagedImageContent content =
                imageManagementService.preview(principal, productId, imageId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.mimeType()))
                .cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .body(content.bytes());
    }

    @GetMapping
    public ApiResponse<List<ManagedProductImageResponse>> list(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId) {
        return ApiResponse.success(imageManagementService.list(principal, productId));
    }

    @PutMapping("/order")
    public ApiResponse<List<ManagedProductImageResponse>> reorder(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId,
            @Valid @RequestBody ReorderImagesRequest request) {
        return ApiResponse.success(
                imageManagementService.reorder(principal, productId, request.imageIds()));
    }

    @PutMapping("/{imageId}/cover")
    public ApiResponse<List<ManagedProductImageResponse>> setCover(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId,
            @PathVariable Long imageId) {
        return ApiResponse.success(imageManagementService.setCover(principal, productId, imageId));
    }

    @DeleteMapping("/{imageId}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable Long productId,
            @PathVariable Long imageId) {
        imageManagementService.delete(principal, productId, imageId);
        return ApiResponse.success();
    }
}
