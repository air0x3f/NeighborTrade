package com.neighbortrade.module.product.engagement;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import static com.neighbortrade.module.product.engagement.Engagement.*;
import com.neighbortrade.common.api.PageResponse;
import org.springframework.security.access.prepost.PreAuthorize;

@RestController
@RequestMapping("/api/my")
@PreAuthorize("hasRole('USER')")
public class EngagementController {
    private final EngagementService service;
    private final SellerAnalyticsService analytics;
    private final DiscoveryService search;

    public EngagementController(EngagementService service, SellerAnalyticsService analytics, DiscoveryService search) {
        this.service=service;
        this.analytics=analytics;
        this.search=search;
    }

    @PutMapping("/favorites/{productId}")
    public ApiResponse<Counters> save(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long productId) {
        return ApiResponse.success(service.favorite(actor.id(),productId));
    }

    @PutMapping("/favorites/{productId}/alert")
    public ApiResponse<Void> alert(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long productId,
                                   @RequestBody Choice setting) {
        service.alert(actor.id(),productId,setting.value());
        return ApiResponse.success();
    }

    @GetMapping("/favorites")
    public ApiResponse<PageResponse<Entry>> favorites(@AuthenticationPrincipal AuthenticatedUser actor,
            @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="12") int size,
            @RequestParam(required=false) String intentType, @RequestParam(required=false) String status,
            @RequestParam(required=false) String keyword) {
        return ApiResponse.success(service.feed(actor.id(),true,page,size,intentType,status,keyword));
    }

    @GetMapping("/footprints")
    public ApiResponse<PageResponse<Entry>> footprints(@AuthenticationPrincipal AuthenticatedUser actor,
            @RequestParam(defaultValue="0") int page, @RequestParam(defaultValue="12") int size) {
        return ApiResponse.success(service.feed(actor.id(),false,page,size,null,null,null));
    }

    @PostMapping("/favorites/remove")
    public ApiResponse<Void> removeFavorites(@AuthenticationPrincipal AuthenticatedUser actor,@RequestBody Batch batch) {
        service.remove(actor.id(),true,batch.productIds());
        return ApiResponse.success();
    }

    @PostMapping("/footprints/remove")
    public ApiResponse<Void> removeFootprints(@AuthenticationPrincipal AuthenticatedUser actor,@RequestBody Batch batch) {
        service.remove(actor.id(),false,batch.productIds());
        return ApiResponse.success();
    }

    @DeleteMapping("/footprints")
    public ApiResponse<Void> clear(@AuthenticationPrincipal AuthenticatedUser actor) {
        service.clear(actor.id());
        return ApiResponse.success();
    }

    @GetMapping("/footprints/privacy")
    public ApiResponse<Boolean> privacy(@AuthenticationPrincipal AuthenticatedUser actor) {
        return ApiResponse.success(service.enabled(actor.id()));
    }

    @PutMapping("/footprints/privacy")
    public ApiResponse<Void> privacySetting(@AuthenticationPrincipal AuthenticatedUser actor,@RequestBody Choice setting) {
        service.privacy(actor.id(),setting.value());
        return ApiResponse.success();
    }

    @GetMapping("/searches")
    public ApiResponse<List<String>> history(@AuthenticationPrincipal AuthenticatedUser actor) {
        return ApiResponse.success(search.history(actor.id()));
    }

    @PostMapping("/searches")
    public ApiResponse<Void> remember(@AuthenticationPrincipal AuthenticatedUser actor,@RequestBody Term term) {
        search.save(actor.id(),term.keyword());
        return ApiResponse.success();
    }

    @PostMapping("/searches/remove")
    public ApiResponse<Void> removeSearch(@AuthenticationPrincipal AuthenticatedUser actor,@RequestBody Term term) {
        search.forget(actor.id(),keyword(term.keyword()));
        return ApiResponse.success();
    }

    @DeleteMapping("/searches")
    public ApiResponse<Void> clearSearch(@AuthenticationPrincipal AuthenticatedUser actor) {
        search.forget(actor.id(),null);
        return ApiResponse.success();
    }

    @GetMapping("/analytics")
    public ApiResponse<Dashboard> dashboard(@AuthenticationPrincipal AuthenticatedUser actor,
                                           @RequestParam(required=false) Long productId) {
        return ApiResponse.success(analytics.summary(actor.id(),productId));
    }

    @GetMapping("/analytics/items")
    public ApiResponse<List<ItemStats>> items(@AuthenticationPrincipal AuthenticatedUser actor,@RequestParam List<Long> ids) {
        return ApiResponse.success(analytics.items(actor.id(),ids));
    }
}
