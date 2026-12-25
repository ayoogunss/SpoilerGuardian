package com.spoilerguardian.discussion;

import java.util.UUID;

// No user-supplied text, author, report, or post identifier crosses the event boundary.
record DiscussionChanged(long episode, UUID id) {
    DiscussionChanged(long episode) {
        this(episode, UUID.randomUUID());
    }
}
