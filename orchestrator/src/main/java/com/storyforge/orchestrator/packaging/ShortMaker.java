package com.storyforge.orchestrator.packaging;

import com.storyforge.orchestrator.provider.llm.LlmRouter;
import com.storyforge.orchestrator.media.FfmpegService;
import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.ClipAlignment;
import com.storyforge.orchestrator.model.Edl;
import com.storyforge.orchestrator.model.Edl.EdlShot;
import com.storyforge.orchestrator.model.NarrationManifest;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.PublishKit;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.provider.alignment.AlignmentProvider;
import com.storyforge.orchestrator.provider.render.RenderProvider;
import com.storyforge.orchestrator.provider.tts.TtsProvider;
import com.storyforge.orchestrator.script.SfmParser;
import com.storyforge.orchestrator.sound.SoundPlan;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

/**
 * Shorts with their own script, not pieces cut from the long video: the big question, the strongest scene and one
 * clever detail, each told for a vertical screen in about half a minute. Recorded with the long video's voice and shown
 * with its own clips and drawings of the scenes the Short tells, under the music of those scenes.
 */
@Component
public class ShortMaker {

    private static final Logger log = LoggerFactory.getLogger(ShortMaker.class);

    /** A Short shorter than this cannot hold a turn; longer than the maximum, it is not a Short. */
    static final double MIN_SECONDS = 15;
    static final double MAX_SECONDS = 58 - ShortsPlanner.END_CARD_SECONDS;
    private static final double MUSIC_DB = -21;

    /** One Short: what it is about, its title, what the narrator says, and the long video's scenes it shows. */
    public record ShortScript(String kind, String title, String narration, List<String> scenes) {
    }

    public record ShortScripts(List<ShortScript> shorts) {
    }

    private final LlmRouter llm;
    private final TtsProvider tts;
    private final AlignmentProvider aligner;
    private final FfmpegService ffmpeg;

    public ShortMaker(LlmRouter llm, TtsProvider tts, AlignmentProvider aligner, FfmpegService ffmpeg) {
        this.llm = llm;
        this.tts = tts;
        this.aligner = aligner;
        this.ffmpeg = ffmpeg;
    }

    public List<PublishKit.ShortClip> make(StageContext context, RenderProvider renderer, int count, String film,
                                           String longTitle) {
        var files = context.files();
        List<Scene> scenes = files.read(Stage.CRITIQUE, "scenes.json", new TypeReference<List<Scene>>() { });
        Outline outline = files.read(Stage.OUTLINE, "outline.json", Outline.class);
        Edl edl = files.read(Stage.ASSEMBLE, "edl.json", Edl.class);
        Alignment alignment = files.read(Stage.ALIGN, "alignment.json", Alignment.class);
        String question = outline.spine() != null && outline.spine().question() != null ? outline.spine().question()
                : context.run().angle();
        ShortScripts scripts = llm.json(context, Stage.PACKAGE, "short_script", Map.of(
                "film", film,
                "question", question == null ? "" : question,
                "count", String.valueOf(count),
                "scenes", sceneLines(scenes)), ShortScripts.class);
        String voice = files.exists(Stage.NARRATE, "narration.json")
                ? files.read(Stage.NARRATE, "narration.json", NarrationManifest.class).voice() : tts.voice();
        SoundPlan sound = files.exists(Stage.AUDIO_MIX, "sound_plan.json")
                ? files.read(Stage.AUDIO_MIX, "sound_plan.json", SoundPlan.class) : null;
        List<PublishKit.ShortClip> made = new ArrayList<>();
        List<ShortScript> wanted = scripts.shorts() == null ? List.of() : scripts.shorts();
        for (ShortScript script : wanted.stream().limit(count).toList()) {
            int n = made.size() + 1;
            try {
                made.add(one(context, renderer, script, n, voice, scenes, edl, alignment, sound, longTitle));
            } catch (RuntimeException e) {
                log.warn("Run {} short {} ({}) not made: {}", context.run().id(), n, script.kind(), e.getMessage());
            }
        }
        return made;
    }

    private PublishKit.ShortClip one(StageContext context, RenderProvider renderer, ShortScript script, int n,
                                     String voice, List<Scene> scenes, Edl edl, Alignment alignment, SoundPlan sound,
                                     String longTitle) {
        var files = context.files();
        if (script.narration() == null || script.narration().isBlank() || script.title() == null) {
            throw new IllegalStateException("no narration or title");
        }
        Scene spoken = SfmParser.parse("## SCENE 01 | beat: short | duration_target: 30s\n"
                + "[VOICE: narrator_main] [TONE: warm] [SPEED: 1.0]\n" + script.narration().strip() + "\n").get(0);
        Path voiceWav = files.path(Stage.PACKAGE, "short_" + n + "_voice.wav");
        tts.synthesize(spoken, voiceWav, 1.0, voice);
        double seconds = ffmpeg.probe(voiceWav).durationSec();
        if (seconds < MIN_SECONDS || seconds > MAX_SECONDS) {
            throw new IllegalStateException(String.format(Locale.ROOT, "%.1f s long", seconds));
        }
        List<Map<String, Object>> words = words(aligner.alignClip(voiceWav, String.join(" ", spoken.words()))
                .map(ClipAlignment::words).orElse(List.of()), spoken.words(), seconds);
        double total = seconds + ShortsPlanner.END_CARD_SECONDS;
        List<String> order = ordered(script.scenes(), scenes);
        Path mixed = files.path(Stage.PACKAGE, "short_" + n + ".wav");
        mix(voiceWav, music(sound, alignment, order), total, mixed);

        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("width", 1080);
        spec.put("height", 1920);
        spec.put("fps", edl.fps());
        spec.put("durationSec", round(total));
        spec.put("contentSec", round(seconds));
        spec.put("title", script.title());
        spec.put("words", words);
        spec.put("shots", shots(edl, order, total));
        spec.put("audioFile", files.relative(mixed));
        spec.put("audioStartSec", 0.0);
        spec.put("style", edl.style());
        Path out = files.path(Stage.PACKAGE, "short_" + n + ".mp4");
        renderer.renderShort(spec, files.root(), out);
        log.info("Run {} short {} ({}): {} s, \"{}\"", context.run().id(), n, script.kind(), Math.round(total),
                script.title());
        return new PublishKit.ShortClip(files.relative(out), script.title() + " #shorts",
                script.title() + "\n\nThe whole story: \"" + longTitle + "\" on the channel.\n#shorts", total);
    }

    /** "id | beat | what the narrator says" for every scene, so the writer picks the scenes each Short shows. */
    static String sceneLines(List<Scene> scenes) {
        return scenes.stream().map(s -> s.id() + " | " + s.beat() + " | "
                + (s.narration() == null ? "" : s.narration().replaceAll("\\[[^\\]]*]", " ").replaceAll("\\s+", " ")
                        .strip()))
                .collect(Collectors.joining("\n"));
    }

    /** The scenes a Short shows, known ids only, in the order it asked for; the first story scene when none is known. */
    static List<String> ordered(List<String> asked, List<Scene> scenes) {
        Set<String> known = scenes.stream().map(Scene::id).collect(Collectors.toSet());
        List<String> kept = asked == null ? List.of() : asked.stream().map(String::strip).filter(known::contains)
                .collect(Collectors.toCollection(LinkedHashSet::new)).stream().toList();
        if (!kept.isEmpty()) {
            return kept;
        }
        return scenes.stream().filter(s -> !"question".equals(s.beat())).map(Scene::id).limit(1).toList();
    }

    /**
     * The long video's pictures of these scenes, each as long as it was there, one after the other until the Short is
     * covered; the scenes after the last one fill a Short that needs more. A last still picture stays to the end.
     */
    static List<Map<String, Object>> shots(Edl edl, List<String> sceneIds, double total) {
        List<EdlShot> pictures = edl.shots().stream().filter(s -> !"kinetic_text".equals(s.type())).toList();
        List<EdlShot> candidates = new ArrayList<>();
        for (String id : sceneIds) {
            pictures.stream().filter(s -> id.equals(s.sceneId())).forEach(candidates::add);
        }
        if (!candidates.isEmpty()) {
            EdlShot last = candidates.get(candidates.size() - 1);
            pictures.stream().filter(s -> s.start() > last.start() && !candidates.contains(s)).forEach(candidates::add);
        }
        List<Map<String, Object>> shots = new ArrayList<>();
        double at = 0;
        for (EdlShot shot : candidates) {
            if (at >= total - 0.05) {
                break;
            }
            double length = Math.min(shot.end() - shot.start(), total - at);
            if (length < 0.5) {
                continue;
            }
            Map<String, Object> placed = new LinkedHashMap<>();
            placed.put("id", shot.id());
            placed.put("asset", shot.asset());
            placed.put("motion", shot.motion());
            placed.put("media", shot.media());
            placed.put("credit", shot.credit());
            placed.put("map", shot.map());
            placed.put("start", round(at));
            placed.put("end", round(at + length));
            placed.put("transition", "cut");
            shots.add(placed);
            at += length;
        }
        if (!shots.isEmpty()) {
            shots.get(shots.size() - 1).put("end", round(total));
        }
        return shots;
    }

    /** The narrator's words with their times; spread evenly over the voice when they could not be timed. */
    static List<Map<String, Object>> words(List<ClipAlignment.ClipWord> timed, List<String> said, double seconds) {
        if (!timed.isEmpty()) {
            return timed.stream().map(w -> Map.<String, Object>of("text", w.text(), "start", round(w.start()),
                    "end", round(w.end()))).toList();
        }
        List<Map<String, Object>> spread = new ArrayList<>();
        double each = said.isEmpty() ? 0 : seconds / said.size();
        for (int i = 0; i < said.size(); i++) {
            spread.add(Map.of("text", said.get(i), "start", round(i * each), "end", round((i + 1) * each)));
        }
        return spread;
    }

    /** The music under the first scene the Short shows, as the long video played it there. */
    static Path music(SoundPlan sound, Alignment alignment, List<String> sceneIds) {
        if (sound == null || sound.music() == null || sound.music().isEmpty()) {
            return null;
        }
        double at = alignment.scenes().stream().filter(s -> !sceneIds.isEmpty() && s.sceneId().equals(sceneIds.get(0)))
                .map(Alignment.SceneSpan::start).findFirst().orElse(0.0);
        return sound.music().stream().filter(m -> m.file() != null && m.start() <= at && m.end() > at)
                .findFirst().or(() -> sound.music().stream().filter(m -> m.file() != null).findFirst())
                .map(m -> Path.of(m.file())).filter(Files::isRegularFile).orElse(null);
    }

    /** The voice over quiet music that fades out at the end, at a Short's loudness. */
    private void mix(Path voice, Path music, double total, Path out) {
        String length = String.format(Locale.ROOT, "%.3f", total);
        if (music == null) {
            ffmpeg.ffmpeg(List.of("-y", "-loglevel", "error", "-i", voice.toString(), "-af",
                    "apad=whole_dur=" + length + ",loudnorm=I=-14:TP=-1.5", "-ar", "48000", "-ac", "2", out.toString()));
            return;
        }
        String fade = String.format(Locale.ROOT, "%.3f", Math.max(0, total - 1.5));
        ffmpeg.ffmpeg(List.of("-y", "-loglevel", "error", "-i", voice.toString(), "-stream_loop", "-1", "-i",
                music.toString(), "-filter_complex",
                "[0:a]apad=whole_dur=" + length + "[v];[1:a]atrim=0:" + length + ",volume=" + MUSIC_DB
                        + "dB,afade=t=out:st=" + fade + ":d=1.5[m];[v][m]amix=inputs=2:duration=first:normalize=0,"
                        + "loudnorm=I=-14:TP=-1.5",
                "-ar", "48000", "-ac", "2", out.toString()));
    }

    private static double round(double value) {
        return Math.round(value * 1000) / 1000.0;
    }
}
