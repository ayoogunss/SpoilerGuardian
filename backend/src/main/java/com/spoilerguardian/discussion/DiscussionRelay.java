package com.spoilerguardian.discussion;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@ConditionalOnProperty(name = "guardian.redis.events", havingValue = "true")
class DiscussionRelay {
    private static final Logger log = LoggerFactory.getLogger(DiscussionRelay.class);
    private static final String CHANNEL = "guardian:v1:discussions";
    private final StringRedisTemplate redis;
    private final RedisMessageListenerContainer listener = new RedisMessageListenerContainer();

    DiscussionRelay(StringRedisTemplate redis, DiscussionSocket socket) {
        this.redis = redis;
        listener.setConnectionFactory(redis.getConnectionFactory());
        listener.setAutoStartup(false);
        listener.setRecoveryInterval(1000);
        listener.addMessageListener((message, pattern) -> {
            byte[] body = message.getBody();
            if (body.length < 38 || body.length > 56) return;
            String value = new String(body, StandardCharsets.US_ASCII);
            try {
                int separator = value.indexOf(':');
                if (separator < 1) return;
                long episode = Long.parseLong(value.substring(0, separator));
                UUID id = UUID.fromString(value.substring(separator + 1));
                if (episode > 0 && value.equals(episode + ":" + id)) {
                    socket.committed(new DiscussionChanged(episode, id));
                }
            } catch (IllegalArgumentException invalid) {
                // Drop malformed signals without logging their payload.
            }
        }, new ChannelTopic(CHANNEL));
    }

    @Bean
    RedisMessageListenerContainer discussionSubscription() {
        return listener;
    }

    // Defer the first connection so an offline Redis cannot block API startup.
    @Scheduled(fixedDelay = 5000)
    public void subscribe() {
        if (listener.isRunning()) return;
        try {
            listener.start();
        } catch (RuntimeException unavailable) {
            listener.stop();
            log.warn("Discussion relay unavailable, retrying in five seconds");
        }
    }

    @TransactionalEventListener
    public void broadcast(DiscussionChanged event) {
        try {
            redis.convertAndSend(CHANNEL, event.episode() + ":" + event.id());
        } catch (DataAccessException unavailable) {
            log.debug("Discussion refresh limited to local subscribers");
        }
    }
}
