package com.storyforge.orchestrator.stage.worker;

import com.storyforge.orchestrator.artifact.RunFiles;
import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.format.FormatRegistry;
import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.AssetManifest;
import com.storyforge.orchestrator.model.AssetManifest.Asset;
import com.storyforge.orchestrator.model.FootageCut;
import com.storyforge.orchestrator.model.FootageReport;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.model.ShotList.Shot;
import com.storyforge.orchestrator.provider.clips.FilmClipFinder;
import com.storyforge.orchestrator.revision.PartChange;
import com.storyforge.orchestrator.revision.RunVersions;
import com.storyforge.orchestrator.settings.PreferencesService;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageBlockedException;
import com.storyforge.orchestrator.stage.StageContext;
import com.storyforge.orchestrator.visual.SceneDirector;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

/**
 * New pictures for the shots of a {@link PartChange} only. It starts from the finished list of pictures (the saved
 * version's) and replaces those shots: other film clips, animations, or clips first and animations where no other clip
 * fits. A shot nothing else fits keeps its picture. Every other shot keeps its file, untouched.
 */
@Component
public class PartEditor {

    public static final String RESULT = "part_result.json";
    /** A scene id that is a plain line of text, because Claude's drawing did not work. */
    private static final String PLAIN_LINE = "line_";
    private static final TypeReference<Map<String, List<FootageCut>>> CUTS = new TypeReference<>() { };
    private static final Logger log = LoggerFactory.getLogger(PartEditor.class);

    /** unchanged: the shots that still show the old picture. */
    public record Result(List<String> clips, List<String> animations, List<String> unchanged) {
    }

    private final FilmClipFinder clipFinder;
    private final SceneDirector sceneDirector;
    private final FormatRegistry formats;
    private final PreferencesService preferences;
    private final StoryForgeProperties.Video video;

    public PartEditor(FilmClipFinder clipFinder, SceneDirector sceneDirector, FormatRegistry formats,
                      PreferencesService preferences, StoryForgeProperties properties) {
        this.clipFinder = clipFinder;
        this.sceneDirector = sceneDirector;
        this.formats = formats;
        this.preferences = preferences;
        this.video = properties.video();
    }

    /** @param beats the music's beats in video time: cuts inside the new clips land on them */
    public void execute(StageContext context, PartChange part, List<Double> beats) {
        RunFiles files = context.files();
        ShotList shots = files.read(Stage.VISUAL_PLAN, VisualPlanStage.SHOTLIST, ShotList.class);
        String saved = RunVersions.DIR + "/" + part.version() + "/assets/";
        AssetManifest before = files.readRoot(saved + "assets.json", AssetManifest.class)
                .orElseThrow(() -> new IllegalStateException("The saved version " + part.version() + " is missing"));
        Path savedDir = files.root().resolve(saved);
        Set<String> chosen = new LinkedHashSet<>(part.shots());
        Map<String, Shot> byId = new HashMap<>();
        shots.shots().forEach(shot -> byId.put(shot.id(), shot));

        FilmClipFinder.Changed footage = PartChange.ANIMATION.equals(part.look()) || !clipFinder.enabled()
                || !preferences.get().fairUseClipsEnabled() ? FilmClipFinder.Changed.none()
                : clipFinder.change(context, shots, files.read(Stage.ALIGN, "alignment.json", Alignment.class),
                        files.read(Stage.CRITIQUE, "scenes.json", new TypeReference<List<Scene>>() { }), chosen,
                        part.refused(), part.note(), video.width(), video.height(), beats, savedDir);
        Map<String, Asset> replaced = new HashMap<>();
        footage.clips().forEach((id, clip) -> {
            context.usage().provider("fair-use-clip");
            replaced.put(id, AssetsStage.clipAsset(files, byId.get(id), clip));
        });
        List<String> animations = new ArrayList<>();
        Set<String> gaps = chosen.stream().filter(id -> !replaced.containsKey(id))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (!gaps.isEmpty() && !PartChange.CLIPS.equals(part.look()) && sceneDirector.enabled()) {
            SceneDirector.Again again = new SceneDirector.Again("_" + part.version() + "_" + part.attempt(),
                    drawn(before.assets(), savedDir), ideas(before.assets(), id -> !chosen.contains(id)),
                    refusedIdeas(before, part), part.note());
            sceneDirector.direct(context, shots, gaps, formats.get(context.run().format()).style().promptPrefix(), again)
                    .forEach((id, made) -> {
                        if (made.ref().id().startsWith(PLAIN_LINE)) {
                            return;
                        }
                        replaced.put(id, AssetsStage.sceneAsset(context, byId.get(id), made, video));
                        animations.add(id);
                    });
        }
        List<String> unchanged = part.shots().stream().filter(id -> !replaced.containsKey(id)).toList();
        if (unchanged.size() == chosen.size()) {
            throw new StageBlockedException("Nothing else fitted this part, so it was not changed. Try again with "
                    + "another choice or a note, or go back");
        }
        List<Asset> assets = before.assets().stream().map(asset -> replaced.getOrDefault(asset.shotId(), asset)).toList();
        try {
            for (Asset asset : assets) {
                if (unchanged.contains(asset.shotId())) {
                    putBack(files.root(), savedDir, asset);
                }
            }
            Map<String, String> scenes = drawn(before.assets(), savedDir);
            scenes.putAll(drawn(assets, files.dir(Stage.ASSETS)));
            Set<String> used = assets.stream().filter(a -> a.scene() != null).map(a -> a.scene().id())
                    .collect(Collectors.toSet());
            scenes.keySet().retainAll(used);
            if (Files.isDirectory(files.path(Stage.ASSETS, SceneDirector.DIR))) {
                SceneDirector.writeRegistry(files.path(Stage.ASSETS, SceneDirector.DIR), scenes);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        files.write(Stage.ASSETS, RESULT, new Result(footage.clips().keySet().stream().sorted().toList(),
                animations.stream().sorted().toList(), unchanged));
        files.readRoot(saved + AssetsStage.FOOTAGE_REPORT, FootageReport.class).ifPresent(report ->
                files.write(Stage.ASSETS, AssetsStage.FOOTAGE_REPORT, report(report, shots, assets, footage, chosen)));
        files.write(Stage.ASSETS, FilmClipFinder.CUTS, cuts(files.readRoot(saved + FilmClipFinder.CUTS, CUTS)
                .orElse(Map.of()), footage.cuts(), unchanged, assets));
        // Last: this file is what says the step is done.
        files.write(Stage.ASSETS, "assets.json", new AssetManifest(assets.stream().anyMatch(Asset::realistic), assets));
        log.info("Run {}: part changed: {} shot(s) with other clips, {} animated, {} as before", context.run().id(),
                footage.clips().size(), animations.size(), unchanged.size());
    }

    /** The footage on screen per shot: as before the change, with the new clips, and only where a clip is shown. */
    static Map<String, List<FootageCut>> cuts(Map<String, List<FootageCut>> before, Map<String, List<FootageCut>> now,
                                              List<String> unchanged, List<Asset> assets) {
        Map<String, List<FootageCut>> out = new TreeMap<>(before);
        now.forEach((shot, cuts) -> {
            if (!unchanged.contains(shot)) {
                out.put(shot, cuts);
            }
        });
        out.keySet().retainAll(assets.stream().filter(asset -> "clip".equals(asset.media())).map(Asset::shotId).toList());
        return out;
    }

    private static List<String> refusedIdeas(AssetManifest before, PartChange part) {
        List<String> out = new ArrayList<>(ideas(before.assets(), part.shots()::contains));
        out.addAll(part.refusedIdeas());
        return out.stream().distinct().toList();
    }

    private static List<String> ideas(Collection<Asset> assets, java.util.function.Predicate<String> shot) {
        return assets.stream().filter(a -> a.scene() != null && shot.test(a.shotId())).map(a -> a.scene().idea())
                .filter(Objects::nonNull).filter(idea -> !idea.isBlank()).distinct().toList();
    }

    /** The code of the animations these pictures use: scene id -> code. */
    private static Map<String, String> drawn(Collection<Asset> assets, Path assetsDir) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Asset asset : assets) {
            Path code = asset.scene() == null ? null
                    : assetsDir.resolve(SceneDirector.DIR).resolve(asset.scene().id() + ".jsx");
            if (code != null && Files.isRegularFile(code)) {
                try {
                    out.putIfAbsent(asset.scene().id(), Files.readString(code, StandardCharsets.UTF_8));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        }
        return out;
    }

    /** A shot that keeps its picture gets its file back if the search for another clip wrote over it. */
    private static void putBack(Path root, Path savedDir, Asset asset) throws IOException {
        Path file = root.resolve(asset.file());
        Path kept = savedDir.getParent().resolve(asset.file());
        if (Files.isRegularFile(kept)) {
            Files.createDirectories(file.getParent());
            Files.copy(kept, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** The old report with the new pictures counted; cuts and beats outside the part did not move. */
    private FootageReport report(FootageReport old, ShotList shots, List<Asset> assets, FilmClipFinder.Changed footage,
                                 Set<String> chosen) {
        Map<String, Shot> byId = new HashMap<>();
        shots.shots().forEach(shot -> byId.put(shot.id(), shot));
        Map<String, Double> seconds = new TreeMap<>();
        List<FootageReport.Picture> pictures = new ArrayList<>(old.aiPictures().stream()
                .filter(picture -> !chosen.contains(picture.shot())).toList());
        for (Asset asset : assets) {
            double length = Math.round(byId.get(asset.shotId()).duration() * 10) / 10.0;
            seconds.merge(AssetsStage.pictureType(asset), length, Double::sum);
            if (chosen.contains(asset.shotId()) && asset.scene() != null) {
                pictures.add(new FootageReport.Picture(asset.shotId(), length, asset.provider(),
                        "Claude scene: " + asset.scene().idea()));
            }
        }
        if (footage.moments().isEmpty()) {
            return new FootageReport(old.durationSec(), seconds, count(assets), old.momentsUsed(), old.maxUses(),
                    old.repeats(), pictures, old.beats(), old.cuts(), old.cutsOnBeat(), old.creatorShots().stream()
                            .filter(shot -> !chosen.contains(shot)).toList());
        }
        Map<Integer, List<String>> moments = new TreeMap<>();
        footage.moments().forEach((shot, list) -> list.forEach(moment ->
                moments.computeIfAbsent(moment, m -> new ArrayList<>()).add(shot)));
        List<FootageReport.Repeat> repeats = new ArrayList<>(old.repeats().stream()
                .filter(repeat -> repeat.what().startsWith("picture ")).toList());
        moments.forEach((moment, list) -> {
            if (list.size() > 1) {
                repeats.add(new FootageReport.Repeat("moment " + moment, list.stream().sorted().toList()));
            }
        });
        List<String> creator = new ArrayList<>(old.creatorShots().stream().filter(shot -> !chosen.contains(shot)).toList());
        footage.clips().values().stream().filter(FilmClipFinder.Clip::creatorChoice)
                .forEach(clip -> creator.add(clip.shotId()));
        return new FootageReport(old.durationSec(), seconds, count(assets), moments.size(), old.maxUses(), repeats,
                pictures, old.beats(), old.cuts(), old.cutsOnBeat(), creator.stream().sorted().toList());
    }

    private static int count(List<Asset> assets) {
        return (int) assets.stream().filter(asset -> "clip".equals(asset.media())).count();
    }
}
