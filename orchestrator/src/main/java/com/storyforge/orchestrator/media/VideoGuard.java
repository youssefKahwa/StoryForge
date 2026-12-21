package com.storyforge.orchestrator.media;

import com.storyforge.orchestrator.config.StoryForgeProperties;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The security step before any video file is opened, the owner's films and the downloaded uploads alike: its content
 * must be a video (not a program renamed .mp4) and Windows Defender must find nothing in it. A file that cannot be
 * checked is not used. A safe file is checked once, and again when it changes.
 */
@Component
public class VideoGuard {

    /** The virus scanner: 0 means nothing was found. */
    @FunctionalInterface
    interface Scanner {
        int scan(Path file) throws IOException, InterruptedException;
    }

    private static final Logger log = LoggerFactory.getLogger(VideoGuard.class);
    private static final long SCAN_MINUTES = 15;
    private static final byte[] MATROSKA = {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3};

    private final Path store;
    private final JsonMapper json;
    private final Scanner scanner;

    @Autowired
    public VideoGuard(StoryForgeProperties properties, JsonMapper json) {
        this(Path.of(properties.dataDir()).toAbsolutePath().resolve("library").resolve("checked-videos.json"), json,
                VideoGuard::defender);
    }

    VideoGuard(Path store, JsonMapper json, Scanner scanner) {
        this.store = store;
        this.json = json;
        this.scanner = scanner;
    }

    public synchronized boolean safe(Path file) {
        Optional<String> problem = problem(file);
        problem.ifPresent(why -> log.warn("Security check: {} is not used: {}", file.getFileName(), why));
        return problem.isEmpty();
    }

    /** Why this file must not be opened; empty when it is safe. */
    public synchronized Optional<String> problem(Path file) {
        try {
            String key = file.toAbsolutePath().normalize().toString();
            String state = Files.size(file) + " bytes, " + Files.getLastModifiedTime(file);
            Map<String, String> checked = checked();
            if (state.equals(checked.get(key))) {
                return Optional.empty();
            }
            if (!isVideo(file)) {
                return Optional.of("its content is not a video");
            }
            int result = scanner.scan(file);
            if (result != 0) {
                return Optional.of("Windows Defender found a threat or could not check it (code " + result + ")");
            }
            checked.put(key, state);
            Files.createDirectories(store.getParent());
            json.writerWithDefaultPrettyPrinter().writeValue(store.toFile(), checked);
            log.info("Security check: {} is a video and Windows Defender found no threat", file.getFileName());
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.of("the check was stopped");
        } catch (IOException | RuntimeException e) {
            return Optional.of("it could not be checked: " + e.getMessage());
        }
    }

    private Map<String, String> checked() {
        if (Files.isRegularFile(store)) {
            try {
                return json.readValue(store.toFile(), new TypeReference<LinkedHashMap<String, String>>() { });
            } catch (RuntimeException e) {
                log.warn("{} cannot be read, every video is checked again: {}", store, e.getMessage());
            }
        }
        return new LinkedHashMap<>();
    }

    /** By its first bytes, never by its name: MP4/MOV, MKV/WebM or AVI. */
    static boolean isVideo(Path file) throws IOException {
        byte[] head;
        try (InputStream in = Files.newInputStream(file)) {
            head = in.readNBytes(12);
        }
        if (head.length < 12) {
            return false;
        }
        String first = new String(head, 0, 4, StandardCharsets.ISO_8859_1);
        String second = new String(head, 4, 4, StandardCharsets.ISO_8859_1);
        String third = new String(head, 8, 4, StandardCharsets.ISO_8859_1);
        return second.equals("ftyp") || second.equals("moov") || second.equals("mdat") || second.equals("wide")
                || Arrays.equals(Arrays.copyOf(head, 4), MATROSKA) || first.equals("RIFF") && third.equals("AVI ");
    }

    /** Scans one file; nothing is deleted or moved, the owner decides about their own files. */
    private static int defender(Path file) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(defenderExe().toString(), "-Scan", "-ScanType", "3", "-File",
                file.toAbsolutePath().toString(), "-DisableRemediation")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        process.getOutputStream().close();
        if (!Processes.waitFor(process, SCAN_MINUTES, TimeUnit.MINUTES)) {
            Processes.kill(process);
            throw new IOException("Windows Defender took more than " + SCAN_MINUTES + " minutes");
        }
        return process.exitValue();
    }

    private static Path defenderExe() throws IOException {
        Path versions = Path.of(System.getenv().getOrDefault("ProgramData", "C:/ProgramData"),
                "Microsoft", "Windows Defender", "Platform");
        if (Files.isDirectory(versions)) {
            try (Stream<Path> folders = Files.list(versions)) {
                Optional<Path> newest = folders.map(folder -> folder.resolve("MpCmdRun.exe")).filter(Files::isRegularFile)
                        .max(Comparator.comparingLong(exe -> exe.toFile().lastModified()));
                if (newest.isPresent()) {
                    return newest.get();
                }
            }
        }
        Path builtIn = Path.of(System.getenv().getOrDefault("ProgramFiles", "C:/Program Files"),
                "Windows Defender", "MpCmdRun.exe");
        if (Files.isRegularFile(builtIn)) {
            return builtIn;
        }
        throw new IOException("Windows Defender was not found");
    }
}
