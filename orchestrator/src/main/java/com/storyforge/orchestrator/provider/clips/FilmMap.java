package com.storyforge.orchestrator.provider.clips;

import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.provider.clips.FilmLines.Line;
import com.storyforge.orchestrator.provider.llm.LlmRouter;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Where the parts of our story are in the film, read from the film's lines (one text call, no pictures): only those
 * stretches are catalogued, so a whole film costs no more than its trailers. And where a film moment is, to the second.
 */
@Component
public class FilmMap {

    /** One stretch of the film, in seconds. */
    public record Range(double start, double end) {

        public double length() {
            return end - start;
        }
    }

    /** {@code ranges}: where the film shows this part; empty when it does not (a memory only talked about). */
    public record Place(String part, List<Range> ranges) {
    }

    public record Places(List<Place> parts) {

        public Map<String, List<Range>> byPart() {
            Map<String, List<Range>> out = new LinkedHashMap<>();
            for (Place place : parts == null ? List.<Place>of() : parts) {
                if (place != null && place.part() != null) {
                    out.put(place.part(), place.ranges() == null ? List.of() : place.ranges().stream()
                            .filter(r -> r != null && r.end() > r.start()).toList());
                }
            }
            return out;
        }
    }

    /** The answer for one moment: null start when the lines do not hold it. */
    public record Found(Double start, Double end) {
    }

    /**
     * A part's stretch is never longer than this: one part of the story, not the whole film. Eight minutes cut run 65's
     * parts short (Ben's "boss up here" line fell just after its stretch), and the moments described per film are capped
     * anyway (FootageIndex), so a longer stretch costs no more Claude.
     */
    static final double MAX_RANGE = 15 * 60;
    /** Around a part's stretch, the lines searched for its film moment. */
    static final double MOMENT_MARGIN = 90;
    /** A film moment is a line or two: anything outside this is a wrong answer. */
    static final double MIN_MOMENT = 1.2;
    static final double MAX_MOMENT = 9;

    private final LlmRouter llm;

    public FilmMap(LlmRouter llm) {
        this.llm = llm;
    }

    /** The parts of the video the film can show: meeting the main person, the story scenes and the ending. */
    public static List<Outline.Beat> storyParts(Outline outline) {
        return outline.beats().stream().filter(beat -> beat.beat() != null && !Outline.QUESTION.equals(beat.beat())
                && !Outline.ANSWER.equals(beat.beat())).toList();
    }

    public Map<String, List<Range>> place(StageContext context, String film, Outline outline, List<Line> lines,
                                          double filmSeconds) {
        StringBuilder parts = new StringBuilder();
        for (Outline.Beat beat : storyParts(outline)) {
            parts.append(beat.beat()).append(": ").append(beat.summary() == null ? "" : beat.summary().strip());
            if (beat.moment() != null && !beat.moment().isBlank()) {
                parts.append(" (").append(beat.moment().strip()).append(')');
            }
            parts.append('\n');
        }
        Places answer = llm.json(context, Stage.OUTLINE, "film_map", Map.of("film", film, "parts", parts.toString(),
                "length", String.valueOf(Math.round(filmSeconds)), "lines", FilmLines.timeline(lines, 0,
                        Double.MAX_VALUE)), Places.class);
        return clean(answer.byPart(), filmSeconds);
    }

    /** Inside the film, at most {@link #MAX_RANGE} each (an answer that spans an act is cut to its start). */
    static Map<String, List<Range>> clean(Map<String, List<Range>> places, double filmSeconds) {
        Map<String, List<Range>> out = new LinkedHashMap<>();
        places.forEach((part, ranges) -> {
            List<Range> kept = new ArrayList<>();
            for (Range r : ranges) {
                double start = Math.max(0, r.start());
                double end = Math.min(filmSeconds > 0 ? filmSeconds : r.end(), r.end());
                if (end - start >= 2) {
                    kept.add(new Range(start, Math.min(end, start + MAX_RANGE)));
                }
            }
            out.put(part, kept);
        });
        return out;
    }

    /**
     * Where this film moment is said, to the second: from the lines of {@code around} (or all of them). Empty when the
     * lines do not hold it, or the answer is not a moment of the expected length.
     */
    public Optional<Range> moment(StageContext context, String film, String moment, String narration,
                                  List<Line> lines, List<Range> around, double seconds) {
        StringBuilder heard = new StringBuilder();
        if (around.isEmpty()) {
            heard.append(FilmLines.timeline(lines, 0, Double.MAX_VALUE));
        } else {
            for (Range range : around) {
                heard.append(FilmLines.timeline(lines, range.start() - MOMENT_MARGIN, range.end() + MOMENT_MARGIN));
            }
        }
        Found found = llm.json(context, Stage.NARRATE, "film_moment", Map.of("film", film, "moment", moment,
                "narration", narration == null ? "" : narration, "seconds", String.valueOf(Math.round(seconds)),
                "lines", heard.toString()), Found.class);
        return checked(found, lines);
    }

    /** A moment the lines really hold: it starts at a line and lasts a line or two. */
    static Optional<Range> checked(Found found, List<Line> lines) {
        if (found == null || found.start() == null || found.end() == null) {
            return Optional.empty();
        }
        double start = found.start();
        double end = found.end();
        boolean said = lines.stream().anyMatch(l -> l.start() <= end && l.end() >= start);
        if (!said || end - start < MIN_MOMENT - 0.5 || end - start > MAX_MOMENT) {
            return Optional.empty();
        }
        return Optional.of(new Range(start, end));
    }
}
