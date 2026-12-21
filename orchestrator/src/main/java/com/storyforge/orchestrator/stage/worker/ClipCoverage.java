package com.storyforge.orchestrator.stage.worker;

import com.storyforge.orchestrator.media.FfmpegService;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.provider.clips.FilmClipFinder;
import com.storyforge.orchestrator.provider.clips.FilmFiles;
import com.storyforge.orchestrator.provider.clips.FilmLines;
import com.storyforge.orchestrator.provider.clips.FilmMap;
import com.storyforge.orchestrator.provider.llm.LlmRouter;
import com.storyforge.orchestrator.settings.PreferencesService;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageBlockedException;
import com.storyforge.orchestrator.stage.StageContext;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Right after the outline, before any voice or picture: can the film be shown? With the owner's copy, its lines say
 * where every part is (the film map). Without it, the footage found online is gathered and each part is matched to it.
 * When fewer than half of the parts can show the film, the video stops and says which parts are missing: the owner adds
 * the film, or goes on with drawings.
 */
@Component
public class ClipCoverage {

    /** What can show each part, in the outline folder. */
    public static final String FILE = "coverage.json";
    /** The owner's answer "Go on with drawings", in the run's folder. */
    public static final String DRAWINGS_OK = "go_on_with_drawings.json";
    /** Fewer parts than this share with footage: stop and ask. */
    static final double ENOUGH = 0.5;

    public record Part(String part, String what, boolean covered) {
    }

    /** {@code source}: "your copy of the film", "clips found online" or "none". */
    public record Report(String film, String source, List<Part> parts, double share, String refused) {

        public List<Part> missing() {
            return parts.stream().filter(p -> !p.covered()).toList();
        }
    }

    public record Covered(String part, List<Integer> moments) {
    }

    public record Coverage(List<Covered> parts) {
    }

    private static final Logger log = LoggerFactory.getLogger(ClipCoverage.class);

    private final FilmFiles filmFiles;
    private final FilmLines filmLines;
    private final FilmMap filmMap;
    private final FilmClipFinder clipFinder;
    private final PreferencesService preferences;
    private final FfmpegService ffmpeg;
    private final LlmRouter llm;

    public ClipCoverage(FilmFiles filmFiles, FilmLines filmLines, FilmMap filmMap, FilmClipFinder clipFinder,
                        PreferencesService preferences, FfmpegService ffmpeg, LlmRouter llm) {
        this.filmFiles = filmFiles;
        this.filmLines = filmLines;
        this.filmMap = filmMap;
        this.clipFinder = clipFinder;
        this.preferences = preferences;
        this.ffmpeg = ffmpeg;
        this.llm = llm;
    }

    public void check(StageContext context, Outline outline, String film) {
        if (!outline.asksAQuestion() || !clipFinder.enabled() || !preferences.get().fairUseClipsEnabled()) {
            return;
        }
        List<Outline.Beat> parts = FilmMap.storyParts(outline);
        if (parts.isEmpty()) {
            return;
        }
        List<FilmFiles.Found> found = filmFiles.find(film);
        String refused = FilmFiles.refusals(found);
        Optional<Path> own = found.stream().filter(FilmFiles.Found::safe).map(FilmFiles.Found::file).findFirst();
        Set<String> covered = new LinkedHashSet<>();
        String source = "none";
        if (own.isPresent()) {
            source = "your copy of the film";
            covered.addAll(mapped(context, outline, film, own.get()));
        }
        if (covered.size() < parts.size() * ENOUGH) {
            Set<String> online = online(context, parts, film);
            if (!online.isEmpty() && own.isEmpty()) {
                source = "clips found online";
            }
            covered.addAll(online);
        }
        Report report = report(film, source, parts, covered, refused);
        context.files().write(Stage.OUTLINE, FILE, report);
        log.info("Run {}: the film can show {} of {} parts ({}){}", context.run().id(), covered.size(), parts.size(),
                source, refused.isEmpty() ? "" : "; " + refused);
        if (stops(report, own.isPresent(), context.files().readRoot(DRAWINGS_OK, Map.class).isPresent())) {
            throw new StageBlockedException(message(report, filmFiles.folder()));
        }
    }

    /** The parts the owner's film shows, by its lines; the map is kept for the catalogue and the film moments. */
    private Set<String> mapped(StageContext context, Outline outline, String film, Path file) {
        try {
            var lines = filmLines.of(file, true);
            Map<String, List<FilmMap.Range>> map = filmMap.place(context, film, outline, lines,
                    ffmpeg.probe(file).durationSec());
            context.files().write(Stage.OUTLINE, FilmClipFinder.FILM_MAP, map);
            Set<String> shown = new LinkedHashSet<>();
            map.forEach((part, ranges) -> {
                if (!ranges.isEmpty()) {
                    shown.add(part);
                }
            });
            return shown;
        } catch (RuntimeException e) {
            log.warn("Run {}: the film's lines could not be read, its pictures are still used: {}", context.run().id(),
                    e.getMessage());
            return Set.of();
        }
    }

    /** The parts the footage gathered online (and the owner's copy, sampled) can show. */
    private Set<String> online(StageContext context, List<Outline.Beat> parts, String film) {
        String about = String.join("\n", parts.stream().map(ClipCoverage::line).toList());
        List<String> footage = clipFinder.described(context, about);
        if (footage.isEmpty()) {
            return Set.of();
        }
        Coverage answer = llm.json(context, Stage.OUTLINE, "clip_coverage", Map.of("film", film, "parts", about,
                "footage", String.join("\n", footage)), Coverage.class);
        Set<String> ids = new LinkedHashSet<>(parts.stream().map(Outline.Beat::beat).toList());
        Set<String> shown = new LinkedHashSet<>();
        for (Covered part : answer.parts() == null ? List.<Covered>of() : answer.parts()) {
            if (part != null && ids.contains(part.part()) && part.moments() != null && !part.moments().isEmpty()) {
                shown.add(part.part());
            }
        }
        return shown;
    }

    private static String line(Outline.Beat beat) {
        return beat.beat() + ": " + (beat.summary() == null ? "" : beat.summary().strip());
    }

    static Report report(String film, String source, List<Outline.Beat> parts, Set<String> covered, String refused) {
        List<Part> out = new ArrayList<>();
        for (Outline.Beat beat : parts) {
            out.add(new Part(beat.beat(), short_(beat.summary()), covered.contains(beat.beat())));
        }
        double share = parts.isEmpty() ? 1 : out.stream().filter(Part::covered).count() / (double) parts.size();
        return new Report(film, source, out, Math.round(share * 100) / 100.0, refused);
    }

    /** With the owner's copy the film is there whatever the map says; otherwise too few parts stop the video. */
    static boolean stops(Report report, boolean ownFilm, boolean drawingsOk) {
        return !ownFilm && !drawingsOk && report.share() < ENOUGH;
    }

    static String message(Report report, Path folder) {
        List<String> missing = report.missing().stream()
                .map(p -> name(p.part()) + (p.what().isEmpty() ? "" : " (" + p.what() + ")")).toList();
        long shown = report.parts().size() - missing.size();
        return "Few film clips: only " + shown + " of " + report.parts().size() + " parts of the story can show the "
                + "film. Missing: " + String.join("; ", missing) + ". Put the film in " + folder
                + " and press Resume, or press Go on with drawings."
                + (report.refused().isEmpty() ? "" : " " + report.refused());
    }

    /** "scene_3" as the owner reads it. */
    static String name(String part) {
        if (part.startsWith(Outline.STORY)) {
            return "scene " + part.substring(Outline.STORY.length());
        }
        return switch (part) {
            case "meet" -> "meeting the main person";
            case Outline.ENDING -> "the ending";
            default -> part;
        };
    }

    private static String short_(String summary) {
        if (summary == null) {
            return "";
        }
        String first = summary.strip().split("(?<=[.!?])\\s+")[0];
        return first.length() > 90 ? first.substring(0, 87).strip() + "..." : first;
    }
}
