package com.spoilerguardian.show;

import java.time.Duration;
import java.util.function.Supplier;

import com.spoilerguardian.show.CatalogViews.Details;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
class ShowCache {
    record Imported(long id) {}
    private static final Logger log = LoggerFactory.getLogger(ShowCache.class);
    private static final Duration TTL = Duration.ofMinutes(1);
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final boolean enabled;

    ShowCache(StringRedisTemplate redis, ObjectMapper json,
              @Value("${guardian.redis.cache:false}") boolean enabled) {
        this.redis = redis;
        this.json = json;
        this.enabled = enabled;
    }

    private String key(long id) {
        return "guardian:v1:show:" + id;
    }

    Details get(long id, Supplier<Details> load) {
        // Transactional callers may see uncommitted data that must never enter a shared cache.
        if (!enabled || TransactionSynchronizationManager.isActualTransactionActive()) return load.get();
        try {
            String value = redis.opsForValue().get(key(id));
            if (value != null) {
                Details hit = json.readValue(value, Details.class);
                if (hit != null && hit.id() == id && hit.title() != null && hit.sourceUrl() != null
                        && hit.genres() != null) return hit;
            }
        } catch (JacksonException malformed) {
            log.warn("Ignoring invalid cached show {}", id);
        } catch (DataAccessException unavailable) {
            log.debug("Redis read unavailable, using PostgreSQL");
            return load.get();
        }
        Details details = load.get();
        try {
            redis.opsForValue().set(key(id), json.writeValueAsString(details), TTL);
        } catch (DataAccessException | JacksonException unavailable) {
            log.debug("Skipping show cache write");
        }
        return details;
    }

    @TransactionalEventListener
    public void invalidate(Imported imported) {
        if (!enabled) return;
        try {
            redis.delete(key(imported.id()));
        } catch (DataAccessException unavailable) {
            log.warn("Show cache eviction unavailable, relying on expiry");
        }
    }
}
