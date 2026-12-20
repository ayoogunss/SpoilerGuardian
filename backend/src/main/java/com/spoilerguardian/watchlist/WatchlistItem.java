package com.spoilerguardian.watchlist;

import java.time.Instant;
import java.time.LocalDate;

record WatchlistItem(long id, String title, LocalDate premieredOn, String sourceUrl, Instant addedAt) {}
