package com.storyforge.orchestrator.api;

import com.storyforge.orchestrator.provider.clips.FilmFiles;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Whether the owner's copy of a film is there and safe to open, before a video is started. */
@RestController
@RequestMapping("/api/films")
public class FilmController {

    /** {@code problem}: why the file is not used; null when it passed the security check. */
    public record FileDto(String name, boolean safe, String problem) {
    }

    /** {@code folder}: where the owner puts their films. */
    public record FilmStatusDto(String title, String folder, List<FileDto> files) {
    }

    private final FilmFiles films;

    public FilmController(FilmFiles films) {
        this.films = films;
    }

    @GetMapping
    public FilmStatusDto status(@RequestParam String title) {
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Give the film's title");
        }
        return new FilmStatusDto(title.strip(), films.folder().toString(), films.find(title).stream()
                .map(f -> new FileDto(f.file().getFileName().toString(), f.safe(), f.problem())).toList());
    }
}
