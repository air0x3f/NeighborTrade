package com.neighbortrade.module.product.engagement;

import com.neighbortrade.common.api.*;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import java.util.*;

import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.*;
import jakarta.validation.constraints.NotNull;
import com.neighbortrade.module.product.engagement.AvatarService.Version;

@RestController
@RequestMapping("/api")
public class AvatarController {
    private final AvatarService service;
    public AvatarController(AvatarService service){this.service=service;}
    public record AvatarDecision(@NotNull Boolean approved,String reason){}
    @PostMapping(value="/my/avatars",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('USER') and @accountAccessService.requireCapability(#p0, 'COMMUNICATION')")
    public ApiResponse<Version> upload(@AuthenticationPrincipal AuthenticatedUser actor,@RequestPart MultipartFile file){
        return ApiResponse.success(service.upload(actor.id(),file));
    }
    @DeleteMapping("/my/avatars")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<Boolean> remove(@AuthenticationPrincipal AuthenticatedUser actor){
        service.remove(actor.id());return ApiResponse.success(true);
    }
    @GetMapping("/my/avatars")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<PageResponse<Version>> history(@AuthenticationPrincipal AuthenticatedUser actor,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="12") int size){
        return ApiResponse.success(service.list(actor.id(),page,size));
    }
    @GetMapping("/moderation/avatars")
    @PreAuthorize("hasAnyRole('AUDITOR','ADMIN')")
    public ApiResponse<PageResponse<Version>> queue(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="12") int size){
        return ApiResponse.success(service.list(null,page,size));
    }
    @PutMapping("/moderation/avatars/{id}")
    @PreAuthorize("hasAnyRole('AUDITOR','ADMIN')")
    public ApiResponse<Boolean> decide(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long id,@Valid @RequestBody AvatarDecision request){
        service.audit(actor.id(),id,request.approved(),request.reason());return ApiResponse.success(true);
    }
    private ResponseEntity<byte[]> png(byte[] bytes){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_PNG).body(bytes);
    }
    @GetMapping("/people/{owner}/avatar/{id}")
    public ResponseEntity<byte[]> portrait(@PathVariable long owner,@PathVariable long id,@RequestParam(defaultValue="true") boolean small){
        return png(service.bytes(owner,id,false,small));
    }
    @GetMapping("/avatars/{owner}/pending/{id}")
    @PreAuthorize("#p0 == authentication.principal.id or hasAnyRole('AUDITOR','ADMIN')")
    public ResponseEntity<byte[]> preview(@PathVariable long owner,@PathVariable long id){
        return png(service.bytes(owner,id,true,false));
    }
}
