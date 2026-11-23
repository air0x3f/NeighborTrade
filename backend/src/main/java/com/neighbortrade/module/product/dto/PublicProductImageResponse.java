package com.neighbortrade.module.product.dto;

public record PublicProductImageResponse(
        Long id,
        String imageUrl,
        String mimeType,
        Integer widthPx,
        Integer heightPx,
        Integer sortOrder,
        boolean cover
) {
}