package com.storyforge.orchestrator.visual;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.Alignment.SceneSpan;
import com.storyforge.orchestrator.model.Alignment.Word;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Outline.Person;
import com.storyforge.orchestrator.model.Outline.Spine;
import com.storyforge.orchestrator.model.Overlay;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.script.SfmParser;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScreenTextTest {

    private static final String SCRIPT = """
            ## SCENE 01 | beat: question
            Would you rather be happy, or know the truth? Most people answer fast. Too fast, I think, and then they go quiet.
            ## SCENE 02 | beat: meet
            Meet Truman Burbank, who has lived in Seahaven his whole life. Meryl's smile never moves. Truman waves at everyone.
            ## SCENE 03 | beat: answer
            So he opened the door and he was gone. It is your turn now. Would you rather be happy, or know the truth?
            """;

    @Test
    void theQuestionOpensAndClosesTheVideoAndNamesShowWhenWeMeetSomeone() {
        List<Scene> scenes = SfmParser.parse(SCRIPT);
        Alignment alignment = aligned(scenes);

        List<Overlay> out = ScreenText.plan(outline("Would you rather be happy, or know the truth?"), scenes, alignment,
                List.of(new Overlay(Overlay.QUOTE, "s", 12, 15, "Never shown", null)));

        assertThat(out).extracting(Overlay::kind).containsExactly(Overlay.QUESTION, Overlay.NAME, Overlay.NAME,
                Overlay.QUESTION);
        assertThat(out.get(0).start()).isZero();
        assertThat(out.get(0).end()).isGreaterThanOrEqualTo(ScreenText.QUESTION_SECONDS);
        // The name as it is said, without the comma, and "Meryl's smile" is Meryl.
        assertThat(out).extracting(Overlay::title).containsExactly("Would you rather be happy, or know the truth?",
                "Truman Burbank", "Meryl", "Would you rather be happy, or know the truth?");
        double said = alignment.words().stream().filter(w -> w.text().equals("Truman")).findFirst().orElseThrow().start();
        assertThat(out.get(1).start()).isEqualTo(said - ScreenText.LEAD, org.assertj.core.data.Offset.offset(0.002));
    }

    @Test
    void aReworkedQuestionStillOpensButOnlyTheExactOneCloses() {
        List<Scene> scenes = SfmParser.parse(SCRIPT);

        List<Overlay> out = ScreenText.plan(outline("Is a happy lie better than the truth?"), scenes, aligned(scenes),
                List.of());

        assertThat(out).extracting(Overlay::kind).containsOnlyOnce(Overlay.QUESTION);
        assertThat(out.get(0).kind()).isEqualTo(Overlay.QUESTION);
    }

    @Test
    void aPlaceOnlyShowsWhereNothingElseIsOnScreen() {
        List<Scene> scenes = SfmParser.parse(SCRIPT);
        Alignment alignment = aligned(scenes);
        double end = alignment.durationSec();

        List<Overlay> out = ScreenText.plan(outline("Would you rather be happy, or know the truth?"), scenes, alignment,
                List.of(new Overlay(Overlay.LOCATION, "a", 1, 5, "On the question", null),
                        new Overlay(Overlay.YEAR, "b", 7, 9, "1998", null),
                        new Overlay(Overlay.LOCATION, "c", end - 1, end + 3, "Too late", null)));

        assertThat(out).extracting(Overlay::title).contains("1998").doesNotContain("On the question", "Too late");
        for (int i = 1; i < out.size(); i++) {
            assertThat(out.get(i).start()).isGreaterThanOrEqualTo(out.get(i - 1).end() + ScreenText.GAP);
        }
    }

    private static Outline outline(String question) {
        return new Outline(60, List.of(), new Spine(null, List.of(), List.of(), null, List.of(
                new Person("Truman", "a cheerful man", "meet", true, List.of()),
                new Person("Meryl", "his wife", "meet", false, List.of()),
                new Person("Nobody", "never said", "meet", false, List.of())), null, question, "idea", "answer", null,
                List.of()));
    }

    /** Half a second a word, half a second between scenes. */
    private static Alignment aligned(List<Scene> scenes) {
        List<Word> words = new ArrayList<>();
        List<SceneSpan> spans = new ArrayList<>();
        double cursor = 0;
        for (Scene scene : scenes) {
            double start = cursor;
            for (String word : scene.words()) {
                words.add(new Word(word, cursor, cursor + 0.45, scene.id()));
                cursor += 0.5;
            }
            cursor += 0.5;
            spans.add(new SceneSpan(scene.id(), start, cursor));
        }
        return new Alignment("test", cursor, words, spans);
    }
}
