package com.storyforge.orchestrator.stage.worker;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.model.ShotList.Shot;
import java.util.List;
import org.junit.jupiter.api.Test;

class FilmMomentsTest {

    private static Shot shot(String id, String scene, double start, double end) {
        return new Shot(id, scene, "scene", start, end, "", "none", null, 1, null);
    }

    @Test
    void theMomentIsShownOnItsScenesLastShotWhenTheLengthsAgree() {
        ShotList shots = new ShotList(30, List.of(shot("shot_001", "03", 0, 6), shot("shot_002", "04", 6, 12),
                shot("shot_003", "04", 12, 15), shot("shot_004", "05", 15, 30)));
        var moment = new FilmMoments.Moment("04", "the telegraph", "narrate/film_04.mp4", "narrate/film_04.wav", 3.0,
                "your copy", "", 2);
        assertThat(FilmMoments.shotOf(shots, moment)).get().extracting(Shot::id).isEqualTo("shot_003");
        var longer = new FilmMoments.Moment("04", "x", "v", "a", 5.0, "s", "", 0);
        assertThat(FilmMoments.shotOf(shots, longer)).as("the plan was made for another length").isEmpty();
        assertThat(FilmMoments.shotOf(shots, new FilmMoments.Moment("09", "x", "v", "a", 3, "s", "", 0))).isEmpty();
    }

    @Test
    void aSceneClipIsSearchedByTheMomentsWords() {
        assertThat(FilmMoments.keywords("Meryl looking up at the ceiling and crying out \"Do something!\", 3s"))
                .isEqualTo("Do something!");
        assertThat(FilmMoments.keywords("Truman at the exit door, smiling up at the sky"))
                .isEqualTo("Truman exit door smiling");
    }
}
