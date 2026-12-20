package com.spoilerguardian.show;

import java.time.LocalDate;
import java.util.List;

// Explicit public fields keep plot text out of season and episode responses.
final class CatalogViews {
    private CatalogViews() {}

    record Listing(long id, String title, LocalDate premieredOn, String sourceUrl) {}
    record Details(long id, String title, LocalDate premieredOn, String sourceUrl,
                   String summary, List<String> genres) {}
    record Season(long id, int number, LocalDate premieredOn) {}
    record Episode(long id, Integer number, LocalDate airedOn) {}
}
