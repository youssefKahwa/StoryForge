package com.storyforge.orchestrator.stage.worker;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.MotionGraphic;
import com.storyforge.orchestrator.model.Overlay;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.model.ShotList.Shot;
import com.storyforge.orchestrator.visual.MotionDirector;
import java.util.List;
import org.junit.jupiter.api.Test;

class VisualPlanStageOverlaysTest {

    private static Shot film(String id, double start, double end, String headline) {
        return new Shot(id, "01", "detail", start, end, "p", "push_in", headline, 1);
    }

    @Test
    void headlinesAndCalloutsRideOnTheFilmNeverTwoAtOnceAndNeverOnAnAnimation() {
        MotionGraphic graphic = new MotionGraphic("chain", "THE RULES",
                List.of(new MotionGraphic.Item("One", "", "one", 61.0)), "sky");
        ShotList shots = new ShotList(300, List.of(
                film("a", 20, 24, "He was never real"),
                film("b", 40, 44, null),
                film("c", 60, 66, "The rules").withAnimation(graphic),
                film("d", 90, 94, "Quoted already"),
                film("e", 120, 124, null),
                film("f", 298, 300, "At the very end")));
        List<Overlay> directed = List.of(
                new Overlay(Overlay.QUOTE, "d", 90.1, 94, "A quote", "Someone"),
                new Overlay(Overlay.LOCATION, "c", 60.2, 64, "Wilmington", null));
        List<MotionDirector.Callout> callouts = List.of(
                new MotionDirector.Callout("b", "MY TAKE", "He was the narrator all along"),
                new MotionDirector.Callout("c", "HOT TAKE", "On the animation"),
                new MotionDirector.Callout("e", "YOUR CALL?", "Hero or villain?"));

        List<Overlay> out = VisualPlanStage.overlays(shots, directed, callouts, List.of(), h -> true);

        assertThat(out).extracting(Overlay::kind).containsExactly(Overlay.HEADLINE, Overlay.CALLOUT, Overlay.QUOTE,
                Overlay.CALLOUT, Overlay.HEADLINE);
        assertThat(out).extracting(Overlay::shotId).containsExactly("a", "b", "d", "e", "f");
        Overlay headline = out.get(0);
        assertThat(headline.start()).isEqualTo(20.2);
        assertThat(headline.end()).isEqualTo(23.4);
        assertThat(headline.title()).isEqualTo("He was never real");
        Overlay callout = out.get(1);
        assertThat(callout.title()).isEqualTo("MY TAKE");
        assertThat(callout.subtitle()).isEqualTo("He was the narrator all along");
        assertThat(callout.end() - callout.start()).isCloseTo(VisualPlanStage.CALLOUT_SECONDS,
                org.assertj.core.data.Offset.offset(1e-9));
        // The last headline is cut at the end of the video.
        assertThat(out.get(4).end()).isEqualTo(300);
    }

    @Test
    void aHeadlineIsShownOnlyWhereTheNarratorSaysIt() {
        List<Alignment.Word> words = List.of(word("Back", 48.8), word("to", 49), word("Dolores", 49.5), word("again.", 50),
                word("Remember", 68.2), word("who", 68.6), word("lit", 68.8), word("that.", 69));
        ShotList shots = new ShotList(300, List.of(film("wife", 48.7, 52.7, "Who lit that?"),
                film("cigarette", 68.1, 70.5, "Who lit that?"), film("year", 90, 94, "1954")));

        assertThat(VisualPlanStage.overlays(shots, List.of(), List.of(), List.of(), h -> VisualPlanStage.said(h, words)))
                .extracting(Overlay::shotId).containsExactly("cigarette", "year");
    }

    private static Alignment.Word word(String text, double start) {
        return new Alignment.Word(text, start, start + 0.2, "01");
    }

    @Test
    void anOverlayUnderAChapterCardMovesJustPastItAndOneRunningIntoAnAnimationIsLeftOut() {
        MotionGraphic graphic = new MotionGraphic("chain", "THE RULES",
                List.of(new MotionGraphic.Item("One", "", "one", 61.0)), "sky");
        ShotList shots = new ShotList(300, List.of(
                film("h", 50, 54, "Moved past the card"),
                film("a2", 57, 60, "Runs into the animation"),
                film("anim", 60, 66, null).withAnimation(graphic),
                film("l", 120, 124, null),
                film("c", 130, 134, null)));
        List<double[]> cards = List.of(new double[] {49.7, 53.8}, new double[] {119.7, 123.8});

        List<Overlay> out = VisualPlanStage.overlays(shots,
                List.of(new Overlay(Overlay.LOCATION, "l", 120.5, 125, "Bar", null)),
                List.of(new MotionDirector.Callout("c", "MY TAKE", "Tyler is right")), cards, h -> true);

        assertThat(out).extracting(Overlay::shotId).containsExactly("h", "l", "c");
        assertThat(out.get(0).start()).isEqualTo(53.8);
        assertThat(out.get(0).end()).isEqualTo(57.0);
        assertThat(out.get(1).start()).isEqualTo(123.8);
        assertThat(out.get(1).end()).isEqualTo(128.3);
    }
}
