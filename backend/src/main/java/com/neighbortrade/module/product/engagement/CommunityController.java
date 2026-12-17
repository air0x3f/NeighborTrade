package com.neighbortrade.module.product.engagement;

import com.neighbortrade.common.api.*;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import java.util.*;

import static com.neighbortrade.module.product.engagement.Community.*;

@RestController
@RequestMapping("/api/my/community")
@PreAuthorize("hasRole('USER')")
public class CommunityController {
    private final CommunityService service;
    public CommunityController(CommunityService service){this.service=service;}
    @GetMapping
    public ApiResponse<Mine> mine(@AuthenticationPrincipal AuthenticatedUser actor){return ApiResponse.success(service.mine(actor.id()));}
    @PutMapping
    public ApiResponse<Mine> save(@AuthenticationPrincipal AuthenticatedUser actor,@Valid @RequestBody Settings settings){
        return ApiResponse.success(service.save(actor.id(),settings));
    }
    @PutMapping("/following/{target}")
    @PreAuthorize("hasRole('USER') and @accountAccessService.requireCapability(#p0, 'COMMUNICATION')")
    public ApiResponse<Relation> follow(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long target){
        return ApiResponse.success(service.follow(actor.id(),target,true));
    }
    @DeleteMapping("/following/{target}")
    public ApiResponse<Relation> unfollow(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long target){
        return ApiResponse.success(service.follow(actor.id(),target,false));
    }
    @PostMapping("/unfollow")
    public ApiResponse<Boolean> remove(@AuthenticationPrincipal AuthenticatedUser actor,@RequestBody List<Long> targets){
        service.remove(actor.id(),targets);return ApiResponse.success(true);
    }
    @PutMapping("/following/{target}/alerts")
    @PreAuthorize("hasRole('USER') and @accountAccessService.requireCapability(#p0, 'COMMUNICATION')")
    public ApiResponse<Boolean> alerts(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long target,@RequestParam boolean enabled){
        service.alerts(actor.id(),target,enabled);return ApiResponse.success(enabled);
    }
    @GetMapping("/feed")
    public ApiResponse<PageResponse<Post>> feed(@AuthenticationPrincipal AuthenticatedUser actor,@RequestParam(required=false) Long seller,
            @RequestParam(defaultValue="ALL") String intent,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="12") int size){
        return ApiResponse.success(service.feed(actor.id(),seller,intent,page,size));
    }
}
