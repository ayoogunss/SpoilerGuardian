package com.spoilerguardian.show;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

@Service
class ShowService {
    private final TvMazeClient client;
    private final ShowRepository repository;

    ShowService(TvMazeClient client, ShowRepository repository) {
        this.client = client;
        this.repository = repository;
    }

    long importShow(long tvmazeId) {
        // Finish network I/O before opening the database transaction.
        var response = client.fetch(tvmazeId);
        var seasons = client.seasons(tvmazeId);
        var episodes = client.episodes(tvmazeId);
        validate(seasons, episodes);
        String text = response.summary() == null ? "" : Jsoup.parseBodyFragment(response.summary()).text();
        List<String> genres = response.genres() == null ? List.of() : response.genres().stream()
                .filter(Objects::nonNull).map(String::strip).filter(name -> !name.isEmpty())
                .sorted(String.CASE_INSENSITIVE_ORDER).toList();
        return repository.save(new Show(tvmazeId, response.name().strip(), text.isBlank() ? null : text,
                response.premiered(), response.url(), genres), seasons, episodes);
    }

    private void validate(List<TvMazeClient.Season> seasons, List<TvMazeClient.Episode> episodes) {
        var seasonNumbers = new HashSet<Integer>();
        var seasonIds = new HashSet<Long>();
        for (var season : seasons) {
            if (season == null || season.id() <= 0 || !seasonIds.add(season.id())
                    || season.number() == null || season.number() < 0 || !seasonNumbers.add(season.number())) {
                throw new RestClientException("Invalid or duplicate TVmaze season");
            }
        }
        var episodeIds = new HashSet<Long>();
        for (var episode : episodes) {
            if (episode == null || episode.id() <= 0 || !episodeIds.add(episode.id())
                    || !seasonNumbers.contains(episode.season())
                    || (episode.number() != null && episode.number() <= 0)) {
                throw new RestClientException("Invalid TVmaze episode or unknown season");
            }
        }
    }
}
