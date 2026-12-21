package com.storyforge.orchestrator.stage.worker;

import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.media.FfmpegService;
import com.storyforge.orchestrator.media.VideoGuard;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.model.ShotList.Shot;
import com.storyforge.orchestrator.provider.clips.FilmClipFinder;
import com.storyforge.orchestrator.provider.clips.FilmFiles;
import com.storyforge.orchestrator.provider.clips.FilmLines;
import com.storyforge.orchestrator.provider.clips.FilmMap;
import com.storyforge.orchestrator.provider.clips.FilmMap.Range;
import com.storyforge.orchestrator.provider.media.MediaSvcClient;
import com.storyforge.orchestrator.settings.PreferencesService;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

/**
 * The moments where the narrator stops and the film is heard ({@code @film}), found before anything is recorded: in
 * the owner's copy by its lines, else in an official scene clip (never a trailer: music runs over its lines). Each is
 * cut with its own sound, as long as its lines really are. A moment without clean sound is dropped and the narrator
 * goes on, so the video never holds a silence with nothing in it.
 */
@Component
public class FilmMoments {

    /** The moments found, in the narrate folder. */
    public static final String FILE = "film_moments.json";
    /**
     * The film moments as the script wrote them, scene id -> moment, before any was dropped or timed. A re-run (after
     * the owner added the film) starts from these; everything else of the scenes, a changed word included, stays.
     */
    static final String WRITTEN = "film_written.json";
    /** A breath before the first word and the end of the last one. */
    static final double LEAD = 0.15;
    static final double TAIL = 0.35;
    /** Quieter than this, the clip has no real sound (a silent copy, or only room noise). */
    static final double SILENT_LUFS = -45;
    private static final Pattern NOT_THE_FILM = Pattern.compile(
            "(?i)trailer|teaser|tv spot|\\bspot\\b|featurette|review|reaction|explained|recap|interview|behind the scenes");

    /** {@code video}: the moment's picture and sound; {@code audio}: its sound for the mix. */
    public record Moment(String scene, String what, String video, String audio, double seconds, String source,
                         String url, double from) {
    }

    private static final Logger log = LoggerFactory.getLogger(FilmMoments.class);

    private final FilmFiles filmFiles;
    private final FilmLines filmLines;
    private final FilmMap filmMap;
    private final MediaSvcClient media;
    private final FfmpegService ffmpeg;
    private final VideoGuard guard;
    private final PreferencesService preferences;
    private final Path library;
    private final boolean clipsEnabled;

    public FilmMoments(FilmFiles filmFiles, FilmLines filmLines, FilmMap filmMap, MediaSvcClient media,
                       FfmpegService ffmpeg, VideoGuard guard, PreferencesService preferences,
                       StoryForgeProperties properties, @Value("${storyforge.clips.enabled:false}") boolean clipsEnabled) {
        this.filmFiles = filmFiles;
        this.filmLines = filmLines;
        this.filmMap = filmMap;
        this.media = media;
        this.ffmpeg = ffmpeg;
        this.guard = guard;
        this.preferences = preferences;
        this.library = Path.of(properties.dataDir()).toAbsolutePath().resolve("library").resolve("trailers");
        this.clipsEnabled = clipsEnabled;
    }

    /**
     * The scenes as they will be recorded: each film moment timed to its real length, or dropped. Writes the moments
     * and the final scenes; the scenes as written are kept, so a re-run (after the owner added the film) starts over.
     */
    public List<Scene> resolve(StageContext context, String film) {
        var files = context.files();
        List<Scene> current = files.read(Stage.CRITIQUE, "scenes.json", new TypeReference<List<Scene>>() { });
        Map<String, Scene.FilmMoment> asWritten;
        if (files.exists(Stage.CRITIQUE, WRITTEN)) {
            asWritten = files.read(Stage.CRITIQUE, WRITTEN, new TypeReference<Map<String, Scene.FilmMoment>>() { });
        } else {
            asWritten = new java.util.LinkedHashMap<>();
            current.stream().filter(s -> s.film() != null).forEach(s -> asWritten.put(s.id(), s.film()));
            files.write(Stage.CRITIQUE, WRITTEN, asWritten);
        }
        List<Scene> written = written(current, asWritten);
        if (written.stream().noneMatch(scene -> scene.film() != null)) {
            files.write(Stage.NARRATE, FILE, List.of());
            return written;
        }
        Optional<Path> own = filmFiles.film(film);
        List<FilmLines.Line> ownLines = List.of();
        if (own.isPresent()) {
            try {
                ownLines = filmLines.of(own.get(), true);
            } catch (RuntimeException e) {
                log.warn("Run {}: the lines of {} could not be read: {}", context.run().id(), own.get().getFileName(),
                        e.getMessage());
            }
        }
        Map<String, List<Range>> map = files.exists(Stage.OUTLINE, FilmClipFinder.FILM_MAP)
                ? files.read(Stage.OUTLINE, FilmClipFinder.FILM_MAP, new TypeReference<Map<String, List<Range>>>() { })
                : Map.of();
        List<Scene> scenes = new ArrayList<>();
        List<Moment> moments = new ArrayList<>();
        for (Scene scene : written) {
            if (scene.film() == null) {
                scenes.add(scene);
                continue;
            }
            Optional<Moment> moment = Optional.empty();
            if (own.isPresent() && !ownLines.isEmpty()) {
                moment = cut(context, scene, own.get(), "your copy of " + film, "", filmMap.moment(context, film,
                        scene.film().what(), tail(scene), ownLines, map.getOrDefault(scene.beat(), List.of()),
                        scene.film().seconds()));
            }
            if (moment.isEmpty() && clipsEnabled && preferences.get().fairUseClipsEnabled()) {
                moment = fromSceneClips(context, scene, film);
            }
            if (moment.isPresent()) {
                moments.add(moment.get());
                scenes.add(with(scene, new Scene.FilmMoment(scene.film().what(), moment.get().seconds())));
                log.info("Run {} scene {}: the film is heard for {} s ({})", context.run().id(), scene.id(),
                        moment.get().seconds(), moment.get().source());
            } else {
                scenes.add(with(scene, null));
                log.info("Run {} scene {}: no clean sound for \"{}\", the narrator goes on", context.run().id(),
                        scene.id(), scene.film().what());
            }
        }
        files.write(Stage.NARRATE, FILE, moments);
        files.write(Stage.CRITIQUE, "scenes.json", scenes);
        return scenes;
    }

    /** The scenes now, each with its film moment as the script wrote it (a scene added later keeps its own). */
    static List<Scene> written(List<Scene> current, Map<String, Scene.FilmMoment> asWritten) {
        return current.stream().map(s -> asWritten.containsKey(s.id()) ? with(s, asWritten.get(s.id())) : s).toList();
    }

    /** Official scene uploads with their sound, never trailers; each listened to and searched for the moment. */
    private Optional<Moment> fromSceneClips(StageContext context, Scene scene, String film) {
        String work = film.replaceAll("\\s*\\(\\d{4}\\)\\s*$", "").strip();
        Path dir = library.resolve(FilmClipFinder.slug(work)).resolve("with-sound");
        String query = work + " " + keywords(scene.film().what()) + " scene";
        List<MediaSvcClient.Trailer> clips;
        try {
            clips = media.footage(query, work, dir, 3, List.of(), true);
        } catch (RuntimeException e) {
            log.warn("Run {} scene {}: no scene clips with sound: {}", context.run().id(), scene.id(), e.getMessage());
            return Optional.empty();
        }
        for (MediaSvcClient.Trailer clip : clips) {
            if (NOT_THE_FILM.matcher(clip.title()).find() || !Files.isRegularFile(clip.file())
                    || !guard.safe(clip.file())) {
                continue;
            }
            try {
                List<FilmLines.Line> lines = filmLines.of(clip.file(), false);
                Optional<Moment> moment = cut(context, scene, clip.file(), "\"" + clip.title() + "\" (" + clip.channel()
                        + ")", clip.url(), filmMap.moment(context, film, scene.film().what(), tail(scene), lines,
                        List.of(), scene.film().seconds()));
                if (moment.isPresent()) {
                    return moment;
                }
            } catch (RuntimeException e) {
                log.warn("Run {} scene {}: {} could not be used: {}", context.run().id(), scene.id(), clip.title(),
                        e.getMessage());
            }
        }
        return Optional.empty();
    }

    /** The moment cut from {@code video} with its sound, at broadcast loudness; empty when it has no real sound. */
    private Optional<Moment> cut(StageContext context, Scene scene, Path video, String source, String url,
                                 Optional<Range> found) {
        if (found.isEmpty()) {
            return Optional.empty();
        }
        double from = Math.max(0, found.get().start() - LEAD);
        double seconds = Math.round((found.get().end() + TAIL - from) * 100) / 100.0;
        Path out = context.files().path(Stage.NARRATE, "film_" + scene.id() + ".mp4");
        Path audio = context.files().path(Stage.NARRATE, "film_" + scene.id() + ".wav");
        String fade = String.format(Locale.ROOT, "afade=t=in:d=0.06,afade=t=out:st=%.3f:d=0.2,", seconds - 0.2);
        ffmpeg.ffmpeg(List.of("-y", "-loglevel", "error", "-ss", fmt(from), "-t", fmt(seconds), "-i", video.toString(),
                "-map", "0:v:0", "-map", "0:a:0", "-c:v", "libx264", "-preset", "veryfast", "-crf", "18", "-pix_fmt",
                "yuv420p", "-af", fade + "loudnorm=I=-16:TP=-2:LRA=11", "-c:a", "aac", "-ar", "48000", "-ac", "2",
                "-map_metadata", "-1", out.toString()));
        ffmpeg.ffmpeg(List.of("-y", "-loglevel", "error", "-i", out.toString(), "-vn", "-ar", "48000", "-ac", "2",
                "-c:a", "pcm_s16le", audio.toString()));
        if (ffmpeg.measureLoudness(audio).integratedLufs() < SILENT_LUFS) {
            log.info("Run {} scene {}: the moment in {} is silent", context.run().id(), scene.id(), source);
            return Optional.empty();
        }
        return Optional.of(new Moment(scene.id(), scene.film().what(), context.files().relative(out),
                context.files().relative(audio), seconds, source, url, Math.round(from * 100) / 100.0));
    }

    /** The shot that shows a scene's film moment: the scene's last one, as long as the moment (see ShotPlanner). */
    public static Optional<Shot> shotOf(ShotList shots, Moment moment) {
        List<Shot> scene = shots.shots().stream().filter(s -> moment.scene().equals(s.sceneId())).toList();
        if (scene.isEmpty()) {
            return Optional.empty();
        }
        Shot last = scene.get(scene.size() - 1);
        return Math.abs(last.duration() - moment.seconds()) < 0.6 ? Optional.of(last) : Optional.empty();
    }

    /** The words of a moment worth searching for: "Truman at the exit door, smiling" -> "Truman exit door smiling". */
    static String keywords(String what) {
        String quote = what.replaceAll("(?s).*?\"([^\"]{4,60})\".*", "$1");
        if (!quote.equals(what)) {
            return quote;
        }
        return String.join(" ", List.of(what.split("[^\\p{L}\\p{N}']+")).stream()
                .filter(w -> w.length() > 3).limit(6).toList());
    }

    /** What the narrator says just before the moment, for finding it. */
    private static String tail(Scene scene) {
        String text = scene.narration() == null ? "" : scene.narration().strip();
        return text.length() > 500 ? text.substring(text.length() - 500) : text;
    }

    private static Scene with(Scene s, Scene.FilmMoment film) {
        return new Scene(s.id(), s.index(), s.beat(), s.durationTargetSec(), s.voice(), s.tone(), s.pace(),
                s.emotion(), s.speed(), s.silenceBeforeMs(), s.silenceAfterMs(), s.segments(), s.narration(), s.visual(),
                s.sfx(), s.music(), s.onscreen(), s.claims(), s.warnings(), film);
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }
}
