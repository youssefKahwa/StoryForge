package com.storyforge.orchestrator.run;

import com.storyforge.orchestrator.api.NotFoundException;
import com.storyforge.orchestrator.artifact.ArtifactStore;
import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.format.VideoFormat;
import com.storyforge.orchestrator.dto.CreateRunRequest;
import com.storyforge.orchestrator.revision.PartChange;
import com.storyforge.orchestrator.settings.Preferences;
import com.storyforge.orchestrator.settings.PreferencesService;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.topic.SeedTopic;
import com.storyforge.orchestrator.topic.SeedTopicService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RunService {

    private static final int MAX_REASON = 2000;

    private final RunRepository repository;
    private final SeedTopicService seedTopics;
    private final ArtifactStore artifacts;
    private final StoryForgeProperties properties;
    private final PreferencesService preferences;
    private final String profile;
    private final com.storyforge.orchestrator.stage.StageExecutionRepository executions;

    public RunService(RunRepository repository, SeedTopicService seedTopics, ArtifactStore artifacts,
                      StoryForgeProperties properties, PreferencesService preferences, Environment environment,
                      com.storyforge.orchestrator.stage.StageExecutionRepository executions) {
        this.executions = executions;
        this.preferences = preferences;
        this.repository = repository;
        this.seedTopics = seedTopics;
        this.artifacts = artifacts;
        this.properties = properties;
        String[] active = environment.getActiveProfiles();
        this.profile = active.length == 0 ? "default" : String.join(",", active);
    }

    @Transactional(readOnly = true)
    public List<Run> list() {
        return repository.findAllByOrderByCreatedAtDesc();
    }

    @Transactional(readOnly = true)
    public Run get(long id) {
        return repository.findById(id).orElseThrow(() -> new NotFoundException("Run " + id + " not found"));
    }

    @Transactional
    public Run create(CreateRunRequest request) {
        Run run = new Run();
        if (request.seedTopicId() != null) {
            SeedTopic seed = seedTopics.get(request.seedTopicId());
            run.setSeedTopicId(seed.getId());
            run.setTopicTitle(seed.getTitle());
            run.setLanguage(seed.getLanguage());
            seedTopics.markUsed(seed.getId());
        } else if (request.topicTitle() != null && !request.topicTitle().isBlank()) {
            run.setTopicTitle(request.topicTitle().trim());
            run.setLanguage(request.language() != null ? request.language() : properties.defaults().language());
        } else {
            throw new IllegalArgumentException("Either seedTopicId or topicTitle is required");
        }
        // The channel makes one kind of video; the older formats only exist for old videos.
        run.setFormat(VideoFormat.FILM_QUESTION);
        run.setInspirationId(request.inspirationId());
        String seedNotes = request.seedTopicId() != null ? seedTopics.get(request.seedTopicId()).getNotes() : null;
        run.setAngle(blankToNull(request.angle()) != null ? blankToNull(request.angle()) : blankToNull(seedNotes));
        run.setVoice(blankToNull(request.voice()) != null ? blankToNull(request.voice())
                : preferences.saved().map(Preferences::defaultVoice).orElse(null));
        Instant now = Instant.now();
        int requested = request.targetMinutes() != null
                ? (int) Math.round(request.targetMinutes() * 60)
                : preferences.saved().map(p -> (int) Math.round(p.defaultMinutes() * 60))
                        .orElse(properties.defaults().targetSeconds());
        // Long-form videos are at least 8 minutes: below that YouTube allows no mid-roll ads.
        int target = Math.max(properties.defaults().minSeconds(), requested);
        run.setTargetSeconds(target);
        run.setRequestedSeconds(target);
        run.setProfile(profile);
        run.setState(RunState.CREATED);
        run.setStatus(RunStatus.QUEUED);
        run.setCreatedAt(now);
        run.setUpdatedAt(now);
        return repository.save(run);
    }

    @Transactional
    public Optional<Long> claimNextQueued() {
        return repository.findFirstByStatusOrderByCreatedAtAsc(RunStatus.QUEUED).map(run -> {
            Instant now = Instant.now();
            run.setStatus(RunStatus.RUNNING);
            run.setStatusReason(null);
            run.setUpdatedAt(now);
            if (run.getStartedAt() == null) {
                run.setStartedAt(now);
            }
            return run.getId();
        });
    }

    @Transactional
    public void advance(long id, RunState state) {
        Run run = get(id);
        run.setState(state);
        run.setUpdatedAt(Instant.now());
    }

    /** The outline chose the video's length: every later stage (script, trim, time-fit, QA) follows it. */
    @Transactional
    public void updateTargetSeconds(long id, int seconds) {
        Run run = get(id);
        if (run.getRequestedSeconds() == null) {
            run.setRequestedSeconds(run.getTargetSeconds());
        }
        run.setTargetSeconds(seconds);
        run.setUpdatedAt(Instant.now());
    }

    @Transactional
    public void complete(long id) {
        finish(id, RunStatus.COMPLETED, null);
    }

    @Transactional
    public void fail(long id, Stage stage, String reason) {
        finish(id, RunStatus.FAILED, stage.folder() + ": " + reason);
    }

    @Transactional
    public void block(long id, Stage stage, String reason) {
        finish(id, RunStatus.BLOCKED, stage.folder() + ": " + reason);
    }

    @Transactional
    public void requeue(long id, String reason) {
        Run run = get(id);
        run.setStatus(RunStatus.QUEUED);
        run.setStatusReason(truncate(reason));
        run.setUpdatedAt(Instant.now());
    }

    @Transactional
    public Run cancel(long id) {
        Run run = get(id);
        if (run.getStatus() == RunStatus.COMPLETED) {
            throw new IllegalStateException("Run " + id + " is already completed");
        }
        run.setStatus(RunStatus.CANCELLED);
        run.setStatusReason("Cancelled by owner");
        run.setUpdatedAt(Instant.now());
        return run;
    }

    @Transactional
    public Run resume(long id) {
        Run run = get(id);
        if (!run.getStatus().isResumable()) {
            throw new IllegalStateException("Run " + id + " is " + run.getStatus() + " and cannot be resumed");
        }
        run.setStatus(RunStatus.QUEUED);
        run.setStatusReason(null);
        run.setFinishedAt(null);
        run.setUpdatedAt(Instant.now());
        return run;
    }

    /** "Go on with drawings": the video goes on without the film where it has no clips. */
    @Transactional
    public Run goOnWithDrawings(long id) {
        artifacts.forRun(id).writeRoot(com.storyforge.orchestrator.stage.worker.ClipCoverage.DRAWINGS_OK,
                java.util.Map.of("at", Instant.now().toString()));
        return resume(id);
    }

    @Transactional
    public Run rerunFrom(long id, Stage stage, boolean fresh) {
        Run run = get(id);
        if (run.getStatus() == RunStatus.RUNNING) {
            throw new IllegalStateException("Run " + id + " is running; cancel it first");
        }
        artifacts.delete(id, stage.andLater());
        deleteRunFile(id, PartChange.FILE);
        run.setState(stage.from());
        run.setStatus(RunStatus.QUEUED);
        run.setStatusReason("Re-run from " + stage.folder() + (fresh ? " (fresh)" : ""));
        run.setFinishedAt(null);
        if (fresh) {
            run.setCacheSalt(run.getCacheSalt() + 1);
        }
        run.setUpdatedAt(Instant.now());
        return run;
    }

    /**
     * Queues new pictures for the shots of the run's {@link PartChange}. Everything up to the visual plan stays, and so
     * do the other pictures and, unless an explainer with its own sounds is replaced, the sound.
     */
    @Transactional
    public Run changePart(long id, boolean sound, String reason) {
        Run run = get(id);
        deleteRunFile(id, "assets/assets.json");
        List<Stage> again = new ArrayList<>(Stage.ASSEMBLE.andLater());
        if (sound) {
            again.add(Stage.AUDIO_MIX);
        }
        artifacts.delete(id, again);
        run.setState(Stage.ASSETS.from());
        run.setStatus(RunStatus.QUEUED);
        run.setStatusReason(truncate(reason));
        run.setFinishedAt(null);
        run.setUpdatedAt(Instant.now());
        return run;
    }

    /** The run as far as it was when a saved version was made. */
    @Transactional
    public Run restore(long id, RunState state, RunStatus status, String reason, Instant finishedAt) {
        Run run = get(id);
        run.setState(state);
        run.setStatus(status);
        run.setStatusReason(reason);
        run.setFinishedAt(finishedAt);
        run.setUpdatedAt(Instant.now());
        return run;
    }

    private void deleteRunFile(long id, String name) {
        try {
            Files.deleteIfExists(artifacts.forRun(id).root().resolve(name));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Transactional
    public int recoverInterrupted() {
        List<Run> running = repository.findByStatus(RunStatus.RUNNING);
        running.forEach(run -> {
            run.setStatus(RunStatus.QUEUED);
            run.setStatusReason("Recovered after restart");
            run.setUpdatedAt(Instant.now());
            // The stage that was cut off is done with; the run starts it again as a new execution.
            executions.findByRunIdOrderByIdAsc(run.getId()).stream()
                    .filter(execution -> execution.getStatus() == com.storyforge.orchestrator.stage.StageStatus.RUNNING)
                    .forEach(execution -> {
                        execution.setStatus(com.storyforge.orchestrator.stage.StageStatus.FAILED);
                        execution.setError("Stopped by a restart of the app or the computer");
                        execution.setFinishedAt(Instant.now());
                    });
        });
        return running.size();
    }

    private void finish(long id, RunStatus status, String reason) {
        Run run = get(id);
        Instant now = Instant.now();
        run.setStatus(status);
        run.setStatusReason(truncate(reason));
        run.setUpdatedAt(now);
        run.setFinishedAt(now);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String truncate(String reason) {
        return reason == null ? null : reason.substring(0, Math.min(reason.length(), MAX_REASON));
    }
}
