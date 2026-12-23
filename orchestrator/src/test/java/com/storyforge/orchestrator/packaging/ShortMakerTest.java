package com.storyforge.orchestrator.packaging;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.ClipAlignment;
import com.storyforge.orchestrator.model.Edl;
import com.storyforge.orchestrator.model.Edl.EdlShot;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.script.SfmParser;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ShortMakerTest {

    private static List<Scene> scenes() {
        return SfmParser.parse("""
                ## SCENE 01 | beat: question | duration_target: 20s
                [VOICE: narrator_main] [TONE: calm] [SPEED: 1.0]
                Would you leave a [mood: calm] perfect life?

                ## SCENE 02 | beat: setup | duration_target: 30s
                [VOICE: narrator_main] [TONE: calm] [SPEED: 1.0]
                Meet Truman.

                ## SCENE 03 | beat: turn | duration_target: 30s
                [VOICE: narrator_main] [TONE: calm] [SPEED: 1.0]
                A light falls from the sky.
                """);
    }

    private static EdlShot shot(String id, String scene, String type, double start, double end) {
        return new EdlShot(id, scene, type, start, end, "assets/" + id + ".png", "push_in", null, "cut", "ai", null,
                null, null, null);
    }

    private static Edl edl(List<EdlShot> shots) {
        return new Edl(1, 1920, 1080, 30, 100, null, shots, List.of(), List.of(), List.of(), null, List.of(), null);
    }

    @Test
    void keepsOnlyKnownScenesInTheAskedOrderAndFallsBackToTheFirstStoryScene() {
        assertThat(ShortMaker.ordered(List.of("03", " 02", "99", "03"), scenes())).containsExactly("03", "02");
        assertThat(ShortMaker.ordered(List.of("99"), scenes())).containsExactly("02");
        assertThat(ShortMaker.ordered(null, scenes())).containsExactly("02");
    }

    @Test
    void sceneLinesGiveIdBeatAndSpokenWordsOnly() {
        assertThat(ShortMaker.sceneLines(scenes())).startsWith("01 | question | Would you leave a perfect life?");
    }

    @Test
    void showsTheAskedScenesPicturesThenTheFollowingOnesUntilTheShortIsCovered() {
        Edl edl = edl(List.of(
                shot("a", "02", "still", 10, 14),
                shot("t", "02", "kinetic_text", 14, 15),
                shot("b", "03", "video", 20, 26),
                shot("c", "03", "still", 26, 40)));
        List<Map<String, Object>> shots = ShortMaker.shots(edl, List.of("03"), 12);

        assertThat(shots).extracting(s -> s.get("id")).containsExactly("b", "c");
        assertThat(shots.get(0)).containsEntry("start", 0.0).containsEntry("end", 6.0);
        assertThat(shots.get(1)).containsEntry("start", 6.0).containsEntry("end", 12.0);
        assertThat(shots).allMatch(s -> "cut".equals(s.get("transition")));
    }

    @Test
    void wordsAreSpreadEvenlyWhenTheyCouldNotBeTimed() {
        List<Map<String, Object>> spread = ShortMaker.words(List.of(), List.of("one", "two"), 2);
        assertThat(spread.get(1)).containsEntry("text", "two").containsEntry("start", 1.0).containsEntry("end", 2.0);

        List<Map<String, Object>> timed = ShortMaker.words(List.of(new ClipAlignment.ClipWord("one", 0.2, 0.5)),
                List.of("one"), 2);
        assertThat(timed.get(0)).containsEntry("start", 0.2);
    }
}
