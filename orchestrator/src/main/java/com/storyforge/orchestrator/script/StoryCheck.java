package com.storyforge.orchestrator.script;

import com.storyforge.orchestrator.model.Critique.Flag;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Scene;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Is the script the film retold, with its details pointed at and paid off? The measurable half of prompts/script.md:
 * <ul>
 *   <li>a short intro, then the story;</li>
 *   <li>people saying, asking and answering things, not a narrator describing from a distance;</li>
 *   <li>no detour about the video or the film's reception before the payoff;</li>
 *   <li>every detail the narrator points at ("keep that in your head") is explained after the twist.</li>
 * </ul>
 * Major findings fail the critique round, so the rewrite pass fixes them.
 */
public final class StoryCheck {

    /** Someone speaks: "he asks", "she tells him", "they refuse". */
    static final Pattern TALK = Pattern.compile("\\b(?:says?|asks?|answers?|tells?|repl(?:y|ies)|shouts?|screams?|yells?"
            + "|whispers?|begs?|refuses?|admits?|orders?|explains?|insists?|warns?|promises?|agrees?|swears?|confess(?:es)?"
            + "|demands?|den(?:y|ies)|questions)\\b", Pattern.CASE_INSENSITIVE);
    /** The channel the owner wants to match has 4.6 per 100 words (Shutter Island); run 231 had 1.8. */
    static final double TALK_PER_100_WORDS = 3;
    /** A shorter text says nothing about the rhythm. */
    private static final int TALK_FROM_WORDS = 300;
    static final int INTRO_WORDS = 65;
    static final Pattern DETOUR = Pattern.compile("\\b(?:fair warning|this (?:one|video) is (?:long|dense)"
            + "|fans|critics|commentators|people (?:call|see) \\w+ (?:as )?(?:an? |the (?:ultimate|perfect|greatest|worst))"
            + "|manosphere|far-right|alt-right|right-wing"
            + "|left-wing|the internet (?:calls|thinks|loves|hates)|reddit)\\b", Pattern.CASE_INSENSITIVE);
    static final Pattern I_THINK = Pattern.compile("\\bI think\\b");
    /** A question more often than this many seconds of narration is talk, not story. */
    static final double SECONDS_PER_QUESTION = 60;

    private StoryCheck() {
    }

    public record Result(List<Flag> flags) {

        public boolean hasMajor() {
            return flags.stream().anyMatch(flag -> "major".equals(flag.severity()));
        }
    }

    /** The beat the twist pays off in: where most of the outline's plants pay off; null without plants. */
    public static String payoffBeat(Outline outline) {
        if (outline == null || outline.spine() == null || outline.spine().plants() == null) {
            return null;
        }
        Map<String, Long> counts = outline.spine().plants().stream().map(Outline.Plant::payoffIn)
                .filter(Objects::nonNull).collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        List<String> order = outline.beats() == null ? List.of()
                : outline.beats().stream().map(Outline.Beat::beat).toList();
        // The most named beat; on a tie the earliest in the story.
        return counts.keySet().stream().min(Comparator.comparingLong((String beat) -> -counts.get(beat))
                .thenComparingInt(beat -> order.contains(beat) ? order.indexOf(beat) : Integer.MAX_VALUE))
                .orElse(null);
    }

    /** The detour and talk rules, and for an outline with a spine the intro, dialogue and paid-off details too. */
    public static Result check(List<Scene> scenes, Outline outline) {
        String payoffBeat = payoffBeat(outline);
        List<Flag> flags = new ArrayList<>(storyFirst(scenes, payoffBeat).flags());
        if (scenes == null || scenes.isEmpty() || outline == null || outline.spine() == null) {
            return new Result(flags);
        }
        int intro = scenes.get(0).words().size();
        if (intro > INTRO_WORDS) {
            flags.add(new Flag(scenes.get(0).id(), "major", "The intro has " + intro + " words: say what people missed, the "
                    + "film's name and \"watch closely\" in 55 words at most, then start the film's first scene.", false));
        }
        int end = storyEnd(scenes, payoffBeat);
        List<Scene> story = scenes.subList(Math.min(1, end), end);
        int words = story.stream().mapToInt(scene -> scene.words().size()).sum();
        double talk = words == 0 ? 0 : 100.0 * story.stream().mapToLong(StoryCheck::talk).sum() / words;
        if (words >= TALK_FROM_WORDS && talk < TALK_PER_100_WORDS) {
            String quiet = story.stream().filter(scene -> talk(scene) == 0).map(Scene::id)
                    .collect(Collectors.joining(", "));
            flags.add(new Flag("all", "major", "Too little dialogue (" + Math.round(talk * 10) / 10.0 + " says / asks / "
                    + "answers per 100 words, at least " + Math.round(TALK_PER_100_WORDS) + "): retell the exchanges, who "
                    + "asks what and what the other answers." + (quiet.isEmpty() ? "" : " Nobody speaks in scene " + quiet
                    + "."), false));
        }
        if (end < scenes.size()) {
            plants(scenes, outline, end, flags);
        }
        return new Result(flags);
    }

    private static void plants(List<Scene> scenes, Outline outline, int end, List<Flag> flags) {
        for (Outline.Plant plant : outline.spine().plants() == null ? List.<Outline.Plant>of()
                : outline.spine().plants()) {
            if (plant.keywords() == null || plant.keywords().stream().allMatch(String::isBlank)) {
                continue;
            }
            if (!named(scenes.subList(0, end), plant)) {
                flags.add(new Flag("all", "major", "The detail \"" + plant.clue() + "\" is never pointed at before the "
                        + "twist: show it in its film scene (beat " + plant.plantIn() + ") and say we'll need it, without "
                        + "saying why.", false));
            }
            if (!named(scenes.subList(end, scenes.size()), plant)) {
                flags.add(new Flag("all", "major", "The detail \"" + plant.clue() + "\" is never explained after the twist. "
                        + "Name it again and explain it in one or two sentences"
                        + (plant.explained() == null ? "." : ": " + plant.explained()), false));
            }
        }
    }

    /** Does any of these scenes name the detail? "holster" also finds "holsters". */
    private static boolean named(List<Scene> scenes, Outline.Plant plant) {
        String text = scenes.stream().map(StoryCheck::text).collect(Collectors.joining(" ")).toLowerCase(Locale.ROOT);
        return plant.keywords().stream().filter(word -> !word.isBlank())
                .anyMatch(word -> Pattern.compile("\\b" + Pattern.quote(word.strip().toLowerCase(Locale.ROOT)))
                        .matcher(text).find());
    }

    private static long talk(Scene scene) {
        return TALK.matcher(text(scene)).results().count();
    }

    /**
     * @param payoffBeat the beat where the twist lands; without one, everything after the hook up to the last beat is
     *                   held to the story-first rule.
     */
    static Result storyFirst(List<Scene> scenes, String payoffBeat) {
        List<Flag> flags = new ArrayList<>();
        if (scenes == null || scenes.isEmpty()) {
            return new Result(flags);
        }
        int end = storyEnd(scenes, payoffBeat);
        // The hook (the first scene) may promise the payoff; the story-first rule starts right after it.
        for (int i = 1; i < end; i++) {
            Scene scene = scenes.get(i);
            for (String sentence : SpokenCheck.sentences(text(scene))) {
                Matcher detour = DETOUR.matcher(sentence);
                if (detour.find()) {
                    flags.add(new Flag(scene.id(), "major", "Off-story detour before the payoff (\"" + detour.group()
                            + "\"): \"" + shorten(sentence) + "\". The channel tells the story: cut it, or keep one line "
                            + "of it for the last scene.", false));
                }
            }
        }
        int chapters = (int) Math.max(1, scenes.stream().map(Scene::beat).filter(Objects::nonNull).distinct().count());
        long thinks = scenes.stream().mapToLong(scene -> I_THINK.matcher(text(scene)).results().count()).sum();
        if (thinks > chapters) {
            flags.add(new Flag("all", "minor", thinks + " \"I think\" in " + chapters + " chapters: talking about the "
                    + "film instead of telling it. Keep one short take per chapter at most and give the words to the "
                    + "story.", false));
        }
        double seconds = scenes.stream().mapToDouble(Scene::durationTargetSec).sum();
        // The last scene asks the comments question; the rest should ask about once every 90 seconds.
        long questions = scenes.subList(0, scenes.size() - 1).stream()
                .flatMap(scene -> SpokenCheck.sentences(text(scene)).stream()).filter(s -> s.strip().endsWith("?"))
                .count();
        if (seconds > 0 && questions > seconds / SECONDS_PER_QUESTION) {
            flags.add(new Flag("all", "minor", questions + " questions to the viewer in " + Math.round(seconds / 60)
                    + " minutes: one about every 90 seconds is enough. Turn the rest into story.", false));
        }
        return new Result(flags);
    }

    /** The index of the first scene of the payoff beat (else of the last beat): the story-first rule stops there. */
    public static int storyEnd(List<Scene> scenes, String payoffBeat) {
        String stop = payoffBeat != null ? payoffBeat : scenes.get(scenes.size() - 1).beat();
        for (int i = 1; i < scenes.size(); i++) {
            if (stop != null && stop.equals(scenes.get(i).beat())) {
                return i;
            }
        }
        return scenes.size();
    }

    private static String text(Scene scene) {
        return scene.narration() == null ? "" : scene.narration();
    }

    private static String shorten(String sentence) {
        String s = sentence.strip();
        return s.length() <= 140 ? s : s.substring(0, 137) + "...";
    }
}
