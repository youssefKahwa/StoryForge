package com.storyforge.orchestrator.stage.worker;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Outline;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ClipCoverageTest {

    private static Outline.Beat beat(String id, String summary) {
        return new Outline.Beat(id, null, 60, 150, summary, List.of(), null, List.of());
    }

    private static final List<Outline.Beat> PARTS = List.of(beat("meet", "Meet Truman. He sells insurance."),
            beat("scene_1", "The red sweater in the basement. Then the beach."), beat("scene_2", "His father."),
            beat("ending", "The boat hits the sky."));

    @Test
    void fewerThanHalfThePartsStopTheVideoUnlessTheOwnerSaidGoOn() {
        var report = ClipCoverage.report("The Truman Show (1998)", "clips found online", PARTS, Set.of("meet"), "");
        assertThat(report.share()).isEqualTo(0.25);
        assertThat(ClipCoverage.stops(report, false, false)).isTrue();
        assertThat(ClipCoverage.stops(report, false, true)).as("Go on with drawings").isFalse();
        assertThat(ClipCoverage.stops(report, true, false)).as("the owner's own copy").isFalse();
        var half = ClipCoverage.report("F", "clips found online", PARTS, Set.of("meet", "ending"), "");
        assertThat(ClipCoverage.stops(half, false, false)).isFalse();
    }

    @Test
    void theMessageSaysWhichPartsAreMissingAndWhatToDo() {
        var report = ClipCoverage.report("The Truman Show (1998)", "none", PARTS, Set.of("meet"),
                "Your file \"x.mp4\" was not used: its content is not a video.");
        String message = ClipCoverage.message(report, Path.of("C:/data/library/films"));
        assertThat(message).startsWith("Few film clips: only 1 of 4 parts")
                .contains("scene 1 (The red sweater in the basement.)", "scene 2 (His father.)", "the ending",
                        "Put the film in", "Go on with drawings", "was not used: its content is not a video")
                .doesNotContain("meeting the main person");
    }
}
