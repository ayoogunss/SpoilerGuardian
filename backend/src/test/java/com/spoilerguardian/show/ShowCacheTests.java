package com.spoilerguardian.show;

import java.time.Duration;
import java.util.List;

import com.spoilerguardian.show.CatalogViews.Details;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShowCacheTests {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final ObjectMapper json = new ObjectMapper();
    private final ShowCache cache = new ShowCache(redis, json, true);
    private final Details show = new Details(1, "Test", null, "https://example.org", null, List.of());
    private final String key = "guardian:v1:show:1";

    @SuppressWarnings("unchecked")
    private ValueOperations<String, String> values() {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        return values;
    }

    @Test
    void hitDoesNotLoadDatabase() {
        when(values().get(key)).thenReturn(json.writeValueAsString(show));
        assertThat(cache.get(1, () -> { throw new AssertionError(); })).isEqualTo(show);
    }

    @Test
    void invalidJsonIsReplacedWithExpiringPublicData() {
        var values = values();
        when(values.get(key)).thenReturn("{");
        assertThat(cache.get(1, () -> show)).isEqualTo(show);
        verify(values).set(key, json.writeValueAsString(show), Duration.ofMinutes(1));
    }

    @Test
    void outageFallsBackWithoutMaskingDatabaseErrors() {
        when(values().get(key)).thenThrow(new RedisConnectionFailureException("offline"));
        assertThat(cache.get(1, () -> show)).isEqualTo(show);
        assertThatThrownBy(() -> cache.get(1, () -> { throw new CatalogService.MissingResource(); }))
                .isInstanceOf(CatalogService.MissingResource.class);
    }

    @Test
    void disabledCacheSkipsRedis() {
        assertThat(new ShowCache(redis, json, false).get(1, () -> show)).isSameAs(show);
        verifyNoInteractions(redis);
    }

    @Test
    void importEvictsOnlyAffectedKey() {
        cache.invalidate(new ShowCache.Imported(1));
        verify(redis).delete(key);
    }
}
