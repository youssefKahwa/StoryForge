package com.storyforge.orchestrator.revision;

import com.storyforge.orchestrator.model.FootageCut;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * A part of a finished video that is being made another way. Kept at the run root from the owner's click until they
 * press Keep or Go back: while it is there, the pictures step only remakes {@code shots} and the package step waits.
 *
 * @param version      the saved copy of the video before this change (see {@link RunVersions})
 * @param shots        the shots to change, in order
 * @param refused      footage the owner did not want in this part: it cannot come back
 * @param refusedIdeas animations the owner did not want in this part
 */
public record PartChange(long revisionId, int version, double start, double end, List<String> shots, String look,
                         String note, int attempt, List<FootageCut> refused, List<String> refusedIdeas) {

    public static final String FILE = "part.json";
    /** Other film clips where some fit, drawings for the rest. */
    public static final String AUTO = "auto";
    /** Like auto, but a shot without another fitting clip keeps its picture. */
    public static final String CLIPS = "clips";
    /** A drawing. The name is from when Claude animated these moments; the page and saved changes use it. */
    public static final String ANIMATION = "animation";
    public static final Set<String> LOOKS = Set.of(AUTO, CLIPS, ANIMATION);

    public PartChange {
        refused = refused == null ? List.of() : refused;
        refusedIdeas = refusedIdeas == null ? List.of() : refusedIdeas;
        note = note == null ? "" : note.strip();
    }

    /** The same part once more, without what was just shown. */
    public PartChange again(String newLook, String newNote, List<FootageCut> shown, List<String> ideas) {
        List<FootageCut> cuts = new ArrayList<>(refused);
        cuts.addAll(shown);
        List<String> all = new ArrayList<>(refusedIdeas);
        all.addAll(ideas);
        return new PartChange(revisionId, version, start, end, shots, newLook, newNote, attempt + 1, cuts, all);
    }
}
