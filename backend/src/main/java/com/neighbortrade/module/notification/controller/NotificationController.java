package com.neighbortrade.module.notification.controller;

import com.neighbortrade.common.api.ApiResponse;
import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.api.PageResponse;
import com.neighbortrade.common.exception.ApiException;
import com.neighbortrade.module.notification.dto.NotificationResponse;
import com.neighbortrade.module.notification.service.NotificationService;
import com.neighbortrade.security.authentication.AuthenticatedUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/my/notifications")
@PreAuthorize("hasRole('USER')")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping("/unread-count")
    public ApiResponse<Long> unread(@AuthenticationPrincipal AuthenticatedUser actor) {
        return ApiResponse.success(notificationService.unreadCount(actor.id()));
    }

    @PostMapping("/{id}/read")
    public ApiResponse<Void> markRead(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable Long id) {
        notificationService.markRead(actor.id(), id);
        return ApiResponse.success();
    }

    @GetMapping
    public ApiResponse<PageResponse<NotificationResponse>> list(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String status,@RequestParam(required=false) String group) {
        if (page < 0) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "page must not be negative");
        }
        if (size < 1 || size > 100) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "size must be between 1 and 100");
        }
        return ApiResponse.success(notificationService.myNotifications(
                principal.id(), status, page, size,group));
    }
}
