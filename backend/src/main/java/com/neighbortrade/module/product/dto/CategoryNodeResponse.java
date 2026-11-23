package com.neighbortrade.module.product.dto;

import java.util.List;

public record CategoryNodeResponse(
        Long id,
        Long parentId,
        String categoryCode,
        String name,
        String description,
        Integer sortOrder,
        List<CategoryNodeResponse> children
) {
}