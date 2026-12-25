package com.spoilerguardian.discussion;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import com.spoilerguardian.auth.LiveAccess;
import com.spoilerguardian.spoiler.SpoilerService;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
class DiscussionSocket extends TextWebSocketHandler {
    private static final class Client {
        final AtomicReference<UUID> pending = new AtomicReference<>();
        volatile LiveAccess.Grant grant;
        Instant deadline = Instant.now().plusSeconds(5);
    }

    private final Map<WebSocketSession, Client> clients = new ConcurrentHashMap<>();
    private final LiveAccess access;

    DiscussionSocket(LiveAccess access) {
        this.access = access;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        session.setTextMessageSizeLimit(64);
        clients.put(session, new Client());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        Client client = clients.get(session);
        if (client == null) return;
        synchronized (client) {
            if (client.grant != null || message.getPayloadLength() != 36
                    || !Instant.now().isBefore(client.deadline)) {
                close(session, CloseStatus.POLICY_VIOLATION);
                return;
            }
            try {
                client.grant = access.redeem(UUID.fromString(message.getPayload()));
                client.deadline = Instant.now().plusSeconds(25);
                session.sendMessage(new TextMessage("ready"));
            } catch (IllegalArgumentException | AccessDeniedException | SpoilerService.MissingEpisode denied) {
                close(session, CloseStatus.POLICY_VIOLATION);
            } catch (IOException | RuntimeException failure) {
                close(session, CloseStatus.SERVER_ERROR);
            }
        }
    }

    // The publisher receives its own Redis signal. Bound replay memory per instance.
    private final LinkedHashSet<UUID> recent = new LinkedHashSet<>();

    @Order(0)
    @TransactionalEventListener
    public void committed(DiscussionChanged event) {
        synchronized (recent) {
            if (!recent.add(event.id())) return;
            if (recent.size() > 4096) recent.removeFirst();
        }
        // Coalesce bursts. Each refresh reads the latest authorized page.
        clients.values().forEach(client -> {
            var grant = client.grant;
            if (grant != null && grant.episode() == event.episode()) client.pending.set(event.id());
        });
    }

    @Scheduled(fixedDelay = 200)
    public void flush() {
        access.prune();
        clients.forEach(this::deliver);
    }

    private void deliver(WebSocketSession session, Client client) {
        synchronized (client) {
            Instant now = Instant.now();
            if (client.grant == null) {
                if (!now.isBefore(client.deadline)) close(session, CloseStatus.POLICY_VIOLATION);
                return;
            }
            if (!now.isBefore(client.grant.expires())) {
                close(session, new CloseStatus(4001));
                return;
            }
            UUID event = client.pending.getAndSet(null);
            if (event == null && now.isBefore(client.deadline)) return;
            try {
                access.check(client.grant);
                session.sendMessage(new TextMessage(event == null ? "ping" : "changed:" + event));
                client.deadline = now.plusSeconds(25);
            } catch (AccessDeniedException | SpoilerService.MissingEpisode denied) {
                close(session, CloseStatus.POLICY_VIOLATION);
            } catch (IOException | RuntimeException failure) {
                close(session, CloseStatus.SERVER_ERROR);
            }
        }
    }

    private void close(WebSocketSession session, CloseStatus status) {
        clients.remove(session);
        try {
            session.close(status);
        } catch (IOException ignored) {
            // The peer has already disconnected.
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        clients.remove(session);
    }
}
