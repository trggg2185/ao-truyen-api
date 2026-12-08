package com.example.mymangaapp.mymangaapp.controller;

import com.example.mymangaapp.mymangaapp.annotation.RateLimit;
import com.example.mymangaapp.mymangaapp.dto.common.ApiResponse;
import com.example.mymangaapp.mymangaapp.dto.common.PaginatedResponse;
import com.example.mymangaapp.mymangaapp.dto.notification.response.NotificationResponse;
import com.example.mymangaapp.mymangaapp.enums.LimitType;
import com.example.mymangaapp.mymangaapp.service.notification.NotificationService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/notifications")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class NotificationController {

    NotificationService notificationService;

    @GetMapping
    @RateLimit(capacity = 60, limitType = LimitType.USER_ID)
    public ApiResponse<PaginatedResponse<NotificationResponse>> getMyNotifications(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean unreadOnly
    ) {
        return ApiResponse.<PaginatedResponse<NotificationResponse>>builder()
                .result(notificationService.getMyNotifications(page, size, unreadOnly))
                .build();
    }

    @GetMapping("/unread-count")
    @RateLimit(capacity = 60, limitType = LimitType.USER_ID)
    public ApiResponse<Long> getUnreadCount() {
        return ApiResponse.<Long>builder()
                .result(notificationService.getUnreadCount())
                .build();
    }

    @PatchMapping("/{id}/read")
    @RateLimit(capacity = 60, limitType = LimitType.USER_ID)
    public ApiResponse<Void> markAsRead(@PathVariable String id) {
        notificationService.markAsRead(id);
        return ApiResponse.<Void>builder().build();
    }

    @PatchMapping("/read-all")
    @RateLimit(capacity = 30, limitType = LimitType.USER_ID)
    public ApiResponse<Void> markAllAsRead() {
        notificationService.markAllAsRead();
        return ApiResponse.<Void>builder().build();
    }

    @DeleteMapping("/{id}")
    @RateLimit(capacity = 60, limitType = LimitType.USER_ID)
    public ApiResponse<Void> delete(@PathVariable String id) {
        notificationService.delete(id);
        return ApiResponse.<Void>builder().build();
    }

    @DeleteMapping("/read")
    @RateLimit(capacity = 20, limitType = LimitType.USER_ID)
    public ApiResponse<Void> deleteAllRead() {
        notificationService.deleteAllRead();
        return ApiResponse.<Void>builder().build();
    }
}
