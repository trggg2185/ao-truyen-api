package com.example.mymangaapp.mymangaapp.security.service;

import com.example.mymangaapp.mymangaapp.enums.UserStatus;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.repository.UserRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CustomUserDetailsService {

    private static final Duration CACHE_TTL = Duration.ofMinutes(1);

    private final UserRepository userRepository;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactions;

    public CustomUserDetails loadUserById(String userId) {
        String key = cacheKey(userId);
        String cached = redis.opsForValue().get(key);
        if (cached != null) {
            return read(cached).toPrincipal(userId);
        }

        return transactions.execute(status -> {
            // Writers evict with the same row locked, so a miss cannot republish pre-update data.
            var user = userRepository.findByIdForUpdate(userId)
                    .orElseThrow(() -> new AppException(ResponseCode.UNAUTHENTICATED));
            if (user.getStatus() != UserStatus.ACTIVE) {
                throw new AppException(ResponseCode.UNAUTHENTICATED);
            }
            var account = new Account(user.getUsername(), user.getRoles().stream()
                    .map(role -> "ROLE_" + role.getName()).toList());
            redis.opsForValue().set(key, write(account), CACHE_TTL);
            return account.toPrincipal(userId);
        });
    }

    public void evict(String userId) {
        redis.delete(cacheKey(userId));
    }

    private String cacheKey(String userId) {
        return "mymangaapp:auth:user:" + userId;
    }

    private Account read(String json) {
        try {
            return objectMapper.readValue(json, Account.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Invalid authentication cache value", e);
        }
    }

    private String write(Account account) {
        try {
            return objectMapper.writeValueAsString(account);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not encode authentication cache value", e);
        }
    }

    private record Account(String username, List<String> roles) {
        CustomUserDetails toPrincipal(String userId) {
            return CustomUserDetails.builder()
                    .id(userId)
                    .username(username)
                    .authorities(roles.stream().map(SimpleGrantedAuthority::new).toList())
                    .build();
        }
    }
}
