package com.neighbortrade.module.admin.controller;
import com.neighbortrade.common.api.*;
import com.neighbortrade.module.admin.service.AdminUserService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
@RestController @RequestMapping("/api/admin") @PreAuthorize("hasRole('ADMIN')")
public class AdminUserController {
    private final AdminUserService service;
    private final com.neighbortrade.module.admin.service.CalendarSourceVerificationService verification;
    public AdminUserController(AdminUserService service,com.neighbortrade.module.admin.service.CalendarSourceVerificationService verification) { this.service=service;this.verification=verification; }
    @GetMapping("/users") public ApiResponse<Object> users(@AuthenticationPrincipal AuthenticatedUser a,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return ApiResponse.success(JsonProjection.view(service.users(a,search,page,size))); }
    @PostMapping("/users/{id}/roles") public ApiResponse<Void> grant(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@Valid @RequestBody Role r) { service.grant(a,id,r.role());return ApiResponse.success(null); }
    @GetMapping("/audit-logs") public ApiResponse<Object> audit(@AuthenticationPrincipal AuthenticatedUser a,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return ApiResponse.success(JsonProjection.view(service.audit(a,page,size))); }
    @GetMapping("/calendars") public ApiResponse<Object> calendars(@AuthenticationPrincipal AuthenticatedUser a) { return ApiResponse.success(JsonProjection.view(service.calendars(a))); }
    @PostMapping("/calendars/{year}/verify-source") public ApiResponse<com.neighbortrade.module.admin.service.CalendarSourceVerificationService.Verification> verify(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable int year) { return ApiResponse.success(verification.verify(a,year)); }
    public record Role(@NotBlank @Pattern(regexp="USER|AUDITOR|ADMIN|OPERATOR") String role) { }
}
