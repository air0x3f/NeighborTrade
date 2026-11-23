package com.neighbortrade.module.user.controller;
import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.user.service.ProfileService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
@RestController @RequestMapping("/api/auth/profile")
public class ProfileController {
    private final ProfileService service;
    public ProfileController(ProfileService service) { this.service=service; }
    @GetMapping public ApiResponse<ProfileService.Profile> get(@AuthenticationPrincipal AuthenticatedUser a) { return ApiResponse.success(service.get(a)); }
    @PutMapping public ApiResponse<ProfileService.Profile> update(@AuthenticationPrincipal AuthenticatedUser a,@Valid @RequestBody Profile r) { return ApiResponse.success(service.update(a,r.displayName(),r.bio())); }
    public record Profile(@NotBlank @Size(max=100) String displayName,@Size(max=500) String bio) { }
}
