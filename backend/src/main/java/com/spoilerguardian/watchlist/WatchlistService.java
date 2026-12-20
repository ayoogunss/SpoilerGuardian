package com.spoilerguardian.watchlist;

import com.spoilerguardian.api.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class WatchlistService {
    private final WatchlistRepository entries;

    WatchlistService(WatchlistRepository entries) {
        this.entries = entries;
    }

    Page<WatchlistItem> list(long viewer, int page, int size) {
        return Page.from(entries.list(viewer, size + 1, (long) page * size), page, size);
    }

    @Transactional
    public boolean save(long viewer, long showId) {
        if (!entries.showExists(showId)) {
            return false;
        }
        entries.save(viewer, showId);
        return true;
    }

    void remove(long viewer, long showId) {
        entries.remove(viewer, showId);
    }
}
