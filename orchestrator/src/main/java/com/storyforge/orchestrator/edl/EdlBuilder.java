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
        List<EdlShot> shots = shotList.shots().stream().map(shot -> new EdlShot(
                shot.id(), shot.sceneId(), shot.type(), shot.start(), shot.end(),
                assets.forShot(shot.id()).map(AssetManifest.Asset::file)
                        .orElseThrow(() -> new IllegalStateException("No asset for " + shot.id())),
                shot.motion(), shot.text(), "cut",
                assets.forShot(shot.id()).map(AssetManifest.Asset::media).orElse("ai"),
                assets.forShot(shot.id()).map(AssetManifest.Asset::credit).orElse(null), null, null,
                shot.animation())).toList();
        List<EdlChapter> chapters = chapters(scenes, alignment, outline);
        return new Edl(VERSION, frame.width(), frame.height(), frame.fps(), alignment.durationSec(), null,
                shots, audio, captions, chapters, style,
                clearOfChapters(overlays == null ? List.of() : overlays, chapters, frame.fps()), null);
    }

    /** Chapter cards (every chapter but the first) last this many frames: render-svc LongForm CHAPTER_FRAMES. */
    static final int CHAPTER_FRAMES = 105;

    /** When the chapter cards show (every chapter but the first), with 0.3 s kept clear either side. */
    public static List<double[]> cardWindows(List<EdlChapter> chapters, int fps) {
        double seconds = CHAPTER_FRAMES / (double) fps;
        return chapters.stream().skip(1)
                .map(chapter -> new double[] {chapter.start() - 0.3, chapter.start() + seconds + 0.3}).toList();
    }

    /**
     * A chapter card owns the lower third while it shows: an overlay drawn at the same time (run 199: the "BAR" place
     * tag under "CHAPTER 5, THE DUVET SPEECH") is left out. The visual plan already moves overlays past the cards;
     * this only guards edits planned before it did.
     */
    public static List<Overlay> clearOfChapters(List<Overlay> overlays, List<EdlChapter> chapters, int fps) {
        List<double[]> cards = cardWindows(chapters, fps);
        return overlays.stream()
                .filter(overlay -> cards.stream().noneMatch(card -> overlay.overlaps(card[0], card[1]))).toList();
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
