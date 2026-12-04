package com.storyforge.orchestrator.visual;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.ShotList.Shot;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SceneDirectorTest {

    private static Shot shot(String id, String scene, double start, double end) {
        return new Shot(id, scene, "detail", start, end, "p", "none", null, 1);
    }

    @Test
    void gapShotsOfOneSceneMergeUpToTwelveSecondsAndOthersStaySeparate() {
        List<Shot> shots = List.of(
                shot("s1", "04", 130, 133.8),
                shot("s2", "05", 133.8, 137.3),   // gap
                shot("s3", "05", 152.0, 156.8),   // gap, not touching s2
                shot("s4", "05", 156.8, 160.6),   // gap, joins s3
                shot("s5", "05", 160.6, 165.7),   // gap, joins: 13.7 s would be too long, starts a new moment
                shot("s6", "06", 165.7, 170.0),   // gap, another script scene
                shot("s7", "06", 170.0, 175.0));

        List<SceneDirector.Gap> gaps = SceneDirector.gaps(shots, Set.of("s2", "s3", "s4", "s5", "s6"));

        assertThat(gaps).extracting(SceneDirector.Gap::id).containsExactly("s2", "s3", "s5", "s6");
        assertThat(gaps.get(1).shots()).extracting(Shot::id).containsExactly("s3", "s4");
        assertThat(gaps.get(1).seconds()).isEqualTo(8.6, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void overTheCapTheLongestMomentsAreAnimatedInTimeOrder() {
        List<Shot> shots = new ArrayList<>();
        Set<String> ids = new java.util.HashSet<>();
        for (int i = 0; i < SceneDirector.MAX_SCENES + 3; i++) {
            double length = i == 0 ? 1 : 2 + i * 0.1;
            shots.add(shot("g" + i, "s" + i, i * 20, i * 20 + length));
            ids.add("g" + i);
        }

        List<SceneDirector.Gap> gaps = SceneDirector.gaps(shots, ids);

        assertThat(gaps).hasSize(SceneDirector.MAX_SCENES);
        assertThat(gaps).extracting(SceneDirector.Gap::id).doesNotContain("g0", "g1", "g2");
        assertThat(gaps).extracting(SceneDirector.Gap::start).isSorted();
    }

    @Test
    void theRegistryImportsEveryWorkingScene(@TempDir Path dir) throws Exception {
        Map<String, String> scenes = new LinkedHashMap<>();
        scenes.put("shot_040", "code");
        scenes.put("shot_045", "code");

        String registry = Files.readString(SceneDirector.writeRegistry(dir, scenes));

        assertThat(registry).contains("import scene0 from './shot_040.jsx';", "import scene1 from './shot_045.jsx';",
                "export const SCENES = { shot_040: scene0, shot_045: scene1 };");
        assertThat(Files.readString(SceneDirector.writeRegistry(dir, Map.of()))).contains("export const SCENES = {};");
    }

    @Test
    void aBundleErrorNamesTheSceneThatBrokeIt() {
        String message = "does not compile: Module build failed: C:\\Users\\x\\runs\\231\\assets\\scenes\\shot_045.jsx:"
                + "12:4: ERROR: Expected \")\"";
        assertThat(SceneDirector.culprits(message, Set.of("shot_040", "shot_045"))).containsExactly("shot_045");
        assertThat(SceneDirector.culprits("does not compile: out of memory", Set.of("shot_040"))).isEmpty();
    }

    @Test
    void aFlatFrameIsBlankAndADrawingIsNot(@TempDir Path dir) throws Exception {
        BufferedImage flat = new BufferedImage(120, 68, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = flat.createGraphics();
        g.setColor(new Color(26, 35, 48));
        g.fillRect(0, 0, 120, 68);
        g.dispose();
        BufferedImage drawn = new BufferedImage(120, 68, BufferedImage.TYPE_INT_RGB);
        g = drawn.createGraphics();
        g.setColor(new Color(26, 35, 48));
        g.fillRect(0, 0, 120, 68);
        g.setColor(Color.WHITE);
        g.fillRect(40, 20, 40, 28);
        g.dispose();
        Path a = dir.resolve("a.png");
        Path b = dir.resolve("b.png");
        javax.imageio.ImageIO.write(flat, "png", a.toFile());
        javax.imageio.ImageIO.write(drawn, "png", b.toFile());

        assertThat(SceneDirector.blank(List.of(a.toString(), a.toString(), a.toString()))).isTrue();
        assertThat(SceneDirector.blank(List.of(b.toString(), b.toString(), b.toString()))).isFalse();
    }

    @Test
    void withoutClaudesLineTheFirstWordsSaidAreShown() {
        SceneDirector.Gap gap = new SceneDirector.Gap("s2", "05", List.of(shot("s2", "05", 10, 14)));
        Alignment alignment = new Alignment("test", 20, List.of(
                new Alignment.Word("before", 9.5, 9.9, "05"),
                new Alignment.Word("he", 10.0, 10.2, "05"), new Alignment.Word("buys", 10.3, 10.6, "05"),
                new Alignment.Word("a", 10.7, 10.8, "05"), new Alignment.Word("sofa", 10.9, 11.3, "05"),
                new Alignment.Word("to", 11.4, 11.5, "05"), new Alignment.Word("feel", 11.6, 11.9, "05"),
                new Alignment.Word("whole", 12.0, 12.4, "05"), new Alignment.Word("after", 14.2, 14.5, "05")),
                List.of());

        assertThat(SceneDirector.line(null, gap, alignment)).isEqualTo("he buys a sofa to feel");
        assertThat(SceneDirector.line(new SceneDirector.Draft("s2", "idea", "Things own him", "x"), gap, alignment))
                .isEqualTo("Things own him");
    }

    @Test
    void scenesAreWrittenTenAtATimeAndEachCallKnowsWhatWasDrawn() {
        List<Integer> items = java.util.stream.IntStream.range(0, 23).boxed().toList();
        assertThat(SceneDirector.batches(items, SceneDirector.BATCH)).extracting(List::size).containsExactly(10, 10, 3);
        assertThat(SceneDirector.batches(List.of(), SceneDirector.BATCH)).isEmpty();

        assertThat(SceneDirector.made(List.of())).startsWith("(none yet");
        assertThat(SceneDirector.made(List.of(new SceneDirector.Draft("shot_043", " A sofa with a price tag ", null, "x"),
                new SceneDirector.Draft("shot_064", null, null, "x"))))
                .isEqualTo("- shot_043: A sofa with a price tag");
    }
}
