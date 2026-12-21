package com.storyforge.orchestrator.stage.worker;

import com.storyforge.orchestrator.artifact.RunFiles;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.revision.PartChange;
import com.storyforge.orchestrator.settings.PreferencesService;
import com.storyforge.orchestrator.sound.BeatGrid;
import com.storyforge.orchestrator.sound.MusicPlanner;
import com.storyforge.orchestrator.visual.BeatSnap;
import com.storyforge.orchestrator.provider.clips.FilmClipFinder;
import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.format.FormatDefinition;
import com.storyforge.orchestrator.format.FormatRegistry;
import com.storyforge.orchestrator.media.FfmpegService;
import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.AssetManifest;
import com.storyforge.orchestrator.model.AssetManifest.Asset;
import com.storyforge.orchestrator.model.FootageReport;
import com.storyforge.orchestrator.model.LicenseRecord;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.model.ShotList.Shot;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageContext;
import com.storyforge.orchestrator.stage.StageWorker;
import com.storyforge.orchestrator.visual.CardRenderer;
import java.math.BigDecimal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

@Component
public class AssetsStage implements StageWorker {

    private static final String GRAPHICS = "storyforge-graphics";
    /** Moments with no footage that Claude animated in the channel's design kit (render-svc GeneratedScene). */
    public static final String SCENES = "claude-scene";
    public static final String HOST = "bipath-host";
    public static final String BACKDROP = "backdrop-fallback";
    public static final String FOOTAGE_REPORT = "footage_report.json";
    /** A reused picture shows this much of the original, from a corner, so it is not the same frame again. */
    private static final double REUSE_CROP = 0.8;
    /** Pictures tried before the backdrop. */
    private static final int DONORS = 3;
    private static final Logger log = LoggerFactory.getLogger(AssetsStage.class);

    private final FormatRegistry formats;
    private final StoryForgeProperties.Video video;
    private final FilmClipFinder clipFinder;
    private final PreferencesService preferences;
    private final MusicPlanner music;
    private final BeatGrid beatGrid;
    private final PartEditor partEditor;
    private final Drawings drawings;
    private final FfmpegService ffmpeg;

    public AssetsStage(FormatRegistry formats, StoryForgeProperties properties, FilmClipFinder clipFinder,
                       PreferencesService preferences, MusicPlanner music, BeatGrid beatGrid, PartEditor partEditor,
                       Drawings drawings, FfmpegService ffmpeg) {
        this.formats = formats;
        this.video = properties.video();
        this.clipFinder = clipFinder;
        this.preferences = preferences;
        this.music = music;
        this.beatGrid = beatGrid;
        this.partEditor = partEditor;
        this.drawings = drawings;
        this.ffmpeg = ffmpeg;
    }

    @Override
    public Stage stage() {
        return Stage.ASSETS;
    }

    @Override
    public List<String> outputs() {
        return List.of("assets.json");
    }

    private void fillMissing(StageContext context, ShotList shots, List<Shot> missing, List<Asset> assets,
                             Map<String, List<String>> reused) {
        Map<String, Integer> order = new HashMap<>();
        Map<String, Shot> byId = new HashMap<>();
        shots.shots().forEach(shot -> {
            order.put(shot.id(), order.size());
            byId.put(shot.id(), shot);
        });
        List<Asset> donors = List.copyOf(assets);
        for (Shot shot : missing) {
            Asset asset = reuse(context, shot, donors, byId, order, reused);
            context.usage().provider(asset.provider());
            assets.add(asset);
        }
        assets.sort(Comparator.comparingInt(asset -> order.get(asset.shotId())));
    }

    /**
     * The picture next to this shot goes on: a drawing of the same scene from closer, or the frame the nearest clip ends
     * on. One already reused is taken again only when no other is left: that shows in the report and in QA, but a blank
     * screen loses more viewers. The branded backdrop is only for a run that has no picture at all.
     */
    private Asset reuse(StageContext context, Shot shot, List<Asset> donors, Map<String, Shot> byId,
                        Map<String, Integer> order, Map<String, List<String>> reused) {
        List<Asset> nearest = donors.stream().sorted(Comparator.comparingInt(donor ->
                distance(shot, byId.get(donor.shotId()), order) + ("clip".equals(donor.media()) ? 1 : 0)
                        + 100_000 * reused.getOrDefault(donor.shotId(), List.of()).size())).limit(DONORS).toList();
        Path file = context.files().path(Stage.ASSETS, shot.id() + ".png");
        for (Asset donor : nearest) {
            try {
                Path source = context.files().root().resolve(donor.file());
                if ("clip".equals(donor.media())) {
                    Path frame = context.files().path(Stage.ASSETS, shot.id() + "_held.png");
                    // Before this shot: the clip's last frame. After it: its first.
                    boolean before = order.get(donor.shotId()) < order.get(shot.id());
                    List<String> args = new ArrayList<>(List.of("-y", "-loglevel", "error"));
                    args.addAll(before ? List.of("-sseof", "-0.3") : List.of());
                    args.addAll(List.of("-i", source.toString()));
                    args.addAll(before ? List.of("-update", "1") : List.of("-frames:v", "1"));
                    args.add(frame.toString());
                    ffmpeg.ffmpeg(args);
                    Files.move(frame, file, StandardCopyOption.REPLACE_EXISTING);
                } else {
                    reframe(source, file, shot.seed());
                }
                reused.computeIfAbsent(donor.shotId(), id -> new ArrayList<>()).add(shot.id());
                return new Asset(shot.id(), context.files().relative(file), shot.type(), "reused-fallback", donor.model(),
                        donor.prompt(), shot.seed(), BigDecimal.ZERO, donor.realistic(), donor.license(), "ai",
                        donor.credit());
            } catch (IOException | RuntimeException e) {
                log.warn("Run {} {}: {} could not be used here: {}", context.run().id(), shot.id(), donor.shotId(),
                        e.getMessage());
            }
        }
        CardRenderer.backdrop(file, video.width(), video.height(), shot.seed());
        return new Asset(shot.id(), context.files().relative(file), shot.type(), BACKDROP, "java2d", null,
                shot.seed(), BigDecimal.ZERO, false, LicenseRecord.generated("storyforge-backdrop"), "ai", null);
    }

    /** Shots between the two, doubled so a drawing wins from a clip as near; another scene only when this one has none. */
    static int distance(Shot shot, Shot donor, Map<String, Integer> order) {
        return 2 * Math.abs(order.get(donor.id()) - order.get(shot.id()))
                + (shot.sceneId().equals(donor.sceneId()) ? 0 : 1000);
    }

    /** Copies a picture, showing only part of it, zoomed from the corner the seed picks. */
    static void reframe(Path from, Path to, long seed) throws IOException {
        java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(from.toFile());
        if (image == null) {
            Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
            return;
        }
        int w = (int) (image.getWidth() * REUSE_CROP);
        int h = (int) (image.getHeight() * REUSE_CROP);
        int corner = Math.floorMod(seed, 4);
        int x = corner % 2 == 0 ? 0 : image.getWidth() - w;
        int y = corner < 2 ? 0 : image.getHeight() - h;
        java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(image.getWidth(), image.getHeight(),
                java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = out.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(image, 0, 0, image.getWidth(), image.getHeight(), x, y, x + w, y + h, null);
        g.dispose();
        String name = to.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
        javax.imageio.ImageIO.write(out, name.endsWith(".png") ? "png" : "jpg", to.toFile());
    }

    /** Fair-use trailer clips when the story is about a screen work and the owner has the mode on. */
    private Map<String, FilmClipFinder.Clip> clips(StageContext context, ShotList shots, Set<String> taken,
                                                   List<Double> beats) {
        if (!clipFinder.enabled() || !preferences.get().fairUseClipsEnabled()) {
            return Map.of();
        }
        List<Scene> scenes = context.files().read(Stage.CRITIQUE, "scenes.json", new TypeReference<List<Scene>>() { });
        Alignment alignment = context.files().read(Stage.ALIGN, "alignment.json", Alignment.class);
        return clipFinder.find(context, shots, alignment, scenes, taken, video.width(), video.height(),
                preferences.get().clipShare(), beats);
    }

    /** The shots of the film moments: the moment's own picture, cut to the shot, its sound comes with the mix. */
    private Map<String, FilmClipFinder.Clip> filmMoments(StageContext context, ShotList shots) {
        if (!context.files().exists(Stage.NARRATE, FilmMoments.FILE)) {
            return Map.of();
        }
        List<FilmMoments.Moment> moments = context.files().read(Stage.NARRATE, FilmMoments.FILE,
                new TypeReference<List<FilmMoments.Moment>>() { });
        Map<String, FilmClipFinder.Clip> out = new HashMap<>();
        for (FilmMoments.Moment moment : moments) {
            Optional<Shot> shot = FilmMoments.shotOf(shots, moment);
            if (shot.isEmpty()) {
                log.warn("Run {} scene {}: no shot fits the film moment, its sound plays over the picture there",
                        context.run().id(), moment.scene());
                continue;
            }
            Path source = context.files().root().resolve(moment.video());
            Path out2 = context.files().path(Stage.ASSETS, shot.get().id() + ".clip.mp4");
            ffmpeg.ffmpeg(List.of("-y", "-loglevel", "error", "-i", source.toString(), "-an", "-vf",
                    "scale=" + video.width() + ":" + video.height() + ":flags=lanczos:force_original_aspect_ratio="
                            + "increase,crop=" + video.width() + ":" + video.height()
                            + ",fps=30,setsar=1,tpad=stop_mode=clone:stop_duration=1",
                    "-t", String.format(java.util.Locale.ROOT, "%.3f", shot.get().duration()), "-c:v", "libx264",
                    "-preset", "veryfast", "-crf", "18", "-pix_fmt", "yuv420p", out2.toString()));
            String evidence = "The film's own moment, " + moment.seconds() + " s with its sound, quoted in a review "
                    + "of the film (fair use): " + moment.source() + (moment.url().isBlank() ? "" : " " + moment.url());
            out.put(shot.get().id(), new FilmClipFinder.Clip(shot.get().id(), out2, new LicenseRecord("fair_use_clip",
                    "Film: " + moment.source(), moment.url().isBlank() ? null : moment.url(), evidence, null),
                    context.run().topicTitle(), moment.source(), moment.seconds(), List.of(), List.of(), false));
        }
        return out;
    }

    /** The beats of the music the mix will play, in video time; empty when there is none to cut to. */
    private List<Double> beats(StageContext context) {
        try {
            return beatGrid.videoBeats(music.segments(context.files(), context.run().id()));
        } catch (RuntimeException e) {
            log.warn("Run {}: no beat grid, footage cuts stay where they are: {}", context.run().id(), e.getMessage());
            return List.of();
        }
    }

    static Asset clipAsset(RunFiles files, Shot shot, FilmClipFinder.Clip clip) {
        return new Asset(shot.id(), files.relative(clip.file()), shot.type(), "official-trailer", "clip", clip.label(),
                shot.seed(), BigDecimal.ZERO, false, clip.license(), "clip", clip.credit());
    }

    @Override
    public void execute(StageContext context) {
        Optional<PartChange> part = context.files().readRoot(PartChange.FILE, PartChange.class);
        if (part.isPresent()) {
            partEditor.execute(context, part.get(), beats(context));
            return;
        }
        ShotList shots = context.files().read(Stage.VISUAL_PLAN, "shotlist.json", ShotList.class);
        FormatDefinition.Style style = formats.get(context.run().format()).style();
        // The film's own pictures first; a drawing where it has none.
        List<Double> beats = beats(context);
        Map<String, FilmClipFinder.Clip> moments = filmMoments(context, shots);
        Map<String, FilmClipFinder.Clip> clips = new HashMap<>(clips(context, shots, new HashSet<>(moments.keySet()),
                beats));
        clips.putAll(moments);
        Map<String, Asset> drawn = drawings.draw(context, shots.shots().stream()
                .filter(shot -> !clips.containsKey(shot.id()) && !shot.graphic()).toList(), style);
        List<Asset> assets = new ArrayList<>();
        List<Shot> missing = new ArrayList<>();
        for (Shot shot : shots.shots()) {
            FilmClipFinder.Clip clip = clips.get(shot.id());
            if (clip != null) {
                context.usage().provider("fair-use-clip");
                assets.add(clipAsset(context.files(), shot, clip));
            } else if (drawn.containsKey(shot.id())) {
                assets.add(drawn.get(shot.id()));
            } else {
                missing.add(shot);
            }
        }
        Map<String, List<String>> reused = new HashMap<>();
        if (!missing.isEmpty()) {
            log.warn("Run {}: {} of {} shots have no clip and no good drawing; the picture next to them goes on",
                    context.run().id(), missing.size(), shots.shots().size());
            fillMissing(context, shots, missing, assets, reused);
        }
        boolean realistic = assets.stream().anyMatch(Asset::realistic);
        context.files().write(Stage.ASSETS, "assets.json", new AssetManifest(realistic, assets));
        context.files().write(Stage.ASSETS, FOOTAGE_REPORT, report(shots, assets, clips, reused, beats));
    }

    /** What is on screen, every repeat, and every AI picture with the reason it was needed. */
    private FootageReport report(ShotList shots, List<Asset> assets, Map<String, FilmClipFinder.Clip> clips,
                                 Map<String, List<String>> reused, List<Double> beats) {
        Map<String, Shot> byId = new HashMap<>();
        shots.shots().forEach(shot -> byId.put(shot.id(), shot));
        Map<String, Double> seconds = new TreeMap<>();
        List<FootageReport.Picture> pictures = new ArrayList<>();
        for (Asset asset : assets) {
            Shot shot = byId.get(asset.shotId());
            String type = pictureType(asset);
            seconds.merge(type, Math.round(shot.duration() * 10) / 10.0, Double::sum);
            if (FootageReport.AI_PICTURE.equals(type) || FootageReport.REUSED.equals(type)) {
                pictures.add(new FootageReport.Picture(shot.id(), Math.round(shot.duration() * 10) / 10.0,
                        asset.provider(), pictureReason(type, shot, clips)));
            } else if (FootageReport.ANIMATED_SCENE.equals(type) && asset.scene() != null) {
                pictures.add(new FootageReport.Picture(shot.id(), Math.round(shot.duration() * 10) / 10.0,
                        asset.provider(), (asset.scene().id().startsWith("line_") ? "kinetic line (scene failed): "
                                : "Claude scene: ") + (asset.scene().idea() == null || asset.scene().idea().isBlank()
                                ? asset.scene().line() : asset.scene().idea())));
            }
        }
        Map<Integer, List<String>> moments = new TreeMap<>();
        clips.values().forEach(clip -> clip.moments().forEach(moment ->
                moments.computeIfAbsent(moment, m -> new ArrayList<>()).add(clip.shotId())));
        List<FootageReport.Repeat> repeats = new ArrayList<>();
        moments.forEach((moment, list) -> {
            if (list.size() > 1) {
                repeats.add(new FootageReport.Repeat("moment " + moment, list.stream().sorted().toList()));
            }
        });
        reused.forEach((donor, list) -> {
            List<String> all = new ArrayList<>(List.of(donor));
            all.addAll(list);
            repeats.add(new FootageReport.Repeat("picture " + donor, all));
        });
        List<Double> cuts = new ArrayList<>(shots.shots().stream().skip(1).map(Shot::start).toList());
        clips.values().forEach(clip -> cuts.addAll(clip.cuts()));
        double onBeat = Math.round(BeatSnap.onBeat(cuts, beats, 0.06) * 1000) / 1000.0;
        List<String> creatorShots = clips.values().stream().filter(FilmClipFinder.Clip::creatorChoice)
                .map(FilmClipFinder.Clip::shotId).sorted().toList();
        return new FootageReport(shots.durationSec(), seconds, clips.size(), moments.size(), clipFinder.maxUses(),
                repeats, pictures, beats.size(), cuts.size(), onBeat, creatorShots);
    }

    /** The kind of picture a shot shows, as the footage report and the QA review pages name it. */
    public static String pictureType(Asset asset) {
        if ("clip".equals(asset.media())) {
            return "footage";
        }
        if (GRAPHICS.equals(asset.provider())) {
            return "animated_text";
        }
        if (HOST.equals(asset.provider())) {
            return "host";
        }
        if ("map".equals(asset.media())) {
            return "map";
        }
        if ("scene".equals(asset.media())) {
            return FootageReport.ANIMATED_SCENE;
        }
        if ("reused-fallback".equals(asset.provider())) {
            return FootageReport.REUSED;
        }
        if (BACKDROP.equals(asset.provider())) {
            return "backdrop";
        }
        return "ai".equals(asset.media()) ? FootageReport.AI_PICTURE : "real_media";
    }

    private static String pictureReason(String type, Shot shot, Map<String, FilmClipFinder.Clip> clips) {
        if (FootageReport.REUSED.equals(type)) {
            return "no good drawing, the picture next to it goes on";
        }
        return clips.isEmpty() ? "no film clips in this video" : shot.duration() > 14 ? "shot too long for footage"
                : "no film clip fitted this shot";
    }
}
