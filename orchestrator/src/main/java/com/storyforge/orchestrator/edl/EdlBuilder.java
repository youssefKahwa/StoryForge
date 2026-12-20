package com.storyforge.orchestrator.edl;

import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.AssetManifest;
import com.storyforge.orchestrator.model.Edl;
import com.storyforge.orchestrator.model.Edl.EdlAudio;
import com.storyforge.orchestrator.model.Edl.EdlCaption;
import com.storyforge.orchestrator.model.Edl.EdlChapter;
import com.storyforge.orchestrator.model.Edl.EdlShot;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Overlay;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.model.ShotType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class EdlBuilder {

    public static final int VERSION = 2;

    public record Frame(int width, int height, int fps) {
    }

    private EdlBuilder() {
    }

    public static Edl build(Frame frame, List<Scene> scenes, Alignment alignment, ShotList shotList,
                            AssetManifest assets, Outline outline, List<EdlAudio> audio,
                            List<EdlCaption> captions, Edl.EdlStyle style, List<Overlay> overlays) {
        List<EdlShot> shots = collapseScenes(shotList.shots().stream().map(shot -> {
            AssetManifest.Asset asset = assets.forShot(shot.id())
                    .orElseThrow(() -> new IllegalStateException("No asset for " + shot.id()));
            AssetManifest.SceneRef scene = asset.scene();
            if (scene != null) {
                // A Claude scene: drawn by Remotion over the blurred neighbouring footage, its line as the fallback.
                return new EdlShot(shot.id(), shot.sceneId(), ShotType.SCENE, shot.start(), shot.end(), asset.file(),
                        "none", scene.line(), "cut", asset.media(), null, null, null, null, scene.id());
            }
            if (shot.graphic() && "clip".equals(asset.media())) {
                // A text card the owner replaced with the film: the clip is the picture, the card is gone.
                return new EdlShot(shot.id(), shot.sceneId(), ShotType.SYMBOLIC, shot.start(), shot.end(),
                        asset.file(), "push_in", null, "cut", asset.media(), null, null, null, null);
            }
            return new EdlShot(shot.id(), shot.sceneId(), shot.type(), shot.start(), shot.end(), asset.file(),
                    shot.motion(), shot.text(), "cut", asset.media(), null, null, null, shot.animation());
        }).toList());
        List<EdlChapter> chapters = chapters(scenes, alignment, outline);
        return new Edl(VERSION, frame.width(), frame.height(), frame.fps(), alignment.durationSec(), null,
                shots, audio, captions, chapters, style, overlays == null ? List.of() : overlays, null);
    }

    /** The shots one Claude scene spans become one shot, so the animation plays through without a cut. */
    static List<EdlShot> collapseScenes(List<EdlShot> shots) {
        List<EdlShot> out = new ArrayList<>();
        for (EdlShot shot : shots) {
            EdlShot last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && shot.scene() != null && shot.scene().equals(last.scene())) {
                out.set(out.size() - 1, last.withEnd(shot.end()));
            } else {
                out.add(shot);
            }
        }
        return out;
    }

    public static List<EdlChapter> chapters(List<Scene> scenes, Alignment alignment, Outline outline) {
        Map<String, String> titles = new HashMap<>();
        outline.beats().forEach(beat -> {
            if (beat.chapterTitle() != null && !beat.chapterTitle().isBlank()) {
                titles.putIfAbsent(beat.beat(), beat.chapterTitle());
            }
        });
        Map<String, Double> starts = new HashMap<>();
        alignment.scenes().forEach(span -> starts.put(span.sceneId(), span.start()));

        List<EdlChapter> chapters = new ArrayList<>();
        String previousBeat = null;
        for (Scene scene : scenes) {
            String title = titles.get(scene.beat());
            if (title != null && !scene.beat().equals(previousBeat)
                    && chapters.stream().noneMatch(chapter -> chapter.title().equals(title))) {
                double start = chapters.isEmpty() ? 0 : starts.getOrDefault(scene.id(), 0.0);
                chapters.add(new EdlChapter(start, title));
            }
            previousBeat = scene.beat();
        }
        return chapters;
    }
}
