package com.storyforge.orchestrator.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

public record DeleteRunsRequest(@NotEmpty @Size(max = 500) List<Long> ids) {
}
