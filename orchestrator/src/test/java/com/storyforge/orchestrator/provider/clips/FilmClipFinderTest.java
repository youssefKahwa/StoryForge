package com.storyforge.orchestrator.provider.clips;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.provider.media.MediaSvcClient.Trailer;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class FilmClipFinderTest {

    @Test
    void storySearchesNameTheWorkAndAreMadeOnce() {
        List<String> searches = Arrays.asList("Marla tourist scene", "fight club Bob hug scene", " ", null,
                "Marla tourist scene", "Ikea scene");

        assertThat(FilmClipFinder.storyQueries("Fight Club", searches, Set.of("Fight Club Ikea scene")))
                .containsExactly("Fight Club Marla tourist scene", "fight club Bob hug scene");
        assertThat(FilmClipFinder.storyQueries("Fight Club", null, Set.of())).isEmpty();
        // A work that was searched often enough is not searched again.
        Set<String> many = IntStream.range(0, FilmClipFinder.MAX_STORY_QUERIES_PER_WORK - 1).mapToObj(i -> "q" + i)
                .collect(Collectors.toSet());
        assertThat(FilmClipFinder.storyQueries("Fight Club", searches, many)).hasSize(1);
    }

    @Test
    void anUploadIsUsedOnlyOnceItWasSeenToCarryNoMark() {
        List<Trailer> videos = List.of(upload("clean"), upload("marked"), upload("notLookedAt"),
                upload(FootageIndex.FILM_PREFIX + "own"));

        assertThat(FilmClipFinder.clean(videos, Map.of("clean", "", "marked", "www.BANDICAM.com")))
                .extracting(Trailer::videoId).containsExactly("clean", FootageIndex.FILM_PREFIX + "own");
    }

    private static Trailer upload(String id) {
        return new Trailer(Path.of(id + ".mp4"), id, "Fight Club scene", "channel", "url", 60);
    }

    @Test
    void everyCutOfAClipIsLookedAtEarlyAndLate() {
        assertThat(FilmClipFinder.looks(List.of(2.0))).containsExactly(0.2, 0.8);
        assertThat(FilmClipFinder.looks(List.of(1.0, 1.0))).containsExactly(0.1, 0.4, 0.6, 0.9);
        assertThat(FilmClipFinder.looks(List.of())).isEmpty();
    }
}
