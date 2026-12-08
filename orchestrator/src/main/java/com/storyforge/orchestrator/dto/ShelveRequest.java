package com.storyforge.orchestrator.dto;

import com.storyforge.orchestrator.run.RunShelf;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/** shelf: null puts the videos back in the studio. */
public record ShelveRequest(@NotEmpty @Size(max = 500) List<Long> ids, RunShelf shelf) {
}
