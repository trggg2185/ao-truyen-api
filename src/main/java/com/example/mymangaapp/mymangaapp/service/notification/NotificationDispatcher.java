package com.example.mymangaapp.mymangaapp.service.notification;

import com.example.mymangaapp.mymangaapp.constant.RoleConstants;
import com.example.mymangaapp.mymangaapp.dto.notification.response.NotificationPushMessage;
import com.example.mymangaapp.mymangaapp.dto.notification.response.NotificationResponse;
import com.example.mymangaapp.mymangaapp.dto.user.response.UserSummaryResponse;
import com.example.mymangaapp.mymangaapp.enums.TransGroupStatus;
import com.example.mymangaapp.mymangaapp.enums.UserStatus;
import com.example.mymangaapp.mymangaapp.event.NotificationEvent;
import com.example.mymangaapp.mymangaapp.repository.BookmarkRepository;
import com.example.mymangaapp.mymangaapp.repository.TransGroupRepository;
import com.example.mymangaapp.mymangaapp.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.*;

@Component
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class NotificationDispatcher {

    static final int BATCH_SIZE = 500;
    static final int MAX_TITLE = 200;
    static final int MAX_MESSAGE = 500;
    static final int MAX_TARGET_URL = 500;

    static final String INSERT_SQL = """
            INSERT INTO notification
                (id, recipient_id, actor_id, type, title, message, target_url, is_read, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    BookmarkRepository bookmarkRepository;
    TransGroupRepository transGroupRepository;
    UserRepository userRepository;
    JdbcTemplate jdbcTemplate;
    StringRedisTemplate stringRedisTemplate;
    ObjectMapper objectMapper;

    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handle(NotificationEvent event) {
        try {
            List<String> recipientIds = resolveRecipients(event);
            if (recipientIds.isEmpty()) {
                return;
            }

            UserSummaryResponse actor = event.actorId() != null
                    ? userRepository.findSummaryById(event.actorId()).orElse(null)
                    : null;

            String title = truncate(event.title(), MAX_TITLE);
            String message = truncate(event.message(), MAX_MESSAGE);
            String targetUrl = truncate(event.targetUrl(), MAX_TARGET_URL);
            Instant now = Instant.now();
            Timestamp ts = Timestamp.from(now);

            List<NotificationPushMessage> pushes = new ArrayList<>(recipientIds.size());
            for (int start = 0; start < recipientIds.size(); start += BATCH_SIZE) {
                List<String> chunk = recipientIds.subList(start, Math.min(start + BATCH_SIZE, recipientIds.size()));
                List<NotificationPushMessage> chunkPushes = new ArrayList<>(chunk.size());
                for (String recipientId : chunk) {
                    String id = UUID.randomUUID().toString();
                    NotificationResponse dto = NotificationResponse.builder()
                            .id(id)
                            .type(event.type())
                            .title(title)
                            .message(message)
                            .targetUrl(targetUrl)
                            .read(false)
                            .createdAt(now)
                            .actor(actor)
                            .build();
                    chunkPushes.add(new NotificationPushMessage(recipientId, dto));
                }

                jdbcTemplate.batchUpdate(INSERT_SQL, chunkPushes, BATCH_SIZE, (ps, item) -> {
                    NotificationResponse n = item.notification();
                    ps.setString(1, n.getId());
                    ps.setString(2, item.recipientId());
                    if (event.actorId() != null) {
                        ps.setString(3, event.actorId());
                    } else {
                        ps.setNull(3, Types.VARCHAR);
                    }
                    ps.setString(4, n.getType().name());
                    ps.setString(5, n.getTitle());
                    ps.setString(6, n.getMessage());
                    if (n.getTargetUrl() != null) {
                        ps.setString(7, n.getTargetUrl());
                    } else {
                        ps.setNull(7, Types.VARCHAR);
                    }
                    ps.setBoolean(8, false);
                    ps.setTimestamp(9, ts);
                    ps.setTimestamp(10, ts);
                });
                pushes.addAll(chunkPushes);
            }

            publishToRedis(pushes);
        } catch (Exception ex) {
            log.error("Lỗi xử lý sự kiện thông báo {}", event.type(), ex);
        }
    }

    private List<String> resolveRecipients(NotificationEvent event) {
        Set<String> recipients = new LinkedHashSet<>();

        if (event.directRecipientIds() != null) {
            event.directRecipientIds().stream()
                    .filter(Objects::nonNull)
                    .forEach(recipients::add);
        }
        if (event.bookmarkMangaId() != null) {
            recipients.addAll(bookmarkRepository.findActiveUserIdsByMangaId(event.bookmarkMangaId()));
        }
        if (event.teamMangaId() != null) {
            List<String> groupIds = transGroupRepository.findGroupIdsByMangaIdAndStatus(
                    event.teamMangaId(), TransGroupStatus.APPROVED);
            addGroupUsers(recipients, groupIds);
        }
        if (event.teamGroupIds() != null && !event.teamGroupIds().isEmpty()) {
            addGroupUsers(recipients, event.teamGroupIds());
        }
        if (event.notifyAdmins()) {
            recipients.addAll(userRepository.findUserIdsByRoleAndStatus(RoleConstants.ADMIN, UserStatus.ACTIVE));
        }

        if (event.actorId() != null) {
            recipients.remove(event.actorId());
        }
        if (event.excludeUserIds() != null) {
            recipients.removeAll(event.excludeUserIds());
        }

        return new ArrayList<>(recipients);
    }

    private void addGroupUsers(Set<String> recipients, Collection<String> groupIds) {
        if (groupIds.isEmpty()) {
            return;
        }
        recipients.addAll(transGroupRepository.findActiveLeaderIdsByGroupIds(groupIds, TransGroupStatus.APPROVED));
        recipients.addAll(transGroupRepository.findActiveMemberIdsByGroupIds(groupIds, TransGroupStatus.APPROVED));
    }

    private void publishToRedis(List<NotificationPushMessage> pushes) {
        for (NotificationPushMessage push : pushes) {
            try {
                String json = objectMapper.writeValueAsString(push);
                stringRedisTemplate.convertAndSend(NotificationRedisSubscriber.CHANNEL, json);
            } catch (Exception ex) {
                log.warn("Không thể publish thông báo {} lên Redis Pub/Sub", push.notification().getId(), ex);
            }
        }
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength - 1) + "…";
    }
}
