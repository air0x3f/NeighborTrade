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
    public NegotiationController(NegotiationService service){this.service=service;}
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
    @GetMapping("/pending")
    public ApiResponse<Long> pending(@AuthenticationPrincipal AuthenticatedUser user){return success(service.pending(user.id()));}
}
