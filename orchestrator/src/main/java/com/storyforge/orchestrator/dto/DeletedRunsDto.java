package com.storyforge.orchestrator.dto;

import java.util.List;

/** One video that cannot be deleted does not stop the others. */
public record DeletedRunsDto(List<Long> deleted, List<Problem> problems) {

    public record Problem(long id, String message) {
    }
}
