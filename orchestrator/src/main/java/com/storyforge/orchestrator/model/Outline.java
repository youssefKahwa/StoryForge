package com.storyforge.orchestrator.model;

import java.util.List;

/**
 * The plan of the script: a big question, the 5 or 6 film scenes that live it, the film's real ending and its answer.
 * Every beat is one film scene, the question it raises, the turn into the next beat ("but" / "so") and the loop that
 * pulls the viewer on; {@code spine} holds what the whole video hangs on.
 */
public record Outline(int totalSeconds, List<Beat> beats, Spine spine) {

    public Outline(int totalSeconds, List<Beat> beats) {
        this(totalSeconds, beats, null);
    }

    /**
     * {@code points}: what the beat must say, in order. moment, question, turn, take and loop are set on a story
     * spine (null otherwise).
     */
    public record Beat(String beat, String chapterTitle, int targetSeconds, int wordBudget, String summary,
                       List<String> points, String rehook, List<String> claimIds, String moment, String question,
                       String turn, String take, String loop) {

        public Beat(String beat, String chapterTitle, int targetSeconds, int wordBudget, String summary,
                    List<String> points, String rehook, List<String> claimIds) {
            this(beat, chapterTitle, targetSeconds, wordBudget, summary, points, rehook, claimIds, null, null, null,
                    null, null);
        }

        public Beat withBudget(int seconds, int words) {
            return new Beat(beat, chapterTitle, seconds, words, summary, points == null ? List.of() : points, rehook,
                    claimIds == null ? List.of() : claimIds, moment, question, turn, take, loop);
        }
    }

    /** The ids of the parts every film question video has, around its {@link #STORY} beats. */
    public static final String QUESTION = "question";
    public static final String STORY = "scene_";
    public static final String ENDING = "ending";
    public static final String ANSWER = "answer";

    /** The video hangs on one big question (every outline since the film question format). */
    public boolean asksAQuestion() {
        return spine != null && spine.question() != null && !spine.question().isBlank();
    }

    /**
     * arc: setup, inciting moment, escalation, twist, ending; people: whom the viewer must meet, in the order they enter;
     * question: the big human question; idea: the one thought carried through the video in small doses; answer: what the
     * film answers; twistIn: the beat that gives the twist away, null when the film has none; speaks: where the narrator
     * stops and the film is heard. plants, hooks and message belong to outlines from before the film question format.
     */
    public record Spine(Arc arc, List<Plant> plants, List<String> hooks, Integer chosenHook, List<Person> people,
                        Message message, String question, String idea, String answer, String twistIn,
                        List<Speak> speaks) {

        public Spine(Arc arc, List<Plant> plants, List<String> hooks, Integer chosenHook) {
            this(arc, plants, hooks, chosenHook, List.of(), null);
        }

        public Spine(Arc arc, List<Plant> plants, List<String> hooks, Integer chosenHook, List<Person> people,
                     Message message) {
            this(arc, plants, hooks, chosenHook, people, message, null, null, null, null, List.of());
        }
    }

    /** The narrator stops at the end of a scene of {@code beat} and the film is heard for a few seconds. */
    public record Speak(String beat, String moment, double seconds) {
    }

    /** {@code who}: what the viewer is told when they enter; {@code keywords}: one of them is said in that introduction. */
    public record Person(String name, String who, String entersIn, Boolean main, List<String> keywords) {
    }

    /** {@code claimIds}: the researched claims with the filmmaker's own words; empty when it is our reading. */
    public record Message(String text, List<String> keywords, List<String> claimIds) {
    }

    public record Arc(String setup, String incident, String escalation, String twist, String ending) {
    }

    /**
     * A visible detail the narrator points at and explains after the twist. {@code keywords}: the words that name it when
     * spoken; {@code explained}: what it meant.
     */
    public record Plant(String clue, String plantIn, String payoffIn, List<String> keywords, String explained) {

        public Plant(String clue, String plantIn, String payoffIn) {
            this(clue, plantIn, payoffIn, List.of(), null);
        }
    }
}
