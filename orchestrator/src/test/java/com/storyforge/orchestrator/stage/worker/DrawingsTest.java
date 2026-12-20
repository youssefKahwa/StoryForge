package com.storyforge.orchestrator.stage.worker;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.format.FormatDefinition;
import com.storyforge.orchestrator.model.ShotList.Shot;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DrawingsTest {

    private static final FormatDefinition.Style INK = new FormatDefinition.Style("ink", "Ink", "text", List.of(), List.of(),
            false, true);
    private static final FormatDefinition.Style PLAIN = new FormatDefinition.Style("photo", "Photo", "text", List.of(),
            List.of(), false);

    @Test
    void aDrawingIsToldWhatMayBeBlue() {
        assertThat(Drawings.prompt("Ink, a door in the sky, one round vivid cobalt blue handle, the only colour.", INK))
                .endsWith("except that one vivid cobalt blue object. No text, no letters, no signature, no speech bubbles.");
        assertThat(Drawings.prompt("Ink, a door", INK)).startsWith("Ink, a door. Everything is black and white. No text");
        assertThat(Drawings.prompt("Photo, a door", PLAIN)).isEqualTo("Photo, a door");
    }

    @Test
    void thePictureNextDoorOfTheSameSceneGoesOn() {
        Map<String, Integer> order = Map.of("a", 0, "b", 1, "c", 2, "d", 3);

        assertThat(AssetsStage.distance(shot("b", "1"), shot("a", "1"), order)).isEqualTo(2);
        assertThat(AssetsStage.distance(shot("b", "1"), shot("c", "2"), order))
                .isGreaterThan(AssetsStage.distance(shot("b", "1"), shot("d", "1"), order));
    }

    private static Shot shot(String id, String scene) {
        return new Shot(id, scene, "detail", 0, 4, "p", "push_in", null, 1);
    }
}
