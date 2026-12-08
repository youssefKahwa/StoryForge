package com.storyforge.orchestrator.revision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.storyforge.orchestrator.artifact.RunFiles;
import com.storyforge.orchestrator.dto.PartsDto;
import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.AssetManifest;
import com.storyforge.orchestrator.model.AssetManifest.Asset;
import com.storyforge.orchestrator.model.AssetManifest.SceneRef;
import com.storyforge.orchestrator.model.FootageCut;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.model.ShotList.Shot;
import com.storyforge.orchestrator.provider.render.ChannelIdents.Timeline;
import com.storyforge.orchestrator.revision.PartService.Part;
import com.storyforge.orchestrator.run.Run;
import com.storyforge.orchestrator.run.RunState;
import com.storyforge.orchestrator.run.RunStatus;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

class PartServiceTest {

    private static Shot shot(int number, double start, double end) {
        return new Shot("shot_00" + number, "01", "detail", start, end, "p", "push_in", null, number);
    }

    private static Asset asset(int number, String scene) {
        return new Asset("shot_00" + number, "assets/shot_00" + number + (scene == null ? ".clip.mp4" : ".png"), "detail",
                "x", "x", null, 1, BigDecimal.ZERO, false, null, scene == null ? "clip" : "scene", null,
                scene == null ? null : new SceneRef(scene, "a drawing", "a line"));
    }

    private static final ShotList SHOTS = new ShotList(20, List.of(shot(1, 0, 5), shot(2, 5, 8), shot(3, 8, 12),
            shot(4, 12, 20)));
    private static final AssetManifest ASSETS = new AssetManifest(false, List.of(asset(1, null), asset(2, "shot_002"),
            asset(3, "shot_002"), asset(4, null)));

    @Test
    void anAnimationOverTwoShotsIsOnePart() {
        List<Part> parts = PartService.parts(SHOTS, ASSETS);
        assertThat(parts).extracting(p -> p.shots().get(0).id()).containsExactly("shot_001", "shot_002", "shot_004");
        assertThat(parts.get(1).start()).isEqualTo(5);
        assertThat(parts.get(1).end()).isEqualTo(12);
    }

    @Test
    void anIntervalGoesFromThePartOfOneClickToThePartOfTheOther() {
        List<Part> parts = PartService.parts(SHOTS, ASSETS);
        assertThat(PartService.interval(parts, "shot_004", "shot_003")).containsExactly(parts.get(1), parts.get(2));
        assertThat(PartService.interval(parts, "shot_001", "shot_001")).containsExactly(parts.get(0));
        assertThatThrownBy(() -> PartService.interval(parts, "shot_009", "shot_001"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void timesAreTimesOfTheFinishedVideoWithTheChannelIntro() {
        Alignment alignment = new Alignment("x", 20, List.of(), List.of());
        PartsDto parts = PartsDto.from(PartService.parts(SHOTS, ASSETS), alignment, new Timeline(5, 4.5, 15), null, true,
                null, List.of());
        // The intro plays between the first and the second part.
        assertThat(parts.parts()).extracting(PartsDto.PartItem::start).containsExactly(0.0, 9.5, 16.5);
        assertThat(parts.parts()).extracting(PartsDto.PartItem::end).containsExactly(5.0, 16.5, 24.5);
        assertThat(parts.parts()).extracting(PartsDto.PartItem::kind)
                .containsExactly("footage", "animated_scene", "footage");
    }

    @Test
    void tryingAgainRefusesEverythingShownSoFar() {
        FootageCut first = new FootageCut("a", 1, 2);
        FootageCut second = new FootageCut("b", 3, 2);
        PartChange change = new PartChange(1, 1, 5, 12, List.of("shot_002"), "auto", null, 1, null, null)
                .again("clips", " closer ", List.of(first), List.of("a lamp"))
                .again("animation", "", List.of(second), List.of("a door"));
        assertThat(change.attempt()).isEqualTo(3);
        assertThat(change.refused()).containsExactly(first, second);
        assertThat(change.refusedIdeas()).containsExactly("a lamp", "a door");
        assertThat(change.look()).isEqualTo("animation");
        assertThat(change.note()).isEmpty();
    }

    @Test
    void goingBackRestoresEveryFile(@TempDir Path dir) throws IOException {
        RunFiles files = new RunFiles(dir, JsonMapper.builder().build());
        write(dir, "assets/shot_001.clip.mp4", "old clip");
        write(dir, "assets/scenes/shot_002.jsx", "old drawing");
        write(dir, "assemble/final_16x9.mp4", "old video");
        write(dir, "assemble/fastlane/p_1.mp4", "a piece");
        write(dir, "package/title.txt", "old title");
        write(dir, "render-cache/content_16x9.mp4", "old content");
        write(dir, "script/script.md", "the script");
        Run run = new Run();
        run.setState(RunState.LEARNING);
        run.setStatus(RunStatus.COMPLETED);
        RunVersions versions = new RunVersions();

        RunVersions.Version saved = versions.save(files, run, "pictures 0:05 to 0:12");
        assertThat(saved.number()).isEqualTo(1);
        assertThat(versions.dir(files, 1).resolve("assemble/fastlane")).doesNotExist();

        write(dir, "assets/shot_001.clip.mp4", "new clip");
        write(dir, "assets/scenes/shot_002_1_1.jsx", "new drawing");
        write(dir, "assemble/final_16x9.mp4", "new video");
        write(dir, "render-cache/content_16x9.mp4", "new content");
        write(dir, "qa/report.json", "new report");
        Files.delete(dir.resolve("package/title.txt"));

        RunVersions.Version back = versions.restore(files, 1);
        assertThat(back.state()).isEqualTo(RunState.LEARNING);
        assertThat(back.status()).isEqualTo(RunStatus.COMPLETED);
        assertThat(dir.resolve("assets/shot_001.clip.mp4")).hasContent("old clip");
        assertThat(dir.resolve("assets/scenes/shot_002.jsx")).hasContent("old drawing");
        assertThat(dir.resolve("assets/scenes/shot_002_1_1.jsx")).doesNotExist();
        assertThat(dir.resolve("assemble/final_16x9.mp4")).hasContent("old video");
        assertThat(dir.resolve("package/title.txt")).hasContent("old title");
        assertThat(dir.resolve("render-cache/content_16x9.mp4")).hasContent("old content");
        assertThat(dir.resolve("qa")).doesNotExist();
        assertThat(dir.resolve("script/script.md")).hasContent("the script");
    }

    @Test
    void theOriginalAndTheTwoNewestVersionsAreKept(@TempDir Path dir) throws IOException {
        RunFiles files = new RunFiles(dir, JsonMapper.builder().build());
        write(dir, "assets/assets.json", "{}");
        RunVersions versions = new RunVersions();
        for (int i = 0; i < 5; i++) {
            versions.save(files, new Run(), "change " + i);
        }
        versions.prune(files);
        assertThat(versions.list(files)).extracting(RunVersions.Version::number).containsExactly(1, 4, 5);
        assertThat(versions.save(files, new Run(), "next").number()).isEqualTo(6);
    }

    private static void write(Path dir, String name, String text) throws IOException {
        Files.createDirectories(dir.resolve(name).getParent());
        Files.writeString(dir.resolve(name), text);
    }
}
