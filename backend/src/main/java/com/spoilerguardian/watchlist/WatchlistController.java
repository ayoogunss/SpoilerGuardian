package com.spoilerguardian.watchlist;

import java.util.Map;

import com.spoilerguardian.api.Page;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/api/watchlist")
class WatchlistController {
    private final WatchlistService watchlist;

    WatchlistController(WatchlistService watchlist) {
        this.watchlist = watchlist;
    }

    @GetMapping
    ResponseEntity<Page<WatchlistItem>> list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(watchlist.list(Long.parseLong(jwt.getSubject()), page, size));
    }

    @PutMapping("/{showId}")
    ResponseEntity<Void> save(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long showId) {
        boolean saved = watchlist.save(Long.parseLong(jwt.getSubject()), showId);
        return saved ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @DeleteMapping("/{showId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long showId) {
        watchlist.remove(Long.parseLong(jwt.getSubject()), showId);
    }

    @ExceptionHandler({HandlerMethodValidationException.class, MethodArgumentTypeMismatchException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    Map<String, String> invalid() {
        return Map.of("error", "Invalid watchlist parameters");
    }
}
