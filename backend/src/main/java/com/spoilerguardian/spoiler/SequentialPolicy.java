package com.spoilerguardian.spoiler;

import java.time.LocalDate;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class SequentialPolicy {
    enum Action { READ, REVEAL_ONCE }

    record Episode(long id, int season, Integer number, LocalDate airedOn, String type, boolean watched) {
        boolean special() {
            return "significant_special".equals(type) || "insignificant_special".equals(type);
        }

        boolean classified() {
            return special() || ("regular".equals(type) && number != null);
        }
    }

    private final boolean allowReveal;

    SequentialPolicy(@Value("${spoilers.allow-reveal:true}") boolean allowReveal) {
        this.allowReveal = allowReveal;
    }

    // The repository supplies the target and the same show's catalog through its season.
    boolean allows(Episode target, List<Episode> catalog, Action action) {
        if (!target.classified()) {
            return false;
        }
        if (action == Action.REVEAL_ONCE) {
            return allowReveal;
        }
        if (!target.watched()) {
            return false;
        }
        for (var episode : catalog) {
            if (episode.id() == target.id() || episode.special() || episode.season() > target.season()) {
                continue;
            }
            if (episode.season() == target.season() && laterThan(episode, target)) {
                continue;
            }
            if (!episode.classified() || !episode.watched()) {
                return false;
            }
        }
        return true;
    }

    private boolean laterThan(Episode episode, Episode target) {
        if (!target.special()) {
            return episode.number() != null && episode.number() > target.number();
        }
        // Specials can have no number. Only skip episodes known to air later.
        return target.airedOn() != null && episode.airedOn() != null
                && episode.airedOn().isAfter(target.airedOn());
    }
}
