package com.spoilerguardian.progress;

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
@RequestMapping("/api/progress")
class ProgressController {
    private final ProgressService progress;

    ProgressController(ProgressService progress) {
        this.progress = progress;
    }

    @GetMapping("/shows")
    ResponseEntity<Page<ProgressService.Summary>> list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(progress.history(Long.parseLong(jwt.getSubject()), page, size));
    }

    @GetMapping("/shows/{id}")
    ResponseEntity<ProgressService.Details> details(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long id) {
        return progress.details(Long.parseLong(jwt.getSubject()), id)
                .map(details -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(details))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PutMapping("/episodes/{id}")
    ResponseEntity<Void> mark(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long id) {
        boolean saved = progress.mark(Long.parseLong(jwt.getSubject()), id);
        return saved ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @DeleteMapping("/episodes/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unmark(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long id) {
        progress.unmark(Long.parseLong(jwt.getSubject()), id);
    }

    @ExceptionHandler({HandlerMethodValidationException.class, MethodArgumentTypeMismatchException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    Map<String, String> invalid() {
        return Map.of("error", "Invalid progress parameters");
    }
}
