package com.neighbortrade.module.reservation.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.common.api.JsonProjection;
import com.neighbortrade.module.reservation.service.SwapMatcher;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController @RequestMapping("/api/my/swaps") @PreAuthorize("hasRole('USER')")
public class SwapController {
    private final SwapMatcher matches;
    public SwapController(SwapMatcher matches){this.matches=matches;}

    @GetMapping("/totals")
    public ApiResponse<Object> totals(@AuthenticationPrincipal AuthenticatedUser a){
        return ApiResponse.success(JsonProjection.view(matches.totals(a.id())));
    }
    @GetMapping("/stock")
    public ApiResponse<Object> stock(@AuthenticationPrincipal AuthenticatedUser a,@RequestParam(required=false) Long seller,
                                      @RequestParam(required=false) Long before){
        return ApiResponse.success(JsonProjection.view(matches.stock(a.id(),seller==null?a.id():seller,before==null?Long.MAX_VALUE:before)));
    }
    @GetMapping("/wish")
    public ApiResponse<SwapMatcher.Wish> wish(@AuthenticationPrincipal AuthenticatedUser a){
        return ApiResponse.success(matches.mine(a.id()).orElse(null));
    }
    @PostMapping("/wish")
    public ApiResponse<SwapMatcher.Wish> update(@AuthenticationPrincipal AuthenticatedUser a,@RequestBody SwapMatcher.Wish w){
        return ApiResponse.success(matches.save(a.id(),w));
    }
    @GetMapping
    public ApiResponse<SwapMatcher.Results> cards(@AuthenticationPrincipal AuthenticatedUser a,@RequestParam(defaultValue="0") long after){
        return ApiResponse.success(matches.matches(a.id(),after));
    }
    @PostMapping("/{key}/{action}")
    public ApiResponse<Void> feedback(@AuthenticationPrincipal AuthenticatedUser a,@PathVariable String key,@PathVariable String action,
                                       @RequestParam(defaultValue="0") long after){
        matches.decide(a.id(),key,action,after);
        return ApiResponse.success(null);
    }
}
