package com.storyforge.orchestrator.visual;

import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.Alignment.Word;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Overlay;
import com.storyforge.orchestrator.model.Scene;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The only words ever on screen: the big question while it is asked, a person's name when we meet them, and a place or
 * a year when the story moves there. Each one shows as the narrator says it, never two at once.
 */
public final class ScreenText {

    static final double LEAD = 0.2;
    static final double QUESTION_SECONDS = 4.5;
    static final double NAME_SECONDS = 3.0;
    /** Free time between two texts. */
    static final double GAP = 1.0;
    private static final double MIN_SECONDS = 1.5;
    /** "Meet Truman Burbank": at most this many capitalised words are taken with the first name. */
    private static final int MAX_NAME_WORDS = 3;

    private ScreenText() {
    }

    public static List<Overlay> plan(Outline outline, List<Scene> scenes, Alignment alignment, List<Overlay> directed) {
        List<Overlay> out = new ArrayList<>();
        if (outline.asksAQuestion()) {
            question(outline.spine().question(), Outline.QUESTION, scenes, alignment, out);
            question(outline.spine().question(), Outline.ANSWER, scenes, alignment, out);
        }
        if (outline.spine() != null && outline.spine().people() != null) {
            outline.spine().people().forEach(person -> name(person, alignment, out));
        }
        directed.stream().filter(o -> Overlay.LOCATION.equals(o.kind()) || Overlay.YEAR.equals(o.kind()))
                .forEach(o -> place(out, o, alignment.durationSec()));
        out.sort(Comparator.comparingDouble(Overlay::start));
        return out;
    }

    /** The question over the opening, and again as the last thing said, when the narrator asks it there word for word. */
    private static void question(String question, String beat, List<Scene> scenes, Alignment alignment,
                                 List<Overlay> out) {
        Set<String> ids = new HashSet<>(scenes.stream().filter(s -> beat.equals(s.beat())).map(Scene::id).toList());
        List<Word> words = alignment.words().stream().filter(w -> ids.contains(w.sceneId())).toList();
        if (words.isEmpty()) {
            return;
        }
        List<String> wanted = tokens(question);
        List<String> said = words.stream().map(w -> token(w.text())).toList();
        boolean closing = Outline.ANSWER.equals(beat);
        int at = closing ? last(said, wanted) : first(said, wanted);
        if (at < 0 && closing) {
            return;
        }
        // An opening that words it a little differently still opens with it.
        Word from = words.get(Math.max(0, at));
        double spoken = at < 0 ? from.start() : words.get(at + wanted.size() - 1).end();
        double start = Math.max(0, from.start() - LEAD);
        double end = Math.max(start + QUESTION_SECONDS, spoken + GAP);
        place(out, new Overlay(Overlay.QUESTION, null, start, end, question.strip(), null), alignment.durationSec());
    }

    /** The name as the narrator first says it ("Truman Burbank" for Truman). */
    private static void name(Outline.Person person, Alignment alignment, List<Overlay> out) {
        List<String> wanted = person.name() == null ? List.of() : tokens(person.name());
        List<Word> words = alignment.words();
        int at = wanted.isEmpty() ? -1 : first(words.stream().map(w -> token(w.text())).toList(), wanted);
        if (at < 0) {
            return;
        }
        int end = at + wanted.size();
        while (end < words.size() && end - at < MAX_NAME_WORDS && !words.get(end - 1).endsPhrase()
                && !words.get(end - 1).text().matches(".*['\u2019]s$") && words.get(end).text().matches("\\p{Lu}\\p{Ll}.*")
                && words.get(end).sceneId().equals(words.get(at).sceneId())) {
            end++;
        }
        StringBuilder title = new StringBuilder();
        words.subList(at, end).forEach(w -> title.append(title.isEmpty() ? "" : " ")
                .append(w.text().replaceAll("^[^\\p{L}\\p{N}]+|['\u2019]s\\b|[^\\p{L}\\p{N}.]+$|\\.$", "")));
        double start = Math.max(0, words.get(at).start() - LEAD);
        place(out, new Overlay(Overlay.NAME, null, start, start + NAME_SECONDS, title.toString(), null),
                alignment.durationSec());
    }

    /** Added where nothing else is on screen; a text that would only flash before the end is left out. */
    private static void place(List<Overlay> out, Overlay overlay, double duration) {
        double end = Math.min(overlay.end(), duration);
        if (end - overlay.start() >= MIN_SECONDS
                && out.stream().noneMatch(o -> o.overlaps(overlay.start() - GAP, end + GAP))) {
            out.add(new Overlay(overlay.kind(), overlay.shotId(), round(overlay.start()), round(end), overlay.title(),
                    overlay.subtitle()));
        }
    }

    private static int first(List<String> said, List<String> wanted) {
        for (int i = 0; i + wanted.size() <= said.size(); i++) {
            if (said.subList(i, i + wanted.size()).equals(wanted)) {
                return i;
            }
        }
        return -1;
    }

    private static int last(List<String> said, List<String> wanted) {
        for (int i = said.size() - wanted.size(); i >= 0; i--) {
            if (said.subList(i, i + wanted.size()).equals(wanted)) {
                return i;
            }
        }
        return -1;
    }

    private static List<String> tokens(String text) {
        return Arrays.stream(text.strip().split("\\s+")).map(ScreenText::token).filter(t -> !t.isEmpty()).toList();
    }

    private static String token(String word) {
        return word.toLowerCase(Locale.ROOT).replaceAll("['\u2019]s\\b", "").replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private static double round(double seconds) {
        return Math.round(seconds * 1000) / 1000.0;
    }
}
