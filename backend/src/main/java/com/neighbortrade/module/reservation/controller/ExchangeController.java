package com.neighbortrade.module.reservation.controller;
import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.module.reservation.service.ExchangeService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
@RestController @RequestMapping("/api") @PreAuthorize("hasRole('USER')")
public class ExchangeController {
    private final ExchangeService service;
    public ExchangeController(ExchangeService service) { this.service=service; }
    private ApiResponse<Object> response(Object value) { return ApiResponse.success(com.neighbortrade.common.api.JsonProjection.view(value)); }
    @PostMapping("/exchanges") public ApiResponse<Long> create(@AuthenticationPrincipal AuthenticatedUser a,@Valid @RequestBody Proposal r) { return ApiResponse.success(service.create(a,r.offeredProductId(),r.targetProductId(),r.message(),r.idempotencyKey())); }
    @GetMapping("/my/exchanges") public ApiResponse<Object> list(@AuthenticationPrincipal AuthenticatedUser a,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return response(service.mine(a,page,size)); }
    @GetMapping("/exchanges/{id}") public ApiResponse<Object> detail(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { return response(service.detail(a,id)); }
    @PostMapping("/exchanges/{id}/accept") public ApiResponse<Long> accept(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { return ApiResponse.success(service.accept(a,id)); }
    @PostMapping("/exchanges/{id}/reject") public ApiResponse<Void> reject(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { service.finishOffer(a,id,false);return ApiResponse.success(null); }
    @PostMapping("/exchanges/{id}/withdraw") public ApiResponse<Void> withdraw(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { service.finishOffer(a,id,true);return ApiResponse.success(null); }
    @GetMapping("/reservations/{id}/exchange") public ApiResponse<Long> exchange(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id) { return ApiResponse.success(service.forReservation(a,id)); }
    @GetMapping("/exchanges/{id}/snapshots/{snapshot}/images/{image}/content") public ResponseEntity<byte[]> image(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable long id,@PathVariable long snapshot,@PathVariable long image) {
        var content=service.image(a,id,snapshot,image);return ResponseEntity.ok().contentType(MediaType.parseMediaType(content.mimeType())).cacheControl(CacheControl.noStore().cachePrivate()).header("X-Content-Type-Options","nosniff").body(content.bytes());
    }
    @PostMapping("/exchanges/sets")
    public ApiResponse<Long> propose(@AuthenticationPrincipal AuthenticatedUser a,@RequestBody ExchangeService.SetOffer command) {
        return ApiResponse.success(service.propose(a,command));
    }
    public record Proposal(@NotNull @Positive Long offeredProductId,@NotNull @Positive Long targetProductId,@NotBlank @Size(max=2000) String message,@NotBlank @Pattern(regexp="[0-9a-fA-F-]{36}") String idempotencyKey) { }
}
