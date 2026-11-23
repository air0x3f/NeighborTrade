package com.neighbortrade.module.product.entity;

import java.util.Locale;
import java.util.Optional;

/**
 * Mirrors products.condition_code from V2.
 */
public enum ConditionCode {
    NEW,
    LIKE_NEW,
    GOOD,
    FAIR,
    POOR;

    public static Optional<ConditionCode> from(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(valueOf(value.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}