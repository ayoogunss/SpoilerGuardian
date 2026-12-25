package com.spoilerguardian.discussion;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableWebSocket
class LiveConfig implements WebSocketConfigurer {
    private final DiscussionSocket socket;

    LiveConfig(DiscussionSocket socket) {
        this.socket = socket;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // Same-origin by default. Vite proxies both HTTP and WebSocket requests.
        registry.addHandler(socket, "/ws/discussions");
    }
}
