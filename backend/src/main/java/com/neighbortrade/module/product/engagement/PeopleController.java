package com.neighbortrade.module.product.engagement;

import com.neighbortrade.common.api.*;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import java.util.*;

import com.neighbortrade.module.product.service.PublicProductService;
import com.neighbortrade.module.product.dto.PublicProductSummaryResponse;
import static com.neighbortrade.module.product.engagement.Community.*;

@RestController
@RequestMapping("/api/people")
public class PeopleController {
    private final CommunityService service;
    private final PublicProductService products;
    public PeopleController(CommunityService service, PublicProductService products){
        this.service=service;this.products=products;
    }
    @GetMapping("/identities")
    public ApiResponse<List<Identity>> identities(@AuthenticationPrincipal AuthenticatedUser actor,@RequestParam List<Long> ids){
        return ApiResponse.success(service.identities(actor==null?0:actor.id(),ids));
    }
    @GetMapping("/{userId}")
    public ApiResponse<PublicProfile> profile(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long userId){
        return ApiResponse.success(service.profile(actor==null?0:actor.id(),userId));
    }
    @GetMapping("/{userId}/members")
    public ApiResponse<PageResponse<Member>> members(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long userId,
            @RequestParam(defaultValue="false") boolean fans,@RequestParam(defaultValue="") String q,
            @RequestParam(defaultValue="false") boolean mutual,@RequestParam(defaultValue="false") boolean oldest,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="12") int size){
        return ApiResponse.success(service.members(actor==null?0:actor.id(),userId,fans,q,mutual,oldest,page,size));
    }
    @GetMapping("/{userId}/products")
    public ApiResponse<PageResponse<PublicProductSummaryResponse>> store(@PathVariable long userId,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="12") int size,@RequestParam(required=false) String keyword,
            @RequestParam(required=false) Long categoryId,@RequestParam(required=false) String conditionCode,
            @RequestParam(required=false) String availability,@RequestParam(required=false) String sort,
            @RequestParam(required=false) String intentType){
        service.active(userId);
        return ApiResponse.success(products.browse(page,size,keyword,categoryId,null,null,conditionCode,availability,
                sort,intentType,userId,null,null,null,null,true));
    }
}
