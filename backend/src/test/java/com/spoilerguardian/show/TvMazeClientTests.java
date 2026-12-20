package com.spoilerguardian.show;

import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class TvMazeClientTests {
    private final RestClient.Builder builder = RestClient.builder().baseUrl("https://api.tvmaze.com");
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final Clock clock = mock(Clock.class);
    private final TvMazeClient client = new TvMazeClient(builder.build(), clock);
    private static final String URL = "https://api.tvmaze.com/shows/42";
    private static final String SHOW = """
            {"id":42,"name":"Example","url":"https://www.tvmaze.com/shows/42/example","extra":true}
            """;

    TvMazeClientTests() {
        when(clock.instant()).thenReturn(Instant.EPOCH);
    }

    @Test
    void ignoresExtraFieldsAndAcceptsMissingOptionalFields() {
        server.expect(requestTo(URL)).andRespond(withSuccess(SHOW, MediaType.APPLICATION_JSON));
        var result = client.fetch(42);
        assertThat(result.name()).isEqualTo("Example");
        assertThat(result.premiered()).isNull();
        assertThat(result.summary()).isNull();
        assertThat(result.genres()).isNull();
    }

    @Test
    void rejectsMismatchedShow() {
        server.expect(requestTo(URL)).andRespond(withSuccess(SHOW.replace("42", "43"), MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.fetch(42)).isInstanceOf(RestClientException.class);
    }

    @Test
    void rejectsExternalAttributionLink() {
        server.expect(requestTo(URL)).andRespond(withSuccess(SHOW.replace("www.tvmaze.com", "example.org"),
                MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.fetch(42)).isInstanceOf(RestClientException.class);
    }

    @Test
    void respectsCooldownAcrossIdsAndRecovers() {
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "30"));
        server.expect(requestTo(URL)).andRespond(withSuccess(SHOW, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.fetch(42)).isInstanceOf(RestClientException.class);
        when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(29));
        assertThatThrownBy(() -> client.fetch(43)).hasMessageContaining("cooldown");
        when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(30));
        assertThat(client.fetch(42).id()).isEqualTo(42);
        server.verify();
    }

    @Test
    void timeoutAndOutageLeaveStorageUntouched() {
        server.expect(requestTo(URL)).andRespond(withException(new SocketTimeoutException()));
        server.expect(requestTo(URL)).andRespond(withServerError());
        var repository = mock(ShowRepository.class);
        var service = new ShowService(client, repository);
        assertThatThrownBy(() -> service.importShow(42)).hasRootCauseInstanceOf(SocketTimeoutException.class);
        assertThatThrownBy(() -> service.importShow(42)).isInstanceOf(RestClientException.class);
        verifyNoInteractions(repository);
        server.verify();
    }

    @Test
    void mapsPremiereDatesAndRequestsSpecialsWithoutImportingPlotText() {
        server.expect(requestTo(URL + "/seasons")).andRespond(withSuccess("""
                [{"id":7,"number":1,"premiereDate":"2024-05-01","extra":true}]
                """, MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL + "/episodes?specials=1")).andRespond(withSuccess("""
                [{"id":9,"season":1,"number":null,"airdate":null,"summary":"secret","type":"significant_special"}]
                """, MediaType.APPLICATION_JSON));
        assertThat(client.seasons(42).getFirst().premiereDate()).hasToString("2024-05-01");
        assertThat(client.episodes(42)).containsExactly(new TvMazeClient.Episode(9, 1, null, null, null, "significant_special"));
        server.verify();
    }

    @Test
    void missingSeasonStopsImportBeforeAnyWrites() {
        server.expect(requestTo(URL)).andRespond(withSuccess(SHOW, MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL + "/seasons")).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL + "/episodes?specials=1")).andRespond(withSuccess("""
                [{"id":9,"season":3,"number":1}]
                """, MediaType.APPLICATION_JSON));
        var repository = mock(ShowRepository.class);
        assertThatThrownBy(() -> new ShowService(client, repository).importShow(42))
                .isInstanceOf(RestClientException.class).hasMessageContaining("unknown season");
        verifyNoInteractions(repository);
        server.verify();
    }
}
