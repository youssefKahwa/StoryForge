package com.storyforge.orchestrator.provider.clips;

import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.media.VideoGuard;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * The owner's own copies of films in {@code library/films}, found by the film's title. Every file goes through the
 * security check before it is opened; a refused file is reported with the reason, never used.
 */
@Component
public class FilmFiles {

    /** A file whose name matches the film; {@code problem} is why it is refused, null when it is safe to use. */
    public record Found(Path file, String problem) {

        public boolean safe() {
            return problem == null;
        }
    }

    static final Pattern VIDEO_FILE = Pattern.compile("(?i).+\\.(mp4|mkv|webm|mov|avi)");
    /** Words a file name may leave out or spell differently ("Truman.Show.1998.1080p.mkv"). */
    private static final Set<String> SMALL = Set.of("the", "a", "an", "and", "of", "le", "la", "les");

    private final Path folder;
    private final VideoGuard guard;

    @org.springframework.beans.factory.annotation.Autowired
    public FilmFiles(StoryForgeProperties properties, VideoGuard guard) {
        this(Path.of(properties.dataDir()).toAbsolutePath().resolve("library").resolve("films"), guard);
    }

    FilmFiles(Path folder, VideoGuard guard) {
        this.folder = folder;
        this.guard = guard;
    }

    /** Where the owner puts their films. */
    public Path folder() {
        return folder;
    }

    /** Every video file in the folder (and one level below) named after this film, each with its check result. */
    public List<Found> find(String title) {
        if (title == null || title.isBlank() || !Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(folder, 2)) {
            return files.filter(Files::isRegularFile)
                    .filter(f -> VIDEO_FILE.matcher(f.getFileName().toString()).matches())
                    .filter(f -> matches(f.getFileName().toString(), title))
                    .sorted()
                    .map(f -> new Found(f, guard.problem(f).orElse(null)))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The first safe copy of the film, if the owner has one. */
    public Optional<Path> film(String title) {
        return find(title).stream().filter(Found::safe).map(Found::file).findFirst();
    }

    /** What the owner should know about the files that were not used; empty when nothing was refused. */
    public static String refusals(List<Found> found) {
        return String.join(" ", found.stream().filter(f -> !f.safe())
                .map(f -> "Your file \"" + f.file().getFileName() + "\" was not used: " + f.problem() + ".").toList());
    }

    /**
     * The file is this film when every word of the title (without "the", the year and brackets) is in its name, and the
     * year too when both give one: "The.Truman.Show.1998.1080p.mkv" is "The Truman Show (1998)".
     */
    static boolean matches(String fileName, String title) {
        List<String> name = words(fileName.replaceFirst("\\.[^.]+$", ""));
        List<String> wanted = words(title);
        String year = wanted.stream().filter(w -> w.matches("(19|20)\\d\\d")).findFirst().orElse(null);
        List<String> needed = wanted.stream().filter(w -> !w.matches("(19|20)\\d\\d") && !SMALL.contains(w)).toList();
        if (needed.isEmpty()) {
            return false;
        }
        int at = indexOf(name, needed);
        if (at < 0) {
            return false;
        }
        boolean nameHasYear = name.stream().anyMatch(w -> w.matches("(19|20)\\d\\d"));
        return year == null || !nameHasYear || name.contains(year);
    }

    /** Where the title's words start in the name, in order and next to each other (small words may sit between). */
    private static int indexOf(List<String> name, List<String> needed) {
        for (int i = 0; i < name.size(); i++) {
            int j = i;
            int k = 0;
            while (j < name.size() && k < needed.size()) {
                if (name.get(j).equals(needed.get(k))) {
                    k++;
                } else if (!SMALL.contains(name.get(j))) {
                    break;
                }
                j++;
            }
            if (k == needed.size()) {
                return i;
            }
        }
        return -1;
    }

    private static List<String> words(String text) {
        return Arrays.stream(text.toLowerCase(Locale.ROOT).replace("'", "").split("[^\\p{L}\\p{N}]+"))
                .filter(w -> !w.isEmpty()).toList();
    }
}
