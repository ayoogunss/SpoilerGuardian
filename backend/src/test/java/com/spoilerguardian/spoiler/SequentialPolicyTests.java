package com.spoilerguardian.spoiler;

import java.time.LocalDate;
import java.util.List;

import com.spoilerguardian.spoiler.SequentialPolicy.Episode;
import org.junit.jupiter.api.Test;

import static com.spoilerguardian.spoiler.SequentialPolicy.Action.*;
import static org.assertj.core.api.Assertions.assertThat;

class SequentialPolicyTests {
    private final SequentialPolicy policy = new SequentialPolicy(true);
    private final LocalDate date = LocalDate.of(2025, 1, 1);
    private final Episode first = new Episode(1, 1, 1, date, "regular", true);
    private final Episode gap = new Episode(2, 1, 2, date.plusDays(1), "regular", false);
    private final Episode later = new Episode(3, 1, 3, date.plusDays(2), "regular", true);

    @Test
    void skipsBlockLaterEpisodesButNotEarlierOnes() {
        var catalog = List.of(later, first, gap);
        assertThat(policy.allows(first, catalog, READ)).isTrue();
        assertThat(policy.allows(gap, catalog, READ)).isFalse();
        assertThat(policy.allows(later, catalog, READ)).isFalse();
    }

    @Test
    void earlierSeasonsCountEvenWhenNumbersRestart() {
        var next = new Episode(4, 2, 1, null, "regular", true);
        assertThat(policy.allows(next, List.of(first, gap, next), READ)).isFalse();
        assertThat(policy.allows(next, List.of(first, next), READ)).isTrue();
    }

    @Test
    void optionalSpecialStillRequiresItsOwnMarker() {
        var special = new Episode(4, 1, null, date, "significant_special", false);
        assertThat(policy.allows(first, List.of(first, special), READ)).isTrue();
        assertThat(policy.allows(special, List.of(first, special), READ)).isFalse();
    }

    @Test
    void specialUsesAirDatesAndTreatsMissingDatesConservatively() {
        var special = new Episode(4, 1, null, date, "insignificant_special", true);
        var undated = new Episode(5, 1, null, null, "insignificant_special", true);
        var catalog = List.of(first, special, gap, undated);
        assertThat(policy.allows(special, catalog, READ)).isTrue();
        assertThat(policy.allows(undated, catalog, READ)).isFalse();
    }

    @Test
    void ambiguousRegularNumberOrUnknownTypeCannotBeRevealed() {
        for (var unknown : List.of(new Episode(4, 1, null, date, "regular", true),
                new Episode(5, 1, 1, date, null, true))) {
            var catalog = List.of(unknown, later);
            assertThat(policy.allows(unknown, catalog, READ)).isFalse();
            assertThat(policy.allows(unknown, catalog, REVEAL_ONCE)).isFalse();
            assertThat(policy.allows(later, catalog, READ)).isFalse();
        }
    }

    @Test
    void serverCanDisableExplicitReveals() {
        assertThat(new SequentialPolicy(false).allows(gap, List.of(first, gap), REVEAL_ONCE)).isFalse();
    }
}
