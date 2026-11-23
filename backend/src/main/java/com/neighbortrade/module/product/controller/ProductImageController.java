package com.neighbortrade.module.product.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.module.product.service.ProductImageAccessService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;



@RestController
@RequestMapping("/api/products")
public class ProductImageController {

    private final ProductImageAccessService imageAccessService;

    public ProductImageController(ProductImageAccessService imageAccessService) {
        this.imageAccessService = imageAccessService;
    }

    @GetMapping("/{productId}/images/{imageId}")
    public ResponseEntity<?> image(@PathVariable Long productId, @PathVariable Long imageId) {
        return imageAccessService.loadPublicImage(productId, imageId)
                .<ResponseEntity<?>>map(content -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(content.mimeType()))
                        .cacheControl(CacheControl.noStore())
                        .header("X-Content-Type-Options", "nosniff")
                        .contentLength(content.bytes().length)
                        .body(content.bytes()))
                .orElseGet(() -> ResponseEntity.status(ErrorCode.NOT_FOUND.status())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(ApiResponse.failure(ErrorCode.NOT_FOUND)));
    }
}