package com.storyforge.orchestrator.stage.worker;

import java.util.Optional;

/** The big question the owner picked: the first line of the run's angle, when it is one. */
final class OwnerQuestion {

    private OwnerQuestion() {
    }

    static Optional<String> of(String angle) {
        if (angle == null || angle.isBlank()) {
            return Optional.empty();
        }
        String first = angle.strip().lines().findFirst().orElse("").strip();
        return first.endsWith("?") ? Optional.of(first) : Optional.empty();
    }
}
