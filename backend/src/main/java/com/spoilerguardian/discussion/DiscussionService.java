package com.spoilerguardian.discussion;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.spoilerguardian.spoiler.SpoilerService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class DiscussionService {
    private final DiscussionRepository repository;
    private final SpoilerService spoilers;

    DiscussionService(DiscussionRepository repository, SpoilerService spoilers) {
        this.repository = repository;
        this.spoilers = spoilers;
    }

    record Post(long id, String author, String body, Instant createdAt) {}
    record Feed(List<Post> items, Long nextBefore) {}
    record Receipt(long id) {}
    record Revision(long postId, int revision) {}
    record Pending(long postId, int revision, String body) {}
    record PendingFeed(List<Pending> items, Long nextBefore) {}
    record Report(long postId, long reporterId, String reason, String details, Instant createdAt) {}
    record ReportFeed(List<Report> items, Long nextBefore) {}
    static class RequestConflict extends RuntimeException {}
    static class MissingPost extends RuntimeException {}
    static class NotOwner extends RuntimeException {}

    @Transactional
    public Receipt submit(long viewer, long episodeId, UUID requestId, String body) {
        spoilers.requireWatched(viewer, episodeId);
        return repository.insert(episodeId, viewer, requestId, body)
                .or(() -> repository.original(episodeId, viewer, requestId, body))
                .map(Receipt::new).orElseThrow(RequestConflict::new);
    }

    @Transactional
    public Revision edit(long viewer, long episodeId, long postId, int expected, String body) {
        spoilers.requireWatched(viewer, episodeId);
        var current = lockCurrent(postId, episodeId);
        if (current.authorId() != viewer) throw new NotOwner();
        if (current.revision() != expected) throw new RequestConflict();
        repository.append(postId, expected + 1, body);
        return new Revision(postId, expected + 1);
    }

    private DiscussionRepository.Current lockCurrent(long postId, long episodeId) {
        // Match the review trigger's post-row lock so edits and approvals serialize.
        if (!repository.lockPost(postId, episodeId)) throw new MissingPost();
        var current = repository.current(postId, episodeId);
        if (current == null) throw new MissingPost();
        return current;
    }

    private void requireModerator(long reviewer) {
        if (!repository.isModerator(reviewer)) throw new AccessDeniedException("Moderator role required");
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PendingFeed pending(long reviewer, long episode, long before, int size) {
        requireModerator(reviewer);
        spoilers.requireWatched(reviewer, episode);
        var rows = repository.pending(episode, reviewer, before, size + 1);
        if (rows.size() <= size) return new PendingFeed(rows, null);
        return new PendingFeed(rows.subList(0, size), rows.get(size - 1).postId());
    }

    @Transactional
    public Revision review(long reviewer, long postId, int revision, String decision) {
        requireModerator(reviewer);
        long episode = repository.episodeOf(postId).orElseThrow(MissingPost::new);
        spoilers.requireWatched(reviewer, episode);
        var current = lockCurrent(postId, episode);
        if (current.authorId() == reviewer) throw new AccessDeniedException("Independent review required");
        if (current.revision() != revision) throw new RequestConflict();
        if (!repository.review(reviewer, postId, revision, decision)) throw new RequestConflict();
        return new Revision(postId, revision);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReportFeed reports(long moderator, long episode, long before, int size) {
        requireModerator(moderator);
        spoilers.requireWatched(moderator, episode);
        var rows = repository.reports(episode, before, size + 1);
        if (rows.size() <= size) return new ReportFeed(rows, null);
        return new ReportFeed(rows.subList(0, size), rows.get(size - 1).postId());
    }

    @Transactional
    public void report(long viewer, long episodeId, long postId, String reason, String details) {
        spoilers.requireWatched(viewer, episodeId);
        if (!repository.visibleInEpisode(postId, episodeId)) throw new MissingPost();
        if (!List.of("SPOILER", "HARASSMENT", "SPAM", "OTHER").contains(reason)) throw new RequestConflict();
        repository.report(postId, viewer, reason, details);
    }

    @Transactional
    public void react(long viewer, long episodeId, long postId, String reaction) {
        spoilers.requireWatched(viewer, episodeId);
        if (!List.of("LIKE", "LOVE", "LAUGH", "THOUGHTFUL").contains(reaction)) throw new RequestConflict();
        if (!repository.visibleInEpisode(postId, episodeId)) throw new MissingPost();
        repository.react(postId, viewer, reaction);
    }

    @Transactional
    public void removeReaction(long viewer, long episodeId, long postId) {
        spoilers.requireWatched(viewer, episodeId);
        if (!repository.visibleInEpisode(postId, episodeId)) throw new MissingPost();
        repository.removeReaction(postId, viewer);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Feed feed(long viewer, long episodeId, long before, int size) {
        spoilers.requireWatched(viewer, episodeId);
        var rows = repository.visible(episodeId, before, size + 1);
        if (rows.size() <= size) return new Feed(rows, null);
        return new Feed(rows.subList(0, size), rows.get(size - 1).id());
    }
}
