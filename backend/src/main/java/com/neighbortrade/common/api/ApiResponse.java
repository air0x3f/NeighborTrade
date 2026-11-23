package com.neighbortrade.common.api;

import java.time.Instant;

/**
 * Envelope used by all application endpoints.
 *
 * @param code stable machine-readable code
 * @param message human-readable message
 * @param data payload, or {@code null} for errors
 * @param timestamp server-side UTC timestamp
 */
public record ApiResponse<T>(
        String code,
        String message,
        T data,
        Instant timestamp
) {

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(ErrorCode.OK.code(), ErrorCode.OK.defaultMessage(), data, Instant.now());
    }

    public static ApiResponse<Void> success() {
        return success(null);
    }

    public static <T> ApiResponse<T> failure(ErrorCode errorCode) {
        return failure(errorCode, errorCode.defaultMessage());
    }

    public static <T> ApiResponse<T> failure(ErrorCode errorCode, String message) {
        return new ApiResponse<>(errorCode.code(), message, null, Instant.now());
    }
}