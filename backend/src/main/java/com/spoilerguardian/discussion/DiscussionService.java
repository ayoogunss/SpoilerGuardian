package com.spoilerguardian.discussion;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.spoilerguardian.spoiler.SpoilerService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class DiscussionService {
    private final DiscussionRepository repository;
    private final SpoilerService spoilers;

    private final ApplicationEventPublisher events;

    DiscussionService(DiscussionRepository repository, SpoilerService spoilers, ApplicationEventPublisher events) {
        this.events = events;
        this.repository = repository;
        this.spoilers = spoilers;
    }

    record Post(long id, String author, String body, Instant createdAt, int revision, boolean mine,
                long reactions, String myReaction) {}
    record Feed(List<Post> items, Long nextBefore) {}
    record Receipt(long id) {}
    record Revision(long postId, int revision) {}
    record Pending(long postId, int revision, String body, Long parentId) {}
    record PendingFeed(List<Pending> items, Long nextBefore) {}
    record Report(long id, long postId, int revision, String body, String reason, String details, Instant createdAt) {}
    record ReportFeed(List<Report> items, Long nextBefore) {}
    static class RequestConflict extends RuntimeException {}
    static class MissingPost extends RuntimeException {}
    static class NotOwner extends RuntimeException {}

    @Transactional
    public Receipt submit(long viewer, long episodeId, UUID requestId, String body, Long parentId) {
        spoilers.requireWatched(viewer, episodeId);
        if (parentId != null) {
            lockCurrent(parentId, episodeId);
            if (!repository.visibleInEpisode(parentId, episodeId, true)) throw new MissingPost();
        }
        return repository.insert(episodeId, viewer, requestId, body, parentId)
                .or(() -> repository.original(episodeId, viewer, requestId, body, parentId))
                .map(Receipt::new).orElseThrow(RequestConflict::new);
    }

    @Transactional
    public Revision edit(long viewer, long episodeId, long postId, int expected, String body) {
        spoilers.requireWatched(viewer, episodeId);
        var current = lockCurrent(postId, episodeId);
        if (current.authorId() != viewer) throw new NotOwner();
        if (current.revision() != expected) throw new RequestConflict();
        boolean wasVisible = repository.visibleInEpisode(postId, episodeId, false);
        repository.append(postId, expected + 1, body);
        if (wasVisible) events.publishEvent(new DiscussionChanged(episodeId));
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
        boolean inserted = repository.review(reviewer, postId, revision, decision);
        if (!inserted && !repository.sameReview(reviewer, postId, revision, decision)) throw new RequestConflict();
        if (inserted && decision.equals("EPISODE_ONLY") && repository.visibleInEpisode(postId, episode, false)) {
            events.publishEvent(new DiscussionChanged(episode));
        }
        return new Revision(postId, revision);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReportFeed reports(long moderator, long episode, long before, int size) {
        requireModerator(moderator);
        spoilers.requireWatched(moderator, episode);
        var rows = repository.reports(episode, before, moderator, size + 1);
        if (rows.size() <= size) return new ReportFeed(rows, null);
        return new ReportFeed(rows.subList(0, size), rows.get(size - 1).id());
    }

    @Transactional
    public void resolve(long moderator, long report, long post, int revision, String decision) {
        requireModerator(moderator);
        long episode = repository.episodeOf(post).orElseThrow(MissingPost::new);
        spoilers.requireWatched(moderator, episode);
        var current = lockCurrent(post, episode);
        if (current.authorId() == moderator) throw new AccessDeniedException("Independent review required");
        if (current.revision() != revision || !repository.visibleInEpisode(post, episode, false)
                || !repository.resolve(report, post, revision, moderator, decision)) throw new RequestConflict();
        if (decision.equals("HIDE")) events.publishEvent(new DiscussionChanged(episode));
    }

    private int lockVisible(long viewer, long episode, long post) {
        spoilers.requireWatched(viewer, episode);
        var current = lockCurrent(post, episode);
        if (!repository.visibleInEpisode(post, episode, false)) throw new MissingPost();
        return current.revision();
    }

    @Transactional
    public void report(long viewer, long episodeId, long postId, int revision, String reason, String details) {
        if (lockVisible(viewer, episodeId, postId) != revision) throw new RequestConflict();
        repository.report(postId, revision, viewer, reason, details);
    }

    @Transactional
    public void react(long viewer, long episodeId, long postId, String reaction) {
        lockVisible(viewer, episodeId, postId);
        if (repository.react(postId, viewer, reaction)) events.publishEvent(new DiscussionChanged(episodeId));
    }

    @Transactional
    public void removeReaction(long viewer, long episodeId, long postId) {
        lockVisible(viewer, episodeId, postId);
        if (repository.removeReaction(postId, viewer)) events.publishEvent(new DiscussionChanged(episodeId));
    }

    enum Sort { NEWEST, OLDEST }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Feed feed(long viewer, long episodeId, Long parent, Long before, int size, Sort sort) {
        spoilers.requireWatched(viewer, episodeId);
        if (parent != null && !repository.visibleInEpisode(parent, episodeId, true)) throw new MissingPost();
        boolean oldest = sort == Sort.OLDEST;
        long cursor = before == null ? (oldest ? 0L : Long.MAX_VALUE) : before;
        var rows = repository.visible(viewer, episodeId, parent, cursor, size + 1, oldest);
        if (rows.size() <= size) return new Feed(rows, null);
        return new Feed(rows.subList(0, size), rows.get(size - 1).id());
    }

    record Notification(long parentId, long replyId, int revision) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Notification> unread(long viewer, long episode) {
        spoilers.requireWatched(viewer, episode);
        return repository.unread(viewer, episode);
    }

    @Transactional
    public void markRead(long viewer, long episode, long reply, int revision) {
        spoilers.requireWatched(viewer, episode);
        repository.markRead(viewer, episode, reply, revision);
    }
}
