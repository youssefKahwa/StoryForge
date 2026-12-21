package com.storyforge.orchestrator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.storyforge.orchestrator.artifact.ArtifactStore;
import com.storyforge.orchestrator.artifact.RunFiles;
import com.storyforge.orchestrator.dto.CreateInspirationRequest;
import com.storyforge.orchestrator.dto.CreateRunRequest;
import com.storyforge.orchestrator.inspiration.Inspiration;
import com.storyforge.orchestrator.inspiration.InspirationService;
import com.storyforge.orchestrator.inspiration.InspirationStatus;
import com.storyforge.orchestrator.media.FfmpegService;
import com.storyforge.orchestrator.media.MediaInfo;
import com.storyforge.orchestrator.model.InspirationIdeas;
import com.storyforge.orchestrator.model.QaReport;
import com.storyforge.orchestrator.qa.QaService;
import com.storyforge.orchestrator.artifact.RunOverrides;
import com.storyforge.orchestrator.model.Overlay;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.model.ScheduleSlot;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.revision.Revision;
import com.storyforge.orchestrator.revision.RevisionKind;
import com.storyforge.orchestrator.revision.RevisionService;
import com.storyforge.orchestrator.revision.RevisionStatus;
import com.storyforge.orchestrator.run.QuickStartService;
import com.storyforge.orchestrator.stage.worker.VisualPlanStage;
import tools.jackson.core.type.TypeReference;
import com.storyforge.orchestrator.settings.Preferences;
import com.storyforge.orchestrator.settings.PreferencesService;
import com.storyforge.orchestrator.system.CheckResult;
import com.storyforge.orchestrator.system.SystemCheckService;
import com.storyforge.orchestrator.run.PipelineEngine;
import com.storyforge.orchestrator.run.Run;
import com.storyforge.orchestrator.run.RunService;
import com.storyforge.orchestrator.run.RunState;
import com.storyforge.orchestrator.run.RunStatus;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.worker.AudioMixStage;
import com.storyforge.orchestrator.stage.StageExecution;
import com.storyforge.orchestrator.stage.StageExecutionService;
import com.storyforge.orchestrator.stage.StageStatus;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles({"test", "mock"})
class MockPipelineE2ETest {

    @Autowired
    private RunService runs;

    @Autowired
    private PipelineEngine engine;

    @Autowired
    private ArtifactStore artifacts;

    @Autowired
    private StageExecutionService executions;

    @Autowired
    private FfmpegService ffmpeg;

    @Autowired
    private InspirationService inspirations;

    @Autowired
    private PreferencesService preferences;

    @Autowired
    private SystemCheckService systemCheck;

    @Autowired
    private RevisionService revisions;

    @Autowired
    private com.storyforge.orchestrator.run.RunLibrary library;

    @Autowired
    private com.storyforge.orchestrator.revision.PartService parts;

    @Autowired
    private QuickStartService quickStart;
    @Autowired
    private com.storyforge.orchestrator.question.QuestionService questions;

    @BeforeAll
    static void cleanDataDir() throws IOException {
        Path dir = Path.of("target", "e2e-data");
        if (Files.exists(dir)) {
            try (Stream<Path> walk = Files.walk(dir)) {
                for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
                    try {
                        Files.delete(path);
                    } catch (IOException locked) {
                        System.out.println("Could not delete (locked on Windows?): " + path);
                    }
                }
            }
        }
    }

    @Test
    void mockProfileTurnsASeedTopicIntoAVideoAndAPassingQaReport() {
        long id = runFresh("The Lighthouse Keepers of Flannan Isles");

        Run run = runs.get(id);
        assertThat(run.getStatus()).as(run.getStatusReason()).isEqualTo(RunStatus.COMPLETED);
        assertThat(run.getState()).isEqualTo(RunState.LEARNING);
        List<StageExecution> history = executions.forRun(id);
        assertThat(history).extracting(StageExecution::getStage).containsExactly(Stage.values());
        assertThat(history).allMatch(execution -> execution.getStatus() == StageStatus.SUCCEEDED);

        RunFiles files = artifacts.forRun(id);
        Path video = files.path(Stage.ASSEMBLE, QaService.VIDEO);
        MediaInfo info = ffmpeg.probe(video);
        assertThat(info.width()).isEqualTo(1920);
        assertThat(info.height()).isEqualTo(1080);
        assertThat(info.hasAudio()).isTrue();

        QaReport report = files.read(Stage.QA, "qa_report.json", QaReport.class);
        assertThat(report.checks()).filteredOn(check -> !check.passed())
                .as("failed checks").noneMatch(check -> check.severity() == QaReport.Severity.CRITICAL);
        assertThat(report.passed()).isTrue();
        assertThat(files.exists(Stage.QA, "qa_report.html")).isTrue();
        assertThat(files.exists(Stage.PACKAGE, "thumbnail.png")).isTrue();
        assertThat(files.readText(Stage.PACKAGE, "description.txt")).contains("0:00 The Signal Stops", "Sources");

        System.out.println("E2E video: " + video.toAbsolutePath());
        System.out.println("E2E QA report: " + files.path(Stage.QA, "qa_report.html").toAbsolutePath());
    }

    @Test
    void rerunningAStageReusesCachedLlmOutputsInsteadOfSpendingTokens() {
        long id = runFresh("Rerun cache check");

        runs.rerunFrom(id, Stage.SCRIPT, false);
        assertThat(runs.claimNextQueued()).contains(id);
        engine.execute(id);

        assertThat(runs.get(id).getStatus()).isEqualTo(RunStatus.COMPLETED);
        List<StageExecution> scriptRuns = executions.forRun(id).stream()
                .filter(execution -> execution.getStage() == Stage.SCRIPT).toList();
        assertThat(scriptRuns).hasSize(2);
        assertThat(scriptRuns.get(1).getProvider()).isEqualTo("mock:cache");
        assertThat(scriptRuns.get(1).getInputTokens()).isZero();
    }

    @Test
    void inspirationTranscriptBecomesIdeasAndPassesTheOriginalityGate() throws InterruptedException {
        Inspiration inspiration = inspirations.create(new CreateInspirationRequest(List.of(),
                "Hadi qissa dyal wahed lmarkab li tlef f lbhar. Kolchi ghber, w hta wahed ma 3ref chno wqe3."));
        for (int i = 0; i < 100 && inspirations.get(inspiration.getId()).getStatus() == InspirationStatus.PENDING; i++) {
            Thread.sleep(100);
        }
        assertThat(inspirations.get(inspiration.getId()).getStatus()).isEqualTo(InspirationStatus.READY);
        InspirationIdeas ideas = inspirations.ideas(inspiration.getId()).orElseThrow();
        assertThat(ideas.angles()).hasSize(3);

        long id = runs.create(new CreateRunRequest(null, ideas.topic(), null, null, null, inspiration.getId(),
                ideas.angles().get(1).angle(), "am_michael")).getId();
        assertThat(runs.claimNextQueued()).contains(id);
        engine.execute(id);

        assertThat(runs.get(id).getStatus()).as(runs.get(id).getStatusReason()).isEqualTo(RunStatus.COMPLETED);
        RunFiles files = artifacts.forRun(id);
        assertThat(files.exists(Stage.DISCOVER, "inspiration.json")).isTrue();
        QaReport report = files.read(Stage.QA, "qa_report.json", QaReport.class);
        assertThat(report.checks()).filteredOn(check -> check.id().equals("legal.originality"))
                .singleElement().satisfies(check -> {
                    assertThat(check.severity()).isEqualTo(QaReport.Severity.CRITICAL);
                    assertThat(check.passed()).isTrue();
                });
    }

    @Test
    void preferencesDriveNewRunDefaultsAndThePublishSlot() {
        Preferences base = preferences.get();
        try {
            preferences.save(new Preferences("bm_george", 12.5, base.defaultFormat(), false, 0, false, false, "low",
                    DayOfWeek.SUNDAY, "09:30", "Europe/London", null, null, null, null));
            assertThatThrownBy(() -> preferences.save(new Preferences(null, 0.2, null, false, 0, false, false,
                    "loud", null, "9h", "Mars/Olympus", null, null, null, null))).isInstanceOf(IllegalArgumentException.class);

            long id = runFresh("Preferences check");
            Run run = runs.get(id);
            assertThat(run.getVoice()).isEqualTo("bm_george");
            assertThat(run.getTargetSeconds()).isEqualTo(750);
            RunFiles files = artifacts.forRun(id);
            if (files.exists(Stage.SCHEDULE, "schedule.json")) {
                ScheduleSlot slot = files.read(Stage.SCHEDULE, "schedule.json", ScheduleSlot.class);
                ZonedDateTime at = slot.publishAt().atZone(ZoneId.of("Europe/London"));
                assertThat(at.getDayOfWeek()).isEqualTo(DayOfWeek.SUNDAY);
                assertThat(at.getHour()).isEqualTo(9);
                assertThat(at.getMinute()).isEqualTo(30);
            }
        } finally {
            preferences.reset();
        }
        assertThat(preferences.saved()).isEmpty();
    }

    @Test
    void systemCheckReportsEveryDependencyWithoutThrowing() {
        List<CheckResult> checks = systemCheck.run();
        assertThat(checks).extracting(CheckResult::key)
                .contains("claude", "ffmpeg", "media-svc", "disk", "youtube", "telegram");
        assertThat(checks).filteredOn(c -> c.key().equals("ffmpeg"))
                .allSatisfy(c -> assertThat(c.level()).isEqualTo(CheckResult.Level.OK));
    }

    @Test
    void directorAddsOnlyOverlaysTheNarrationSupports() {
        long id = runFresh("Director check");
        RunFiles files = artifacts.forRun(id);
        List<Overlay> overlays = files.read(Stage.VISUAL_PLAN, VisualPlanStage.OVERLAYS,
                new TypeReference<List<Overlay>>() { });
        assertThat(overlays).filteredOn(o -> Overlay.LOCATION.equals(o.kind())).extracting(Overlay::title)
                .containsExactly("Shore");
        assertThat(overlays).extracting(Overlay::kind).isSubsetOf(Overlay.QUESTION, Overlay.NAME, Overlay.LOCATION,
                Overlay.YEAR);
        ShotList shots = files.read(Stage.VISUAL_PLAN, VisualPlanStage.SHOTLIST, ShotList.class);
        assertThat(shots.shots().get(0).prompt()).contains("lighthouse beam going out");
        assertThat(files.readText(Stage.ASSEMBLE, "edl.json")).contains("\"overlays\"", "Shore");
    }

    @Test
    void theQuestionTheOwnerPicksOpensTheVideoAndTheFilmIsHeard() throws Exception {
        // The owner's copy of the film: ten seconds of picture and sound, its one line in a subtitle file next to it.
        java.nio.file.Path films = java.nio.file.Path.of("target/e2e-data/library/films").toAbsolutePath();
        java.nio.file.Files.createDirectories(films);
        java.nio.file.Path film = films.resolve("The Lighthouse (2019).mp4");
        if (!java.nio.file.Files.isRegularFile(film)) {
            ffmpeg.ffmpeg(List.of("-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=size=640x360:rate=30:duration=10",
                    "-f", "lavfi", "-i", "sine=frequency=440:duration=10", "-shortest", "-c:v", "libx264", "-pix_fmt",
                    "yuv420p", "-c:a", "aac", film.toString()));
        }
        java.nio.file.Files.writeString(films.resolve("The Lighthouse (2019).srt"),
                "1\n00:00:02,000 --> 00:00:04,500\nDots and dashes, all night long.\n");
        var suggested = questions.suggest("The Lighthouse (2019)", 0, List.of());
        assertThat(suggested.film()).isEqualTo("The Lighthouse (2019)");
        assertThat(suggested.questions()).hasSize(3);
        var picked = suggested.questions().get(1);

        long id = runs.create(new CreateRunRequest(null, suggested.film(), null, null, null, null, picked.angle(), null))
                .getId();
        assertThat(runs.get(id).getFormat()).isEqualTo(com.storyforge.orchestrator.format.VideoFormat.FILM_QUESTION);
        assertThat(runs.claimNextQueued()).contains(id);
        engine.execute(id);
        assertThat(runs.get(id).getStatus()).as(runs.get(id).getStatusReason()).isEqualTo(RunStatus.COMPLETED);

        RunFiles files = artifacts.forRun(id);
        assertThat(files.read(Stage.OUTLINE, "outline.json", com.storyforge.orchestrator.model.Outline.class).spine()
                .question()).isEqualTo("When is it right to stop looking?");
        var narration = files.read(Stage.NARRATE, "narration.json",
                com.storyforge.orchestrator.model.NarrationManifest.class);
        // The moment is as long as its line in the film (2.0 to 4.5 s, a breath around it): the narrator's silence too.
        assertThat(narration.toString()).contains("silenceAfterMs=3000");
        List<com.storyforge.orchestrator.stage.worker.FilmMoments.Moment> moments = files.read(Stage.NARRATE,
                com.storyforge.orchestrator.stage.worker.FilmMoments.FILE,
                new TypeReference<List<com.storyforge.orchestrator.stage.worker.FilmMoments.Moment>>() { });
        assertThat(moments).singleElement().satisfies(m -> {
            assertThat(m.scene()).isEqualTo("04");
            assertThat(m.seconds()).isEqualTo(3.0);
            assertThat(m.source()).contains("your copy");
        });
        assertThat(files.readText(Stage.AUDIO_MIX, AudioMixStage.PLAN)).contains("\"preset\" : \"film\"");
        assertThat(files.readText(Stage.ASSETS, "assets.json")).contains("The film's own moment");
        assertThatThrownBy(() -> questions.suggest(" ", 0, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ownerRevisionsRedoOnlyWhatWasPointedAt() {
        long id = runFresh("Revision check");
        revisions.add(id, RevisionKind.IMAGE, "01#1", 1.0, "make it a moonlit night, colder light");
        revisions.add(id, RevisionKind.NARRATION, "03", 20.0, "shorter and more vivid");
        revisions.add(id, RevisionKind.MUSIC, "02", null, "none");
        revisions.add(id, RevisionKind.PACKAGE, "title", null, "mention the lighthouse in the title");
        assertThatThrownBy(() -> revisions.add(id, RevisionKind.MUSIC, "02", null, "jazz"))
                .isInstanceOf(IllegalArgumentException.class);

        revisions.apply(id);
        assertThat(revisions.list(id)).extracting(Revision::getStatus).containsOnly(RevisionStatus.QUEUED);
        assertThat(runs.claimNextQueued()).contains(id);
        engine.execute(id);

        assertThat(runs.get(id).getStatus()).as(runs.get(id).getStatusReason()).isEqualTo(RunStatus.COMPLETED);
        assertThat(revisions.list(id)).extracting(Revision::getStatus).containsOnly(RevisionStatus.APPLIED);
        RunFiles files = artifacts.forRun(id);
        List<Scene> scenes = files.read(Stage.CRITIQUE, "scenes.json", new TypeReference<List<Scene>>() { });
        assertThat(scenes.stream().filter(sc -> sc.id().equals("03")).findFirst().orElseThrow().narration())
                .startsWith("It began with an ordinary crew");
        ShotList shots = files.read(Stage.VISUAL_PLAN, VisualPlanStage.SHOTLIST, ShotList.class);
        assertThat(RevisionService.byKey(shots).get("01#1").prompt()).contains("full moon");
        RunOverrides overrides = files.overrides();
        assertThat(overrides.sceneMusic()).containsEntry("02", "none");
        assertThat(overrides.packageNotes()).containsExactly("[title] mention the lighthouse in the title");
        assertThat(executions.forRun(id).stream().filter(e -> e.getStage() == Stage.SCRIPT)).hasSize(1);
    }

    @Test
    void aPartThatCannotBeChangedGoesBackToTheSameVideo() throws IOException {
        long id = runFresh("Part check");
        RunFiles files = artifacts.forRun(id);
        byte[] video = Files.readAllBytes(files.path(Stage.ASSEMBLE, QaService.VIDEO));
        String assets = files.readText(Stage.ASSETS, "assets.json");
        assertThatThrownBy(() -> parts.change(id, "shot_001", "shot_002", "nicer", null))
                .isInstanceOf(IllegalArgumentException.class);

        parts.change(id, "shot_002", "shot_001", "clips", "closer");
        assertThat(runs.get(id).getStatus()).isEqualTo(RunStatus.QUEUED);
        assertThatThrownBy(() -> parts.back(id)).isInstanceOf(IllegalStateException.class);
        assertThat(runs.claimNextQueued()).contains(id);
        engine.execute(id);

        // The mock profile has no film footage: no other clip can replace the pictures.
        assertThat(runs.get(id).getStatus()).isEqualTo(RunStatus.BLOCKED);
        assertThat(runs.get(id).getStatusReason()).contains("Nothing else fitted");
        assertThatThrownBy(() -> parts.keep(id)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> parts.change(id, "shot_001", "shot_001", "auto", null))
                .isInstanceOf(IllegalStateException.class);
        assertThat(parts.oldVideo(id)).isPresent();

        parts.back(id);
        assertThat(runs.get(id).getStatus()).isEqualTo(RunStatus.COMPLETED);
        assertThat(runs.get(id).getState()).isEqualTo(RunState.LEARNING);
        assertThat(Files.readAllBytes(files.path(Stage.ASSEMBLE, QaService.VIDEO))).isEqualTo(video);
        assertThat(files.readText(Stage.ASSETS, "assets.json")).isEqualTo(assets);
        assertThat(files.exists(Stage.PACKAGE, "thumbnail.png")).isTrue();
        assertThat(parts.current(id)).isEmpty();
        assertThat(revisions.list(id)).extracting(Revision::getStatus).containsExactly(RevisionStatus.UNDONE);
    }

    @Test
    void aVideoIsPutAwayAndDeletedWithItsFilesAndNothingElse() throws IOException {
        long kept = runFresh("Library kept");
        long id = runFresh("Library gone");
        library.shelve(List.of(kept, id), com.storyforge.orchestrator.run.RunShelf.TO_PUBLISH);
        assertThat(runs.get(kept).getShelf()).isEqualTo(com.storyforge.orchestrator.run.RunShelf.TO_PUBLISH);
        library.shelve(List.of(kept), null);
        assertThat(runs.get(kept).getShelf()).isNull();

        java.nio.file.Path dir = artifacts.forRun(id).root();
        java.nio.file.Path export = java.nio.file.Path.of(artifacts.forRun(id).read(Stage.PUBLISH, "kit.json",
                com.storyforge.orchestrator.model.PublishKit.class).exportDir());
        java.nio.file.Path keptExport = java.nio.file.Path.of(artifacts.forRun(kept).read(Stage.PUBLISH, "kit.json",
                com.storyforge.orchestrator.model.PublishKit.class).exportDir());
        assertThat(dir).isDirectory();
        assertThat(export).isDirectory();
        library.delete(id);
        assertThat(dir).doesNotExist();
        assertThat(dir.resolveSibling("deleted_" + id)).doesNotExist();
        // Two videos with the same title on one day share the folder: it stays as long as one of them is there.
        assertThat(Files.exists(export)).isEqualTo(export.equals(keptExport));
        assertThatThrownBy(() -> runs.get(id)).isInstanceOf(com.storyforge.orchestrator.api.NotFoundException.class);
        assertThat(artifacts.forRun(kept).root()).isDirectory();
        assertThat(keptExport).isDirectory();

        runs.rerunFrom(kept, Stage.PACKAGE, false);
        assertThatThrownBy(() -> library.delete(kept)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("still being made");
        assertThat(artifacts.forRun(kept).root()).isDirectory();
        runs.cancel(kept);
        library.delete(kept);
        assertThat(keptExport).doesNotExist();
    }

    @Test
    void quickStartNeedsNothingButCanTakeLinksOrATopic() throws InterruptedException {
        QuickStartService.Result fromNothing = quickStart.start(List.of(), null, null, null);
        assertThat(fromNothing.runId()).isNotNull();
        assertThat(runs.claimNextQueued()).contains(fromNothing.runId());
        engine.execute(fromNothing.runId());

        QuickStartService.Result fromText = quickStart.start(List.of(),
                "Qissa dyal wahed lmarkab li tlef f lbhar, w hta wahed ma 3ref chno wqe3.", null, "keep it eerie");
        assertThat(fromText.inspirationId()).isNotNull();
        Long started = null;
        for (int i = 0; i < 100 && started == null; i++) {
            Thread.sleep(100);
            started = runs.list().stream().filter(r -> fromText.inspirationId().equals(r.getInspirationId()))
                    .map(Run::getId).findFirst().orElse(null);
        }
        assertThat(started).as("run started by itself").isNotNull();
        assertThat(runs.get(started).getAngle()).contains("Owner notes: keep it eerie");
        assertThat(runs.claimNextQueued()).contains(started);
        engine.execute(started);
        assertThat(runs.get(started).getStatus()).isEqualTo(RunStatus.COMPLETED);
    }

    private long runFresh(String topic) {
        long id = runs.create(new CreateRunRequest(null, topic, null, null, null, null, null, null)).getId();
        assertThat(runs.claimNextQueued()).contains(id);
        engine.execute(id);
        return id;
    }
}
