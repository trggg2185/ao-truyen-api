package com.example.mymangaapp.mymangaapp.security.config;

import com.example.mymangaapp.mymangaapp.security.websocket.WebSocketSessionRegistry;
import com.example.mymangaapp.mymangaapp.service.notification.NotificationRedisSubscriber;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;

@Configuration
@Slf4j
public class RedisConfig {

    @Bean("redisPubSubExecutor")
    Executor redisPubSubExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("redis-sub-");
        executor.setRejectedExecutionHandler((r, e) ->
                log.warn("Hàng đợi redisPubSubExecutor đầy, bỏ qua 1 gói thông báo realtime."));
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.initialize();
        return executor;
    }

    @Bean
    RedisMessageListenerContainer redisMessageListenerContainer(
            RedisConnectionFactory connectionFactory,
            NotificationRedisSubscriber notificationRedisSubscriber,
            WebSocketSessionRegistry sessionRegistry,
            @Qualifier("redisPubSubExecutor") Executor redisPubSubExecutor
    ) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.setTaskExecutor(redisPubSubExecutor);
        container.addMessageListener(notificationRedisSubscriber, new ChannelTopic(NotificationRedisSubscriber.CHANNEL));
        container.addMessageListener(
                (message, pattern) -> sessionRegistry.closeLocalSessions(
                        new String(message.getBody(), StandardCharsets.UTF_8)),
                new ChannelTopic(WebSocketSessionRegistry.DISCONNECT_CHANNEL));
        return container;
    }
}
