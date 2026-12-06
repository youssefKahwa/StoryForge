package com.storyforge.orchestrator.script;

import com.storyforge.orchestrator.model.Critique.Flag;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Scene;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Is the script a story told in order, with its twist kept? The measurable half of the "story first" and "clues
 * without flags" rules (prompts/script.md). Between the hook and the payoff beat: no flag on a clue ("remember that",
 * "the film slips it past you"), which tells the viewer there is a twist, and no detour about the video or the film's
 * reception. Over the whole script: not too many "I think"s or questions. Major findings fail the critique round, so
 * the rewrite pass fixes the quoted lines.
 */
public final class StoryCheck {

    static final Pattern POINTER = Pattern.compile("\\b(?:remember (?:that|this|it)\\b(?! (?:night|day|man|woman|time|"
            + "moment|feeling))|keep (?:that|this|it) in (?:mind|your (?:mind|head))|don'?t forget (?:that|this)"
            + "|the film slips|slips it past you|you'?ll see why|watch (?:for it|closely|for yourself)"
            + "|(?:this|that|it) (?:matters|will matter) later|i need you to notice|notice something)",
            Pattern.CASE_INSENSITIVE);
    static final Pattern DETOUR = Pattern.compile("\\b(?:fair warning|this (?:one|video) is (?:long|dense)|focus with me"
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

    /**
     * @param payoffBeat the beat where the twist lands; without one, everything after the hook up to the last beat is
     *                   held to the story-first rule.
     */
    public static Result check(List<Scene> scenes, String payoffBeat) {
        List<Flag> flags = new ArrayList<>();
        if (scenes == null || scenes.isEmpty()) {
            return new Result(flags);
        }
        int end = storyEnd(scenes, payoffBeat);
        // The hook (the first scene) may promise the payoff; the story-first rule starts right after it.
        for (int i = 1; i < end; i++) {
            Scene scene = scenes.get(i);
            for (String sentence : SpokenCheck.sentences(text(scene))) {
                Matcher pointer = POINTER.matcher(sentence);
                if (pointer.find()) {
                    flags.add(new Flag(scene.id(), "major", "Flagged clue before the twist (\"" + pointer.group()
                            + "\"): \"" + shorten(sentence) + "\". It tells the viewer there is a twist. Say the detail as "
                            + "plain story, with no flag, and recap it only after the twist (\"That's why...\").", false));
                }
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
