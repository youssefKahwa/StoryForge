package com.storyforge.orchestrator.stage.worker;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Critique;
import com.storyforge.orchestrator.model.Critique.Flag;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.script.SfmParser;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CritiqueStageTest {

    private static Critique critique(double average, boolean lengthOk, Flag... flags) {
        return new Critique(Map.of(), average, 8, false, 0, 2800, 960, 1000, lengthOk, List.of(), List.of(flags));
    }

    private static Flag major(String issue) {
        return new Flag("02", "major", issue, false);
    }

    @Test
    void aRewriteThatFixesTheMajorProblemsIsKeptEvenWithALowerScore() {
        // Run 231: the first draft scored higher but kept its detour after the intro.
        Critique draft = critique(8.15, true, major("Tone whiplash: a joke, then far-right groups"));
        Critique rewrite = critique(7.9, true);

        assertThat(CritiqueStage.better(rewrite, draft)).isTrue();
        assertThat(CritiqueStage.better(draft, rewrite)).isFalse();
    }

    @Test
    void theLengthFlagAndResolvedFlagsDoNotCountAsMajorProblems() {
        Critique tooLong = critique(8.0, false,
                new Flag("all", "major", "Script runs about 1100s when narrated; the target is 1000s.", false),
                new Flag("03", "major", "Already fixed", true), new Flag("04", "minor", "A list", false));

        assertThat(CritiqueStage.openMajors(tooLong)).isZero();
        // With the same majors, the right length wins, then the score.
        assertThat(CritiqueStage.better(critique(7.5, true), tooLong)).isTrue();
        assertThat(CritiqueStage.better(critique(8.4, true), critique(8.2, true))).isTrue();
    }

    @Test
    void aPreviewKeepsWholeScenesFromTheStart() {
        StringBuilder markup = new StringBuilder();
        for (int i = 1; i <= 5; i++) {
            markup.append("## SCENE 0").append(i).append(" | beat: part_").append(i).append(" | duration_target: 60s\n")
                    .append("[VOICE: narrator_main] [TONE: tense]\n").append("He asks her why. ".repeat(40))
                    .append("\n@visual: a house\n\n");
        }
        // 160 words a scene at 160 words a minute: a minute each.
        List<Scene> scenes = SfmParser.parse(markup.toString());

        assertThat(CritiqueStage.previewScenes(scenes, 180, 160)).isEqualTo(3);
        assertThat(CritiqueStage.previewScenes(scenes, 10, 160)).isEqualTo(1);
        assertThat(CritiqueStage.previewScenes(scenes, 9000, 160)).isEqualTo(5);
        assertThat(SfmParser.parse(CritiqueStage.firstScenes(markup.toString(), 3))).extracting(Scene::id)
                .containsExactly("01", "02", "03");
        assertThat(CritiqueStage.firstScenes(markup.toString(), 5)).isEqualTo(markup.toString());
    }
}
