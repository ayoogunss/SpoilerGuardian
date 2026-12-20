package com.spoilerguardian.show;

import java.util.Map;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.spoilerguardian.api.Page;
import com.spoilerguardian.show.CatalogViews.*;

@RestController
@RequestMapping("/api/shows")
class CatalogController {
    private final CatalogService catalog;

    CatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    Page<Listing> search(
            @RequestParam(defaultValue = "") @Size(max = 100) @Pattern(regexp = "[^\\x00]*") String query,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return catalog.search(query, page, size);
    }

    @GetMapping("/{id}")
    Details details(@PathVariable @Min(1) long id) {
        return catalog.details(id);
    }

    @GetMapping("/{id}/seasons")
    Page<Season> seasons(@PathVariable @Min(1) long id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return catalog.seasons(id, page, size);
    }

    @GetMapping("/{id}/seasons/{number}/episodes")
    Page<Episode> episodes(@PathVariable @Min(1) long id, @PathVariable @Min(0) int number,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return catalog.episodes(id, number, page, size);
    }

    @ExceptionHandler(CatalogService.MissingResource.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    Map<String, String> missing() {
        return Map.of("error", "Show or season not found");
    }

    @ExceptionHandler({HandlerMethodValidationException.class, MethodArgumentTypeMismatchException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    Map<String, String> invalid() {
        return Map.of("error", "Invalid catalog parameters");
    }
}
