package com.storyforge.orchestrator.revision;

import com.storyforge.orchestrator.stage.Stage;

/** What a revision changes, and the earliest stage that must run again for it. */
public enum RevisionKind {
    NARRATION(Stage.NARRATE),
    IMAGE(Stage.VISUAL_PLAN),
    /** New pictures for an interval only (see {@link PartService}); never collected with the other notes. */
    PART(Stage.ASSETS),
    MUSIC(Stage.AUDIO_MIX),
    PACKAGE(Stage.PACKAGE);

    private final Stage rerunFrom;

    RevisionKind(Stage rerunFrom) {
        this.rerunFrom = rerunFrom;
    }

    public Stage rerunFrom() {
        return rerunFrom;
    }
}
