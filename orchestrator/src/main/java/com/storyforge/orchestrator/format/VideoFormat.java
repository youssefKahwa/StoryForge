package com.storyforge.orchestrator.format;

import java.util.Locale;

/** Every new video is a FILM_QUESTION; the two older formats are only here so that old videos still open. */
public enum VideoFormat {
    FILM_QUESTION,
    GREAT_STORIES,
    FILM_ANALYSIS;

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }
}
