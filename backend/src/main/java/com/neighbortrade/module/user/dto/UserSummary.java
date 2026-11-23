package com.neighbortrade.module.user.dto;

import java.util.Set;

/**
 * Public user projection. It deliberately excludes email, phone and password
 * hash from API responses.
 */
public record UserSummary(
        Long id,
        String username,
        String displayName,
        Set<String> roles
) {
}