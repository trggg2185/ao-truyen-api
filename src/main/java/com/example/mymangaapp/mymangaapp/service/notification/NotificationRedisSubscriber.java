package com.example.mymangaapp.mymangaapp.service.notification;

import com.example.mymangaapp.mymangaapp.dto.notification.response.NotificationPushMessage;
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

    @Override
    public void onMessage(@NonNull Message message, @Nullable byte[] pattern) {
        try {
            String payload = new String(message.getBody(), StandardCharsets.UTF_8);
            NotificationPushMessage push = objectMapper.readValue(payload, NotificationPushMessage.class);
            if (push.recipientId() != null && push.notification() != null) {
                messagingTemplate.convertAndSendToUser(push.recipientId(), USER_QUEUE, push.notification());
            }
        } catch (Exception ex) {
            log.warn("Không thể chuyển tiếp thông báo từ Redis Pub/Sub sang WebSocket", ex);
        }
    }
}
