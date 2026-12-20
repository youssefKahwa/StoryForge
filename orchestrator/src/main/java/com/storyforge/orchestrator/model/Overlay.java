package com.storyforge.orchestrator.model;

/**
 * Documentary graphic drawn over the picture: a location/date lower third, a quotation card, a year marker, a
 * headline (the key phrase in big letters over the moving film) or a callout (the channel's logo with a short tag
 * at an opinion or a question to the viewer: title is the tag's label, subtitle its words).
 */
public record Overlay(String kind, String shotId, double start, double end, String title, String subtitle) {

    /** The video's big question, in the middle of the picture. */
    public static final String QUESTION = "question";
    /** A person's name, when we meet them. */
    public static final String NAME = "name";
    public static final String LOCATION = "location";
    public static final String QUOTE = "quote";
    public static final String YEAR = "year";
    public static final String HEADLINE = "headline";
    public static final String CALLOUT = "callout";

    public boolean overlaps(double from, double to) {
        return start < to && from < end;
    }
}
