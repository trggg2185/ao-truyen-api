package com.example.mymangaapp.mymangaapp.dto.notification.response;

public record NotificationPushMessage(
        String recipientId,
        NotificationResponse notification
) {}
