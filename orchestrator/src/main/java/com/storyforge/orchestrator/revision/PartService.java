package com.storyforge.orchestrator.revision;

import com.storyforge.orchestrator.artifact.ArtifactStore;
import com.storyforge.orchestrator.artifact.RunFiles;
import com.storyforge.orchestrator.media.FfmpegService;
import com.storyforge.orchestrator.dto.PartsDto;
import com.storyforge.orchestrator.model.AssetManifest;
import com.storyforge.orchestrator.model.AssetManifest.Asset;
import com.storyforge.orchestrator.model.FootageCut;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.model.ShotList.Shot;
import com.storyforge.orchestrator.provider.clips.FilmClipFinder;
import com.storyforge.orchestrator.provider.render.ChannelIdents;
import com.storyforge.orchestrator.qa.QaService;
import com.storyforge.orchestrator.run.Run;
import com.storyforge.orchestrator.run.RunService;
import com.storyforge.orchestrator.run.RunState;
import com.storyforge.orchestrator.run.RunStatus;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.worker.VisualPlanStage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;

/**
 * Changes only a part of a finished video. The owner sees the video cut into its parts, picks a first and a last one,
 * and the app makes new pictures for those only. The result waits for them: Keep, Go back or Try again.
 */
@Service
public class PartService {

    /** What one picture of the video covers: one shot, or the shots one animation plays over. */
    public record Part(List<Shot> shots, Asset asset) {
        public double start() {
            return shots.get(0).start();
        }

        public double end() {
            return shots.get(shots.size() - 1).end();
        }
    }

    private static final Logger log = LoggerFactory.getLogger(PartService.class);
    private static final String CONTENT = "render-cache/content_16x9.mp4";
    private static final String FRAMES = "render-cache/frames";
    private static final int FRAME_WIDTH = 320;
    /** The page asks for every frame at once. */
    private final Semaphore frameJobs = new Semaphore(2);

    private final RunService runs;
    private final ArtifactStore artifacts;
    private final RevisionRepository revisions;
    private final RunVersions versions;
    private final FfmpegService ffmpeg;

    public PartService(RunService runs, ArtifactStore artifacts, RevisionRepository revisions, RunVersions versions,
                       FfmpegService ffmpeg) {
        this.runs = runs;
        this.artifacts = artifacts;
        this.revisions = revisions;
        this.versions = versions;
        this.ffmpeg = ffmpeg;
    }

    /** The parts in order: an animation over several shots is one picture, so it is one part. */
    public static List<Part> parts(ShotList shots, AssetManifest assets) {
        Map<String, Asset> byShot = new HashMap<>();
        assets.assets().forEach(asset -> byShot.put(asset.shotId(), asset));
        List<Part> out = new ArrayList<>();
        for (Shot shot : shots.shots()) {
            Asset asset = byShot.get(shot.id());
            Part last = out.isEmpty() ? null : out.get(out.size() - 1);
            String scene = sceneId(asset);
            if (last != null && scene != null && scene.equals(sceneId(last.asset()))) {
                List<Shot> joined = new ArrayList<>(last.shots());
                joined.add(shot);
                out.set(out.size() - 1, new Part(List.copyOf(joined), last.asset()));
            } else {
                out.add(new Part(List.of(shot), asset));
            }
        }
        return out;
    }

    /** Made before the drawings: it has animations, a host, maps or text cards the app no longer makes. */
    static boolean oldStyle(RunFiles files) {
        return files.read(Stage.ASSETS, "assets.json", AssetManifest.class).assets().stream()
                .anyMatch(asset -> asset.scene() != null || List.of("host", "map", "scene").contains(
                        String.valueOf(asset.media())));
    }

    private static String sceneId(Asset asset) {
        return asset == null || asset.scene() == null ? null : asset.scene().id();
    }

    /** The parts from the one holding {@code first} to the one holding {@code last}, whichever was clicked first. */
    static List<Part> interval(List<Part> parts, String first, String last) {
        int a = indexOf(parts, first);
        int b = indexOf(parts, last);
        return parts.subList(Math.min(a, b), Math.max(a, b) + 1);
    }

    private static int indexOf(List<Part> parts, String shot) {
        for (int i = 0; i < parts.size(); i++) {
            if (parts.get(i).shots().stream().anyMatch(s -> s.id().equals(shot))) {
                return i;
            }
        }
        throw new IllegalArgumentException("Unknown part " + shot);
    }

    public Optional<PartChange> current(long runId) {
        return artifacts.forRun(runId).readRoot(PartChange.FILE, PartChange.class);
    }

    /** Saves the video as it is and queues new pictures for the interval. */
    public Run change(long runId, String first, String last, String look, String note) {
        Run run = idle(runId);
        RunFiles files = artifacts.forRun(runId);
        RevisionService.refuseIfLive(files);
        if (current(runId).isPresent()) {
            throw new IllegalStateException("Press Keep or Go back for the last change first");
        }
        if (!files.exists(Stage.ASSETS, "assets.json") || !files.exists(Stage.ASSEMBLE, QaService.VIDEO)) {
            throw new IllegalStateException("The video is not finished yet");
        }
        checkLook(look);
        if (oldStyle(files)) {
            throw new IllegalStateException("This video was made in the old style. Its parts can't be changed any more, "
                    + "but you can still watch, download and publish it");
        }
        ShotList shots = files.read(Stage.VISUAL_PLAN, VisualPlanStage.SHOTLIST, ShotList.class);
        List<Part> chosen = interval(parts(shots, files.read(Stage.ASSETS, "assets.json", AssetManifest.class)),
                first, last);
        List<String> ids = chosen.stream().flatMap(part -> part.shots().stream()).map(Shot::id).toList();
        double start = chosen.get(0).start();
        double end = chosen.get(chosen.size() - 1).end();
        if (ids.size() == shots.shots().size()) {
            throw new IllegalArgumentException("That is the whole video. Pick a part of it");
        }
        // As the owner sees it: in times of the finished video, the channel intro included.
        ChannelIdents.Timeline idents = files.exists(Stage.ASSEMBLE, ChannelIdents.TIMELINE)
                ? files.read(Stage.ASSEMBLE, ChannelIdents.TIMELINE, ChannelIdents.Timeline.class) : null;
        String times = clock(PartsDto.start(idents, start)) + " to " + clock(PartsDto.end(idents, end));
        RunVersions.Version saved = versions.save(files, run, "the new pictures from " + times);
        Revision revision = new Revision(runId, RevisionKind.PART, ids.get(0) + ".." + ids.get(ids.size() - 1), start,
                times + (note == null || note.isBlank() ? "" : ": " + note.strip()));
        revision.mark(RevisionStatus.QUEUED, null);
        revision = revisions.save(revision);
        PartChange change = new PartChange(revision.getId(), saved.number(), start, end, ids, look, note, 1, List.of(),
                List.of());
        log.info("Run {}: new pictures ({}) for {} shot(s), {} to {}", runId, look, ids.size(), clock(start), clock(end));
        return start(runId, files, change);
    }

    /** The same part once more: what was just shown cannot come back. */
    public Run again(long runId, String look, String note) {
        idle(runId);
        RunFiles files = artifacts.forRun(runId);
        PartChange change = waiting(runId);
        checkLook(look);
        List<FootageCut> shown = new ArrayList<>();
        if (files.exists(Stage.ASSETS, FilmClipFinder.CUTS)) {
            Map<String, List<FootageCut>> cuts = files.read(Stage.ASSETS, FilmClipFinder.CUTS,
                    new TypeReference<Map<String, List<FootageCut>>>() { });
            change.shots().forEach(shot -> shown.addAll(cuts.getOrDefault(shot, List.of())));
        }
        List<String> ideas = files.exists(Stage.ASSETS, "assets.json")
                ? files.read(Stage.ASSETS, "assets.json", AssetManifest.class).assets().stream()
                        .filter(asset -> change.shots().contains(asset.shotId()) && asset.scene() != null)
                        .map(asset -> asset.scene().idea()).filter(Objects::nonNull).distinct().toList()
                : List.of();
        return start(runId, files, change.again(look, note, shown, ideas));
    }

    private Run start(long runId, RunFiles files, PartChange change) {
        files.writeRoot(PartChange.FILE, change);
        boolean explainer = files.read(Stage.VISUAL_PLAN, VisualPlanStage.SHOTLIST, ShotList.class).shots().stream()
                .anyMatch(shot -> shot.animation() != null && change.shots().contains(shot.id()));
        return runs.changePart(runId, explainer, "New pictures for " + clock(change.start()) + " to "
                + clock(change.end()));
    }

    /** The change stays. Title, thumbnails and Shorts, which waited for this, are made now. */
    public Run keep(long runId) {
        Run run = idle(runId);
        RunFiles files = artifacts.forRun(runId);
        PartChange change = waiting(runId);
        if (!files.exists(Stage.ASSEMBLE, QaService.VIDEO)) {
            throw new IllegalStateException("There is no new video to keep. Press Go back or Try again");
        }
        delete(files.root().resolve(PartChange.FILE));
        mark(change, RevisionStatus.APPLIED);
        versions.prune(files);
        log.info("Run {}: the new part is kept", runId);
        return run.getState() == RunState.QA_PASSED ? runs.resume(runId) : run;
    }

    /** The video as it was before the change, exactly. */
    public Run back(long runId) {
        idle(runId);
        RunFiles files = artifacts.forRun(runId);
        PartChange change = waiting(runId);
        RunVersions.Version version = versions.restore(files, change.version());
        delete(files.root().resolve(PartChange.FILE));
        Run run = runs.restore(runId, version.state(), version.status(), version.reason(), version.finishedAt());
        versions.drop(files, change.version());
        mark(change, RevisionStatus.UNDONE);
        log.info("Run {}: back to the video before the change", runId);
        return run;
    }

    /** An earlier version of the video, after changes that were kept. The video as it is now is saved first. */
    public Run restore(long runId, int number) {
        Run now = idle(runId);
        RunFiles files = artifacts.forRun(runId);
        RevisionService.refuseIfLive(files);
        if (current(runId).isPresent()) {
            throw new IllegalStateException("Press Keep or Go back for the last change first");
        }
        if (versions.list(files).stream().noneMatch(v -> v.number() == number)) {
            throw new IllegalArgumentException("Version " + number + " does not exist");
        }
        versions.save(files, now, "going back to version " + number);
        RunVersions.Version version = versions.restore(files, number);
        Run run = runs.restore(runId, version.state(), version.status(), version.reason(), version.finishedAt());
        versions.drop(files, number);
        versions.prune(files);
        log.info("Run {}: back to version {}", runId, number);
        return run;
    }

    /** The video before the change that waits for the owner. */
    public Optional<Path> oldVideo(long runId) {
        RunFiles files = artifacts.forRun(runId);
        return current(runId).map(change -> versions.dir(files, change.version()).resolve(Stage.ASSEMBLE.folder())
                .resolve(QaService.VIDEO)).filter(Files::isRegularFile);
    }

    /** What is on screen in the middle of a part, as a small picture; made once per render. */
    public Optional<Path> frame(long runId, String shotId) {
        RunFiles files = artifacts.forRun(runId);
        Path video = files.root().resolve(CONTENT);
        if (!Files.isRegularFile(video) || !files.exists(Stage.VISUAL_PLAN, VisualPlanStage.SHOTLIST)) {
            return Optional.empty();
        }
        Optional<Part> part = files.exists(Stage.ASSETS, "assets.json")
                ? parts(files.read(Stage.VISUAL_PLAN, VisualPlanStage.SHOTLIST, ShotList.class),
                        files.read(Stage.ASSETS, "assets.json", AssetManifest.class)).stream()
                        .filter(p -> p.shots().get(0).id().equals(shotId)).findFirst()
                : Optional.empty();
        if (part.isEmpty()) {
            return Optional.empty();
        }
        double at = (part.get().start() + part.get().end()) / 2;
        try {
            Path dir = files.root().resolve(FRAMES);
            Path frame = dir.resolve(shotId + "_" + Files.getLastModifiedTime(video).toMillis() + "_"
                    + Math.round(at * 100) + ".jpg");
            if (Files.isRegularFile(frame)) {
                return Optional.of(frame);
            }
            Files.createDirectories(dir);
            frameJobs.acquire();
            try {
                if (!Files.isRegularFile(frame)) {
                    ffmpeg.ffmpeg(List.of("-y", "-loglevel", "error", "-ss", String.format(Locale.ROOT, "%.3f", at),
                            "-i", video.toString(), "-frames:v", "1", "-vf", "scale=" + FRAME_WIDTH + ":-2", "-q:v",
                            "4", frame.toString()));
                }
            } finally {
                frameJobs.release();
            }
            return Optional.of(frame).filter(Files::isRegularFile);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (IOException | RuntimeException e) {
            log.debug("Run {}: no frame for {}: {}", runId, shotId, e.getMessage());
            return Optional.empty();
        }
    }

    private Run idle(long runId) {
        Run run = runs.get(runId);
        if (run.getStatus() == RunStatus.RUNNING || run.getStatus() == RunStatus.QUEUED) {
            throw new IllegalStateException("Run " + runId + " is still working; wait until it finishes");
        }
        return run;
    }

    private PartChange waiting(long runId) {
        return current(runId).orElseThrow(() -> new IllegalStateException("No changed part is waiting"));
    }

    private static void checkLook(String look) {
        if (look == null || !PartChange.LOOKS.contains(look)) {
            throw new IllegalArgumentException("Choose one of " + PartChange.LOOKS);
        }
    }

    private void mark(PartChange change, RevisionStatus status) {
        revisions.findById(change.revisionId()).ifPresent(revision -> {
            revision.mark(status, null);
            revisions.save(revision);
        });
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String clock(double seconds) {
        long s = (long) seconds;
        return s / 60 + ":" + String.format(Locale.ROOT, "%02d", s % 60);
    }
}
