package com.neighbortrade.module.__MODULE__.controller;
import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import com.neighbortrade.module.__MODULE__.service.__FEATURE__Service;
import com.neighbortrade.module.__MODULE__.dto.__FEATURE__Response;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
@RestController
@RequestMapping("__ROUTE__")
@PreAuthorize("hasRole('__ROLE__')")
public class __FEATURE__Controller {
    private final __FEATURE__Service service;
    public __FEATURE__Controller(__FEATURE__Service service) { this.service=service; }
    @GetMapping public ApiResponse<__FEATURE__Response> query(@AuthenticationPrincipal AuthenticatedUser actor) {
        return ApiResponse.success(service.query(actor));
    }
}
