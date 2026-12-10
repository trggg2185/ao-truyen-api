package com.example.mymangaapp.mymangaapp.security.websocket;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;

import java.io.IOException;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

@Component
@Slf4j
public class WebSocketSessionRegistry {

    public static final String DISCONNECT_CHANNEL = "ws:disconnect";
    private static final int MAX_SESSIONS_PER_USER = 5;

    private final StringRedisTemplate redis;
    private final Map<String, WebSocketSession> sessionsById = new ConcurrentHashMap<>();
    private final Map<String, String> userBySessionId = new ConcurrentHashMap<>();
    private final Map<String, Deque<String>> sessionIdsByUser = new ConcurrentHashMap<>();

    public WebSocketSessionRegistry(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public WebSocketHandler decorate(WebSocketHandler handler) {
        return new WebSocketHandlerDecorator(handler) {
            @Override
            public void afterConnectionEstablished(@NonNull WebSocketSession session) throws Exception {
                sessionsById.put(session.getId(), session);
                super.afterConnectionEstablished(session);
            }

            @Override
            public void afterConnectionClosed(@NonNull WebSocketSession session, @NonNull CloseStatus closeStatus)
                    throws Exception {
                unregisterSession(session.getId());
                super.afterConnectionClosed(session, closeStatus);
            }
        };
    }

    public void bindUser(String sessionId, String userId) {
        if (sessionId == null || userId == null) return;
        userBySessionId.put(sessionId, userId);
        Deque<String> deque = sessionIdsByUser.computeIfAbsent(userId, k -> new ConcurrentLinkedDeque<>());
        if (!deque.contains(sessionId)) {
            deque.addLast(sessionId);
        }
        while (deque.size() > MAX_SESSIONS_PER_USER) {
            String oldestId = deque.pollFirst();
            if (oldestId != null && !oldestId.equals(sessionId)) {
                closeQuietly(sessionsById.remove(oldestId), CloseStatus.POLICY_VIOLATION);
                userBySessionId.remove(oldestId);
            }
        }
    }

    public void unregisterSession(String sessionId) {
        if (sessionId == null) return;
        sessionsById.remove(sessionId);
        String userId = userBySessionId.remove(sessionId);
        if (userId != null) {
            sessionIdsByUser.computeIfPresent(userId, (k, deque) -> {
                deque.remove(sessionId);
                return deque.isEmpty() ? null : deque;
            });
        }
    }

    /** Đóng toàn bộ phiên WebSocket của user trên cả node hiện tại và các node khác qua Redis Pub/Sub. */
    public void disconnectUser(String userId) {
        if (userId == null || userId.isBlank()) return;
        closeLocalSessions(userId);
        try {
            redis.convertAndSend(DISCONNECT_CHANNEL, userId);
        } catch (DataAccessException ex) {
            log.warn("Không thể phát lệnh ngắt WebSocket qua Redis cho user {}", userId, ex);
        }
    }

    public void closeLocalSessions(String userId) {
        if (userId == null || userId.isBlank()) return;
        Deque<String> deque = sessionIdsByUser.remove(userId);
        if (deque == null) return;
        String sessionId;
        while ((sessionId = deque.pollFirst()) != null) {
            userBySessionId.remove(sessionId);
            closeQuietly(sessionsById.remove(sessionId), CloseStatus.POLICY_VIOLATION);
        }
    }

    private static void closeQuietly(WebSocketSession session, CloseStatus status) {
        if (session == null || !session.isOpen()) return;
        try {
            session.close(status);
        } catch (IOException | RuntimeException ex) {
            log.debug("Lỗi khi đóng phiên WebSocket {}", session.getId(), ex);
        }
    }
}
