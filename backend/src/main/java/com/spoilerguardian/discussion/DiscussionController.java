package com.spoilerguardian.discussion;

import java.util.List;
import java.util.UUID;

import com.spoilerguardian.auth.LiveAccess;
import com.spoilerguardian.spoiler.SpoilerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@RequestMapping("/api/discussions/{episodeId}")
class DiscussionController {
    private final DiscussionService discussions;

    private final LiveAccess live;

    DiscussionController(DiscussionService discussions, LiveAccess live) {
        this.discussions = discussions;
        this.live = live;
    }

    @GetMapping("/notifications")
    ResponseEntity<List<DiscussionService.Notification>> notifications(@AuthenticationPrincipal Jwt jwt,
            @PathVariable @Min(1) long episodeId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(discussions.unread(userId(jwt), episodeId));
    }

    @PutMapping("/notifications/{replyId}/{revision}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long episodeId,
                  @PathVariable @Min(1) long replyId, @PathVariable @Min(1) int revision) {
        discussions.markRead(userId(jwt), episodeId, replyId, revision);
    }

    record Subscription(UUID ticket) {}

    @PostMapping("/live")
    ResponseEntity<Subscription> subscribe(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long episodeId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Subscription(live.issue(jwt, episodeId)));
    }

    record Submission(@NotNull UUID requestId, @Min(1) Long parentId, @NotBlank @Size(max = 4000) String body) {}
    record Edit(@NotNull @Min(1) Integer expectedRevision, @NotBlank @Size(max = 4000) String body) {}
    record Report(@Min(1) int revision, @NotNull @Pattern(regexp = "SPOILER|HARASSMENT|SPAM|OTHER") String reason,
                  @Size(max = 1000) String details) {}
    record Reaction(@NotNull @Pattern(regexp = "LIKE|LOVE|LAUGH|THOUGHTFUL") String reaction) {}

    @PostMapping("/posts")
    ResponseEntity<DiscussionService.Receipt> submit(@AuthenticationPrincipal Jwt jwt,
            @PathVariable @Min(1) long episodeId, @Valid @RequestBody Submission post) {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(discussions.submit(
                userId(jwt), episodeId, post.requestId(), post.body(), post.parentId()));
    }

    @PutMapping("/posts/{postId}")
    ResponseEntity<DiscussionService.Revision> edit(@AuthenticationPrincipal Jwt jwt,
            @PathVariable @Min(1) long episodeId, @PathVariable @Min(1) long postId,
            @Valid @RequestBody Edit edit) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(discussions.edit(
                userId(jwt), episodeId, postId, edit.expectedRevision(), edit.body()));
    }

    @PostMapping("/posts/{postId}/report")
    ResponseEntity<Void> report(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long episodeId,
            @PathVariable @Min(1) long postId,
            @Valid @RequestBody Report report) {
        discussions.report(userId(jwt), episodeId, postId, report.revision(), report.reason(), report.details());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PutMapping("/posts/{postId}/reaction")
    ResponseEntity<Void> react(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long episodeId,
            @PathVariable @Min(1) long postId,
            @Valid @RequestBody Reaction reaction) {
        discussions.react(userId(jwt), episodeId, postId, reaction.reaction());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @DeleteMapping("/posts/{postId}/reaction")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unreact(@AuthenticationPrincipal Jwt jwt, @PathVariable @Min(1) long episodeId,
            @PathVariable @Min(1) long postId) {
        discussions.removeReaction(userId(jwt), episodeId, postId);
    }

    @GetMapping("/posts")
    ResponseEntity<DiscussionService.Feed> feed(@AuthenticationPrincipal Jwt jwt,
            @PathVariable @Min(1) long episodeId, @RequestParam(required = false) @Min(1) Long before,
            @RequestParam(required = false) @Min(1) Long parentId,
            @RequestParam(defaultValue = "NEWEST") DiscussionService.Sort sort,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(discussions.feed(
                userId(jwt), episodeId, parentId, before, size, sort));
    }

    private static long userId(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }

    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    void denied() {}

    @ExceptionHandler(SpoilerService.MissingEpisode.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    void missingEpisode() {}

    @ExceptionHandler(DiscussionService.MissingPost.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    void missingPost() {}

    @ExceptionHandler(DiscussionService.NotOwner.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    void notOwner() {}

    @ExceptionHandler(DiscussionService.RequestConflict.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    void conflict() {}

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            HandlerMethodValidationException.class, MethodArgumentTypeMismatchException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    void invalid() {}
}
