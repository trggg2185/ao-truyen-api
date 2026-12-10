package com.example.mymangaapp.mymangaapp.security.websocket;

import com.example.mymangaapp.mymangaapp.exception.AppException;
import com.example.mymangaapp.mymangaapp.exception.ResponseCode;
import com.example.mymangaapp.mymangaapp.security.service.CustomUserDetails;
import com.example.mymangaapp.mymangaapp.security.service.CustomUserDetailsService;
import com.example.mymangaapp.mymangaapp.security.utils.JwtUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.lang.NonNull;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class WebSocketAuthChannelInterceptor implements ChannelInterceptor {

    static String ALLOWED_SUBSCRIBE_DESTINATION = "/user/queue/notifications";
    static String BEARER_PREFIX = "Bearer ";

    JwtUtils jwtUtils;
    CustomUserDetailsService customUserDetailsService;
    WebSocketSessionRegistry sessionRegistry;

    @Override
    public Message<?> preSend(@NonNull Message<?> message, @NonNull MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        if (StompCommand.CONNECT.equals(command) || StompCommand.STOMP.equals(command)) {
            authenticate(accessor);
        } else if (StompCommand.SUBSCRIBE.equals(command)) {
            if (accessor.getUser() == null) {
                throw new AppException(ResponseCode.UNAUTHENTICATED);
            }
            if (!ALLOWED_SUBSCRIBE_DESTINATION.equals(accessor.getDestination())) {
                throw new AppException(ResponseCode.UNAUTHORIZED);
            }
        } else if (StompCommand.SEND.equals(command)) {
            // Chưa có endpoint client->server STOMP; chặn gửi khung lạ
            throw new AppException(ResponseCode.UNAUTHORIZED);
        }

        return message;
    }

    private void authenticate(StompHeaderAccessor accessor) {
        String header = accessor.getFirstNativeHeader("Authorization");
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            throw new AppException(ResponseCode.UNAUTHENTICATED);
        }

        String token = header.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            throw new AppException(ResponseCode.UNAUTHENTICATED);
        }

        try {
            var claims = jwtUtils.verifiedClaims(token);
            if (claims == null || claims.getSubject() == null) {
                throw new AppException(ResponseCode.UNAUTHENTICATED);
            }
            CustomUserDetails details = customUserDetailsService.loadUserById(claims.getSubject());
            // Đặt principal = userId (UUID) để convertAndSendToUser(recipientId, ...) luôn định tuyến chính xác
            var auth = new UsernamePasswordAuthenticationToken(details.getId(), null, details.getAuthorities());
            accessor.setUser(auth);
            sessionRegistry.bindUser(accessor.getSessionId(), details.getId());
        } catch (AppException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new AppException(ResponseCode.UNAUTHENTICATED);
        }
    }
}
