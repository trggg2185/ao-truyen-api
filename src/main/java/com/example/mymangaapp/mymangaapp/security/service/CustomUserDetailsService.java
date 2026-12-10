package com.example.mymangaapp.mymangaapp.security.service;

import com.example.mymangaapp.mymangaapp.enums.UserStatus;
import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.repository.UserRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class CustomUserDetailsService {

    private static final Duration CACHE_TTL = Duration.ofMinutes(1);

    private final UserRepository userRepository;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactions;

    public CustomUserDetails loadUserById(String userId) {
        String key = cacheKey(userId);
        try {
            String cached = redis.opsForValue().get(key);
            if (cached != null) {
                return read(cached).toPrincipal(userId);
            }
        } catch (DataAccessException | IllegalStateException ex) {
            log.warn("Không đọc được auth cache từ Redis cho user {}, fallback sang DB: {}", userId, ex.getMessage());
        }

        // Đọc DB trong transaction ngắn, KHÔNG giữ khoá FOR UPDATE hay gọi Redis bên trong transaction
        Account account = transactions.execute(status -> {
            status.setRollbackOnly();
            var user = userRepository.findWithDetailsById(userId)
                    .orElseThrow(() -> new AppException(ResponseCode.UNAUTHENTICATED));
            if (user.getStatus() != UserStatus.ACTIVE) {
                throw new AppException(ResponseCode.UNAUTHENTICATED);
            }
            return new Account(user.getUsername(), user.getRoles().stream()
                    .map(role -> "ROLE_" + role.getName()).toList());
        });

        try {
            redis.opsForValue().set(key, write(account), CACHE_TTL);
        } catch (DataAccessException ex) {
            log.warn("Không ghi được auth cache vào Redis cho user {}: {}", userId, ex.getMessage());
        }
        return account.toPrincipal(userId);
    }

    public void evict(String userId) {
        String key = cacheKey(userId);
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deleteQuietly(key, userId);
                }
            });
            return;
        }
        deleteQuietly(key, userId);
    }

    private void deleteQuietly(String key, String userId) {
        try {
            redis.delete(key);
        } catch (DataAccessException ex) {
            log.warn("Không xoá được auth cache Redis cho user {}: {}", userId, ex.getMessage());
        }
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
