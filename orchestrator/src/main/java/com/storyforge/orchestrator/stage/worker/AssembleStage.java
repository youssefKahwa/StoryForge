package com.storyforge.orchestrator.stage.worker;

import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.edl.CaptionBuilder;
import com.storyforge.orchestrator.edl.EdlBuilder;
import com.storyforge.orchestrator.format.FormatDefinition;
import com.storyforge.orchestrator.format.FormatRegistry;
import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.AssetManifest;
import com.storyforge.orchestrator.model.Edl;
import com.storyforge.orchestrator.model.Edl.EdlAudio;
import com.storyforge.orchestrator.model.Edl.EdlCaption;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Overlay;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.provider.render.RenderProvider;
import com.storyforge.orchestrator.qa.QaService;
import com.storyforge.orchestrator.settings.PreferencesService;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageContext;
import com.storyforge.orchestrator.stage.StageWorker;
import java.nio.file.Path;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

@Component
public class AssembleStage implements StageWorker {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AssembleStage.class);
    /** The rendered video before the intro/outro, and the fingerprint of the edit it was rendered from. */
    private static final String CONTENT = "content_16x9.mp4";
    private static final String CONTENT_EDL = "content_16x9.edl.sha";

    private static final int CAPTION_MAX_CHARS = 42;
    private static final double CAPTION_MAX_SECONDS = 3.5;

    private final RenderProvider renderer;
    private final FormatRegistry formats;
    private final StoryForgeProperties.Video video;
    private final PreferencesService preferences;
    private final org.springframework.beans.factory.ObjectProvider<
            com.storyforge.orchestrator.provider.render.ChannelIdents> idents;
    private final com.storyforge.orchestrator.media.FfmpegService ffmpeg;
    private final double truePeakMax;

    public AssembleStage(RenderProvider renderer, FormatRegistry formats, StoryForgeProperties properties,
                         PreferencesService preferences,
                         org.springframework.beans.factory.ObjectProvider<
                                 com.storyforge.orchestrator.provider.render.ChannelIdents> idents,
                         com.storyforge.orchestrator.media.FfmpegService ffmpeg) {
        this.idents = idents;
        this.ffmpeg = ffmpeg;
        this.truePeakMax = properties.qa().truePeakMax();
        this.renderer = renderer;
        this.formats = formats;
        this.video = properties.video();
        this.preferences = preferences;
    }

    @Override
    public Stage stage() {
        return Stage.ASSEMBLE;
    }

    @Override
    public List<String> outputs() {
        return List.of("edl.json", "captions.srt", QaService.VIDEO);
    }

    /**
     * The channel's eye (right after the opening question) and the end screen (at the end) around the rendered
     * video; the uploaded captions move with them (ident.json tells the package stage how to move the chapters).
     * Any problem leaves the video as rendered.
     */
    private void withIdents(StageContext context, List<EdlCaption> captions, double introAt, boolean reuse,
                            String fingerprint) {
        var files = context.files();
        Path video = files.path(Stage.ASSEMBLE, QaService.VIDEO);
        Path content = contentCache(files).resolve(CONTENT);
        var channel = idents.getIfAvailable();
        if (channel == null || !channel.available()) {
            if (reuse) {
                copy(content, video);
            }
            return;
        }
        try {
            if (!reuse) {
                java.nio.file.Files.move(video, content, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                java.nio.file.Files.writeString(contentCache(files).resolve(CONTENT_EDL), fingerprint);
            }
            var timeline = channel.wrap(content, video, introAt);
            files.write(Stage.ASSEMBLE, com.storyforge.orchestrator.provider.render.ChannelIdents.TIMELINE, timeline);
            files.writeText(Stage.ASSEMBLE, "captions.srt", CaptionBuilder.toSrt(captions.stream()
                    .map(c -> new EdlCaption(timeline.shift(c.start()), timeline.shift(c.end()), c.text())).toList()));
            log.info("Run {}: intro at {} s ({} s), outro ({} s) added", context.run().id(), timeline.introAt(),
                    timeline.introSeconds(), timeline.outroSeconds());
        } catch (java.io.IOException | RuntimeException e) {
            log.warn("Run {}: intro/outro skipped: {}", context.run().id(), e.getMessage());
            if (java.nio.file.Files.isRegularFile(content)) {
                copy(content, video);
            }
        }
    }

    /** Outside the assemble folder, which a re-run of the stage empties. */
    private static Path contentCache(com.storyforge.orchestrator.artifact.RunFiles files) {
        Path dir = files.root().resolve("render-cache");
        try {
            java.nio.file.Files.createDirectories(dir);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return dir;
    }

    private static String readQuietly(Path file) {
        try {
            return java.nio.file.Files.readString(file).strip();
        } catch (java.io.IOException e) {
            return "";
        }
    }

    private static void copy(Path from, Path to) {
        try {
            java.nio.file.Files.copy(from, to, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** SHA-256 of the edit (edl.json as written). */
    static String fingerprint(String edlJson) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(edlJson.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The eye opens when the question has been asked: where the opening's last scene ends. 0 = at the very start. */
    static double introAt(List<Scene> scenes, Alignment alignment) {
        String last = scenes.stream().filter(s -> Outline.QUESTION.equals(s.beat())).map(Scene::id)
                .reduce((first, second) -> second).orElse(null);
        return alignment.scenes().stream().filter(s -> s.sceneId().equals(last)).mapToDouble(Alignment.SceneSpan::end)
                .findFirst().orElse(0);
    }

    @Override
    public void execute(StageContext context) {
        var files = context.files();
        List<Scene> scenes = files.read(Stage.CRITIQUE, "scenes.json", new TypeReference<List<Scene>>() { });
        Alignment alignment = files.read(Stage.ALIGN, "alignment.json", Alignment.class);
        ShotList shots = files.read(Stage.VISUAL_PLAN, "shotlist.json", ShotList.class);
        AssetManifest assets = files.read(Stage.ASSETS, "assets.json", AssetManifest.class);
        Outline outline = files.read(Stage.OUTLINE, "outline.json", Outline.class);

        List<EdlCaption> captions = CaptionBuilder.build(alignment.words(), CAPTION_MAX_CHARS, CAPTION_MAX_SECONDS);
        List<EdlAudio> audio = List.of(new EdlAudio("mix",
                files.relative(files.path(Stage.AUDIO_MIX, AudioMixStage.MIX)), 0, 0, null));
        FormatDefinition.Style style = formats.get(context.run().format()).style();
        Edl edl = EdlBuilder.build(new EdlBuilder.Frame(video.width(), video.height(), video.fps()), scenes,
                alignment, shots, assets, outline, audio, captions,
                new Edl.EdlStyle(style.fonts(), style.palette(), preferences.get().burnCaptions()),
                files.exists(Stage.VISUAL_PLAN, VisualPlanStage.OVERLAYS)
                        ? files.read(Stage.VISUAL_PLAN, VisualPlanStage.OVERLAYS, new TypeReference<List<Overlay>>() { })
                        : List.of());
        files.write(Stage.ASSEMBLE, "edl.json", edl);
        files.writeText(Stage.ASSEMBLE, "captions.srt", CaptionBuilder.toSrt(captions));
        Path timeline = files.path(Stage.ASSEMBLE, com.storyforge.orchestrator.provider.render.ChannelIdents.TIMELINE);
        try {
            java.nio.file.Files.deleteIfExists(timeline);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        // The rendered video before the intro/outro is kept with a fingerprint of its edit: the same edit again
        // (a re-run after an intro/outro problem) skips the long render.
        Path content = contentCache(files).resolve(CONTENT);
        // The edit and the code that draws it: a template fix must not reuse a render made with the old templates.
        String fingerprint = fingerprint(files.readText(Stage.ASSEMBLE, "edl.json") + "\n" + renderer.codeVersion());
        Path stamp = contentCache(files).resolve(CONTENT_EDL);
        boolean reuse = java.nio.file.Files.isRegularFile(content) && java.nio.file.Files.isRegularFile(stamp)
                && fingerprint.equals(readQuietly(stamp));
        if (reuse) {
            log.info("Run {}: same edit as the last render, reusing it", context.run().id());
        } else {
            renderer.render(edl, files.root(), files.path(Stage.ASSEMBLE, QaService.VIDEO));
        }
        context.usage().provider(renderer.name());
        withIdents(context, captions, introAt(scenes, alignment), reuse, fingerprint);
        peakGuard(context);
    }

    /** The finished file's true peak under YouTube's limit (each AAC encode of the mix adds overs). */
    private void peakGuard(StageContext context) {
        Path video = context.files().path(Stage.ASSEMBLE, QaService.VIDEO);
        if (!java.nio.file.Files.isRegularFile(video)) {
            return;
        }
        try {
            var stats = ffmpeg.truePeakGuard(video, truePeakMax);
            log.info("Run {}: final audio {} LUFS, true peak {} dBTP", context.run().id(), stats.integratedLufs(),
                    stats.truePeakDb());
        } catch (RuntimeException e) {
            log.warn("Run {}: true-peak guard skipped: {}", context.run().id(), e.getMessage());
        }
    }
}
