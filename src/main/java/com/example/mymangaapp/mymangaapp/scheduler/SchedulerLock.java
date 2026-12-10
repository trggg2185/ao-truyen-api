package com.example.mymangaapp.mymangaapp.scheduler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Component
@Slf4j
@RequiredArgsConstructor
public class SchedulerLock {

    private static final String PREFIX = "mymangaapp:scheduler-lock:";
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) else return 0 end",
            Long.class
    );

    private final StringRedisTemplate redis;

    /** Chạy tác vụ định kỳ nếu giành được Redis lock phân tán (tránh chạy trùng giữa nhiều node). */
    public void runWithLock(String jobName, Duration ttl, Runnable task) {
        String key = PREFIX + jobName;
        String token = UUID.randomUUID().toString();
        Boolean acquired;
        try {
            acquired = redis.opsForValue().setIfAbsent(key, token, ttl);
        } catch (DataAccessException ex) {
            log.warn("Không lấy được Redis lock cho job {}, bỏ qua lượt chạy này: {}", jobName, ex.getMessage());
            return;
        }
        if (!Boolean.TRUE.equals(acquired)) {
            return;
        }
        try {
            task.run();
        } finally {
            try {
                redis.execute(UNLOCK_SCRIPT, List.of(key), token);
            } catch (DataAccessException ex) {
                log.debug("Không giải phóng được Redis lock {}: {}", key, ex.getMessage());
            }
        }
    }
}
