package com.storyforge.orchestrator.api;

import com.storyforge.orchestrator.artifact.ArtifactStore;
import com.storyforge.orchestrator.artifact.RunFiles;
import com.storyforge.orchestrator.dto.ChangePartRequest;
import com.storyforge.orchestrator.dto.PartsDto;
import com.storyforge.orchestrator.dto.RunDto;
import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.AssetManifest;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.provider.render.ChannelIdents;
import com.storyforge.orchestrator.qa.QaService;
import com.storyforge.orchestrator.revision.PartChange;
import com.storyforge.orchestrator.revision.PartService;
import com.storyforge.orchestrator.revision.RunVersions;
import com.storyforge.orchestrator.run.RunQueryService;
import com.storyforge.orchestrator.run.RunService;
import com.storyforge.orchestrator.run.RunStatus;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.worker.PartEditor;
import com.storyforge.orchestrator.stage.worker.VisualPlanStage;
import jakarta.validation.Valid;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The parts of a finished video: see them, change an interval, then keep it, go back or try again. */
@RestController
@RequestMapping("/api/runs/{runId}/parts")
public class PartController {

    private final PartService parts;
    private final RunService runs;
    private final RunQueryService queries;
    private final ArtifactStore artifacts;
    private final RunVersions versions;

    public PartController(PartService parts, RunService runs, RunQueryService queries, ArtifactStore artifacts,
                          RunVersions versions) {
        this.parts = parts;
        this.runs = runs;
        this.queries = queries;
        this.artifacts = artifacts;
        this.versions = versions;
    }

    @GetMapping
    public PartsDto list(@PathVariable long runId) {
        RunStatus status = runs.get(runId).getStatus();
        RunFiles files = artifacts.forRun(runId);
        PartChange change = parts.current(runId).orElse(null);
        // While a change is being made the finished list of pictures is the saved one.
        String saved = change == null || files.exists(Stage.ASSETS, "assets.json") ? ""
                : RunVersions.DIR + "/" + change.version() + "/";
        AssetManifest assets = files.readRoot(saved + "assets/assets.json", AssetManifest.class)
                .orElseThrow(() -> new NotFoundException("This run has no finished parts yet"));
        ChannelIdents.Timeline idents = files.exists(Stage.ASSEMBLE, ChannelIdents.TIMELINE)
                ? files.read(Stage.ASSEMBLE, ChannelIdents.TIMELINE, ChannelIdents.Timeline.class)
                : change == null ? null : files.readRoot(RunVersions.DIR + "/" + change.version() + "/assemble/"
                        + ChannelIdents.TIMELINE, ChannelIdents.Timeline.class).orElse(null);
        boolean ready = status != RunStatus.RUNNING && status != RunStatus.QUEUED
                && files.exists(Stage.ASSEMBLE, QaService.VIDEO);
        PartEditor.Result result = change != null && files.exists(Stage.ASSETS, PartEditor.RESULT)
                ? files.read(Stage.ASSETS, PartEditor.RESULT, PartEditor.Result.class) : null;
        return PartsDto.from(PartService.parts(files.read(Stage.VISUAL_PLAN, VisualPlanStage.SHOTLIST, ShotList.class),
                assets), files.read(Stage.ALIGN, "alignment.json", Alignment.class), idents, change, ready, result,
                versions.list(files));
    }

    @PostMapping("/change")
    public RunDto change(@PathVariable long runId, @Valid @RequestBody ChangePartRequest request) {
        if (request.shot() == null) {
            throw new IllegalArgumentException("Pick a part first");
        }
        parts.change(runId, request.shot(), request.lastShot() == null ? request.shot() : request.lastShot(),
                request.look(), request.note());
        return queries.summary(runId);
    }

    @PostMapping("/again")
    public RunDto again(@PathVariable long runId, @Valid @RequestBody ChangePartRequest request) {
        parts.again(runId, request.look(), request.note());
        return queries.summary(runId);
    }

    @PostMapping("/keep")
    public RunDto keep(@PathVariable long runId) {
        parts.keep(runId);
        return queries.summary(runId);
    }

    @PostMapping("/back")
    public RunDto back(@PathVariable long runId) {
        parts.back(runId);
        return queries.summary(runId);
    }

    @PostMapping("/versions/{number}/restore")
    public RunDto restore(@PathVariable long runId, @PathVariable int number) {
        parts.restore(runId, number);
        return queries.summary(runId);
    }

    @GetMapping("/old-video")
    public ResponseEntity<Resource> oldVideo(@PathVariable long runId) {
        Path video = parts.oldVideo(runId).orElseThrow(() -> new NotFoundException("No older video is kept"));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("video/mp4"))
                .body(new FileSystemResource(video));
    }

    @GetMapping("/{shot}/frame")
    public ResponseEntity<Resource> frame(@PathVariable long runId, @PathVariable String shot) {
        Path frame = parts.frame(runId, shot).orElseThrow(() -> new NotFoundException("No picture for " + shot));
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS)).body(new FileSystemResource(frame));
    }
}
