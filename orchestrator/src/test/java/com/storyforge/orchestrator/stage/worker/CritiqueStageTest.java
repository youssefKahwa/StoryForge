package com.storyforge.orchestrator.stage.worker;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Critique;
import com.storyforge.orchestrator.model.Critique.Flag;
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
}
