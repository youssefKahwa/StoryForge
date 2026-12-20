package com.storyforge.orchestrator.script;

import com.storyforge.orchestrator.model.Critique.Flag;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Scene;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Does the script have the shape of the channel? The measurable half of prompts/script.md:
 * <ul>
 *   <li>the big question opens the video, and the film is named soon after;</li>
 *   <li>everyone is introduced when first named: the viewer has never seen the film;</li>
 *   <li>the narrator never points at details ("remember this", "watch closely"): what they mean comes at the end;</li>
 *   <li>2 or 3 moments where the narrator stops and the film is heard;</li>
 *   <li>no detour about the video or the film's reception before the ending;</li>
 *   <li>the film's real ending, then its answer, and the viewer decides.</li>
 * </ul>
 * Major findings fail the critique round, so the rewrite pass fixes them.
 */
public final class StoryCheck {

    /** Someone speaks: "he asks", "she tells him", "they refuse". */
    static final Pattern TALK = Pattern.compile("\\b(?:says?|asks?|answers?|tells?|repl(?:y|ies)|shouts?|screams?|yells?"
            + "|whispers?|begs?|refuses?|admits?|orders?|explains?|insists?|warns?|promises?|agrees?|swears?|confess(?:es)?"
            + "|demands?|den(?:y|ies)|questions)\\b", Pattern.CASE_INSENSITIVE);
    /** Scenes are lived in, not reported: people talk in them. The calm narrator needs less of it than a retelling. */
    static final double TALK_PER_100_WORDS = 1.2;
    /** A shorter text says nothing about the rhythm. */
    private static final int TALK_FROM_WORDS = 300;
    /** "Remember this", "keep that in your head", "watch closely": said to the viewer, at the start of a sentence. */
    static final Pattern POINTING = Pattern.compile("^(?:so |and |but |now |okay,? |please )*(?:(?:remember|notice|focus on|"
            + "look closely at|hold on to|don't forget) (?:this|that|it|him|her|the|these|those|who|what|how)\\b"
            + "|remember[.!]|keep (?:this|that|it|him|her|the|your)\\b.{0,30}\\b(?:mind|head|eye)|watch closely|look closely"
            + "|pay attention|trust me)"
            + "|\\b(?:we'll need (?:it|this|that)|(?:this|that|it) (?:one )?(?:will matter|matters) later"
            + "|you'll (?:see|understand|find out) (?:why|later|soon)|more on that later"
            + "|every (?:detail|minute) (?:matters|counts|hides))\\b", Pattern.CASE_INSENSITIVE);
    /** The film is named in the first scenes: the opening question, and the one where the story starts. */
    private static final int NAMED_WITHIN = 6;
    /** A longer topic is a sentence, not a film's name. */
    private static final int MAX_TITLE_WORDS = 7;
    /** A question is the same question when this share of its longer words is said. */
    private static final double SAME_QUESTION = 0.5;
    static final int MAX_FILM_MOMENTS = 3;
    /** The viewer is asked in one of the last sentences. */
    private static final int LAST_WORDS = 3;
    /** An introduction is in the sentence that first names someone, the one before it or the two after it. */
    private static final int MEET_BEFORE = 1;
    private static final int MEET_AFTER = 2;
    /** Someone already on screen gets a name: "His name is Christof", "It's Sylvia". They were described before it. */
    private static final String NAMING = "\\b(?:name is|name's|it's|is called|calls (?:him|her)self)\\s+";
    /** The narrator says what the film is about to let us hear. */
    private static final Pattern ANNOUNCED = Pattern.compile("\\b(?:shouts?|screams?|yells?|cries|calls) ?(?:out)?[.!]$",
            Pattern.CASE_INSENSITIVE);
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

    /**
     * The beat that gives away what the film hides: its twist, or else its ending. For outlines from before the film
     * question format, where most of the planted details pay off; null without any of these.
     */
    public static String payoffBeat(Outline outline) {
        if (outline == null || outline.spine() == null) {
            return null;
        }
        List<String> order = outline.beats() == null ? List.of()
                : outline.beats().stream().map(Outline.Beat::beat).toList();
        if (outline.asksAQuestion()) {
            String twist = outline.spine().twistIn();
            return twist != null && order.contains(twist) ? twist : Outline.ENDING;
        }
        if (outline.spine().plants() == null) {
            return null;
        }
        Map<String, Long> counts = outline.spine().plants().stream().map(Outline.Plant::payoffIn)
                .filter(Objects::nonNull).collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        // The most named beat; on a tie the earliest in the story.
        return counts.keySet().stream().min(Comparator.comparingLong((String beat) -> -counts.get(beat))
                .thenComparingInt(beat -> order.contains(beat) ? order.indexOf(beat) : Integer.MAX_VALUE))
                .orElse(null);
    }

    /** The detour and question rules, and for an outline with a big question the shape of the whole video. */
    public static Result check(List<Scene> scenes, Outline outline, String film) {
        boolean shaped = outline != null && outline.asksAQuestion();
        List<Flag> flags = new ArrayList<>(storyFirst(scenes, shaped ? Outline.ENDING : payoffBeat(outline)).flags());
        if (scenes == null || scenes.isEmpty() || !shaped) {
            return new Result(flags);
        }
        opening(scenes, outline, film, flags);
        int end = storyEnd(scenes, Outline.ENDING);
        List<Scene> story = scenes.subList(0, end).stream().filter(scene -> !Outline.QUESTION.equals(scene.beat()))
                .toList();
        int words = story.stream().mapToInt(scene -> scene.words().size()).sum();
        double talk = words == 0 ? 0 : 100.0 * story.stream().mapToLong(StoryCheck::talk).sum() / words;
        if (words >= TALK_FROM_WORDS && talk < TALK_PER_100_WORDS) {
            String quiet = story.stream().filter(scene -> talk(scene) == 0).map(Scene::id)
                    .collect(Collectors.joining(", "));
            flags.add(new Flag("all", "major", "The scenes are reported, not lived in: people hardly speak ("
                    + Math.round(talk * 10) / 10.0 + " says / asks / answers per 100 words, at least " + TALK_PER_100_WORDS
                    + "). Stay inside the scene: who asks what, and what the other answers." + (quiet.isEmpty() ? ""
                    : " Nobody speaks in scene " + quiet + "."), false));
        }
        people(scenes, outline, flags);
        pointing(scenes, end, flags);
        filmMoments(scenes, outline, flags);
        ending(scenes, outline, flags);
        return new Result(flags);
    }

    private static void opening(List<Scene> scenes, Outline outline, String film, List<Flag> flags) {
        Scene first = scenes.get(0);
        String question = outline.spine().question();
        if (!Outline.QUESTION.equals(first.beat()) || !asks(text(first), question)) {
            flags.add(new Flag(first.id(), "major", "The video must open on its big question (beat \"" + Outline.QUESTION
                    + "\"), asked in plain words: \"" + question + "\"", false));
        }
        String title = filmName(film);
        if (title != null && scenes.stream().limit(NAMED_WITHIN).noneMatch(scene -> plain(text(scene)).contains(title))) {
            flags.add(new Flag(scenes.get(Math.min(1, scenes.size() - 1)).id(), "major", "The film is not named in the "
                    + "first scenes. Say its name once, naturally, when the story starts: " + film, false));
        }
    }

    /** Is the big question asked here, in these or very close words? */
    private static boolean asks(String text, String question) {
        if (!text.contains("?")) {
            return false;
        }
        Set<String> said = Set.copyOf(Arrays.asList(plain(text).split(" ")));
        List<String> wanted = Arrays.stream(plain(question).split(" ")).filter(word -> word.length() > 3).distinct()
                .toList();
        return wanted.isEmpty() || wanted.stream().filter(said::contains).count() >= wanted.size() * SAME_QUESTION;
    }

    /** "The Truman Show (1998)" is said "the truman show"; null when the topic is not a film's name. */
    static String filmName(String topic) {
        if (topic == null) {
            return null;
        }
        String name = plain(topic.replaceAll("\\([^)]*\\)", " ").split("[:|]| - | – | — ")[0]);
        // Numbers are written as they are said ("Se7en", "2001"), so they cannot be looked for.
        return name.isBlank() || name.split(" ").length > MAX_TITLE_WORDS || name.matches(".*\\d.*") ? null : name;
    }

    private static String plain(String text) {
        return text.toLowerCase(Locale.ROOT).replace('\u2019', '\'').replaceAll("[^\\p{L}\\p{N}']+", " ").strip();
    }

    private static void pointing(List<Scene> scenes, int end, List<Flag> flags) {
        for (Scene scene : scenes.subList(0, end)) {
            SpokenCheck.sentences(text(scene)).stream().filter(sentence -> POINTING.matcher(sentence.replace('\u2019', '\'')).find()).findFirst()
                    .ifPresent(sentence -> flags.add(new Flag(scene.id(), "major", "Points at a detail: \""
                            + shorten(sentence) + "\". Say nothing about what matters: cut the line and let the scene show "
                            + "it. What things mean comes at the end.", false)));
        }
    }

    private static void filmMoments(List<Scene> scenes, Outline outline, List<Flag> flags) {
        for (Scene scene : scenes) {
            List<String> said = SpokenCheck.sentences(text(scene));
            String last = said.isEmpty() ? "" : said.get(said.size() - 1).replace("*", "").strip();
            if (scene.film() != null && ANNOUNCED.matcher(last).find()) {
                flags.add(new Flag(scene.id(), "major", "The narrator announces what the film then lets us hear: \""
                        + shorten(last) + "\". Stop one step earlier and let the film do it.", false));
            }
        }
        long planned = outline.spine().speaks() == null ? 0 : outline.spine().speaks().size();
        long found = scenes.stream().filter(scene -> scene.film() != null).count();
        if (found < Math.min(2, planned)) {
            flags.add(new Flag("all", "major", "The narrator stops for " + found + " film moment(s), at least "
                    + Math.min(2, planned) + " wanted: end the scene right before the moment and add its line: "
                    + outline.spine().speaks().stream().map(speak -> "\"@film: " + speak.moment() + ", "
                    + Math.round(speak.seconds()) + "s\" (beat " + speak.beat() + ")").collect(Collectors.joining("; ")),
                    false));
        } else if (found > MAX_FILM_MOMENTS) {
            flags.add(new Flag("all", "major", found + " film moments: keep the " + MAX_FILM_MOMENTS + " strongest "
                    + "@film lines and remove the others.", false));
        }
    }

    /** The real ending is told, the film answers, and the last words leave the decision to the viewer. */
    private static void ending(List<Scene> scenes, Outline outline, List<Flag> flags) {
        Scene last = scenes.get(scenes.size() - 1);
        if (scenes.stream().noneMatch(scene -> Outline.ENDING.equals(scene.beat()))) {
            flags.add(new Flag(last.id(), "major", "The film's real ending is missing: add a scene with beat \""
                    + Outline.ENDING + "\" that tells it fully, before the answer.", false));
        }
        if (!Outline.ANSWER.equals(last.beat())) {
            flags.add(new Flag(last.id(), "major", "The video must end on the film's answer to the big question (beat \""
                    + Outline.ANSWER + "\"): " + outline.spine().answer(), false));
            return;
        }
        List<String> sentences = SpokenCheck.sentences(text(last));
        if (sentences.stream().skip(Math.max(0, sentences.size() - LAST_WORDS)).noneMatch(s -> s.endsWith("?"))) {
            flags.add(new Flag(last.id(), "major", "The last words must hand the question back to the viewer, so they "
                    + "decide: \"" + outline.spine().question() + "\"", false));
        }
    }

    /** Everyone the outline wants the viewer to meet is introduced where the story first names them. */
    private static void people(List<Scene> scenes, Outline outline, List<Flag> flags) {
        record Line(String scene, String text) {
        }
        List<Line> lines = scenes.stream().filter(scene -> !Outline.QUESTION.equals(scene.beat())).flatMap(scene -> SpokenCheck.sentences(text(scene)).stream()
                .map(sentence -> new Line(scene.id(), sentence))).toList();
        for (Outline.Person person : outline.spine().people() == null ? List.<Outline.Person>of()
                : outline.spine().people()) {
            if (person.name() == null || person.name().isBlank() || blank(person.keywords())) {
                continue;
            }
            for (int i = 0; i < lines.size(); i++) {
                if (!says(lines.get(i).text(), List.of(person.name()))) {
                    continue;
                }
                int from = Math.max(0, i - MEET_BEFORE);
                if (Pattern.compile(NAMING + Pattern.quote(person.name().strip()), Pattern.CASE_INSENSITIVE)
                        .matcher(lines.get(i).text().replace('\u2019', '\'').replace("*", "")).find()) {
                    from = sceneBefore(lines.stream().map(Line::scene).toList(), i);
                }
                String around = lines.subList(from, Math.min(lines.size(), i + MEET_AFTER + 1))
                        .stream().map(Line::text).collect(Collectors.joining(" "));
                if (!says(around, person.keywords())) {
                    flags.add(new Flag(lines.get(i).scene(), "major", person.name() + " is named without being "
                            + "introduced: \"" + shorten(lines.get(i).text()) + "\". The viewer has never seen the film. "
                            + "Say who that is right there: " + person.who(), false));
                }
                break;
            }
        }
    }

    /** The first line of the scene before the one this line is in. */
    private static int sceneBefore(List<String> sceneOfLine, int line) {
        int first = sceneOfLine.indexOf(sceneOfLine.get(line));
        return first == 0 ? 0 : sceneOfLine.indexOf(sceneOfLine.get(first - 1));
    }

    private static boolean blank(List<String> words) {
        return words == null || words.stream().allMatch(word -> word == null || word.isBlank());
    }

    /** Is a word starting with one of these in the text? */
    private static boolean says(String spoken, List<String> words) {
        String text = spoken.toLowerCase(Locale.ROOT);
        return words.stream().filter(word -> word != null && !word.isBlank())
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
        // The opening and the last scene ask on purpose; the rest should ask about once every 90 seconds.
        long questions = scenes.subList(0, scenes.size() - 1).stream()
                .filter(scene -> !Outline.QUESTION.equals(scene.beat()))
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
