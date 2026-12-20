package com.neighbortrade.module.product.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.module.product.dto.PublicProductDetailResponse;
import com.neighbortrade.module.product.dto.PublicProductSummaryResponse;
import com.neighbortrade.module.product.service.PublicProductService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/products")
public class PublicProductController {

    private final PublicProductService publicProductService;

    public PublicProductController(PublicProductService publicProductService) {
        this.publicProductService = publicProductService;
    }

    @GetMapping
    public ApiResponse<PageResponse<PublicProductSummaryResponse>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String provinceCode,
            @RequestParam(required = false) String cityCode,
            @RequestParam(required = false) String conditionCode,
            @RequestParam(defaultValue = "FREE") String availability,
            @RequestParam(defaultValue = "newest") String sort,
            @RequestParam(required = false) String intentType,
            @RequestParam(required = false) Long sellerId,
            @RequestParam(required = false) Long excludeProductId,
            @RequestParam(required = false) String minPrice,
            @RequestParam(required = false) String maxPrice,
            @RequestParam(required = false) Integer publishedDays, @RequestParam(defaultValue="false") boolean negotiable, @RequestParam(required=false) String deliveryMode) {
        return ApiResponse.success(publicProductService.browse(
                page, size, keyword, categoryId, provinceCode, cityCode,
                conditionCode, availability, sort, intentType, sellerId, excludeProductId, minPrice, maxPrice, publishedDays,false,negotiable,deliveryMode));
    }

    @GetMapping("/{productId}")
    public ApiResponse<PublicProductDetailResponse> detail(@PathVariable Long productId) {
        return ApiResponse.success(publicProductService.detail(productId));
    }
}