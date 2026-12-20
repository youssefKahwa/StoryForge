package com.storyforge.orchestrator.sound;

import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.Alignment.SceneSpan;
import com.storyforge.orchestrator.model.Alignment.Word;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.sound.MusicLibrary.Track;
import com.storyforge.orchestrator.sound.SoundPlan.MusicSegment;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * The music under the voice: it follows the mood of the story, and it is silent where something has to be heard or felt:
 * before and during a film moment, on the film's last image, and where the blue eye opens after the question.
 */
public final class SoundDesigner {

    /** Scene music mood meaning "no music here" (owner revision). */
    public static final String SILENCE = "none";
    public static final double CROSSFADE = 1.5;
    /** The music is gone this long before the last words that lead into a film moment. */
    static final double BEFORE_FILM = 2.5;
    /** The film's ending is told without music for its last seconds. */
    static final double ENDING_SECONDS = 14;
    /** The opening ends in silence: the channel's eye opens there. */
    static final double BEFORE_EYE = 1.2;
    private static final double MIN_SEGMENT = 20;
    /** A shorter piece of music between two silences would only blink. */
    static final double MIN_PIECE = 8;
    private static final String DEFAULT_MOOD = "mystery";

    private record Stretch(double start, double end, String mood, double intensity) {
    }

    private SoundDesigner() {
    }

    /** Where no music may play, in time order. */
    public static List<double[]> silences(List<Scene> scenes, Alignment alignment) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < scenes.size(); i++) {
            Scene scene = scenes.get(i);
            SceneSpan span = alignment.scenes().stream().filter(s -> s.sceneId().equals(scene.id())).findFirst()
                    .orElse(null);
            if (span == null) {
                continue;
            }
            List<Word> words = alignment.wordsOf(scene.id());
            double said = words.isEmpty() ? span.end() : words.get(words.size() - 1).end();
            boolean lastOfBeat = i + 1 == scenes.size() || !scene.beat().equals(scenes.get(i + 1).beat());
            if (scene.film() != null) {
                out.add(new double[] {said - BEFORE_FILM, span.end()});
            }
            if (lastOfBeat && Outline.ENDING.equals(scene.beat())) {
                out.add(new double[] {Math.max(span.start(), span.end() - ENDING_SECONDS), span.end()});
            }
            if (lastOfBeat && Outline.QUESTION.equals(scene.beat())) {
                out.add(new double[] {span.end() - BEFORE_EYE, span.end()});
            }
        }
        out.sort(Comparator.comparingDouble(silence -> silence[0]));
        return out;
    }

    static List<MusicSegment> music(List<Scene> scenes, Map<String, SceneSpan> spans, double duration,
                                    Map<String, List<Track>> library, long seed, double musicOffsetDb,
                                    List<double[]> silences) {
        List<Stretch> stretches = new ArrayList<>();
        for (Stretch stretch : moods(scenes, spans)) {
            if (!SILENCE.equals(stretch.mood())) {
                stretches.addAll(outside(stretch, silences));
            }
        }
        List<MusicSegment> segments = new ArrayList<>();
        String previousFile = null;
        for (int i = 0; i < stretches.size(); i++) {
            Stretch s = stretches.get(i);
            Track track = pick(s.mood(), library, seed + i, previousFile);
            if (track == null) {
                return List.of();
            }
            // Music that meets music crosses over it; next to a silence it starts and ends on its own.
            boolean afterMusic = i > 0 && Math.abs(stretches.get(i - 1).end() - s.start()) < 0.01;
            boolean beforeMusic = i + 1 < stretches.size() && Math.abs(stretches.get(i + 1).start() - s.end()) < 0.01;
            double start = Math.max(0, s.start() - (afterMusic ? CROSSFADE / 2 : 0));
            double end = Math.min(duration, s.end() + (beforeMusic ? CROSSFADE / 2 : 0));
            double gain = -20 + 6 * Math.max(0, Math.min(1, s.intensity())) + musicOffsetDb;
            segments.add(new MusicSegment(track.mood(), track.file().toString(), track.relativeName(),
                    round(start), round(end), round(gain)));
            previousFile = track.file().toString();
        }
        return segments;
    }

    /** The story's moods in order; a mood too short to settle belongs to the one before it. */
    private static List<Stretch> moods(List<Scene> scenes, Map<String, SceneSpan> spans) {
        List<Stretch> out = new ArrayList<>();
        String mood = DEFAULT_MOOD;
        double intensity = 0.5;
        for (Scene scene : scenes) {
            SceneSpan span = spans.get(scene.id());
            if (scene.music() != null) {
                mood = SILENCE.equals(scene.music().mood()) ? SILENCE : MusicLibrary.canonicalMood(scene.music().mood());
                intensity = scene.music().intensity();
            }
            Stretch last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.mood().equals(mood)) {
                out.set(out.size() - 1, new Stretch(last.start(), span.end(), mood, last.intensity()));
            } else {
                out.add(new Stretch(span.start(), span.end(), mood, intensity));
            }
        }
        for (int i = out.size() - 1; i > 0; i--) {
            if (out.get(i).end() - out.get(i).start() < MIN_SEGMENT) {
                Stretch before = out.get(i - 1);
                out.set(i - 1, new Stretch(before.start(), out.get(i).end(), before.mood(), before.intensity()));
                out.remove(i);
            }
        }
        return out;
    }

    private static List<Stretch> outside(Stretch stretch, List<double[]> silences) {
        List<Stretch> out = new ArrayList<>();
        double from = stretch.start();
        for (double[] silence : silences) {
            if (silence[1] <= from || silence[0] >= stretch.end()) {
                continue;
            }
            if (silence[0] - from >= MIN_PIECE) {
                out.add(new Stretch(from, silence[0], stretch.mood(), stretch.intensity()));
            }
            from = silence[1];
        }
        // A piece that goes on into the next mood is music all the same, however short it is here.
        if (stretch.end() - from >= (from == stretch.start() ? 0.1 : MIN_PIECE)) {
            out.add(new Stretch(from, stretch.end(), stretch.mood(), stretch.intensity()));
        }
        return out;
    }

    private static Track pick(String mood, Map<String, List<Track>> library, long seed, String avoid) {
        List<String> order = new ArrayList<>();
        order.add(mood);
        order.addAll(MusicLibrary.fallbacks(mood));
        library.keySet().stream().filter(m -> !order.contains(m)).forEach(order::add);
        for (String candidate : order) {
            List<Track> tracks = library.getOrDefault(candidate, List.of());
            if (tracks.isEmpty()) {
                continue;
            }
            Track track = tracks.get((int) Math.floorMod(seed, tracks.size()));
            if (track.file().toString().equals(avoid) && tracks.size() > 1) {
                track = tracks.get((int) Math.floorMod(seed + 1, tracks.size()));
            }
            return track;
        }
        return null;
    }

    private static double round(double value) {
        return Math.round(value * 1000) / 1000.0;
    }
}
