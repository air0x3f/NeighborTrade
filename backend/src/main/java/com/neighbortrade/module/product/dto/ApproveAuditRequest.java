package com.neighbortrade.module.product.dto;

import jakarta.validation.constraints.Size;

public record ApproveAuditRequest(
        @Size(max = 1000) String note
) {
}