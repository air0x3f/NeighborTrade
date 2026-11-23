package com.neighbortrade.module.product.dto;

/**
 * Public seller projection. Email, phone and password data are never exposed.
 */
public record PublicSellerSummary(
        Long id,
        String displayName
) {
}