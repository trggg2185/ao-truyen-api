package com.example.mymangaapp.mymangaapp.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class ChapterViewService {

    private static final String PENDING_KEY = "mymangaapp:views:chapter";
    private static final String PROCESSING_KEY = "mymangaapp:views:chapter:processing";

    private static final RedisScript<Long> INCREMENT = RedisScript.of("""
            if redis.call('SET', KEYS[1], '1', 'NX', 'EX', '1800') then
                redis.call('HINCRBY', KEYS[2], ARGV[1], 1)
                return 1
            end
            return 0
            """, Long.class);

    private static final RedisScript<List> CLAIM = RedisScript.of("""
            if redis.call('EXISTS', KEYS[2]) == 0 then
                if redis.call('EXISTS', KEYS[1]) == 0 then return {} end
                redis.call('RENAME', KEYS[1], KEYS[2])
            end
            redis.call('HSETNX', KEYS[2], '_batch', ARGV[1])
            return redis.call('HGETALL', KEYS[2])
            """, List.class);

    private static final RedisScript<Long> ACKNOWLEDGE = RedisScript.of("""
            if redis.call('HGET', KEYS[1], '_batch') == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;

    public void incrementView(String chapterId, String userId, String clientIp) {
        if (userId == null && (clientIp == null || clientIp.isBlank())) return;
        String viewer = userId == null ? "ip:" + clientIp : "user:" + userId;
        String lock = "mymangaapp:views-lock:chapter:" + chapterId + ":" + viewer;
        try {
            redis.execute(INCREMENT, List.of(lock, PENDING_KEY), chapterId);
        } catch (RuntimeException e) {
            log.warn("Could not buffer view for chapter {}", chapterId, e);
        }
    }

    public ViewBatch claimPendingViews() {
        List<?> raw = redis.execute(CLAIM, List.of(PENDING_KEY, PROCESSING_KEY), UUID.randomUUID().toString());
        if (raw == null || raw.isEmpty()) return null;

        String id = null;
        Map<String, Long> counts = new TreeMap<>();
        for (int i = 0; i < raw.size(); i += 2) {
            String field = raw.get(i).toString();
            String value = raw.get(i + 1).toString();
            if ("_batch".equals(field)) {
                id = value;
            } else {
                try {
                    counts.put(field, Long.parseLong(value));
                } catch (NumberFormatException e) {
                    log.warn("Invalid buffered views for chapter {}", field);
                }
            }
        }
        return new ViewBatch(id, List.copyOf(counts.entrySet()));
    }

    public boolean isCurrent(String id) {
        return id.equals(redis.opsForHash().get(PROCESSING_KEY, "_batch"));
    }

    public void acknowledge(String id) {
        redis.execute(ACKNOWLEDGE, List.of(PROCESSING_KEY), id);
    }

    public record ViewBatch(String id, List<Map.Entry<String, Long>> views) {}
}
