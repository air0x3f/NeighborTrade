package com.neighbortrade.module.negotiation;

import com.neighbortrade.common.api.*;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import static com.neighbortrade.common.api.ApiResponse.success;

@RestController
@RequestMapping("/api/negotiations")
@PreAuthorize("hasRole('USER')")
public class NegotiationController {
    private final NegotiationService service;
    private final com.neighbortrade.module.product.engagement.SellerAnalyticsService analytics;
    @GetMapping("/analytics")
    public ApiResponse<Map<String,Object>> statistics(@AuthenticationPrincipal AuthenticatedUser user,
        @RequestParam(defaultValue="7") int days,@RequestParam(required=false) Long product){
        return success(analytics.offers(user.id(),product,days));
    }
    public NegotiationController(NegotiationService service,com.neighbortrade.module.product.engagement.SellerAnalyticsService analytics){this.analytics=analytics;this.service=service;}
    @PostMapping
    public ApiResponse<Map<String,Object>> open(@AuthenticationPrincipal AuthenticatedUser user,@RequestBody NegotiationService.Command command){
        return success(service.command(user.id(),null,command));
    }
    @PostMapping("/{id}")
    public ApiResponse<Map<String,Object>> act(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable long id,@RequestBody NegotiationService.Command command){
        return success(service.command(user.id(),id,command));
    }
    @GetMapping("/{id}")
    public ApiResponse<Map<String,Object>> detail(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable long id){
        return success(service.detail(user.id(),id));
    }
    @GetMapping
    public ApiResponse<PageResponse<Map<String,Object>>> list(@AuthenticationPrincipal AuthenticatedUser user,
        @org.springdoc.core.annotations.ParameterObject @ModelAttribute NegotiationService.Filters filters){
        return success(service.list(user.id(),filters));
    }
    @GetMapping("/prices/{item}")
    public ApiResponse<List<Map<String,Object>>> prices(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable long item){
        return success(service.prices(user.id(),item));
    }
    @GetMapping("/pending")
    public ApiResponse<Long> pending(@AuthenticationPrincipal AuthenticatedUser user){return success(service.pending(user.id()));}
    @GetMapping("/prices/{item}/page")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<HistoryPage> history(@AuthenticationPrincipal AuthenticatedUser me,
            @PathVariable long item, @RequestParam(required=false) Long before,
            @RequestParam(defaultValue="30") int size){
        return success(service.priceHistory(me.id(),item,before,size));
    }
}
