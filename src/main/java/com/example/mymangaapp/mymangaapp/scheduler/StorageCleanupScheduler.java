package com.example.mymangaapp.mymangaapp.scheduler;

import com.example.mymangaapp.mymangaapp.service.storage.ObjectStorage;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class StorageCleanupScheduler {

    ObjectStorage objectStorage;
    SchedulerLock schedulerLock;

    static String TMP_PREFIX = "tmp/";
    static Duration TMP_THRESHOLD = Duration.ofHours(3); // 3 tiếng
    static Duration LOCK_TTL = Duration.ofMinutes(30);


    // -----------------------------------chức năng của hệ thống----------------------------------- //

    // Cron expression: second - minute - hour - day of month - month - day of week
    // 2 số 0 ở đầu nghĩa là chạy vào lúc 0 giây 0 phút của mọi giờ, mọi ngày
    @Scheduled(cron = "0 0 * * * *")
    public void cleanupTmpFiles() {
        schedulerLock.runWithLock("storage-tmp-cleanup", LOCK_TTL, () -> {
            try {
                Instant thresholdTime = Instant.now().minus(TMP_THRESHOLD);
                objectStorage.deleteFilesWithPrefix(TMP_PREFIX, thresholdTime);
            } catch (Exception e) {
                log.error("Lỗi dọn dẹp tmp r2!", e);
            }
        });
    }

}
