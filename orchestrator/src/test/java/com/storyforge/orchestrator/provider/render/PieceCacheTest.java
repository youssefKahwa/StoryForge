package com.storyforge.orchestrator.provider.render;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Edl;
import com.storyforge.orchestrator.model.Edl.EdlChapter;
import com.storyforge.orchestrator.model.Edl.EdlPunch;
import com.storyforge.orchestrator.model.Edl.EdlShot;
import com.storyforge.orchestrator.model.Edl.EdlStyle;
import com.storyforge.orchestrator.model.Overlay;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

class PieceCacheTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TempDir
    Path run;

    @BeforeEach
    void pictures() throws IOException {
        Files.createDirectories(run.resolve("assets/scenes"));
        for (String id : List.of("a", "b", "c", "d")) {
            Files.writeString(run.resolve("assets/" + id + ".mp4"), "film " + id);
        }
        Files.writeString(run.resolve("assets/scenes/b.jsx"), "one drawing");
    }

    private static EdlShot shot(String id, String type, double start, double end, String media, EdlPunch punch) {
        return new EdlShot(id, "01", type, start, end, "assets/" + id + ".mp4", "push_in", null, "cut", media, null, null,
                punch, null, "scene".equals(type) ? id : null);
    }

    /** Film, an animation, film with a punch-in, film; everything after 10 s moved by {@code later} seconds. */
    private static Edl edl(double later, List<Overlay> overlays) {
        List<EdlShot> shots = List.of(shot("a", "detail", 0, 10 + later, "clip", null),
                shot("b", "scene", 10 + later, 18 + later, "scene", null),
                shot("c", "detail", 18 + later, 28 + later, "clip", new EdlPunch(23 + later, 0.5, 0.5, 1.2)),
                shot("d", "detail", 28 + later, 40 + later, "clip", null));
        return new Edl(2, 1920, 1080, 30, 40 + later, null, shots, List.of(), List.of(), List.of(new EdlChapter(0, "One")),
                new EdlStyle(List.of(), List.of(), false), overlays, null);
    }

    private List<String> keys(Edl edl) {
        PieceCache cache = new PieceCache(run, JSON, "look");
        return FastLane.plan(edl).stream().flatMap(range -> range.designed()
                        ? List.of(cache.designed(edl, range, "code")).stream()
                        : FastLane.pieces(edl, range).stream().map(piece -> cache.plain(piece, 1920, 1080, 30)))
                .map(path -> path.getFileName().toString()).toList();
    }

    @Test
    void theSameEditHasTheSamePieces() {
        assertThat(keys(edl(0, List.of()))).isEqualTo(keys(edl(0, List.of()))).doesNotHaveDuplicates().hasSize(6);
    }

    @Test
    void anotherPictureChangesOnlyItsOwnPieces() throws IOException {
        List<String> before = keys(edl(0, List.of()));
        // "c" is drawn in two pieces, before and after its punch-in.
        Files.writeString(run.resolve("assets/c.mp4"), "another film clip");
        List<String> after = keys(edl(0, List.of()));
        assertThat(after.subList(0, 2)).isEqualTo(before.subList(0, 2));
        assertThat(after.subList(2, 4)).doesNotContainAnyElementsOf(before);
        assertThat(after.subList(4, 6)).isEqualTo(before.subList(4, 6));

        Files.writeString(run.resolve("assets/scenes/b.jsx"), "another drawing");
        List<String> redrawn = keys(edl(0, List.of()));
        assertThat(redrawn.get(1)).isNotEqualTo(after.get(1));
        assertThat(redrawn.get(0)).isEqualTo(after.get(0));
        assertThat(redrawn.subList(2, 6)).isEqualTo(after.subList(2, 6));
    }

    @Test
    void theFilmBehindAnAnimationIsPartOfIt() throws IOException {
        List<String> before = keys(edl(0, List.of()));
        Files.writeString(run.resolve("assets/a.mp4"), "another film clip");
        assertThat(keys(edl(0, List.of())).get(1)).isNotEqualTo(before.get(1));
    }

    @Test
    void piecesThatOnlyMovedAreTheSame() {
        // The first shot is 20 frames longer: its piece is new, and the animation that starts over its last frames.
        List<String> before = keys(edl(0, List.of()));
        List<String> after = keys(edl(20 / 30.0, List.of()));
        assertThat(after.get(0)).isNotEqualTo(before.get(0));
        assertThat(after.subList(2, 6)).isEqualTo(before.subList(2, 6));
    }

    @Test
    void wordsOnTheScreenArePartOfThePieceTheyAreOn() {
        Edl one = edl(0, List.of(new Overlay("headline", "d", 32, 35, "ONE", null)));
        Edl two = edl(0, List.of(new Overlay("headline", "d", 32, 35, "TWO", null)));
        List<String> a = keys(one);
        List<String> b = keys(two);
        assertThat(a).hasSameSizeAs(b);
        assertThat(a.stream().filter(key -> !b.contains(key))).hasSize(1);
    }

    @Test
    void onlyThePiecesOfRecentVideosAreKept() throws IOException {
        PieceCache cache = new PieceCache(run, JSON, "look");
        Path dir = run.resolve(PieceCache.DIR);
        Path old = Files.writeString(dir.resolve("p_old.mp4"), "x");
        Path used = Files.writeString(dir.resolve("p_used.mp4"), "x");
        Path broken = Files.writeString(dir.resolve("p_half.part.mp4"), "x");
        cache.finished(List.of(old, used));
        assertThat(broken).doesNotExist();
        for (int i = 1; i < PieceCache.RENDERS_KEPT; i++) {
            cache.finished(List.of(used));
        }
        assertThat(old).exists();
        cache.finished(List.of(used));
        assertThat(old).doesNotExist();
        assertThat(used).exists();
    }
}
