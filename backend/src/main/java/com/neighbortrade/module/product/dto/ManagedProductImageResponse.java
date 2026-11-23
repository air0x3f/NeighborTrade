package com.neighbortrade.module.product.dto;

public record ManagedProductImageResponse(
        Long id,
        String imageUrl,
        String previewUrl,
        String mimeType,
        Integer widthPx,
        Integer heightPx,
        Integer sortOrder,
        boolean cover
) {
}