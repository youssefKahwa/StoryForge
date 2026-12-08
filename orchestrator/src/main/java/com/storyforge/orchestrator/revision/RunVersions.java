package com.storyforge.orchestrator.revision;

import com.storyforge.orchestrator.artifact.RunFiles;
import com.storyforge.orchestrator.run.Run;
import com.storyforge.orchestrator.run.RunState;
import com.storyforge.orchestrator.run.RunStatus;
import com.storyforge.orchestrator.stage.Stage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * Complete copies of a finished video ({@code versions/<number>/}: every file from the script to the published
 * package, and how far the run was), so a change can always be undone. The oldest copy (the original) and the two
 * newest are kept.
 */
@Component
public class RunVersions {

    public static final String DIR = "versions";
    static final String INFO = "version.json";
    static final int NEWEST_KEPT = 2;
    /** Left free on the disk after a copy. */
    private static final long SPARE_BYTES = 1_000_000_000L;
    private static final List<Stage> STAGES = Stage.CRITIQUE.andLater();
    private static final String RENDER_CACHE = "render-cache";
    private static final String CONTENT = "content_16x9";
    /** Rebuilt by the next render, and large. */
    private static final Set<String> SKIPPED = Set.of("fastlane", "ident-parts", "check");

    /** @param change what was about to change when the copy was made */
    public record Version(int number, Instant savedAt, RunState state, RunStatus status, String reason,
                          Instant finishedAt, String change) {
    }

    public List<Version> list(RunFiles files) {
        Path dir = files.root().resolve(DIR);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.filter(Files::isDirectory).map(path -> path.getFileName().toString())
                    .filter(name -> name.matches("\\d+"))
                    .map(name -> files.readRoot(DIR + "/" + name + "/" + INFO, Version.class))
                    .flatMap(Optional::stream).sorted(Comparator.comparingInt(Version::number)).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Path dir(RunFiles files, int number) {
        return files.root().resolve(DIR).resolve(String.valueOf(number));
    }

    /** Copies the video as it is now. The version exists only once its copy is complete. */
    public Version save(RunFiles files, Run run, String change) {
        int number = list(files).stream().mapToInt(Version::number).max().orElse(0) + 1;
        Path target = dir(files, number);
        try {
            deleteTree(target);
            long needed = 0;
            for (Path folder : folders(files.root())) {
                needed += size(folder);
            }
            Files.createDirectories(target);
            long free = Files.getFileStore(target).getUsableSpace();
            if (free < needed + SPARE_BYTES) {
                deleteTree(target);
                throw new IllegalStateException("Not enough disk space to keep the old version: it needs "
                        + needed / 1_000_000 + " MB and " + free / 1_000_000 + " MB are free");
            }
            for (Path folder : folders(files.root())) {
                copyTree(folder, target.resolve(folder.getFileName().toString()));
            }
            for (Path content : content(files.root())) {
                Files.createDirectories(target.resolve(RENDER_CACHE));
                Files.copy(content, target.resolve(RENDER_CACHE).resolve(content.getFileName().toString()));
            }
            Version version = new Version(number, Instant.now(), run.getState(), run.getStatus(),
                    run.getStatusReason(), run.getFinishedAt(), change);
            files.writeRoot(DIR + "/" + number + "/" + INFO, version);
            return version;
        } catch (IOException e) {
            throw new UncheckedIOException("The old version could not be saved: " + e.getMessage(), e);
        }
    }

    /** Puts a version back in place of the video as it is now, which is lost. The copy stays until it is dropped. */
    public Version restore(RunFiles files, int number) {
        Version version = list(files).stream().filter(v -> v.number() == number).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Version " + number + " does not exist"));
        Path saved = dir(files, number);
        try {
            for (Path folder : folders(files.root())) {
                deleteTree(folder);
            }
            for (Path folder : folders(saved)) {
                copyTree(folder, files.root().resolve(folder.getFileName().toString()));
            }
            for (Path content : content(files.root())) {
                Files.delete(content);
            }
            for (Path content : content(saved)) {
                Files.createDirectories(files.root().resolve(RENDER_CACHE));
                Files.copy(content, files.root().resolve(RENDER_CACHE).resolve(content.getFileName().toString()),
                        StandardCopyOption.REPLACE_EXISTING);
            }
            return version;
        } catch (IOException e) {
            // Nothing is lost: the copy is complete until it is dropped, so Go back can simply be pressed again.
            throw new IllegalStateException("The old version could not be put back yet (" + e.getMessage()
                    + "). Close the video if it is playing somewhere and try again.", e);
        }
    }

    public void drop(RunFiles files, int number) {
        try {
            deleteTree(dir(files, number));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Keeps the original and the newest copies. */
    public void prune(RunFiles files) {
        List<Version> versions = list(files);
        for (int i = 1; i < versions.size() - NEWEST_KEPT; i++) {
            drop(files, versions.get(i).number());
        }
    }

    private static List<Path> folders(Path root) {
        return STAGES.stream().map(stage -> root.resolve(stage.folder())).filter(Files::isDirectory).toList();
    }

    /** The rendered video without the channel intro, and the fingerprint of its edit. */
    private static List<Path> content(Path root) throws IOException {
        Path dir = root.resolve(RENDER_CACHE);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> entries = Files.list(dir)) {
            return entries.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().startsWith(CONTENT)).toList();
        }
    }

    private static long size(Path dir) throws IOException {
        long[] sum = {0};
        walk(dir, (file, attributes) -> sum[0] += attributes.size());
        return sum[0];
    }

    private static void copyTree(Path from, Path to) throws IOException {
        Files.createDirectories(to);
        walk(from, (file, attributes) -> {
            Path target = to.resolve(from.relativize(file).toString());
            Files.createDirectories(target.getParent());
            Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
        });
    }

    private interface FileAction {
        void accept(Path file, BasicFileAttributes attributes) throws IOException;
    }

    private static void walk(Path dir, FileAction action) throws IOException {
        Files.walkFileTree(dir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes) {
                return !folder.equals(dir) && SKIPPED.contains(folder.getFileName().toString())
                        ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                action.accept(file, attributes);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        List<Path> all = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(all::add);
        }
        for (Path path : all) {
            Files.delete(path);
        }
    }
}
