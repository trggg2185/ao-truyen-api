package com.example.mymangaapp.mymangaapp.service.notification;

import com.example.mymangaapp.mymangaapp.constant.RoleConstants;
import com.example.mymangaapp.mymangaapp.dto.notification.response.NotificationBatchPushMessage;
import com.example.mymangaapp.mymangaapp.dto.notification.response.NotificationBatchPushMessage.RecipientEntry;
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
import org.springframework.data.domain.PageRequest;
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
    static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    static final String INSERT_SQL = """
            INSERT IGNORE INTO notification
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
            UserSummaryResponse actor = event.actorId() != null
                    ? userRepository.findSummaryById(event.actorId()).orElse(null)
                    : null;

            Instant now = Instant.now();
            Timestamp ts = Timestamp.from(now);
            NotificationResponse template = NotificationResponse.builder()
                    .type(event.type())
                    .title(truncate(event.title(), MAX_TITLE))
                    .message(truncate(event.message(), MAX_MESSAGE))
                    .targetUrl(truncate(event.targetUrl(), MAX_TARGET_URL))
                    .read(false)
                    .createdAt(now)
                    .actor(actor)
                    .build();

            Set<String> excluded = new HashSet<>();
            if (event.actorId() != null) {
                excluded.add(event.actorId());
            }
            if (event.excludeUserIds() != null) {
                excluded.addAll(event.excludeUserIds());
            }

            Set<String> smallRecipients = resolveDirectRecipients(event, excluded);
            if (!smallRecipients.isEmpty()) {
                List<String> list = new ArrayList<>(smallRecipients);
                for (int start = 0; start < list.size(); start += BATCH_SIZE) {
                    dispatchChunk(list.subList(start, Math.min(start + BATCH_SIZE, list.size())), template, actor, ts);
                }
                excluded.addAll(smallRecipients);
            }

            // Phân trang keyset cho danh sách bookmark để không nạp toàn bộ ID/DTO vào RAM cùng lúc
            if (event.bookmarkMangaId() != null) {
                String afterUserId = null;
                PageRequest page = PageRequest.of(0, BATCH_SIZE);
                while (true) {
                    List<String> batchIds = bookmarkRepository.findActiveUserIdsByMangaIdAfter(
                            event.bookmarkMangaId(), afterUserId, page);
                    if (batchIds.isEmpty()) {
                        break;
                    }
                    afterUserId = batchIds.getLast();
                    List<String> filtered = batchIds.stream()
                            .filter(id -> !excluded.contains(id))
                            .toList();
                    if (!filtered.isEmpty()) {
                        dispatchChunk(filtered, template, actor, ts);
                    }
                    if (batchIds.size() < BATCH_SIZE) {
                        break;
                    }
                }
            }
        } catch (Exception ex) {
            log.error("Lỗi xử lý sự kiện thông báo {}", event.type(), ex);
        }
    }

    private void dispatchChunk(
            List<String> recipientIds,
            NotificationResponse template,
            UserSummaryResponse actor,
            Timestamp ts
    ) {
        List<RecipientEntry> entries = new ArrayList<>(recipientIds.size());
        for (String recipientId : recipientIds) {
            entries.add(new RecipientEntry(recipientId, UUID.randomUUID().toString()));
        }

        Calendar utcCal = Calendar.getInstance(UTC);
        try {
            jdbcTemplate.batchUpdate(INSERT_SQL, entries, BATCH_SIZE, (ps, entry) -> {
                ps.setString(1, entry.notificationId());
                ps.setString(2, entry.recipientId());
                if (actor != null) {
                    ps.setString(3, actor.getId());
                } else {
                    ps.setNull(3, Types.VARCHAR);
                }
                ps.setString(4, template.getType().name());
                ps.setString(5, template.getTitle());
                ps.setString(6, template.getMessage());
                if (template.getTargetUrl() != null) {
                    ps.setString(7, template.getTargetUrl());
                } else {
                    ps.setNull(7, Types.VARCHAR);
                }
                ps.setBoolean(8, false);
                ps.setTimestamp(9, ts, utcCal);
                ps.setTimestamp(10, ts, utcCal);
            });
        } catch (Exception ex) {
            log.error("Lỗi ghi batch {} thông báo loại {}", entries.size(), template.getType(), ex);
            return;
        }

        try {
            String json = objectMapper.writeValueAsString(new NotificationBatchPushMessage(template, entries));
            stringRedisTemplate.convertAndSend(NotificationRedisSubscriber.CHANNEL, json);
        } catch (Exception ex) {
            log.warn("Không thể publish batch {} thông báo lên Redis Pub/Sub", entries.size(), ex);
        }
    }

    private Set<String> resolveDirectRecipients(NotificationEvent event, Set<String> excluded) {
        Set<String> recipients = new LinkedHashSet<>();

        if (event.directRecipientIds() != null) {
            event.directRecipientIds().stream()
                    .filter(Objects::nonNull)
                    .forEach(recipients::add);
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

        recipients.removeAll(excluded);
        return recipients;
    }

    private void addGroupUsers(Set<String> recipients, Collection<String> groupIds) {
        if (groupIds.isEmpty()) {
            return;
        }
        recipients.addAll(transGroupRepository.findActiveLeaderIdsByGroupIds(groupIds, TransGroupStatus.APPROVED));
        recipients.addAll(transGroupRepository.findActiveMemberIdsByGroupIds(groupIds, TransGroupStatus.APPROVED));
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength - 1) + "…";
    }
}
