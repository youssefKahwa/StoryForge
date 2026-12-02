package com.storyforge.orchestrator.edl;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Edl.EdlChapter;
import com.storyforge.orchestrator.model.Overlay;
import java.util.List;
import org.junit.jupiter.api.Test;

class EdlBuilderTest {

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
