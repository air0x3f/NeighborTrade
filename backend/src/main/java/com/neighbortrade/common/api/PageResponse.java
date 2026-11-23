package com.neighbortrade.common.api;

import java.util.List;

/**
 * Stable pagination envelope for public list endpoints.
 */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static <T> PageResponse<T> of(List<T> content, int page, int size, long totalElements) {
        long pages = size == 0 ? 0 : (totalElements + size - 1) / size;
        return new PageResponse<>(content, page, size, totalElements, (int) Math.min(pages, Integer.MAX_VALUE));
    }
}