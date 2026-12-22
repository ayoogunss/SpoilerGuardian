package com.spoilerguardian.discussion;

import com.spoilerguardian.spoiler.SpoilerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/moderation")
class ModerationController {
    private final DiscussionService service;

    ModerationController(DiscussionService service) { this.service = service; }

    record Review(@Min(1) int revision, @NotNull @Pattern(regexp = "EPISODE_ONLY|BLOCKED") String decision) {}

    @PostMapping("/posts/{postId}/review")
    ResponseEntity<DiscussionService.Revision> review(@AuthenticationPrincipal Jwt jwt,
            @PathVariable @Min(1) long postId, @Valid @RequestBody Review review) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.review(
                userId(jwt), postId, review.revision(), review.decision()));
    }

    @GetMapping("/pending")
    ResponseEntity<DiscussionService.PendingFeed> pending(@AuthenticationPrincipal Jwt jwt,
            @RequestParam @Min(1) long episodeId,
            @RequestParam(required = false) @Min(1) Long before,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.pending(
                userId(jwt), episodeId, before == null ? Long.MAX_VALUE : before, size));
    }

    record Resolution(@Min(1) long postId, @Min(1) int revision,
                      @NotNull @Pattern(regexp = "HIDE|DISMISS") String decision) {}

    @PostMapping("/reports/{reportId}/resolve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resolve(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long reportId,
                 @Valid @RequestBody Resolution resolution) {
        service.resolve(userId(jwt), reportId, resolution.postId(), resolution.revision(), resolution.decision());
    }

    @GetMapping("/reports")
    ResponseEntity<DiscussionService.ReportFeed> reports(@AuthenticationPrincipal Jwt jwt,
            @RequestParam @Min(1) long episodeId,
            @RequestParam(required = false) @Min(1) Long before,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.reports(
                userId(jwt), episodeId, before == null ? Long.MAX_VALUE : before, size));
    }

    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    void denied() {}

    @ExceptionHandler(DiscussionService.RequestConflict.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    void conflict() {}

    @ExceptionHandler({DiscussionService.MissingPost.class, SpoilerService.MissingEpisode.class})
    @ResponseStatus(HttpStatus.NOT_FOUND)
    void missingPost() {}

    private static long userId(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }
}
