package com.storyforge.orchestrator.provider.clips;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class FilmFilesTest {

    @Test
    void aFileIsTheFilmWhenItsNameHoldsTheTitleAndTheYear() {
        assertThat(FilmFiles.matches("The.Truman.Show.1998.1080p.BluRay.mkv", "The Truman Show (1998)")).isTrue();
        assertThat(FilmFiles.matches("Truman Show.mp4", "The Truman Show (1998)")).isTrue();
        assertThat(FilmFiles.matches("the_truman_show_(1998)_[some.site].mp4", "The Truman Show (1998)")).isTrue();
        assertThat(FilmFiles.matches("The Truman Show 2005 remake.mp4", "The Truman Show (1998)")).isFalse();
        assertThat(FilmFiles.matches("The Show of Truman.mp4", "The Truman Show (1998)")).isFalse();
        assertThat(FilmFiles.matches("Shutter Island.mkv", "The Truman Show (1998)")).isFalse();
        assertThat(FilmFiles.matches("Its-A-Wonderful-Life.mp4", "It's a Wonderful Life (1946)")).isTrue();
    }

    @Test
    void theOwnerReadsWhyAFileWasNotUsed() {
        List<FilmFiles.Found> found = List.of(new FilmFiles.Found(Path.of("good.mp4"), null),
                new FilmFiles.Found(Path.of("film.mp4.exe.mp4"), "its content is not a video"));
        assertThat(FilmFiles.refusals(found))
                .isEqualTo("Your file \"film.mp4.exe.mp4\" was not used: its content is not a video.");
        assertThat(FilmFiles.refusals(found.subList(0, 1))).isEmpty();
    }
}
