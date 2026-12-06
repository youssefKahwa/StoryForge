package com.storyforge.orchestrator.provider.clips;

import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.provider.clips.FootageIndex.Segment;
import com.storyforge.orchestrator.provider.clips.FootagePlanner.Need;
import com.storyforge.orchestrator.script.StoryCheck;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * When each moment of the footage may first be on screen, so the picture never runs ahead of the narration (run 231
 * showed Tyler and Marla minutes before the narrator brought them in, and the final scene in the hook):
 * <ul>
 *   <li>a character only from the words that bring them into the story;</li>
 *   <li>an event only from the narration scene that tells it;</li>
 *   <li>the twist and the ending only from the payoff.</li>
 * </ul>
 * Who and what a moment shows comes from one text call ({@code clip_cast}); the times come from the alignment.
 * {@link FootagePlanner} asks the gate for every piece of footage, also the ones no editor picked.
 */
final class StoryGate {

    /** {@code intro}: the narration's own words when the person enters before being named. */
    record Person(String name, List<String> aliases, String intro, Boolean lead, List<Integer> tiles) {
    }

    /** {@code scene}: the id of the first narration scene that tells this event. */
    record Event(String scene, String what, List<Integer> tiles) {
    }

    /** {@code other}: moments of another work with the same name (a search for Fight Club also finds a 2023 film).
     * {@code missing}: searches for the narrated moments the footage does not have. */
    record Cast(List<Person> characters, List<Event> events, List<Integer> spoilers, List<Integer> other,
                List<String> missing) {
    }

    /** The words may come this long after the picture appears. */
    static final double TOLERANCE = 1.0;
    /** A shorter intro could match somewhere else in the narration. */
    private static final int MIN_INTRO_WORDS = 3;
    /** Words that name nobody: an alias made only of these would open a character on the first "he". */
    private static final Set<String> NOBODY = Set.of("a", "an", "the", "he", "she", "him", "her", "his", "hers", "they",
            "them", "it", "this", "that", "man", "woman", "guy", "girl", "boy", "person", "people", "stranger",
            "someone", "friend", "new", "old", "young");

    /** Moment -> the second it opens; a moment that is not here is free from the start. */
    private final Map<Integer, Double> opens;
    private final String summary;

    private StoryGate(Map<Integer, Double> opens, String summary) {
        this.opens = opens;
        this.summary = summary;
    }

    /** Everything may be shown at any time. */
    static StoryGate open() {
        return new StoryGate(Map.of(), "no limits");
    }

    static StoryGate of(Cast cast, List<Segment> segments, Alignment alignment, double payoffAt) {
        Map<Integer, Integer> momentOf = new HashMap<>();
        segments.forEach(s -> momentOf.put(s.tile(), s.moment()));
        Map<Integer, Double> opens = new HashMap<>();
        List<String> said = new ArrayList<>();

        List<Person> people = list(cast.characters());
        Person lead = people.stream().filter(p -> Boolean.TRUE.equals(p.lead())).findFirst()
                // The story's main face is never locked out, even when nobody was marked.
                .or(() -> people.stream().max(Comparator.comparingInt(p -> list(p.tiles()).size()))).orElse(null);
        List<Spoken> spoken = spoken(alignment);
        for (Person person : people) {
            if (person == lead) {
                said.add(person.name() + " (lead) from the start");
                continue;
            }
            OptionalDouble entry = entry(person, spoken);
            double at = entry.orElse(payoffAt);
            close(opens, momentOf, person.tiles(), at);
            said.add(person.name() + (entry.isPresent() ? " from " : " (never named) from ") + clock(at));
        }
        Map<String, Double> sceneAt = alignment.scenes().stream()
                .collect(Collectors.toMap(Alignment.SceneSpan::sceneId, Alignment.SceneSpan::start, Math::min));
        for (Event event : list(cast.events())) {
            Double at = event.scene() == null ? null : sceneAt.get(event.scene().strip());
            if (at != null) {
                close(opens, momentOf, event.tiles(), at);
            }
        }
        close(opens, momentOf, cast.spoilers(), payoffAt);
        close(opens, momentOf, cast.other(), Double.MAX_VALUE);
        return new StoryGate(opens, String.join(", ", said) + "; " + list(cast.events()).size()
                + " event(s) wait for their scene; " + list(cast.spoilers()).size() + " spoiler moment(s) from "
                + clock(payoffAt) + "; " + list(cast.other()).size() + " moment(s) of another work left out");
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

    boolean allows(Segment segment, Need need) {
        return allows(segment.moment(), need.start());
    }

    boolean allows(int moment, double shotStart) {
        return opens.getOrDefault(moment, 0.0) <= shotStart + TOLERANCE;
    }

    /** Is there any limit on this moment? */
    boolean limited(int moment) {
        return opens.getOrDefault(moment, 0.0) > TOLERANCE;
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
