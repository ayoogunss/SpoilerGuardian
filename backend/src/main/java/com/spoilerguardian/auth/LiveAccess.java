package com.spoilerguardian.auth;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.spoilerguardian.spoiler.SpoilerService;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class LiveAccess {
    public record Grant(long viewer, UUID session, long episode, Instant expires) {}
    private record Ticket(Grant grant, Instant deadline) {}

    private final Map<UUID, Ticket> tickets = new ConcurrentHashMap<>();
    private final SessionRepository sessions;
    private final SpoilerService spoilers;

    LiveAccess(SessionRepository sessions, SpoilerService spoilers) {
        this.sessions = sessions;
        this.spoilers = spoilers;
    }

    public UUID issue(Jwt jwt, long episode) {
        long viewer = Long.parseLong(jwt.getSubject());
        spoilers.requireWatched(viewer, episode);
        var grant = new Grant(viewer, UUID.fromString(jwt.getClaimAsString("sid")), episode, jwt.getExpiresAt());
        return store(grant);
    }

    private synchronized UUID store(Grant grant) {
        if (tickets.size() >= 4096) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        UUID id = UUID.randomUUID();
        tickets.put(id, new Ticket(grant, Instant.now().plusSeconds(15)));
        return id;
    }

    public void prune() {
        Instant now = Instant.now();
        tickets.values().removeIf(ticket -> !now.isBefore(ticket.deadline()));
    }

    public Grant redeem(UUID id) {
        // Atomic removal also prevents simultaneous connections from sharing a ticket.
        Ticket ticket = tickets.remove(id);
        if (ticket == null || !Instant.now().isBefore(ticket.deadline())) {
            throw new AccessDeniedException("Invalid subscription");
        }
        check(ticket.grant());
        return ticket.grant();
    }

    public void check(Grant grant) {
        if (!Instant.now().isBefore(grant.expires()) || !sessions.active(grant.session(), grant.viewer())) {
            throw new AccessDeniedException("Inactive session");
        }
        spoilers.requireWatched(grant.viewer(), grant.episode());
    }
}
