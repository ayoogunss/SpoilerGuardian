package com.spoilerguardian.spoiler;

import java.util.List;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SpoilerService {
    private final SpoilerRepository repository;
    private final SequentialPolicy policy;

    SpoilerService(SpoilerRepository repository, SequentialPolicy policy) {
        this.repository = repository;
        this.policy = policy;
    }

    record EpisodeTitle(long id, String title) {}
    public static class MissingEpisode extends RuntimeException {}

    record Access(long id, boolean unlocked, boolean special) {}

    // One lookup for a visible page. Never load titles here. Reads still recheck access.
    List<Access> access(long viewer, long anchorId, List<Long> ids) {
        var catalog = repository.throughSeason(viewer, anchorId);
        var anchor = catalog.stream().filter(e -> e.id() == anchorId).findFirst()
                .orElseThrow(MissingEpisode::new);
        return catalog.stream()
                .filter(e -> e.season() == anchor.season() && ids.contains(e.id()))
                .map(e -> new Access(e.id(), policy.allows(e, catalog, SequentialPolicy.Action.READ), e.special()))
                .toList();
    }

    // Check progress and fetch the protected field from the same database snapshot.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EpisodeTitle read(long viewer, long episodeId, SequentialPolicy.Action action) {
        requireAccess(viewer, episodeId, action);
        return new EpisodeTitle(episodeId, repository.title(episodeId));
    }

    // A one-time title reveal never grants access to a discussion.
    public void requireWatched(long viewer, long episodeId) {
        requireAccess(viewer, episodeId, SequentialPolicy.Action.READ);
    }

    private void requireAccess(long viewer, long episodeId, SequentialPolicy.Action action) {
        var catalog = repository.throughSeason(viewer, episodeId);
        var target = catalog.stream().filter(e -> e.id() == episodeId).findFirst()
                .orElseThrow(MissingEpisode::new);
        if (!policy.allows(target, catalog, action)) {
            throw new AccessDeniedException("Episode locked");
        }
    }
}
