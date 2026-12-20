package com.storyforge.orchestrator.visual;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.format.FormatDefinition;
import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.Alignment.SceneSpan;
import com.storyforge.orchestrator.model.Alignment.Word;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.model.ShotList.Shot;
import com.storyforge.orchestrator.model.ShotType;
import com.storyforge.orchestrator.script.SfmParser;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShotPlannerTest {

    private static final ShotPlanner.Rules RULES = new ShotPlanner.Rules(3, 6, 3);
    private static final FormatDefinition.Style STYLE =
            new FormatDefinition.Style("art", "painterly", "no text", List.of(), List.of(), false);

    @Test
    void producesContiguousShotsWithinDurationLimits() {
        Fixture fixture = fixture(12, 28);
        ShotList plan = new ShotPlanner(RULES).plan(fixture.scenes, fixture.alignment, STYLE, 1000);

        List<Shot> shots = plan.shots();
        assertThat(shots.get(0).start()).isEqualTo(0.0);
        assertThat(shots.get(shots.size() - 1).end()).isCloseTo(plan.durationSec(), org.assertj.core.data.Offset.offset(0.001));
        for (int i = 1; i < shots.size(); i++) {
            assertThat(shots.get(i).start()).isEqualTo(shots.get(i - 1).end());
        }
        assertThat(shots).allSatisfy(shot -> assertThat(shot.duration()).isBetween(3 * ShotPlanner.NORMAL - 0.001,
                6 * ShotPlanner.NORMAL * ShotPlanner.SENTENCE_STRETCH + 0.001));
    }

    @Test
    void neverRepeatsAShotTypeMoreThanThreeTimesInARow() {
        Fixture fixture = fixture(20, 30);
        List<Shot> shots = new ShotPlanner(RULES).plan(fixture.scenes, fixture.alignment, STYLE, 1).shots();

        int run = 1;
        for (int i = 1; i < shots.size(); i++) {
            run = shots.get(i).type().equals(shots.get(i - 1).type()) ? run + 1 : 1;
            assertThat(run).isLessThanOrEqualTo(3);
        }
    }

    @Test
    void aPictureNeverCarriesText() {
        Fixture fixture = fixture(30, 30);

        assertThat(new ShotPlanner(RULES).plan(fixture.scenes, fixture.alignment, STYLE, 1).shots())
                .allSatisfy(shot -> {
                    assertThat(shot.text()).isNull();
                    assertThat(shot.graphic()).isFalse();
                });
    }

    @Test
    void theCutsFollowTheMoodOfTheScene() {
        List<Scene> scenes = SfmParser.parse("""
                ## SCENE 01 | beat: question | duration_target: 20s
                [TONE: curious]
                Would you plug in?
                ## SCENE 02 | beat: scene_1 | duration_target: 20s
                [TONE: tense]
                He runs.
                ## SCENE 03 | beat: scene_1 | duration_target: 20s
                [TONE: sad]
                He sits down.
                ## SCENE 04 | beat: scene_2 | duration_target: 20s
                [TONE: curious]
                He opens the door.
                """);

        assertThat(scenes).extracting(ShotPlanner::pace).containsExactly(ShotPlanner.SLOW, 1.0, ShotPlanner.SLOW,
                ShotPlanner.NORMAL);
    }

    @Test
    void aFilmMomentIsOnePictureFromStartToEnd() {
        List<Scene> scenes = SfmParser.parse("""
                ## SCENE 01 | beat: scene_1 | duration_target: 12s
                [TONE: tense]
                He looks up at the sky.
                @film: he screams at the sky, 5s
                """);
        List<Word> words = new ArrayList<>();
        for (String token : scenes.get(0).words()) {
            words.add(new Word(token, words.size() * 0.4, words.size() * 0.4 + 0.32, "01"));
        }
        double end = words.get(words.size() - 1).end() + 5.2;
        List<Shot> shots = new ShotPlanner(RULES).plan(scenes, new Alignment("test", end, words,
                List.of(new SceneSpan("01", 0, end))), STYLE, 1).shots();

        assertThat(shots).hasSize(2);
        assertThat(shots.get(1).duration()).isCloseTo(5, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void cutsOnPhraseBoundaries() {
        Fixture fixture = fixture(2, 20);
        List<Shot> shots = new ShotPlanner(RULES).plan(fixture.scenes, fixture.alignment, STYLE, 1).shots();

        assertThat(shots.get(0).type()).isEqualTo(ShotType.ESTABLISHING);
        assertThat(shots).filteredOn(shot -> !shot.graphic())
                .allSatisfy(shot -> assertThat(shot.prompt()).startsWith("painterly"));
        List<Double> phraseEnds = new ArrayList<>();
        for (Word word : fixture.alignment.words()) {
            if (word.endsPhrase()) {
                phraseEnds.add(word.end());
            }
        }
        long cutsAfterPhrase = shots.stream().skip(1).filter(shot -> phraseEnds.stream()
                .anyMatch(end -> shot.start() > end && shot.start() - end < 0.2)).count();
        assertThat(cutsAfterPhrase).isGreaterThan(0);
    }

    private record Fixture(List<Scene> scenes, Alignment alignment) {
    }

    private static Fixture fixture(int sceneCount, int wordsPerScene) {
        StringBuilder markup = new StringBuilder();
        for (int s = 0; s < sceneCount; s++) {
            markup.append("## SCENE %02d | beat: beat_%d%n".formatted(s + 1, s / 2));
            StringBuilder text = new StringBuilder();
            for (int w = 0; w < wordsPerScene; w++) {
                text.append("word").append(w).append(w % 5 == 4 ? ", " : " ");
            }
            markup.append(text.toString().strip()).append(".\n");
            if (s % 3 == 1) {
                markup.append("@onscreen: \"On screen ").append(s).append("\"\n");
            }
            markup.append("@visual: scene ").append(s).append('\n');
        }
        List<Scene> scenes = SfmParser.parse(markup.toString());
        List<Word> words = new ArrayList<>();
        List<SceneSpan> spans = new ArrayList<>();
        double cursor = 0;
        for (Scene scene : scenes) {
            double start = cursor;
            cursor += 0.2;
            for (String token : scene.words()) {
                words.add(new Word(token, cursor, cursor + 0.32, scene.id()));
                cursor += 0.4;
            }
            cursor += 0.2;
            spans.add(new SceneSpan(scene.id(), start, cursor));
        }
        return new Fixture(scenes, new Alignment("test", cursor, words, spans));
    }
}
