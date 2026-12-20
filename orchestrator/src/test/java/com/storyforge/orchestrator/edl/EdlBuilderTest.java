package com.storyforge.orchestrator.edl;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Edl.EdlShot;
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
}
