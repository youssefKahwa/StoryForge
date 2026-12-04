package com.storyforge.orchestrator.edl;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Edl.EdlChapter;
import com.storyforge.orchestrator.model.Edl.EdlShot;
import com.storyforge.orchestrator.model.Overlay;
import java.util.List;
import org.junit.jupiter.api.Test;

class EdlBuilderTest {

    private static EdlShot shot(String id, double start, double end, String scene) {
        return new EdlShot(id, "05", scene == null ? "detail" : "scene", start, end, "assets/" + id + ".png", "none",
                null, "cut", scene == null ? "clip" : "scene", null, null, null, null, scene);
    }

    @Test
    void theShotsOneClaudeSceneSpansPlayAsOneShot() {
        List<EdlShot> shots = List.of(shot("a", 0, 3, null), shot("b", 3, 6.5, "b"), shot("c", 6.5, 9, "b"),
                shot("d", 9, 12, null), shot("e", 12, 14, "e"), shot("f", 14, 16, "line_f"));

        List<EdlShot> out = EdlBuilder.collapseScenes(shots);

        assertThat(out).extracting(EdlShot::id).containsExactly("a", "b", "d", "e", "f");
        assertThat(out.get(1).end()).isEqualTo(9);
        assertThat(out.get(1).scene()).isEqualTo("b");
        // Two different scenes side by side stay two shots.
        assertThat(out.get(3).end()).isEqualTo(14);
    }

    @Test
    void nothingIsDrawnUnderAChapterCardButTheFirstChapterHasNoCard() {
        List<EdlChapter> chapters = List.of(new EdlChapter(0, "The Hero Who Isn't"),
                new EdlChapter(272.0, "The Duvet Speech"));
        List<Overlay> overlays = List.of(
                new Overlay(Overlay.HEADLINE, "s1", 1.2, 4.4, "Not a role model", null),
                new Overlay(Overlay.LOCATION, "s2", 271.8, 276.3, "Bar", null),
                new Overlay(Overlay.CALLOUT, "s3", 274.0, 277.6, "MY TAKE", "Tyler is right"),
                new Overlay(Overlay.HEADLINE, "s4", 276.2, 279.4, "Things own you", null));

        // The card shows 105 frames (3.5 s at 30 fps) from 272.0, kept clear with 0.3 s either side.
        assertThat(EdlBuilder.clearOfChapters(overlays, chapters, 30)).extracting(Overlay::shotId)
                .containsExactly("s1", "s4");
    }
}
