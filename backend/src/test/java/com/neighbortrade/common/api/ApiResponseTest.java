package com.neighbortrade.common.api;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseTest {

    @Test
    void successCarriesDataAndTimestamp() {
        ApiResponse<String> response = ApiResponse.success("hello");

        assertThat(response.code()).isEqualTo("OK");
        assertThat(response.message()).isEqualTo("success");
        assertThat(response.data()).isEqualTo("hello");
        assertThat(response.timestamp()).isNotNull().isBeforeOrEqualTo(Instant.now());
    }

    @Test
    void failureUsesStableCodeAndNoData() {
        ApiResponse<String> response = ApiResponse.failure(ErrorCode.NOT_FOUND, "missing");

        assertThat(response.code()).isEqualTo("NOT_FOUND");
        assertThat(response.message()).isEqualTo("missing");
        assertThat(response.data()).isNull();
        assertThat(response.timestamp()).isNotNull();
    }
}