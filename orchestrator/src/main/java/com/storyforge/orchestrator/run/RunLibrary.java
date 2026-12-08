package com.storyforge.orchestrator.run;

import com.storyforge.orchestrator.artifact.ArtifactStore;
import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.packaging.PublishKitBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Keeps the owner's videos in order: put away for YouTube, or deleted with everything that belongs to them. */
@Service
public class RunLibrary {

    private static final Logger log = LoggerFactory.getLogger(RunLibrary.class);
    private static final String DELETED = "deleted_";
    /** A player that was just closed lets go of its file a moment later. */
    private static final int MOVE_TRIES = 6;
    private static final long MOVE_WAIT_MS = 250;

    private final RunRepository repository;
    private final RunService runs;
    private final RunWorker worker;
    private final ArtifactStore artifacts;
    private final TransactionTemplate transaction;
    private final Path exports;

    public RunLibrary(RunRepository repository, RunService runs, RunWorker worker, ArtifactStore artifacts,
                      TransactionTemplate transaction, StoryForgeProperties properties) {
        this.repository = repository;
        this.runs = runs;
        this.worker = worker;
        this.artifacts = artifacts;
        this.transaction = transaction;
        this.exports = Path.of(properties.dataDir()).toAbsolutePath().normalize().resolve("exports");
    }

    /** {@code shelf} null: back in the studio. */
    public void shelve(Collection<Long> ids, RunShelf shelf) {
        transaction.executeWithoutResult(status -> ids.forEach(id -> {
            Run run = runs.get(id);
            run.setShelf(shelf);
            repository.save(run);
        }));
    }

    /**
     * Deletes a video: its files, its ready-to-upload folder and its rows. What it cost stays in the totals, and nothing
     * on YouTube is touched. The folder is first moved aside in one step, so a file that is still open leaves the
     * video complete instead of half deleted.
     */
    public void delete(long id) {
        Run run = runs.get(id);
        if (run.getStatus() == RunStatus.RUNNING || run.getStatus() == RunStatus.QUEUED || worker.worksOn(id)) {
            throw new IllegalStateException("This video is still being made. Cancel it first, then delete it");
        }
        Path dir = artifacts.forRun(id).root();
        Optional<Path> export = export(id);
        boolean shared = export.isPresent() && repository.findAll().stream().map(Run::getId)
                .anyMatch(other -> other != id && export.equals(export(other)));
        Path aside = dir.resolveSibling(DELETED + id);
        boolean moved = Files.isDirectory(dir);
        if (moved) {
            move(dir, aside);
        }
        try {
            transaction.executeWithoutResult(status -> {
                repository.deleteRevisions(id);
                repository.deleteExecutions(id);
                repository.detachCosts(id);
                repository.deleteById(id);
            });
        } catch (RuntimeException e) {
            if (moved) {
                move(aside, dir);
            }
            throw e;
        }
        deleteTree(aside);
        if (!shared) {
            export.ifPresent(RunLibrary::deleteTree);
        }
        log.info("Run {} deleted{}", id, export.isPresent() && !shared ? " with " + export.get().getFileName() : "");
    }

    /** The video's folder in exports/, if it has one. Only a folder directly in there is ever touched. */
    private Optional<Path> export(long id) {
        try {
            return PublishKitBuilder.exportOf(artifacts.forRun(id))
                    .filter(dir -> exports.equals(dir.getParent()) && Files.isDirectory(dir));
        } catch (RuntimeException e) {
            log.warn("Run {}: its export folder is not known: {}", id, e.getMessage());
            return Optional.empty();
        }
    }

    private static void move(Path from, Path to) {
        deleteTree(to);
        for (int i = 1; ; i++) {
            try {
                Files.move(from, to);
                return;
            } catch (IOException e) {
                if (i == MOVE_TRIES) {
                    throw new IllegalStateException("A file of this video is still open. Close the video wherever it is "
                            + "playing, then try again", e);
                }
                try {
                    Thread.sleep(MOVE_WAIT_MS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while deleting", interrupted);
                }
            }
        }
    }

    private static void deleteTree(Path dir) {
        if (!Files.isDirectory(dir)) {
            return;
        }
        List<Path> all;
        try (Stream<Path> files = Files.walk(dir)) {
            all = files.sorted(Comparator.reverseOrder()).toList();
        } catch (IOException e) {
            log.warn("Could not delete {}: {}", dir, e.getMessage());
            return;
        }
        for (Path file : all) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                log.warn("Could not delete {}: {}", file, e.getMessage());
            }
        }
    }
}
