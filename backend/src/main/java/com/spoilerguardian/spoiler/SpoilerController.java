package com.spoilerguardian.spoiler;

import java.util.List;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/spoilers/episodes/{id}")
class SpoilerController {
    private final SpoilerService spoilers;

    SpoilerController(SpoilerService spoilers) {
        this.spoilers = spoilers;
    }

    @GetMapping
    ResponseEntity<SpoilerService.EpisodeTitle> read(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long id) {
        return title(jwt, id, SequentialPolicy.Action.READ);
    }

    @GetMapping("/access")
    ResponseEntity<List<SpoilerService.Access>> access(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long id,
            @RequestParam @Size(min = 1, max = 20) List<Long> ids) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(spoilers.access(Long.parseLong(jwt.getSubject()), id, ids));
    }

    @PostMapping("/reveal")
    ResponseEntity<SpoilerService.EpisodeTitle> reveal(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long id) {
        return title(jwt, id, SequentialPolicy.Action.REVEAL_ONCE);
    }

    private ResponseEntity<SpoilerService.EpisodeTitle> title(Jwt jwt, long id, SequentialPolicy.Action action) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(spoilers.read(Long.parseLong(jwt.getSubject()), id, action));
    }

    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    void locked() {}

    @ExceptionHandler(SpoilerService.MissingEpisode.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    void missing() {}
}
