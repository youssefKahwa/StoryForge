package com.storyforge.orchestrator.provider.clips;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class FilmClipFinderTest {

    @Test
    void storySearchesNameTheWorkAndAreMadeOnce() {
        List<String> searches = Arrays.asList("Marla tourist scene", "fight club Bob hug scene", " ", null,
                "Marla tourist scene", "Ikea scene");

        assertThat(FilmClipFinder.storyQueries("Fight Club", searches, Set.of("Fight Club Ikea scene")))
                .containsExactly("Fight Club Marla tourist scene", "fight club Bob hug scene");
        assertThat(FilmClipFinder.storyQueries("Fight Club", null, Set.of())).isEmpty();
    }
}
