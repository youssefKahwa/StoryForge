package com.storyforge.orchestrator.dto;

import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.ShotList.Shot;
import com.storyforge.orchestrator.provider.render.ChannelIdents.Timeline;
import com.storyforge.orchestrator.revision.PartChange;
import com.storyforge.orchestrator.revision.PartService.Part;
import com.storyforge.orchestrator.revision.RevisionService;
import com.storyforge.orchestrator.revision.RunVersions.Version;
import com.storyforge.orchestrator.stage.worker.AssetsStage;
import com.storyforge.orchestrator.stage.worker.PartEditor;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The finished video cut into its parts, for the owner to choose from. Every time is a time of the finished video,
 * the channel intro included.
 */
public record PartsDto(List<PartItem> parts, Change change, List<VersionItem> versions) {

    /** kind: what the part shows (footage, animated_scene, animated_text, ...). */
    public record PartItem(String shot, String lastShot, double start, double end, String kind, String spoken) {
    }

    /**
     * A changed part that waits for Keep or Go back. ready: the new video is there; kept: the parts that still show
     * the old picture, because nothing else fitted.
     */
    public record Change(String shot, String lastShot, double start, double end, String look, String note, int attempt,
                         boolean ready, int kept) {
    }

    public record VersionItem(int number, Instant savedAt, String change) {
    }

    public static PartsDto from(List<Part> parts, Alignment alignment, Timeline idents, PartChange change,
                                boolean ready, PartEditor.Result result, List<Version> versions) {
        List<PartItem> items = new ArrayList<>();
        for (Part part : parts) {
            Shot first = part.shots().get(0);
            items.add(new PartItem(first.id(), part.shots().get(part.shots().size() - 1).id(),
                    start(idents, part.start()), end(idents, part.end()),
                    part.asset() == null ? null : AssetsStage.pictureType(part.asset()),
                    part.shots().stream().map(shot -> RevisionService.spoken(alignment, shot))
                            .collect(Collectors.joining(" "))));
        }
        return new PartsDto(items, change == null ? null : new Change(change.shots().get(0),
                change.shots().get(change.shots().size() - 1), start(idents, change.start()),
                end(idents, change.end()), change.look(), change.note(), change.attempt(), ready,
                result == null ? 0 : result.unchanged().size()),
                versions.stream().filter(v -> change == null || v.number() != change.version())
                        .map(v -> new VersionItem(v.number(), v.savedAt(), v.change())).toList());
    }

    public static double start(Timeline idents, double seconds) {
        return idents == null ? seconds : round(idents.shift(seconds));
    }

    /** The part that ends where the channel intro starts ends there, not after the intro. */
    public static double end(Timeline idents, double seconds) {
        return idents == null ? seconds : round(idents.shift(seconds - 0.01) + 0.01);
    }

    private static double round(double seconds) {
        return Math.round(seconds * 1000) / 1000.0;
    }
}
