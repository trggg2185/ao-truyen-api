package com.example.mymangaapp.mymangaapp.dto.notification.response;

import java.util.List;

public record NotificationBatchPushMessage(
        NotificationResponse template,
        List<RecipientEntry> recipients
) {
    public record RecipientEntry(String recipientId, String notificationId) {}
}
