package com.neighbortrade.module.review.community;

import com.neighbortrade.common.api.*;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import java.util.*;

@RestController
@RequestMapping("/api")
public class ReviewCenterController {
    private final ReviewRead read;
    private final ReviewDiscussion discussion;
    public ReviewCenterController(ReviewRead read,ReviewDiscussion discussion){this.read=read;this.discussion=discussion;}
    public record Message(String text){}
    @GetMapping("/my/review-center")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<PageResponse<ReviewRead.Trade>> center(@AuthenticationPrincipal AuthenticatedUser actor,@RequestParam(defaultValue="ALL") String tab,
            @RequestParam(required=false) Long reservationId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="12") int size){
        return ApiResponse.success(read.trades(actor.id(),tab,reservationId,page,size));
    }
    @PostMapping("/reviews/{id}/reply")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<Boolean> reply(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long id,@RequestBody Message message){
        discussion.post(actor,id,true,message.text());return ApiResponse.success(true);
    }
    @PostMapping("/reviews/{id}/addendum")
    @PreAuthorize("hasRole('USER')")
    public ApiResponse<Boolean> addendum(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long id,@RequestBody Message message){
        discussion.post(actor,id,false,message.text());return ApiResponse.success(true);
    }
    @GetMapping("/admin/reviews")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<PageResponse<ReviewRead.Moderation>> queue(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="12") int size){
        return ApiResponse.success(read.queue(page,size));
    }
    @PutMapping("/admin/reviews/{id}/hide")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Boolean> hide(@AuthenticationPrincipal AuthenticatedUser actor,@PathVariable long id,@RequestBody Message reason){
        discussion.hide(actor.id(),id,reason.text());return ApiResponse.success(true);
    }
}
