package com.spoilerguardian.api;

import java.util.List;

// Callers fetch one extra row to detect the next page without a count query.
public record Page<T>(List<T> items, int page, int size, boolean hasNext) {
    public static <T> Page<T> from(List<T> rows, int page, int size) {
        return new Page<>(rows.subList(0, Math.min(rows.size(), size)), page, size, rows.size() > size);
    }
}
