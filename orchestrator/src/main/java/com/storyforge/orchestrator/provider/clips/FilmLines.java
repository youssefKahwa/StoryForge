package com.storyforge.orchestrator.provider.clips;

import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.media.FfmpegService;
import com.storyforge.orchestrator.provider.media.MediaSvcClient;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * What is said in a video and when: the film's subtitles (a file next to it, or inside it), else the video listened to
 * once with local Whisper. Kept in {@code library/film-lines}, so a film is read only once.
 */
@Component
public class FilmLines {

    /** One spoken line, in seconds of the video. */
    public record Line(double start, double end, String text) {
    }

    private static final Logger log = LoggerFactory.getLogger(FilmLines.class);
    private static final Pattern TIME = Pattern.compile(
            "(\\d+):(\\d\\d):(\\d\\d)[,.](\\d{1,3})\\s*-->\\s*(\\d+):(\\d\\d):(\\d\\d)[,.](\\d{1,3})");
    private static final Pattern SHORT_TIME = Pattern.compile(
            "(\\d\\d):(\\d\\d)[.](\\d{3})\\s*-->\\s*(\\d\\d):(\\d\\d)[.](\\d{3})");
    private static final Pattern SUBTITLE_FILE = Pattern.compile("(?i).+\\.(srt|vtt)");
    /** Fewer lines than one per this many seconds of a film: the subtitles are only signs or songs. */
    private static final double SECONDS_PER_LINE = 120;

    private final FfmpegService ffmpeg;
    private final MediaSvcClient media;
    private final JsonMapper json;
    private final Path store;

    public FilmLines(FfmpegService ffmpeg, MediaSvcClient media, JsonMapper json, StoryForgeProperties properties) {
        this.ffmpeg = ffmpeg;
        this.media = media;
        this.json = json;
        this.store = Path.of(properties.dataDir()).toAbsolutePath().resolve("library").resolve("film-lines");
    }

    /** The lines of a whole film; {@code film} is true for a full film (a short clip has few lines, that is fine). */
    public List<Line> of(Path video, boolean film) {
        try {
            Files.createDirectories(store);
            Path kept = store.resolve(FilmClipFinder.slug(video.getFileName().toString()) + "_"
                    + Files.size(video) + ".json");
            if (Files.isRegularFile(kept)) {
                return json.readValue(kept.toFile(), new TypeReference<List<Line>>() { });
            }
            double seconds = film ? ffmpeg.probe(video).durationSec() : 0;
            List<Line> lines = sidecar(video).filter(l -> enough(l, seconds))
                    .or(() -> inside(video).filter(l -> enough(l, seconds)))
                    .orElseGet(() -> {
                        log.info("{}: no subtitles, listening to it once (this takes a while for a whole film)",
                                video.getFileName());
                        return media.listen(video);
                    });
            json.writerWithDefaultPrettyPrinter().writeValue(kept.toFile(), lines);
            log.info("{}: {} spoken lines", video.getFileName(), lines.size());
            return lines;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Real dialogue subtitles, not only the signs and songs of a film {@code seconds} long, and not a poor automatic
     * transcript ("The. Number.", "The the way."): people's lines are mostly three words or more.
     */
    static boolean enough(List<Line> lines, double seconds) {
        if (lines.size() < Math.max(1, seconds / SECONDS_PER_LINE)) {
            return false;
        }
        if (lines.size() < 20) {
            return true;
        }
        long full = lines.stream().filter(l -> l.text().split("\\s+").length >= 3).count();
        return full >= lines.size() / 2.0;
    }

    /** A subtitle file next to the video with the same name ("Film.mkv" and "Film.srt" or "Film.en.srt"). */
    private Optional<List<Line>> sidecar(Path video) {
        String base = video.getFileName().toString().replaceFirst("\\.[^.]+$", "").toLowerCase(Locale.ROOT);
        try (Stream<Path> files = Files.list(video.getParent())) {
            return files.filter(f -> SUBTITLE_FILE.matcher(f.getFileName().toString()).matches())
                    .filter(f -> f.getFileName().toString().toLowerCase(Locale.ROOT).startsWith(base))
                    .sorted((a, b) -> Boolean.compare(english(b), english(a)))
                    .map(f -> parse(read(f)))
                    .filter(lines -> !lines.isEmpty())
                    .findFirst();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private static boolean english(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).matches(".*[._-](en|eng|english)[._-].*");
    }

    /** The first text subtitle track inside the video; picture subtitles (Blu-ray) cannot be read and are skipped. */
    private Optional<List<Line>> inside(Path video) {
        Path out = store.resolve("extract_" + System.nanoTime() + ".srt");
        try {
            ffmpeg.ffmpeg(List.of("-y", "-loglevel", "error", "-i", video.toString(), "-map", "0:s:0", "-c:s", "srt",
                    "-f", "srt", out.toString()));
            List<Line> lines = Files.isRegularFile(out) ? parse(read(out)) : List.of();
            return lines.isEmpty() ? Optional.empty() : Optional.of(lines);
        } catch (RuntimeException e) {
            log.debug("{}: no readable subtitles inside: {}", video.getFileName(), e.getMessage());
            return Optional.empty();
        } finally {
            try {
                Files.deleteIfExists(out);
            } catch (IOException e) {
                log.debug("Could not delete {}", out);
            }
        }
    }

    private static String read(Path file) {
        try {
            byte[] bytes = Files.readAllBytes(file);
            String text = new String(bytes, StandardCharsets.UTF_8);
            // Older subtitle files are often Windows-1252, which is not valid UTF-8.
            return text.contains("\uFFFD") ? new String(bytes, java.nio.charset.Charset.forName("windows-1252")) : text;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** SRT or WebVTT text as lines: styling, speaker tags and sound descriptions ("[door slams]") left out. */
    static List<Line> parse(String text) {
        List<Line> lines = new ArrayList<>();
        String[] blocks = text.replace("\uFEFF", "").replace("\r", "").split("\n\\s*\n");
        for (String block : blocks) {
            String[] rows = block.strip().split("\n");
            for (int i = 0; i < rows.length; i++) {
                double[] time = time(rows[i]);
                if (time == null) {
                    continue;
                }
                StringBuilder said = new StringBuilder();
                for (int k = i + 1; k < rows.length; k++) {
                    said.append(' ').append(rows[k]);
                }
                String clean = said.toString().replaceAll("<[^>]*>|\\{[^}]*}", "")
                        .replaceAll("\\[[^]]*]|\\([A-Z][A-Z ]+\\)|♪[^♪]*♪?", "").replaceAll("^[\\s-]+", "")
                        .replaceAll("\\s+", " ").strip();
                if (!clean.isEmpty() && time[1] > time[0]) {
                    lines.add(new Line(round(time[0]), round(time[1]), clean));
                }
                break;
            }
        }
        lines.sort((a, b) -> Double.compare(a.start(), b.start()));
        return lines;
    }

    private static double[] time(String row) {
        Matcher m = TIME.matcher(row);
        if (m.find()) {
            return new double[] {seconds(m.group(1), m.group(2), m.group(3), m.group(4)),
                    seconds(m.group(5), m.group(6), m.group(7), m.group(8))};
        }
        Matcher s = SHORT_TIME.matcher(row);
        if (s.find()) {
            return new double[] {seconds("0", s.group(1), s.group(2), s.group(3)),
                    seconds("0", s.group(4), s.group(5), s.group(6))};
        }
        return null;
    }

    private static double seconds(String h, String m, String s, String ms) {
        return Integer.parseInt(h) * 3600 + Integer.parseInt(m) * 60 + Integer.parseInt(s)
                + Integer.parseInt((ms + "00").substring(0, 3)) / 1000.0;
    }

    /** The lines as "[seconds] text", one per row, for a model to place moments in. */
    public static String timeline(List<Line> lines, double from, double to) {
        StringBuilder out = new StringBuilder();
        for (Line line : lines) {
            if (line.end() >= from && line.start() <= to) {
                out.append('[').append(Math.round(line.start() * 10) / 10.0).append("-")
                        .append(Math.round(line.end() * 10) / 10.0).append("] ").append(line.text()).append('\n');
            }
        }
        return out.isEmpty() ? "(nothing is said here)" : out.toString();
    }

    private static double round(double seconds) {
        return Math.round(seconds * 1000) / 1000.0;
    }
}
