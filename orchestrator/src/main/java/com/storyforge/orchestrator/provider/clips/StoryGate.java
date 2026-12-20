package com.storyforge.orchestrator.provider.clips;

import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.provider.clips.FootageIndex.Segment;
import com.storyforge.orchestrator.provider.clips.FootagePlanner.Need;
import com.storyforge.orchestrator.script.StoryCheck;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * When each moment of the footage may be on screen:
 * <ul>
 *   <li>only while the narration tells the film scene it comes from. Run 231 showed the airplane while the narrator
 *       broke into a clinic: the right man, but another scene, which looks random;</li>
 *   <li>a character only from the words that bring them into the story;</li>
 *   <li>the twist and the ending only from the payoff.</li>
 * </ul>
 * Who and what a moment shows comes from one text call ({@code clip_cast}); the times come from the alignment.
 * {@link FootagePlanner} asks the gate for every piece of footage, also the ones no editor picked.
 */
final class StoryGate {

    /** {@code intro}: the narration's own words when the person enters before being named. */
    record Person(String name, List<String> aliases, String intro, Boolean lead, List<Integer> tiles) {
    }

    /** The narration starts telling a film scene in narration scene {@code scene}, at the words {@code from}. */
    record Told(String scene, String from) {
    }

    /** One scene of the film and its moments; {@code told}: every place where the narration is in that scene. */
    record FilmScene(String what, List<Integer> tiles, List<Told> told) {
    }

    /** {@code other}: moments of another work with the same name (a search for Fight Club also finds a 2023 film).
     * {@code missing}: searches for the narrated moments the footage does not have. */
    record Cast(List<Person> characters, List<FilmScene> filmScenes, List<Integer> spoilers, List<Integer> other,
                List<String> missing) {
    }

    /** A stretch of the video in which the narration is in one film scene. */
    record Window(int filmScene, double start, double end) {
    }

    /** The words may come this long after the picture appears. */
    static final double TOLERANCE = 1.0;
    /** A shorter intro could match somewhere else in the narration. */
    private static final int MIN_INTRO_WORDS = 3;
    /** A shot belongs to the film scene that is told during at least this share of it. */
    private static final double SHARE_OF_SHOT = 0.5;
    /** Words that name nobody: an alias made only of these would open a character on the first "he". */
    private static final Set<String> NOBODY = Set.of("a", "an", "the", "he", "she", "him", "her", "his", "hers", "they",
            "them", "it", "this", "that", "man", "woman", "guy", "girl", "boy", "person", "people", "stranger",
            "someone", "friend", "new", "old", "young");

    /** Moment -> the second it opens; a moment that is not here is free from the start. */
    private final Map<Integer, Double> opens;
    /** What each film scene shows, in film order; empty when footage is not tied to film scenes. */
    private final List<String> filmScenes;
    private final Map<Integer, Integer> sceneOf;
    private final List<Window> windows;
    private final String lead;
    /** Everyone but the lead -> the second they enter the story. */
    private final Map<String, Double> enters;
    private final String summary;

    private StoryGate(Map<Integer, Double> opens, List<String> filmScenes, Map<Integer, Integer> sceneOf,
                      List<Window> windows, String lead, Map<String, Double> enters, String summary) {
        this.lead = lead;
        this.enters = enters;
        this.opens = opens;
        this.filmScenes = filmScenes;
        this.sceneOf = sceneOf;
        this.windows = windows;
        this.summary = summary;
    }

    /** Everything may be shown at any time. */
    static StoryGate open() {
        return new StoryGate(Map.of(), List.of(), Map.of(), List.of(), "", Map.of(), "no limits");
    }

    static StoryGate of(Cast cast, List<Segment> segments, Alignment alignment, double payoffAt) {
        return of(cast, segments, alignment, payoffAt, 0);
    }

    /** @param meetAt when the viewer meets the main person: the question before it is talked over without them */
    static StoryGate of(Cast cast, List<Segment> segments, Alignment alignment, double payoffAt, double meetAt) {
        Map<Integer, Integer> momentOf = new HashMap<>();
        segments.forEach(s -> momentOf.put(s.tile(), s.moment()));
        Map<Integer, Double> opens = new HashMap<>();
        List<String> said = new ArrayList<>();
        Map<String, Double> enters = new LinkedHashMap<>();

        List<Person> people = list(cast.characters());
        Person lead = people.stream().filter(p -> Boolean.TRUE.equals(p.lead())).findFirst()
                // The story's main face is never locked out, even when nobody was marked.
                .or(() -> people.stream().max(Comparator.comparingInt(p -> list(p.tiles()).size()))).orElse(null);
        List<Spoken> spoken = spoken(alignment);
        for (Person person : people) {
            if (person == lead) {
                close(opens, momentOf, person.tiles(), meetAt);
                said.add(person.name() + " (lead) from " + (meetAt > 0 ? clock(meetAt) : "the start"));
                continue;
            }
            OptionalDouble entry = entry(person, spoken);
            double at = entry.orElse(payoffAt);
            close(opens, momentOf, person.tiles(), at);
            enters.put(person.name(), at);
            said.add(person.name() + (entry.isPresent() ? " from " : " (never named) from ") + clock(at));
        }
        List<FilmScene> film = list(cast.filmScenes());
        Map<Integer, Integer> sceneOf = new HashMap<>();
        for (int i = 0; i < film.size(); i++) {
            for (Integer tile : list(film.get(i).tiles())) {
                if (momentOf.containsKey(tile)) {
                    sceneOf.putIfAbsent(momentOf.get(tile), i);
                }
            }
        }
        List<Window> windows = windows(film, alignment);
        close(opens, momentOf, cast.spoilers(), payoffAt);
        close(opens, momentOf, cast.other(), Double.MAX_VALUE);
        long told = windows.stream().map(Window::filmScene).distinct().count();
        return new StoryGate(opens, film.stream().map(f -> f.what() == null ? "" : f.what().strip()).toList(), sceneOf,
                windows, lead == null ? "" : lead.name(), enters, String.join(", ", said) + "; " + told + " of " + film.size() + " film scene(s) told, "
                + sceneOf.size() + " of " + momentOf.values().stream().distinct().count() + " moment(s) placed in one; "
                + list(cast.spoilers()).size() + " spoiler moment(s) from " + clock(payoffAt) + "; "
                + list(cast.other()).size() + " moment(s) of another work left out");
    }

    /**
     * The narration as a run of film scenes: each starts at its own words and lasts until the next one starts, also
     * over the narrator's remarks in between. Film scenes that start on the same words share the stretch.
     */
    private static List<Window> windows(List<FilmScene> film, Alignment alignment) {
        Map<String, Alignment.SceneSpan> spans = alignment.scenes().stream()
                .collect(Collectors.toMap(Alignment.SceneSpan::sceneId, s -> s, (a, b) -> a));
        record Start(int filmScene, double at) {
        }
        List<Start> starts = new ArrayList<>();
        for (int i = 0; i < film.size(); i++) {
            for (Told told : list(film.get(i).told())) {
                Alignment.SceneSpan span = told.scene() == null ? null : spans.get(told.scene().strip());
                if (span != null) {
                    List<Spoken> words = spoken(alignment).stream()
                            .filter(w -> w.start() >= span.start() - 0.01 && w.start() < span.end()).toList();
                    List<String> from = tokens(told.from());
                    OptionalDouble at = from.size() < MIN_INTRO_WORDS ? OptionalDouble.empty() : firstSaid(from, words);
                    // The narration scene's first words: nothing of the scene before them is left over.
                    boolean opening = at.isEmpty() || words.isEmpty() || at.getAsDouble() <= words.get(0).start();
                    starts.add(new Start(i, opening ? span.start() : at.getAsDouble()));
                }
            }
        }
        double[] times = starts.stream().mapToDouble(Start::at).distinct().sorted().toArray();
        return starts.stream().distinct().map(s -> new Window(s.filmScene(), s.at(),
                        Arrays.stream(times).filter(t -> t > s.at()).findFirst().orElse(alignment.durationSec())))
                .sorted(Comparator.comparingDouble(Window::start)).toList();
    }

    /**
     * The start of the scene where the twist lands; without a known twist, of the last beat. When the narration never
     * gets to the twist (a short piece of a story), its footage stays hidden to the end.
     */
    static double payoffAt(List<Scene> scenes, Outline outline, Alignment alignment) {
        if (scenes.isEmpty()) {
            return 0;
        }
        int index = StoryCheck.storyEnd(scenes, StoryCheck.payoffBeat(outline));
        if (index >= scenes.size()) {
            return alignment.durationSec();
        }
        String id = scenes.get(index).id();
        return alignment.scenes().stream().filter(s -> s.sceneId().equals(id)).mapToDouble(Alignment.SceneSpan::start)
                .findFirst().orElse(alignment.durationSec());
    }

    /** The end of the opening question; 0 for a video without one. */
    static double meetAt(List<Scene> scenes, Alignment alignment) {
        Set<String> opening = scenes.stream().filter(s -> Outline.QUESTION.equals(s.beat())).map(Scene::id)
                .collect(Collectors.toSet());
        return alignment.scenes().stream().filter(s -> opening.contains(s.sceneId()))
                .mapToDouble(Alignment.SceneSpan::end).max().orElse(0);
    }

    boolean allows(Segment segment, Need need) {
        return allows(segment.moment(), need.start())
                && (filmScenes.isEmpty() || tells(sceneOf.get(segment.moment()), need));
    }

    /** Is the narration in this film scene during the shot? A moment without a film scene (null) is never shown. */
    boolean tells(Integer filmScene, Need need) {
        double inside = windows.stream().filter(w -> filmScene != null && w.filmScene() == filmScene)
                .mapToDouble(w -> Math.min(w.end(), need.end()) - Math.max(w.start(), need.start()))
                .filter(seconds -> seconds > 0).sum();
        return inside > 0 && inside >= (need.end() - need.start()) * SHARE_OF_SHOT - 1e-6;
    }

    /** The person the story follows, or "". */
    String lead() {
        return lead;
    }

    /** The people who have not entered the story yet when this shot starts. */
    List<String> notYet(Need need) {
        return enters.entrySet().stream().filter(e -> e.getValue() > need.start() + TOLERANCE).map(Map.Entry::getKey)
                .toList();
    }

    /** The film scenes in film order; empty when footage is not tied to film scenes. */
    List<String> filmScenes() {
        return filmScenes;
    }

    /** The film scene of a moment, or null. */
    Integer filmScene(int moment) {
        return sceneOf.get(moment);
    }

    /** {@code next} plays earlier in the same scene of the same video than {@code previous}. */
    boolean backwards(Segment previous, Segment next) {
        Integer scene = sceneOf.get(next.moment());
        return scene != null && scene.equals(sceneOf.get(previous.moment())) && previous.source() == next.source()
                && next.start() < previous.start();
    }

    boolean allows(int moment, double shotStart) {
        return opens.getOrDefault(moment, 0.0) <= shotStart + TOLERANCE;
    }

    @Override
    public String toString() {
        return summary;
    }

    private static void close(Map<Integer, Double> opens, Map<Integer, Integer> momentOf, List<Integer> tiles,
                              double until) {
        for (Integer tile : list(tiles)) {
            Integer moment = momentOf.get(tile);
            if (moment != null) {
                opens.merge(moment, until, Math::max);
            }
        }
    }

    /** The first time the narration names this person, or describes them entering. */
    private static OptionalDouble entry(Person person, List<Spoken> spoken) {
        List<List<String>> phrases = new ArrayList<>();
        for (String alias : list(person.aliases())) {
            phrases.add(tokens(alias));
        }
        phrases.add(tokens(person.name()));
        phrases.removeIf(NOBODY::containsAll);
        List<String> intro = tokens(person.intro());
        if (intro.size() >= MIN_INTRO_WORDS) {
            phrases.add(intro);
        }
        return phrases.stream().map(phrase -> firstSaid(phrase, spoken)).flatMapToDouble(OptionalDouble::stream).min();
    }

    private record Spoken(String word, double start) {
    }

    private static List<Spoken> spoken(Alignment alignment) {
        return alignment.words().stream()
                .flatMap(w -> tokens(w.text()).stream().map(token -> new Spoken(token, w.start()))).toList();
    }

    private static OptionalDouble firstSaid(List<String> phrase, List<Spoken> spoken) {
        for (int i = 0; !phrase.isEmpty() && i + phrase.size() <= spoken.size(); i++) {
            int k = 0;
            while (k < phrase.size() && spoken.get(i + k).word().equals(phrase.get(k))) {
                k++;
            }
            if (k == phrase.size()) {
                return OptionalDouble.of(spoken.get(i).start());
            }
        }
        return OptionalDouble.empty();
    }

    /** Lower-case words without punctuation or a possessive: "Tyler's," is "tyler". */
    static List<String> tokens(String text) {
        if (text == null) {
            return List.of();
        }
        List<String> tokens = new ArrayList<>();
        for (String part : text.toLowerCase(Locale.ROOT).replace('\u2019', '\'').split("[^\\p{L}\\p{N}']+")) {
            String token = part.replaceAll("^'+|'+$", "").replaceAll("'s$", "");
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    private static <T> List<T> list(List<T> values) {
        return values == null ? List.of() : values.stream().filter(Objects::nonNull).toList();
    }

    private static String clock(double seconds) {
        return String.format(Locale.ROOT, "%d:%02d", (int) seconds / 60, (int) seconds % 60);
    }
}
