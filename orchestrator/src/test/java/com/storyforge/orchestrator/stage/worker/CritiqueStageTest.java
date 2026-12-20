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
    void everyQuotedLineIsHandedToTheFactCheck() {
        List<Scene> scenes = SfmParser.parse("""
                ## SCENE 01 | beat: a | duration_target: 9s
                He waves. "Good morning," he says. Nobody answers.
                ## SCENE 02 | beat: b | duration_target: 9s
                The officer bends down. "Truman, it's all right."
                """);

        assertThat(CritiqueStage.quotes(scenes)).isEqualTo("1 | scene 01 | \"Good morning,\"\n"
                + "2 | scene 02 | \"Truman, it's all right.\"");
        assertThat(CritiqueStage.quotes(List.of())).isEqualTo("(none)");
    }

    @Test
    void measuredFaultsCountBeforeTheCriticsList() {
        // Run 33: the rewrite fixed the measured faults, and the critic, who lists new ones every round, sank it.
        var draft = new CritiqueStage.Version("a", List.of(), critique(8.6, true, major("one")), 3);
        var rewrite = new CritiqueStage.Version("b", List.of(), critique(8.6, true, major("two"), major("three")), 0);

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
    void aScriptBetweenTheOwnersLengthAndThePlannedOneIsNotPadded() {
        assertThat(CritiqueStage.lengthTarget(1099, 900, 1200)).isEqualTo(1099);
        // Shorter than the owner asked, or longer than planned, is still fixed.
        assertThat(CritiqueStage.lengthTarget(700, 900, 1200)).isEqualTo(900);
        assertThat(CritiqueStage.lengthTarget(1400, 900, 1200)).isEqualTo(1200);
        assertThat(CritiqueStage.lengthTarget(150, 180, 180)).isEqualTo(180);
    }

    @Test
    void anEditThatLosesTheIntroIsRefused() {
        String intro = "## SCENE 01 | beat: intro | duration_target: 10s\n[VOICE: narrator_main]\nWatch closely.\n\n";
        String first = "## SCENE 02 | beat: part_1 | duration_target: 10s\n[VOICE: narrator_main]\nA boat lands.\n";
        assertThat(CritiqueStage.sameScenes(SfmParser.parse(intro + first), SfmParser.parse(first))).isFalse();
        assertThat(CritiqueStage.sameScenes(SfmParser.parse(intro + first),
                SfmParser.parse(intro + first.replace("lands", "docks")))).isTrue();
    }

    @Test
    void aRewriteMayAddAMissingPartButNeverLoseOne() {
        String one = "## SCENE 01 | beat: question\nWhy?\n";
        String two = "## SCENE 02 | beat: scene_1\nHe waits.\n";
        String ending = "## SCENE 02b | beat: ending\nHe leaves.\n";

        assertThat(CritiqueStage.keepsScenes(SfmParser.parse(one + two), SfmParser.parse(one + two + ending))).isTrue();
        assertThat(CritiqueStage.keepsScenes(SfmParser.parse(one + two), SfmParser.parse(two + ending))).isFalse();
        assertThat(CritiqueStage.keepsScenes(SfmParser.parse(one + two), SfmParser.parse(two + one))).isFalse();
    }

    @Test
    void theFilmMomentCountsInTheLengthAndCanBeCorrected() {
        String markup = "## SCENE 01 | beat: scene_1\nHe waits by the door for her.\n@film: she says no, 4s\n";

        assertThat(CritiqueStage.estimatedSeconds(SfmParser.parse(markup), 60)).isEqualTo(11);
        String fixed = CritiqueStage.apply(markup, new CritiqueStage.Correction("01", "she says no", "she says yes", "film"));
        assertThat(SfmParser.parse(fixed).get(0).film()).isEqualTo(new Scene.FilmMoment("she says yes", 4));
    }

    @Test
    void aCorrectionReplacesOneNarratedLineAndNothingElse() {
        String markup = "## SCENE 01 | beat: part_1 | duration_target: 10s\n[VOICE: narrator_main]\n"
                + "He opens the door. She died in the water. He sits down.\n@visual: a lake at night\n";
        assertThat(CritiqueStage.apply(markup, new CritiqueStage.Correction("01", "She died in the water.",
                "The children died in the water.", "he shot her")))
                .contains("He opens the door. The children died in the water. He sits down.");
        for (String unusable : List.of("She drowned.", "He", "a lake at night", "")) {
            assertThat(CritiqueStage.apply(markup, new CritiqueStage.Correction("01", unusable, "No.", "")))
                    .isEqualTo(markup);
        }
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
