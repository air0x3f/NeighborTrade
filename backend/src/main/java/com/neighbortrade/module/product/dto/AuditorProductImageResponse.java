package com.neighbortrade.module.product.dto;

public record AuditorProductImageResponse(
        Long id,
        String previewUrl,
        String mimeType,
        Integer widthPx,
        Integer heightPx,
        Integer sortOrder,
        boolean cover
) {
}