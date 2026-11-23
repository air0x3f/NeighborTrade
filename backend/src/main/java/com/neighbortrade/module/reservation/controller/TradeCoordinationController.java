package com.neighbortrade.module.reservation.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.common.api.JsonProjection;
import com.neighbortrade.module.reservation.dto.ReservationDetailResponse;
import com.neighbortrade.module.reservation.service.ReservationService;
import com.neighbortrade.module.reservation.service.WaitlistService;
import com.neighbortrade.module.reservation.service.HandoverService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@PreAuthorize("hasRole('USER')")
public class TradeCoordinationController {
    private final ReservationService reservations;
    private final WaitlistService waitlist;
    private final HandoverService handovers;

    public TradeCoordinationController(ReservationService reservations, WaitlistService waitlist, HandoverService handovers) {
        this.reservations = reservations;
        this.waitlist = waitlist;
        this.handovers = handovers;
    }

    @PostMapping("/products/{product}/waitlist")
    public ApiResponse<Long> join(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable long product) {
        return ApiResponse.success(waitlist.join(actor, product));
    }

    @GetMapping("/my/waitlist")
    public ApiResponse<Object> waitlist(@AuthenticationPrincipal AuthenticatedUser actor,
                                                           @RequestParam(defaultValue="0") int page) {
        return ApiResponse.success(JsonProjection.view(waitlist.mine(actor.id(), page)));
    }

    @PostMapping("/my/waitlist/{entry}/withdraw")
    public ApiResponse<Void> withdraw(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable long entry) {
        waitlist.withdraw(actor.id(), entry);
        return ApiResponse.success(null);
    }

    @PostMapping("/my/waitlist/{entry}/claim")
    public ApiResponse<ReservationDetailResponse> claim(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable long entry) {
        return ApiResponse.success(reservations.claimWaitlist(actor, entry));
    }

    @PostMapping("/reservation-bundles")
    public ApiResponse<ReservationDetailResponse> bundle(@AuthenticationPrincipal AuthenticatedUser actor, @RequestBody @Valid Bundle request) {
        return ApiResponse.success(reservations.createBundle(actor, request.productIds(), request.message(), request.key()));
    }

    @GetMapping("/products/{product}/bundle-options")
    public ApiResponse<Object> bundleOptions(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long product) {
        return ApiResponse.success(JsonProjection.view(reservations.bundleOptions(product,actor.id())));
    }

    @GetMapping("/reservations/{reservation}/bundle")
    public ApiResponse<List<ReservationDetailResponse>> bundle(@AuthenticationPrincipal AuthenticatedUser actor,
                                                                @PathVariable long reservation) {
        return ApiResponse.success(reservations.bundleItems(actor, reservation));
    }

    public record Bundle(@NotNull @Size(min=2,max=5) List<@NotNull @Positive Long> productIds,
                         @Size(max=1000) String message, @NotNull UUID key) { }

    @GetMapping("/my/handover-schedule")
    public ApiResponse<Object> schedule(@AuthenticationPrincipal AuthenticatedUser actor) {
        return ApiResponse.success(JsonProjection.view(handovers.schedule(actor.id())));
    }

    @GetMapping("/reservations/{reservation}/handover-events")
    public ApiResponse<Object> events(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long reservation) {
        return ApiResponse.success(JsonProjection.view(handovers.events(actor,reservation)));
    }

    @PostMapping("/reservations/{reservation}/handover-events")
    public ApiResponse<Long> record(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long reservation,
                                   @RequestBody @Valid HandoverEvent request) {
        return ApiResponse.success(handovers.record(actor,reservation,request.arrangementId(),request.type(),request.notes()));
    }

    public record HandoverEvent(@NotNull @Positive Long arrangementId,
                                @NotNull @Pattern(regexp="CHECK_IN|NO_SHOW") String type,@Size(max=1000) String notes) { }
}
