package com.spoilerguardian.show;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class TvMazeClient {
    private final RestClient client;
    private final Clock clock;
    private Instant retryAt = Instant.MIN;

    @Autowired
    TvMazeClient() {
        this(buildClient(), Clock.systemUTC());
    }

    TvMazeClient(RestClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    private static RestClient buildClient() {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().baseUrl("https://api.tvmaze.com")
                .defaultHeader("User-Agent", "SpoilerGuardian/0.1")
                .requestFactory(factory).build();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Season(long id, Integer number, String name, LocalDate premiereDate) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Episode(long id, Integer season, Integer number, String name, LocalDate airdate, String type) {
        Episode {
            if (type != null && !List.of("regular", "significant_special", "insignificant_special").contains(type)) {
                type = null;
            }
        }
    }

    TvMazeShowResponse fetch(long id) {
        var show = request(id, "", TvMazeShowResponse.class);
        if (show.id() != id || show.name() == null || show.name().isBlank()
                || show.url() == null || !show.url().matches("https://www[.]tvmaze[.]com/shows/"
                        + id + "(/[a-zA-Z0-9_-]+)?")) {
            throw new RestClientException("Incomplete or mismatched TVmaze show");
        }
        return show;
    }

    List<Season> seasons(long id) {
        return Arrays.asList(request(id, "/seasons", Season[].class));
    }

    List<Episode> episodes(long id) {
        return Arrays.asList(request(id, "/episodes?specials=1", Episode[].class));
    }

    // Share one cooldown across all show, season and episode requests.
    private synchronized <T> T request(long id, String path, Class<T> type) {
        if (id <= 0) {
            throw new IllegalArgumentException("Expected a positive TVmaze ID");
        }
        if (clock.instant().isBefore(retryAt)) {
            throw new RestClientException("TVmaze cooldown active");
        }
        try {
            T result = client.get().uri("/shows/{id}" + path, id).retrieve().body(type);
            if (result == null) {
                throw new RestClientException("Missing TVmaze response");
            }
            return result;
        } catch (HttpClientErrorException.TooManyRequests ex) {
            var delay = ex.getResponseHeaders().getFirst("Retry-After");
            long seconds = delay != null && delay.matches("[0-9]{1,9}") ? Long.parseLong(delay) : 10;
            retryAt = clock.instant().plusSeconds(Math.max(10, seconds));
            throw ex;
        }
    }
}
