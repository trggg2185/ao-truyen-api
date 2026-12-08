package com.example.mymangaapp.mymangaapp.dto.notification.response;

import com.example.mymangaapp.mymangaapp.dto.user.response.UserSummaryResponse;
import com.example.mymangaapp.mymangaapp.enums.NotificationType;
import com.example.mymangaapp.mymangaapp.enums.UserStatus;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.time.Instant;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class NotificationResponse {

    String id;
    NotificationType type;
    String title;
    String message;
    String targetUrl;
    boolean read;
    Instant createdAt;
    UserSummaryResponse actor;

    // Constructor cho DTO-based Projection (SELECT new ...NotificationResponse(...))
    public NotificationResponse(
            String id, NotificationType type, String title, String message, String targetUrl,
            boolean read, Instant createdAt,
            String actorId, String actorUsername, String actorDisplayName, String actorAvatar, UserStatus actorStatus
    ) {
        this.id = id;
        this.type = type;
        this.title = title;
        this.message = message;
        this.targetUrl = targetUrl;
        this.read = read;
        this.createdAt = createdAt;
        this.actor = actorId != null
                ? new UserSummaryResponse(actorId, actorUsername, actorDisplayName, actorAvatar, actorStatus)
                : null;
    }
}
