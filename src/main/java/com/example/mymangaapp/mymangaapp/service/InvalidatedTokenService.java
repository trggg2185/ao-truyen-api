package com.example.mymangaapp.mymangaapp.service;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
// Service dùng để lưu trữ các token invalidated bằng redis
public class InvalidatedTokenService {

    StringRedisTemplate redisTemplate;

    static String REDIS_KEY_PREFIX = "mymangaapp:invalidated-token:jti:";

    public void invalidateToken(String token, long ttlInSeconds) {
        if (ttlInSeconds > 0) {
            String key = REDIS_KEY_PREFIX + token;
            try {
                redisTemplate.opsForValue().set(key, "invalidated", ttlInSeconds, TimeUnit.SECONDS);
                log.debug("Token bị vô hiệu hoá");
            } catch (DataAccessException ex) {
                log.error("Không ghi được token vào Redis blacklist: {}", ex.getMessage());
            }
        }
    }

    public boolean isTokenInvalidated(String token) {
        String key = REDIS_KEY_PREFIX + token;
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(key));
        } catch (DataAccessException ex) {
            // Tránh làm sập 100% request có Bearer token khi Redis tạm gián đoạn
            log.error("Không kiểm tra được Redis blacklist token, tạm cho qua trong khi Redis gián đoạn: {}", ex.getMessage());
            return false;
        }
    }

}
