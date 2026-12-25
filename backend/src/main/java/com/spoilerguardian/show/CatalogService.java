package com.spoilerguardian.show;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.spoilerguardian.api.Page;
import com.spoilerguardian.show.CatalogViews.*;

@Service
class CatalogService {
    static class MissingResource extends RuntimeException {}

    private final CatalogRepository catalog;

    private final ShowCache cache;

    CatalogService(CatalogRepository catalog, ShowCache cache) {
        this.catalog = catalog;
        this.cache = cache;
    }

    // Request one extra row to determine hasNext without counting every match.
    Page<Listing> search(String query, int page, int size) {
        return Page.from(catalog.search(query.strip(), size + 1, (long) page * size), page, size);
    }

    // A hit needs no database transaction. A miss reads the entire DTO in one SELECT.
    Details details(long id) {
        return cache.get(id, () -> catalog.details(id).orElseThrow(MissingResource::new));
    }

    @Transactional(readOnly = true)
    Page<Season> seasons(long showId, int page, int size) {
        if (!catalog.exists(showId)) {
            throw new MissingResource();
        }
        return Page.from(catalog.seasons(showId, size + 1, (long) page * size), page, size);
    }

    @Transactional(readOnly = true)
    Page<Episode> episodes(long showId, int number, int page, int size) {
        long seasonId = catalog.seasonId(showId, number).orElseThrow(MissingResource::new);
        return Page.from(catalog.episodes(seasonId, size + 1, (long) page * size), page, size);
    }
}
