package com.spoilerguardian.progress;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import com.spoilerguardian.api.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class ProgressService {
    private final ProgressRepository repository;

    ProgressService(ProgressRepository repository) {
        this.repository = repository;
    }

    enum Status { NOT_STARTED, IN_PROGRESS, COMPLETED, UNKNOWN }
    record Summary(long showId, String title, long watchedRegular, long totalRegular, Status status) {}
    record Details(Summary summary, List<Long> watchedEpisodeIds, boolean saved) {}

    private Summary summarize(ProgressRepository.Counts counts) {
        Status status;
        if (counts.unclassified() > 0) {
            status = Status.UNKNOWN;
        } else if (counts.watched() == 0) {
            status = Status.NOT_STARTED;
        } else if (counts.watched() == counts.total()) {
            status = Status.COMPLETED;
        } else {
            status = Status.IN_PROGRESS;
        }
        return new Summary(counts.id(), counts.title(), counts.watched(), counts.total(), status);
    }

    Page<Summary> history(long viewer, int page, int size) {
        var rows = repository.history(viewer, LocalDate.now(ZoneOffset.UTC), size + 1, (long) page * size);
        return Page.from(rows.stream().map(this::summarize).toList(), page, size);
    }

    // Keep counts and exact watched IDs on one snapshot even if another tab toggles an episode.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<Details> details(long viewer, long showId) {
        return repository.show(viewer, showId, LocalDate.now(ZoneOffset.UTC)).stream().findFirst()
                .map(counts -> new Details(summarize(counts), repository.watchedIds(viewer, showId),
                        repository.saved(viewer, showId)));
    }

    boolean mark(long viewer, long episodeId) {
        return repository.mark(viewer, episodeId);
    }

    void unmark(long viewer, long episodeId) {
        repository.unmark(viewer, episodeId);
    }
}
