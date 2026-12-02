package com.storyforge.orchestrator.visual;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.MotionGraphic;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.model.ShotList.Shot;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MotionDirectorTest {

    private static Shot shot(String id, String scene, String type, double start, double end) {
        return new Shot(id, scene, type, start, end, "p", "none", "kinetic_text".equals(type) ? "card" : null, 1);
    }

    private static List<Alignment.Word> words(double from, String... text) {
        List<Alignment.Word> out = new ArrayList<>();
        double t = from;
        for (String w : text) {
            out.add(new Alignment.Word(w, t, t + 0.3, "02"));
            t += 0.4;
        }
        return out;
    }

    private static MotionDirector.Draft draft(String shot, String template, String... labels) {
        List<MotionGraphic.Item> items = new ArrayList<>();
        for (String label : labels) {
            items.add(new MotionGraphic.Item(label, "", label.toLowerCase(), null));
        }
        return new MotionDirector.Draft(shot, template, "THE CLUES", items);
    }

    @Test
    void aShortCardTakesOverTheNextShotsOfItsSceneAndItemsLandOnTheirWords() {
        ShotList shots = new ShotList(600, List.of(
                shot("s1", "02", "detail", 100, 103),
                shot("s2", "02", "kinetic_text", 103, 106),
                shot("s3", "02", "detail", 106, 109),
                shot("s4", "03", "detail", 109, 112)));
        List<Alignment.Word> said = words(103, "now", "rewind", "it", "airports", "the", "gas", "line", "bob");
        var answer = new MotionDirector.Answer(List.of(draft("s2", "evidence", "Airports", "Gas line", "Bob")));

        ShotList out = MotionDirector.apply(shots, answer, said, Map.of("02", "tense"));

        assertThat(out.shots()).extracting(Shot::id).containsExactly("s1", "s2", "s4");
        Shot animated = out.shots().get(1);
        assertThat(animated.end()).isEqualTo(109);
        assertThat(animated.animation().template()).isEqualTo("evidence");
        assertThat(animated.animation().accent()).isEqualTo("red");
        // "airports" is said at 104.2, "gas line" at 105.0, "bob" at 105.8; each appears just before its word.
        assertThat(animated.animation().items()).extracting(MotionGraphic.Item::at)
                .containsExactly(104.05, 104.85, 105.65);
    }

    @Test
    void theHookIsLeftToTheFilmAndAnimationsKeepTheirDistance() {
        ShotList shots = new ShotList(600, List.of(
                shot("a", "01", "kinetic_text", 5, 11),
                shot("b", "02", "kinetic_text", 100, 106),
                shot("c", "03", "kinetic_text", 130, 136),
                shot("d", "04", "kinetic_text", 260, 266)));
        var answer = new MotionDirector.Answer(List.of(
                draft("a", "chain", "One", "Two", "Three"),
                draft("b", "chain", "One", "Two", "Three"),
                draft("c", "chain", "One", "Two", "Three"),
                draft("d", "chain", "One", "Two", "Three")));

        ShotList out = MotionDirector.apply(shots, answer, List.of(), Map.of());

        assertThat(out.shots().stream().filter(s -> s.animation() != null).map(Shot::id))
                .containsExactly("b", "d");
        // Nothing said matched: the items spread over the shot, in order.
        assertThat(out.shots().get(1).animation().items()).extracting(MotionGraphic.Item::at)
                .isSorted().allMatch(at -> at > 100 && at < 106);
    }

    @Test
    void aFilmShotCanBecomeTheEvidenceBoardAndItsLastClueGetsTimeToBeRead() {
        ShotList shots = new ShotList(600, List.of(
                shot("f1", "08", "detail", 500, 503),
                shot("f2", "08", "character", 503, 505),
                shot("f3", "08", "detail", 505, 508)));
        // The last clue is said near the end of the first two shots: the board takes the third one too.
        List<Alignment.Word> said = words(502.0, "now", "rewind", "airports", "gas", "line", "the", "father", "left");
        var answer = new MotionDirector.Answer(List.of(draft("f1", "evidence", "Airports", "Gas line", "Father")));

        ShotList out = MotionDirector.apply(shots, answer, said, Map.of());

        assertThat(out.shots()).hasSize(1);
        Shot board = out.shots().get(0);
        assertThat(board.type()).isEqualTo("kinetic_text");
        assertThat(board.prompt()).isNull();
        assertThat(board.text()).isEqualTo("THE CLUES");
        assertThat(board.end()).isEqualTo(508);
        double lastAt = board.animation().items().get(2).at();
        assertThat(board.end() - lastAt).isGreaterThanOrEqualTo(MotionDirector.READ_SECONDS);
    }

    @Test
    void itemsStayInOrderWhenTheLastOneIsPulledEarlierToBeRead() {
        // Run 166: "bigger than the last" is said at the very end of the shot, which cannot be lengthened.
        ShotList shots = new ShotList(600, List.of(shot("c", "07", "kinetic_text", 378, 383)));
        List<Alignment.Word> said = words(380.8, "one", "painkiller", "stronger", "wear", "off", "bigger");
        var answer = new MotionDirector.Answer(List.of(draft("c", "chain", "Painkiller", "Stronger", "Wear off",
                "Bigger")));

        MotionGraphic graphic = MotionDirector.apply(shots, answer, said, Map.of()).shots().get(0).animation();

        assertThat(graphic.items()).extracting(MotionGraphic.Item::at).isSorted();
        assertThat(383 - graphic.items().get(3).at()).isGreaterThanOrEqualTo(MotionDirector.READ_SECONDS - 0.01);
    }

    @Test
    void anUnknownTemplateOrTooFewItemsKeepsThePlainCard() {
        assertThat(MotionDirector.clean(draft("s", "spiral", "A", "B", "C"))).isNull();
        assertThat(MotionDirector.clean(draft("s", "versus", "Only one"))).isNull();
        MotionGraphic cut = MotionDirector.clean(draft("s", "list", "A rule that is far too long to fit on one row",
                "Two", "Three", "Four", "Five", "Six"));
        assertThat(cut.items()).hasSize(5);
        assertThat(cut.items().get(0).label()).hasSizeLessThanOrEqualTo(MotionGraphic.MAX_LABEL);
    }

    @Test
    void calloutsRideOnTheFilmAfterTheHookKeepTheirDistanceAndAvoidAnimations() {
        MotionGraphic board = MotionDirector.clean(draft("a", "chain", "One", "Two", "Three"));
        ShotList shots = new ShotList(600, List.of(
                shot("hook", "01", "detail", 8, 11),
                shot("f1", "02", "detail", 60, 63),
                shot("f2", "02", "detail", 80, 83),
                shot("f3", "03", "detail", 120, 123),
                shot("anim", "04", "kinetic_text", 200, 206).withAnimation(board),
                shot("f4", "04", "detail", 207, 210),
                shot("map", "05", "map", 300, 303)));
        var answer = new MotionDirector.Answer(List.of(), List.of(
                new MotionDirector.CalloutDraft("hook", "my take", "Too early"),
                new MotionDirector.CalloutDraft("f2", "hot take", "Too close to the first one"),
                new MotionDirector.CalloutDraft("f1", "my take", "He was never real"),
                new MotionDirector.CalloutDraft("f3", "your call?", "Hero or villain?"),
                new MotionDirector.CalloutDraft("f4", "be honest", "Right after the animation"),
                new MotionDirector.CalloutDraft("map", "tell me", "Not on a map"),
                new MotionDirector.CalloutDraft("ghost", "tell me", "Unknown shot"),
                new MotionDirector.CalloutDraft("f1", "", "No label")));

        List<MotionDirector.Callout> out = MotionDirector.callouts(shots, answer);

        assertThat(out).extracting(MotionDirector.Callout::shotId).containsExactly("f1", "f3");
        assertThat(out).extracting(MotionDirector.Callout::label).containsExactly("MY TAKE", "YOUR CALL?");
        assertThat(MotionDirector.callouts(shots, new MotionDirector.Answer(List.of()))).isEmpty();
    }

    @Test
    void aCalloutSaysAWholeThoughtOrNothing() {
        assertThat(MotionDirector.calloutText("  He was never   real ")).isEqualTo("He was never real");
        assertThat(MotionDirector.calloutText("Right about the emptiness, wrong to let Tyler fix it"))
                .isEqualTo("Right about the emptiness, wrong to let Tyler fix it");
        assertThat(MotionDirector.calloutText("Right about the emptiness of modern life, wrong to let a terrorist "
                + "fix it for him")).isEqualTo("Right about the emptiness of modern life");
        assertThat(MotionDirector.calloutText("So, the whole film is really one long argument about who gets to "
                + "decide what a man is worth")).isEmpty();
        assertThat(MotionDirector.calloutText(null)).isEmpty();
    }

    @Test
    void aboutOneAnimationEverySeventyFiveSeconds() {
        assertThat(MotionDirector.wanted(600)).isEqualTo(8);
        assertThat(MotionDirector.wanted(480)).isEqualTo(6);
        assertThat(MotionDirector.wanted(1500)).isEqualTo(MotionDirector.MAX_ANIMATIONS);
        assertThat(MotionDirector.wanted(60)).isEqualTo(1);
    }

    @Test
    void claudesStrongestPicksWinWhenTwoAreTooCloseOrThereAreMoreThanWanted() {
        // A 2-minute video wants 2. Claude ranks "c" first; "b" is too close to it; "a" and "d" are spares.
        ShotList shots = new ShotList(120, List.of(
                shot("a", "01", "detail", 20, 26),
                shot("b", "02", "detail", 50, 56),
                shot("c", "02", "detail", 70, 76),
                shot("d", "03", "detail", 110, 116)));
        var answer = new MotionDirector.Answer(List.of(
                draft("c", "chain", "One", "Two", "Three"),
                draft("b", "list", "One", "Two", "Three"),
                draft("a", "evidence", "One", "Two", "Three"),
                draft("d", "chain", "One", "Two", "Three")));

        ShotList out = MotionDirector.apply(shots, answer, List.of(), Map.of());

        assertThat(out.shots().stream().filter(s -> s.animation() != null).map(Shot::id))
                .containsExactly("a", "c");
    }
}
