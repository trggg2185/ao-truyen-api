package com.example.mymangaapp.mymangaapp.service;

import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private static final String PREFIX = "mymangaapp:refresh:";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<String> refreshRotateScript;

    @Value("${app.auth.refresh-ttl}")
    private Duration refreshTtl;

    @Value("${app.auth.refresh-grace}")
    private Duration grace;

    public String createSession(String userId) {
        String raw = randomToken();
        String hash = sha256(raw);
        String result = redis.execute(refreshRotateScript, List.of(PREFIX + "token:" + hash),
                "create", PREFIX, userId, UUID.randomUUID().toString(), hash, String.valueOf(refreshTtl.toMillis()));
        if (!"OK".equals(result)) throw new IllegalStateException("Refresh session was not created");
        return raw;
    }

    public Rotation rotate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new AppException(ResponseCode.UNAUTHENTICATED);
        }

        String next = randomToken();
        String hash = sha256(rawToken);
        String nextHash = sha256(next);
        String result = redis.execute(refreshRotateScript, List.of(PREFIX + "token:" + hash),
                "rotate", PREFIX, hash, nextHash, String.valueOf(refreshTtl.toMillis()),
                String.valueOf(grace.toMillis()));

        if (result != null && result.startsWith("OK|")) return new Rotation(result.substring(3), next);
        if (result != null && result.startsWith("GRACE|")) return new Rotation(result.substring(6), null);
        throw new AppException(ResponseCode.UNAUTHENTICATED);
    }

    public void revoke(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return;
        redis.execute(refreshRotateScript, List.of(PREFIX + "token:" + sha256(rawToken)), "revoke", PREFIX);
    }

    public void revokeAllForUser(String userId) {
        redis.execute(refreshRotateScript, List.of(PREFIX + "user:" + userId), "revoke-user", PREFIX, userId);
    }

    private static String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public record Rotation(String userId, String newRefreshToken) {}
}
