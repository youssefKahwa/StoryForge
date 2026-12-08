package com.storyforge.orchestrator.model;

/** A piece of a library video on screen: {@code seconds} of it from {@code from}. Stays true when the library grows. */
public record FootageCut(String videoId, double from, double seconds) {

    /** The middle of the piece, inside the scene cut it was taken from. */
    public double middle() {
        return from + seconds / 2;
    }
}
