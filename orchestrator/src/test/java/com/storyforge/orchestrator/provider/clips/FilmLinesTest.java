package com.storyforge.orchestrator.provider.clips;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class FilmLinesTest {

    @Test
    void subtitlesBecomeTimedLinesWithoutStylingOrSounds() {
        String srt = "\uFEFF1\r\n00:01:02,500 --> 00:01:04,000\r\n<i>Good morning!</i>\r\n\r\n"
                + "2\n00:01:05,000 --> 00:01:07,250\n[DOOR SLAMS]\n\n"
                + "3\n00:01:08,000 --> 00:01:10,000\n- In case I don't see ya...\n- Good afternoon.\n\n"
                + "4\n00:01:11,000 --> 00:01:12,000\n{\\an8}\u266a La la la \u266a\n";
        List<FilmLines.Line> lines = FilmLines.parse(srt);
        assertThat(lines).extracting(FilmLines.Line::text)
                .containsExactly("Good morning!", "In case I don't see ya... - Good afternoon.");
        assertThat(lines.get(0).start()).isEqualTo(62.5);
        assertThat(lines.get(0).end()).isEqualTo(64.0);
    }

    @Test
    void webVttReadsToo() {
        String vtt = "WEBVTT\n\n00:02.000 --> 00:04.500\nDots and dashes.\n";
        assertThat(FilmLines.parse(vtt)).singleElement().satisfies(l -> {
            assertThat(l.start()).isEqualTo(2.0);
            assertThat(l.text()).isEqualTo("Dots and dashes.");
        });
    }

    @Test
    void signsOnlySubtitlesAreNotTheDialogue() {
        List<FilmLines.Line> few = List.of(new FilmLines.Line(1, 2, "PARIS, 1942"));
        assertThat(FilmLines.enough(few, 10)).isTrue();
        assertThat(FilmLines.enough(few, 2 * 3600)).isFalse();
        List<FilmLines.Line> mumbled = java.util.stream.IntStream.range(0, 60)
                .mapToObj(i -> new FilmLines.Line(i * 10, i * 10 + 2, i % 4 == 0 ? "They're coming to get you." : "The."))
                .toList();
        assertThat(FilmLines.enough(mumbled, 600)).as("a poor automatic transcript").isFalse();
        List<FilmLines.Line> spoken = mumbled.stream().map(l -> new FilmLines.Line(l.start(), l.end(),
                "They're coming to get you, Barbara.")).toList();
        assertThat(FilmLines.enough(spoken, 600)).isTrue();
    }

    @Test
    void theTimelineHoldsOnlyTheLinesAround() {
        List<FilmLines.Line> lines = List.of(new FilmLines.Line(10, 12, "first"), new FilmLines.Line(500, 502, "later"));
        assertThat(FilmLines.timeline(lines, 0, 100)).isEqualTo("[10.0-12.0] first\n");
        assertThat(FilmLines.timeline(lines, 1000, 2000)).isEqualTo("(nothing is said here)");
    }
}
