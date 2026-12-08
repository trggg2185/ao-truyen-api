package com.example.mymangaapp.mymangaapp.event;

import com.example.mymangaapp.mymangaapp.enums.NotificationType;
import lombok.Builder;

import java.util.Set;

@Builder
public record NotificationEvent(
        NotificationType type,
        String actorId,
        String title,
        String message,
        String targetUrl,
        Set<String> directRecipientIds,
        String bookmarkMangaId,
        String teamMangaId,
        Set<String> teamGroupIds,
        boolean notifyAdmins,
        Set<String> excludeUserIds
) {}
