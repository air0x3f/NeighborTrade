package com.neighbortrade.module.product.engagement;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import static com.neighbortrade.module.product.engagement.Engagement.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/products")
public class DiscoveryController {
    private final DiscoveryService search;
    private final EngagementService service;

    public DiscoveryController(DiscoveryService search,EngagementService service) {
        this.search=search;
        this.service=service;
    }

    @GetMapping("/engagement")
    public ApiResponse<List<Counters>> counters(@AuthenticationPrincipal AuthenticatedUser actor,@RequestParam List<Long> ids) {
        return ApiResponse.success(service.counters(actor==null?0:actor.id(),ids));
    }

    @PostMapping("/{productId}/views")
    public ApiResponse<Counters> view(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long productId,
                                    @RequestHeader(value="X-Visit-Key",required=false) UUID guest) {
        return ApiResponse.success(service.view(actor==null?0:actor.id(),productId,guest));
    }

    @GetMapping("/hot")
    public ApiResponse<List<String>> hot() { return ApiResponse.success(search.hot()); }

    @GetMapping("/suggest")
    public ApiResponse<List<String>> suggest(@RequestParam String keyword) {
        return ApiResponse.success(search.suggest(keyword));
    }

    @GetMapping("/{productId}/similar")
    public ApiResponse<List<Suggestion>> similar(@PathVariable long productId) {
        return ApiResponse.success(search.similar(productId));
    }
}
