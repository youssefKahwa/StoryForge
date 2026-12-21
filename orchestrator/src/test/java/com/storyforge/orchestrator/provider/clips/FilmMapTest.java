package com.storyforge.orchestrator.provider.clips;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.provider.clips.FilmMap.Found;
import com.storyforge.orchestrator.provider.clips.FilmMap.Range;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FilmMapTest {

    private static final List<FilmLines.Line> LINES = List.of(new FilmLines.Line(100, 102.5, "Do something!"),
            new FilmLines.Line(103, 105, "What's going on?"));

    @Test
    void aPartIsOneSceneOfTheFilmNeverAnAct() {
        Map<String, List<Range>> clean = FilmMap.clean(Map.of("scene_1", List.of(new Range(-5, 30),
                new Range(1000, 3000), new Range(50, 51))), 2000);
        assertThat(clean.get("scene_1")).containsExactly(new Range(0, 30), new Range(1000, 1000 + FilmMap.MAX_RANGE));
    }

    @Test
    void aMomentMustBeSaidThereAndLastALineOrTwo() {
        assertThat(FilmMap.checked(new Found(100.0, 102.5), LINES)).contains(new Range(100, 102.5));
        assertThat(FilmMap.checked(new Found(null, null), LINES)).isEmpty();
        assertThat(FilmMap.checked(new Found(300.0, 302.0), LINES)).as("no line there").isEmpty();
        assertThat(FilmMap.checked(new Found(100.0, 130.0), LINES)).as("a whole scene").isEmpty();
        assertThat(FilmMap.checked(new Found(100.0, 100.2), LINES)).as("a blip").isEmpty();
    }
}
