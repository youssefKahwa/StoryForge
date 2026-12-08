package com.storyforge.orchestrator.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** shot and lastShot: the first and last part of the interval; not needed to try the same part again. */
public record ChangePartRequest(
        @Size(max = 20) String shot,
        @Size(max = 20) String lastShot,
        @NotBlank @Size(max = 20) String look,
        @Size(max = 1900) String note) {
}
