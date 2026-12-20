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

import org.springframework.http.*;
@RestController
@RequestMapping("/api/demands")
public class DemandController {
    private final DemandService service;
    public DemandController(DemandService service){this.service=service;}
    @GetMapping
    public ApiResponse<PageResponse<Map<String,Object>>> list(@AuthenticationPrincipal AuthenticatedUser me,
        @org.springdoc.core.annotations.ParameterObject @ModelAttribute DemandService.Query filter){return success(service.list(me,filter));}
    @GetMapping("/{id}")
    public ApiResponse<Map<String,Object>> detail(@AuthenticationPrincipal AuthenticatedUser me,@PathVariable long id){return success(service.detail(me,id));}
    @GetMapping("/{id}/photo")
    public ResponseEntity<byte[]> photo(@AuthenticationPrincipal AuthenticatedUser me,@PathVariable long id){
        var p=service.photo(me,id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(p.get("mime").toString())).body((byte[])p.get("photo"));
    }
    @GetMapping("/options")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<List<Map<String,Object>>> options(@AuthenticationPrincipal AuthenticatedUser me,@RequestParam(required=false) Long demand){
        return success(service.options(me.id(),demand));
    }
    @PostMapping
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<Long> save(@AuthenticationPrincipal AuthenticatedUser me,@RequestBody DemandService.Draft draft){
        return success(service.save(me,draft));
    }
    @PostMapping("/{id}")
    public ApiResponse<Void> act(@AuthenticationPrincipal AuthenticatedUser me,@PathVariable long id,@RequestBody DemandService.Action action){
        service.act(me,id,action);return success();
    }
    @PostMapping("/responses/{id}/convert")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<Map<String,Object>> convert(@AuthenticationPrincipal AuthenticatedUser me,@PathVariable long id){
        return success(service.convert(me,id));
    }
    @GetMapping("/{id}/replies")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<HistoryPage> history(@AuthenticationPrincipal AuthenticatedUser me,
            @PathVariable long id, @RequestParam(required=false) Long before,
            @RequestParam(defaultValue="30") int size){
        return success(service.replies(me,id,before,size));
    }
}
