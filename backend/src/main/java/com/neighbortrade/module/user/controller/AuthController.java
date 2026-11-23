package com.neighbortrade.module.user.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.user.dto.LoginRequest;
import com.neighbortrade.module.user.dto.LoginResponse;
import com.neighbortrade.module.user.dto.RegisterRequest;
import com.neighbortrade.module.user.dto.UserSummary;
import com.neighbortrade.module.user.service.AuthService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final com.neighbortrade.module.user.service.AccountAccessService accountAccess;

    public AuthController(AuthService authService, com.neighbortrade.module.user.service.AccountAccessService accountAccess) {
        this.authService = authService;
        this.accountAccess = accountAccess;
    }

    @GetMapping("/access")
    public ApiResponse<com.neighbortrade.module.user.service.AccountAccessService.AccessResponse> access(
            @AuthenticationPrincipal AuthenticatedUser principal) {
        return ApiResponse.success(accountAccess.access(principal.id()));
    }

    @PostMapping("/register")
    @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ApiResponse<UserSummary>> register(@Valid @RequestBody RegisterRequest request) {
        UserSummary user = authService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(user));
    }

    @PostMapping("/login")
    public ApiResponse<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.success(authService.login(request));
    }

    @GetMapping("/me")
    public ApiResponse<UserSummary> me(@AuthenticationPrincipal AuthenticatedUser principal) {
        return ApiResponse.success(new UserSummary(
                principal.id(), principal.username(), principal.displayName(), principal.roles()));
    }
}
