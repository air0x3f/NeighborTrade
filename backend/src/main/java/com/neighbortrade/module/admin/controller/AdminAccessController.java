package com.neighbortrade.module.admin.controller;

import com.neighbortrade.common.api.ApiResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Compatibility permission probe. Governance workflows live in sibling controllers.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminAccessController {

    @GetMapping("/ping")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<String> ping() {
        return ApiResponse.success("admin access granted");
    }
}
