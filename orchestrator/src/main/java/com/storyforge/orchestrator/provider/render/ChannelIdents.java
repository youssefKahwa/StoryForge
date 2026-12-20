package com.storyforge.orchestrator.provider.render;

import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.host.SubscribeNudge;
import com.storyforge.orchestrator.media.FfmpegService;
import com.storyforge.orchestrator.media.MediaException;
import com.storyforge.orchestrator.sound.MusicLibrary;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * The channel's eye (it opens in the dark after the opening question, looks, and its pupil closes the picture; silent)
 * and the end screen (the quiet logo, with room for YouTube's end links). Each is drawn once by Remotion
 * (ChannelIdent.jsx) and kept in the library. {@link #wrap} puts them around a rendered video.
 */
@Component
@ConditionalOnProperty(prefix = "storyforge.providers", name = "render", havingValue = "remotion")
public class ChannelIdents {

    /** In assemble: where the intro went and how long both are, to shift captions and chapters. */
    public static final String TIMELINE = "ident.json";

    public record Timeline(double introAt, double introSeconds, double outroSeconds) {
        /** A time of the content video in the final video. */
        public double shift(double seconds) {
            return seconds >= introAt ? seconds + introSeconds : seconds;
        }
    }

    /** Bump when the animations change, so the cached files are made again. */
    static final String VERSION = "v7";
    private static final int FPS = 30;
    private static final int EYE_FRAMES = 72;
    /** YouTube's end links need 5 to 20 seconds. */
    private static final int END_FRAMES = 300;
    /** The end screen's music, far under the video's own loudness. */
    private static final double BED_DB = -20;
    private static final Logger log = LoggerFactory.getLogger(ChannelIdents.class);

    private final RemotionRenderer renderer;
    private final MusicLibrary music;
    private final FfmpegService ffmpeg;
    private final JsonMapper json;
    private final SubscribeNudge subscribe;
    private final Path cache;
    private final boolean enabled;

    public ChannelIdents(RemotionRenderer renderer, MusicLibrary music, FfmpegService ffmpeg, JsonMapper json,
                         SubscribeNudge subscribe, StoryForgeProperties properties,
                         @Value("${storyforge.idents.enabled:true}") boolean enabled) {
        this.renderer = renderer;
        this.music = music;
        this.ffmpeg = ffmpeg;
        this.json = json;
        this.subscribe = subscribe;
        this.cache = Path.of(properties.dataDir()).toAbsolutePath().resolve("library").resolve("ident");
        this.enabled = enabled;
    }

    /** On, and the channel logo is there. */
    public boolean available() {
        return enabled && Files.isRegularFile(subscribe.logo());
    }

    /**
     * The final video: content [0, introAt), the intro, the rest of the content, the outro. introAt 0 puts the
     * intro first. Each part is encoded on its own with the same settings (MPEG-TS, no B-frames), the hook and the
     * rest at the same time, then they are joined by stream copy (seconds). One FFmpeg concat filter over all the
     * parts stalled: it reads every input at once and jams when one queue fills.
     */
    public Timeline wrap(Path content, Path output, double introAt) {
        Path intro = part(build("intro"));
        Path outro = part(build("outro"));
        double at = wholeFrame(introAt);
        Path work = output.resolveSibling("ident-parts");
        try {
            Files.createDirectories(work);
            Path hook = work.resolve("hook.ts");
            Path rest = work.resolve("rest.ts");
            java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                var restJob = pool.submit(() -> encode(at > 0 ? List.of("-ss", f("%.6f", at), "-i", content.toString())
                        : List.of("-i", content.toString()), rest));
                if (at > 0) {
                    // -t after the input: as an input option FFmpeg let the audio run past it on this file.
                    pool.submit(() -> encode(List.of("-i", content.toString(), "-t", f("%.6f", at)), hook)).get();
                }
                restJob.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new MediaException("Interrupted while adding the intro and outro", e);
            } catch (java.util.concurrent.ExecutionException e) {
                throw e.getCause() instanceof RuntimeException runtime ? runtime
                        : new MediaException("Encoding a part failed: " + e.getCause(), e.getCause());
            } finally {
                pool.shutdownNow();
            }
            List<Path> order = new ArrayList<>();
            if (at > 0) {
                order.add(hook);
            }
            order.addAll(List.of(intro, rest, outro));
            Path list = work.resolve("parts.txt");
            Files.writeString(list, String.join("\n", order.stream()
                    .map(p -> "file '" + p.toAbsolutePath().toString().replace("\\", "/") + "'").toList()),
                    StandardCharsets.UTF_8);
            ffmpeg.ffmpeg(List.of("-y", "-loglevel", "error", "-f", "concat", "-safe", "0", "-i", list.toString(),
                    "-c", "copy", "-bsf:a", "aac_adtstoasc", "-movflags", "+faststart", output.toString()));
            if (!Files.isRegularFile(output)) {
                throw new MediaException("Adding the intro and outro wrote no video");
            }
            return new Timeline(round(at), round(ffmpeg.probe(intro).durationSec()),
                    round(ffmpeg.probe(outro).durationSec()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            deleteQuietly(work);
        }
    }

    /**
     * The cut for the intro, on a frame of the content. Between two frames, the rest starts late by up to a frame, which
     * is a small stop in the picture (run 265). Rounded down, so the frame itself is never skipped.
     */
    static double wholeFrame(double introAt) {
        return introAt > 0.05 ? Math.floor(Math.round(introAt * FPS) * 1_000_000.0 / FPS) / 1_000_000 : 0;
    }

    /** A cached intro/outro as a join-ready part (same encoding as the content parts), made once. */
    private synchronized Path part(Path clip) {
        Path ts = clip.resolveSibling(clip.getFileName().toString().replaceAll("\\.mp4$", "") + ".ts");
        if (!Files.isRegularFile(ts)) {
            Path tmp = clip.resolveSibling(ts.getFileName() + ".part");
            encode(List.of("-i", clip.toString()), tmp);
            try {
                Files.move(tmp, ts, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return ts;
    }

    /** One part: 1080p30 (CFR) yuv420p H.264 without B-frames, AAC 48 kHz stereo, MPEG-TS (joins cleanly by copy). */
    private void encode(List<String> input, Path out) {
        List<String> args = new ArrayList<>(List.of("-y", "-loglevel", "error"));
        args.addAll(input);
        // No video filter: the rendered video and the intro/outro already are 1080p, 30 fps, yuv420p. A filter here
        // (fps=30, or setpts after a seek) lost frames: one every few seconds, or the last 1.4 s of a cut.
        // The oversampled limiter: this is the second AAC encode of the soundtrack, and its overs added up to +2.2
        // dBTP on run 166 (YouTube's limit is -1).
        args.addAll(List.of("-pix_fmt", "yuv420p",
                "-af", "aformat=channel_layouts=stereo," + com.storyforge.orchestrator.media.FfmpegService
                        .truePeakLimiter(com.storyforge.orchestrator.media.FfmpegService.SAFE_CEILING_DB),
                "-c:v", "libx264", "-preset", "veryfast",
                "-crf", "19", "-bf", "0", "-c:a", "aac", "-b:a", "192k", "-ar", "48000", "-ac", "2", "-f", "mpegts",
                out.toString()));
        ffmpeg.ffmpeg(args);
        if (!Files.isRegularFile(out)) {
            throw new MediaException("FFmpeg wrote no " + out.getFileName());
        }
    }

    /** The eye or the end screen, made once and cached. */
    synchronized Path build(String kind) {
        boolean eye = kind.equals("intro");
        String key = kind + "-" + VERSION;
        Path out = cache.resolve(key + ".mp4");
        if (Files.isRegularFile(out)) {
            return out;
        }
        long started = System.currentTimeMillis();
        Path work = cache.resolve("work-" + key);
        try {
            Files.createDirectories(work);
            Files.copy(subscribe.logo(), work.resolve("logo.jpg"), StandardCopyOption.REPLACE_EXISTING);
            Path props = work.resolve("props.json");
            Files.writeString(props, json.writeValueAsString(Map.of("kind", kind, "durationInFrames",
                    eye ? EYE_FRAMES : END_FRAMES)), StandardCharsets.UTF_8);
            Path silent = work.resolve("video.mp4");
            renderer.renderIdent(props, work, silent);
            Path part = cache.resolve(key + ".part.mp4");
            sound(silent, eye ? null : music.scan().getOrDefault("calm", List.of()).stream().findFirst()
                    .map(MusicLibrary.Track::file).orElse(null), part);
            Files.move(part, out, StandardCopyOption.REPLACE_EXISTING);
            log.info("Channel {} made in {} s", kind, (System.currentTimeMillis() - started) / 1000);
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            deleteQuietly(work);
        }
    }

    /** Silence, or a calm track far down that fades in and out. */
    private void sound(Path silent, Path bed, Path out) {
        double duration = ffmpeg.probe(silent).durationSec();
        List<String> args = new ArrayList<>(List.of("-y", "-loglevel", "error", "-i", silent.toString()));
        args.addAll(bed == null ? List.of("-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo") : List.of("-i", bed.toString()));
        args.addAll(List.of("-filter_complex", bed == null ? f("[1:a]atrim=0:%.3f[a]", duration)
                : f("[1:a]aformat=sample_rates=48000:channel_layouts=stereo,atrim=0:%.3f,loudnorm=I=-14:TP=-1.5:LRA=11,"
                        + "volume=%.1fdB,afade=t=in:d=2,afade=t=out:st=%.3f:d=3,apad,atrim=0:%.3f[a]", duration, BED_DB,
                        Math.max(0, duration - 3), duration),
                "-map", "0:v", "-map", "[a]", "-c:v", "libx264", "-preset", "veryfast", "-crf", "18", "-pix_fmt", "yuv420p",
                "-r", String.valueOf(FPS), "-c:a", "aac", "-b:a", "192k", "-ar", "48000", out.toString()));
        ffmpeg.ffmpeg(args);
    }

    private static double round(double seconds) {
        return Math.round(seconds * 1000) / 1000.0;
    }

    private static String f(String format, Object... values) {
        return String.format(Locale.ROOT, format, values);
    }

    private static void deleteQuietly(Path dir) {
        try (var files = Files.walk(dir)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException | RuntimeException e) {
            log.debug("Could not clean {}", dir);
        }
    }
}
