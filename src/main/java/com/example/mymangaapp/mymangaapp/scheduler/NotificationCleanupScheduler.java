package com.example.mymangaapp.mymangaapp.scheduler;

import com.example.mymangaapp.mymangaapp.service.notification.NotificationService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class NotificationCleanupScheduler {

    static final Duration RETENTION = Duration.ofDays(60);
    static final Duration LOCK_TTL = Duration.ofMinutes(15);
    static final int BATCH_SIZE = 1000;
    static final int MAX_BATCHES_PER_RUN = 50;

    NotificationService notificationService;
    SchedulerLock schedulerLock;

    // Chạy lúc 03:30 sáng mỗi ngày để xóa thông báo cũ quá 60 ngày theo từng lô
    @Scheduled(cron = "0 30 3 * * *")
    public void cleanupExpiredNotifications() {
        schedulerLock.runWithLock("notification-cleanup", LOCK_TTL, () -> {
            try {
                Instant cutoff = Instant.now().minus(RETENTION);
                int totalDeleted = 0;
                for (int i = 0; i < MAX_BATCHES_PER_RUN; i++) {
                    int deleted = notificationService.deleteBatchOlderThan(cutoff, BATCH_SIZE);
                    totalDeleted += deleted;
                    if (deleted < BATCH_SIZE) {
                        break;
                    }
                }
                if (totalDeleted > 0) {
                    log.info("Đã dọn {} thông báo cũ hơn {} ngày.", totalDeleted, RETENTION.toDays());
                }
            } catch (Exception ex) {
                log.error("Lỗi khi dọn dẹp thông báo cũ", ex);
            }
        });
    }
}
