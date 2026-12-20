package com.storyforge.orchestrator.stage.worker;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.VideoTranscript;
import java.util.List;
import org.junit.jupiter.api.Test;

class OutlineStageTest {

    private static Outline.Beat beat(String id, int seconds) {
        return new Outline.Beat(id, null, seconds, 0, "s", List.of(), null, List.of());
    }

    @Test
    void wordBudgetsFollowTheNarratorsOwnSpeed() {
        Outline draft = new Outline(600, List.of(beat("a", 100), beat("b", 200)));
        // A fast narrator (Magpie Jason, about 181 words a minute) needs more words for the same 10 minutes.
        Outline fast = OutlineStage.normalize(draft, 600, 181);
        Outline slow = OutlineStage.normalize(draft, 600, 135);
        int fastWords = fast.beats().stream().mapToInt(Outline.Beat::wordBudget).sum();
        int slowWords = slow.beats().stream().mapToInt(Outline.Beat::wordBudget).sum();
        assertThat(fast.beats()).extracting(Outline.Beat::targetSeconds).containsExactly(200, 400);
        assertThat(fastWords).isBetween(1750, 1760);
        assertThat(slowWords).isBetween(1305, 1315);
    }

    @Test
    void theStoryChoosesItsLengthBetweenTheOwnersLengthAndTheCeiling() {
        List<Outline.Beat> beats = List.of(beat("a", 100), beat("b", 200));
        assertThat(OutlineStage.runtime(new Outline(900, beats), 600, 1200)).isEqualTo(900);
        assertThat(OutlineStage.runtime(new Outline(1800, beats), 600, 1200)).isEqualTo(1200);
        // Never shorter than the owner asked, and no length given keeps the owner's.
        assertThat(OutlineStage.runtime(new Outline(300, beats), 600, 1200)).isEqualTo(600);
        assertThat(OutlineStage.runtime(new Outline(0, beats), 600, 1200)).isEqualTo(600);
        // The chosen length spreads over the beats like any other.
        Outline long15 = OutlineStage.normalize(new Outline(900, beats), 900, 150);
        assertThat(long15.totalSeconds()).isEqualTo(900);
        assertThat(long15.beats()).extracting(Outline.Beat::targetSeconds).containsExactly(300, 600);
    }

    @Test
    void theRealEndingAndTheAnswerAreNeverRushed() {
        Outline rushed = OutlineStage.normalize(new Outline(1000,
                List.of(beat("question", 600), beat("scene_1", 300), beat("ending", 60), beat("answer", 40))), 1000, 150);
        assertThat(rushed.beats()).extracting(Outline.Beat::targetSeconds).containsExactly(533, 267, 120, 80);

        // An ending that has its time keeps it.
        Outline fine = OutlineStage.normalize(new Outline(1000,
                List.of(beat("question", 400), beat("scene_1", 300), beat("ending", 200), beat("answer", 100))), 1000, 150);
        assertThat(fine.beats()).extracting(Outline.Beat::targetSeconds).containsExactly(400, 300, 200, 100);
    }

    private static Outline shaped(String question, List<Outline.Speak> speaks, String... beats) {
        List<Outline.Person> people = List.of(new Outline.Person("Irene", "a detective", "meet", true, List.of("detective")));
        return new Outline(600, java.util.Arrays.stream(beats).map(id -> beat(id, 60)).toList(), new Outline.Spine(null,
                List.of(), List.of(), 0, people, null, question, "an idea", "an answer", null, speaks));
    }

    @Test
    void anOutlineHasEveryPartOfTheVideo() {
        List<Outline.Speak> speaks = List.of(new Outline.Speak("scene_2", "she says no", 4),
                new Outline.Speak("ending", "the door shuts", 5));
        String[] whole = {"question", "meet", "scene_1", "scene_2", "scene_3", "scene_4", "scene_5", "ending", "answer"};

        assertThat(OutlineStage.problems(shaped("Why?", speaks, whole), 600)).isEmpty();
        assertThat(OutlineStage.problems(shaped(null, speaks, whole), 600)).singleElement().asString()
                .contains("\"question\", \"idea\" and \"answer\"");
        assertThat(OutlineStage.problems(shaped("Why?", speaks.subList(0, 1), whole), 600)).singleElement().asString()
                .contains("1 usable film moments");
        // A film moment in a beat that does not exist cannot be used.
        assertThat(OutlineStage.problems(shaped("Why?", List.of(speaks.get(0), new Outline.Speak("part_9", "x", 4)), whole),
                600)).hasSize(1);
        Outline few = shaped("Why?", speaks, "question", "meet", "scene_1", "scene_2", "scene_3", "ending", "answer");
        assertThat(OutlineStage.problems(few, 600)).singleElement().asString().contains("There are 3 \"scene_\" beats");
        // A short test video tells the same shape with fewer scenes.
        assertThat(OutlineStage.problems(few, 180)).isEmpty();
        assertThat(OutlineStage.problems(shaped("Why?", speaks, "part_1", "scene_2"), 600)).hasSize(4);
        assertThat(OutlineStage.problems(new Outline(0, null), 600)).hasSize(6);
    }

    @Test
    void theOwnersQuestionIsAskedWordForWord() {
        String picked = "Would you rather be happy, or know the truth?\nWay in: a machine that makes you happy.";
        Outline draft = shaped("Is happiness enough?", List.of(), "question");

        assertThat(OutlineStage.withQuestion(draft, OwnerQuestion.of(picked)).spine().question())
                .isEqualTo("Would you rather be happy, or know the truth?");
        assertThat(OutlineStage.withQuestion(draft, OwnerQuestion.of("keep it eerie"))).isEqualTo(draft);
        assertThat(OwnerQuestion.of(null)).isEmpty();
    }

    @Test
    void nobodyTalksWhileTheFilmIsHeard() {
        Outline outline = OutlineStage.normalize(shaped("Why?", List.of(new Outline.Speak("scene_1", "a door", 5)),
                "question", "scene_1", "scene_2"), 180, 100);

        assertThat(outline.beats()).extracting(Outline.Beat::targetSeconds).containsExactly(60, 60, 60);
        assertThat(outline.beats()).extracting(Outline.Beat::wordBudget).containsExactly(97, 89, 97);
    }

    @Test
    void aFastStorytellersWordsAreNotCutOff() {
        String said = "word ".repeat(100).strip();
        VideoTranscript main = new VideoTranscript("u", "id", "t", "c", 30, "en", "captions", "x",
                List.of(new VideoTranscript.Line(0, 29, said)), List.of());
        assertThat(OutlineStage.timeline(main)).isEqualTo("[0:00] " + said);
    }

    @Test
    void theMainVideoTimelineMarksWhatViewersReplayed() {
        VideoTranscript main = new VideoTranscript("u", "id", "t", "c", 90, "en", "captions", "x",
                List.of(new VideoTranscript.Line(0, 10, "He cannot sleep."),
                        new VideoTranscript.Line(31, 40, "He meets Tyler on a plane."),
                        new VideoTranscript.Line(65, 80, "The first fight.")),
                List.of(new VideoTranscript.Heat(30, 45, 0.9), new VideoTranscript.Heat(60, 90, 0.2)));
        List<String> lines = OutlineStage.timeline(main).lines().toList();
        assertThat(lines).containsExactly(
                "[0:00] He cannot sleep.",
                "[0:30] ★ most replayed He meets Tyler on a plane.",
                "[1:00] The first fight.");
    }

    @Test
    void aStorySpineSurvivesTheBudgetAndJson() {
        String spineJson = """
                {"totalSeconds": 600,
                 "beats": [{"beat": "hook", "targetSeconds": 60, "summary": "s", "points": [],
                            "moment": "He wakes up in a stranger's office", "question": "Who is Tyler?",
                            "turn": "But", "take": "Insomnia is the clue", "loop": "And then the plane lands"}],
                 "spine": {"arc": {"setup": "a", "incident": "b", "escalation": "c", "twist": "d", "ending": "e"},
                           "plants": [{"clue": "the flashes of Tyler", "plantIn": "hook", "payoffIn": "twist"}],
                           "hooks": ["one", "two", "three"], "chosenHook": 1}}
                """;
        // As the app reads it (application.yml): the model leaves wordBudget out, the budget step fills it in.
        Outline draft = tools.jackson.databind.json.JsonMapper.builder()
                .disable(tools.jackson.databind.DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .disable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build().readValue(spineJson, Outline.class);
        Outline normal = OutlineStage.normalize(draft, 600, 181);
        assertThat(normal.spine()).isNotNull();
        assertThat(normal.spine().plants()).extracting(Outline.Plant::payoffIn).containsExactly("twist");
        assertThat(normal.spine().hooks()).hasSize(3);
        Outline.Beat beat = normal.beats().get(0);
        assertThat(beat.moment()).isEqualTo("He wakes up in a stranger's office");
        assertThat(beat.question()).isEqualTo("Who is Tyler?");
        assertThat(beat.loop()).isEqualTo("And then the plane lands");
        assertThat(beat.wordBudget()).isPositive();
    }
}
