package com.example.mymangaapp.mymangaapp.service.notification;

import com.example.mymangaapp.mymangaapp.dto.notification.response.NotificationBatchPushMessage;
import com.example.mymangaapp.mymangaapp.dto.notification.response.NotificationResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.lang.NonNull;
import org.springframework.lang.Nullable;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

@Component
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class NotificationRedisSubscriber implements MessageListener {

    public static final String CHANNEL = "notification:push";
    static final String USER_QUEUE = "/queue/notifications";

    ObjectMapper objectMapper;
    SimpMessagingTemplate messagingTemplate;
    SimpUserRegistry userRegistry;

    @Override
    public void onMessage(@NonNull Message message, @Nullable byte[] pattern) {
        try {
            String payload = new String(message.getBody(), StandardCharsets.UTF_8);
            NotificationBatchPushMessage batch = objectMapper.readValue(payload, NotificationBatchPushMessage.class);
            NotificationResponse template = batch.template();
            if (template == null || batch.recipients() == null || batch.recipients().isEmpty()) {
                return;
            }
            for (NotificationBatchPushMessage.RecipientEntry entry : batch.recipients()) {
                if (entry.recipientId() == null || userRegistry.getUser(entry.recipientId()) == null) {
                    continue;
                }
                NotificationResponse dto = NotificationResponse.builder()
                        .id(entry.notificationId())
                        .type(template.getType())
                        .title(template.getTitle())
                        .message(template.getMessage())
                        .targetUrl(template.getTargetUrl())
                        .read(false)
                        .createdAt(template.getCreatedAt())
                        .actor(template.getActor())
                        .build();
                messagingTemplate.convertAndSendToUser(entry.recipientId(), USER_QUEUE, dto);
            }
        } catch (Exception ex) {
            log.warn("Không thể chuyển tiếp thông báo từ Redis Pub/Sub sang WebSocket", ex);
        }
    }
}
