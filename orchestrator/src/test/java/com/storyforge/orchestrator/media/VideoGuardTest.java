package com.storyforge.orchestrator.media;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

class VideoGuardTest {

    @TempDir
    Path dir;
    private Path film;
    private final AtomicInteger scans = new AtomicInteger();

    @BeforeEach
    void film() throws IOException {
        film = write("film.mp4", "\0\0\0 ftypisom video");
    }

    @Test
    void aSafeVideoIsScannedOnceAndAgainWhenItChanges() throws IOException {
        assertThat(guard(0).safe(film)).isTrue();
        assertThat(guard(0).safe(film)).isTrue();
        assertThat(scans).hasValue(1);

        write("film.mp4", "\0\0\0 ftypisom another video");
        assertThat(guard(2).safe(film)).isFalse();
        assertThat(scans).hasValue(2);
    }

    @Test
    void aThreatIsNeverUsedNorRemembered() {
        assertThat(guard(2).safe(film)).isFalse();
        assertThat(guard(2).safe(film)).isFalse();
        assertThat(scans).hasValue(2);
        assertThat(film).exists();
    }

    @Test
    void aProgramNamedLikeAVideoIsRefusedWithoutAScan() throws IOException {
        assertThat(guard(0).problem(write("trick.mp4", "MZ\u0090 this is a program"))).get().asString()
                .contains("not a video");
        assertThat(guard(0).safe(write("empty.mp4", ""))).isFalse();
        assertThat(scans).hasValue(0);
    }

    @Test
    void aVideoThatCannotBeCheckedIsNotUsed() {
        VideoGuard guard = new VideoGuard(dir.resolve("checked.json"), JsonMapper.builder().build(), file -> {
            throw new IOException("Windows Defender was not found");
        });
        assertThat(guard.problem(film)).get().asString().contains("could not be checked");
        assertThat(guard.safe(dir.resolve("missing.mp4"))).isFalse();
    }

    @Test
    void theUsualContainersAreVideos() throws IOException {
        assertThat(VideoGuard.isVideo(write("a.mkv", "\u001A\u0045\u00DF\u00A3 matroska"))).isTrue();
        assertThat(VideoGuard.isVideo(write("a.avi", "RIFF1234AVI LIST"))).isTrue();
        assertThat(VideoGuard.isVideo(write("a.wav", "RIFF1234WAVEfmt "))).isFalse();
    }

    private VideoGuard guard(int result) {
        return new VideoGuard(dir.resolve("checked.json"), JsonMapper.builder().build(), file -> {
            scans.incrementAndGet();
            return result;
        });
    }

    private Path write(String name, String content) throws IOException {
        return Files.write(dir.resolve(name), content.getBytes(StandardCharsets.ISO_8859_1));
    }
}
