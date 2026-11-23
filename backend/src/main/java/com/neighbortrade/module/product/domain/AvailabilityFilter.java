package com.neighbortrade.module.product.domain;

import java.util.Locale;
import java.util.Optional;

public enum AvailabilityFilter {
    FREE,
    RESERVED,
    ALL;

    public static Optional<AvailabilityFilter> from(String value) {
        if (value == null || value.isBlank()) {
            return Optional.of(FREE);
        }
        try {
            return Optional.of(valueOf(value.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
