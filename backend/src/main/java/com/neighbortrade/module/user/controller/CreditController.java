package com.neighbortrade.module.user.controller;
import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.user.service.CreditService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
@RestController
public class CreditController {
    private final CreditService service;
    public CreditController(CreditService service) { this.service=service; }
    @GetMapping("/api/auth/credit") public ApiResponse<com.neighbortrade.module.user.dto.CreditSummaryResponse> mine(@AuthenticationPrincipal AuthenticatedUser actor) { return ApiResponse.success(service.mine(actor)); }
}
