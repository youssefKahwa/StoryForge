package com.storyforge.orchestrator.provider.clips;

import com.storyforge.orchestrator.provider.clips.FootageIndex.Segment;
import com.storyforge.orchestrator.sound.BeatGrid;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Decides which moment plays on which shot. Walks the shots in time order and takes the best pick that passes the
 * rules; the editor's ranking decides inside each step:
 * <ol>
 *   <li>unused, clean, and not the same set-up as the shot next to it;</li>
 *   <li>unused and clean;</li>
 *   <li>unused, even if dark or from a low-quality copy;</li>
 *   <li>second use, clean, not the same set-up as the shot next to it;</li>
 *   <li>second use.</li>
 * </ol>
 * A moment is never used more than {@code maxUses} times, and a second use is at least {@link #MIN_REUSE_GAP} seconds
 * from every other use. Everything that goes on screen counts: extra moments and follow-on moments too. No step ever
 * shows a moment the {@link StoryGate} holds back, and inside one film scene the picture never jumps back.
 */
final class FootagePlanner {

    /** A video shot to cover. Its clip runs a little longer than the shot, for the transition. */
    record Need(String id, double start, double end) {
        double target() {
            return end - start + HANDLE;
        }
    }

    /** One ranked pick: a catalogue moment, and optional extra moments that stay on the same idea. */
    public record Pick(Integer tile, List<Integer> more) {
    }

    /** {@code seconds} of a segment from {@code from} in its source. */
    record Part(Segment segment, double from, double seconds) {
    }

    record Choice(Need need, List<Part> parts, int step) {
        double seconds() {
            return parts.stream().mapToDouble(Part::seconds).sum();
        }

        List<Integer> moments() {
            return parts.stream().map(p -> p.segment().moment()).toList();
        }
    }

    static final double HANDLE = 0.6;
    /** The slowest a clip may play, so a chain this much shorter than its shot still covers it. */
    static final double SLOWEST = 0.8;
    /** Most library moments are 1.5-3 s, so a long shot is a quick montage of a few of them, the recap rhythm. */
    static final int MAX_MOMENTS = 5;
    static final double MIN_REUSE_GAP = 90;
    /** A cut inside a montage moves this far at most to land on a beat; every piece keeps at least MIN_PIECE. */
    static final double BEAT_TOLERANCE = 0.4;
    static final double MIN_PIECE = 0.8;
    /**
     * A footage shot this long shows at least two moments, the first at most {@link #FIRST_SHARE} of it, so no
     * picture holds much longer than 3 s (run 198 held one moment for 4-7 s, which felt slow).
     */
    static final double MONTAGE_FROM = 4.5;
    static final double FIRST_SHARE = 0.6;
    private static final double EDGE = 0.05;
    private static final double NEXT_TO = 1;
    private static final int UNUSED_CLEAN_VARIED = 0;
    private static final int UNUSED_CLEAN = 1;
    private static final int UNUSED_ANY = 2;
    private static final int SECOND_CLEAN_VARIED = 3;
    private static final int SECOND_ANY = 4;
    static final int CONTINUATION = 5;

    private final List<Segment> segments;
    private final int maxUses;
    private final List<Double> beats;
    private final StoryGate gate;
    private final Map<Integer, Segment> byTile = new HashMap<>();
    private final Map<Integer, Segment> bestOf = new HashMap<>();
    /** The best copy of every moment of a set-up, longest first. */
    private final Map<Integer, List<Segment>> setUps = new HashMap<>();
    private final Map<Integer, Integer> position = new HashMap<>();
    private final Map<Integer, List<Double>> uses = new HashMap<>();
    /** How far into a moment earlier uses went, so a second use can show a later part of it. */
    private final Map<Integer, Double> consumed = new HashMap<>();
    private final Set<Integer> blocked = new HashSet<>();
    private Set<Integer> refused = Set.of();
    private final Map<String, Set<Integer>> blockedForShot = new HashMap<>();
    private final List<Choice> placed = new ArrayList<>();

    /** {@code segments}: the usable footage, in source order. */
    FootagePlanner(List<Segment> segments, int maxUses) {
        this(segments, maxUses, List.of());
    }

    /** {@code beats}: the music's beats in video time, sorted; cuts inside a montage move onto them. */
    FootagePlanner(List<Segment> segments, int maxUses, List<Double> beats) {
        this(segments, maxUses, beats, StoryGate.open());
    }

    /** {@code gate}: from when each moment may be on screen. */
    FootagePlanner(List<Segment> segments, int maxUses, List<Double> beats, StoryGate gate) {
        this.gate = gate;
        this.segments = segments;
        this.maxUses = maxUses;
        this.beats = beats;
        for (int i = 0; i < segments.size(); i++) {
            Segment segment = segments.get(i);
            byTile.put(segment.tile(), segment);
            position.put(segment.tile(), i);
            if (segment.best() || !bestOf.containsKey(segment.moment())) {
                bestOf.put(segment.moment(), segment);
            }
        }
        bestOf.values().forEach(s -> setUps.computeIfAbsent(s.family(), f -> new ArrayList<>()).add(s));
        setUps.values().forEach(list -> list.sort((a, b) -> Double.compare(b.length(), a.length())));
    }

    /** The best chain for this shot from the editor's ranked picks, or empty if nothing passes. */
    Optional<Choice> choose(Need need, List<Pick> picks) {
        for (int step = UNUSED_CLEAN_VARIED; step <= SECOND_ANY; step++) {
            for (Pick pick : picks) {
                List<Segment> chain = chain(need, pick, picks, step);
                if (!chain.isEmpty()) {
                    Optional<Choice> choice = choice(need, chain, step);
                    if (choice.isPresent()) {
                        return choice;
                    }
                }
            }
        }
        return Optional.empty();
    }

    /** For a shot with no pick: the previous shot's scene simply goes on, with moments not used yet. */
    Optional<Choice> continuation(Need need) {
        Segment last = before(need);
        if (last == null) {
            return Optional.empty();
        }
        List<Segment> chain = new ArrayList<>();
        extend(chain, last, need, UNUSED_ANY);
        return chain.isEmpty() ? Optional.empty() : choice(need, chain, CONTINUATION);
    }

    void commit(Choice choice) {
        for (Part part : choice.parts()) {
            int moment = part.segment().moment();
            uses.computeIfAbsent(moment, m -> new ArrayList<>()).add(choice.need().start());
            consumed.merge(moment, part.from() + part.seconds() - part.segment().start(), Math::max);
        }
        placed.add(choice);
    }

    /**
     * The rendered clip was unusable (too dark on screen). Offered no more for this shot; for any shot when the
     * culprit is certain: the only moment in the clip, or one the index already calls dark.
     */
    void reject(Choice choice) {
        for (Part part : choice.parts()) {
            if (choice.parts().size() == 1 || part.segment().dark()) {
                blocked.add(part.segment().moment());
            }
            blockFor(choice, part);
        }
    }

    /** The clip does not show what is said: it leaves the shot and is not offered for it again. */
    void withdraw(Choice choice) {
        placed.remove(choice);
        for (Part part : choice.parts()) {
            int moment = part.segment().moment();
            uses.getOrDefault(moment, new ArrayList<>()).remove((Object) choice.need().start());
            if (uses.containsKey(moment) && uses.get(moment).isEmpty()) {
                uses.remove(moment);
            }
            blockFor(choice, part);
        }
    }

    /** The owner does not want these moments: nothing placed from now on shows them. */
    void refuse(Set<Integer> moments) {
        refused = Set.copyOf(moments);
    }

    private void blockFor(Choice choice, Part part) {
        blockedForShot.computeIfAbsent(choice.need().id(), id -> new HashSet<>()).add(part.segment().moment());
    }

    /** The last moment on screen right before this shot, or null. */
    private Segment before(Need need) {
        Segment last = null;
        for (Choice choice : placed) {
            if (Math.abs(choice.need().end() - need.start()) <= NEXT_TO) {
                last = choice.parts().get(choice.parts().size() - 1).segment();
            }
        }
        return last;
    }

    /** The first moment on screen right after this shot, or null. */
    private Segment after(Need need) {
        return placed.stream().filter(c -> Math.abs(need.end() - c.need().start()) <= NEXT_TO).findFirst()
                .map(c -> c.parts().get(0).segment()).orElse(null);
    }

    boolean used(int moment) {
        return uses.containsKey(moment);
    }

    Map<Integer, List<Double>> uses() {
        return uses;
    }

    List<Choice> placed() {
        return placed;
    }

    /**
     * The pick, then the editor's extra moments, then the shot's other picks, then other takes of the same set-ups
     * (the same character in the same place fits the words as well), then what follows in the source.
     */
    private List<Segment> chain(Need need, Pick pick, List<Pick> all, int step) {
        Segment first = copy(pick.tile());
        if (first == null || !passes(first, need, step)) {
            return List.of();
        }
        if ((step == UNUSED_CLEAN_VARIED || step == SECOND_CLEAN_VARIED) && sameSetUpNextTo(first, need)) {
            return List.of();
        }
        List<Segment> chain = new ArrayList<>(List.of(first));
        for (Integer extra : pick.more() == null ? List.<Integer>of() : pick.more()) {
            add(chain, copy(extra), need, step);
        }
        for (Pick other : all) {
            if (other != pick) {
                add(chain, copy(other.tile()), need, step);
            }
        }
        for (Segment chosen : List.copyOf(chain)) {
            for (Segment take : setUps.getOrDefault(chosen.family(), List.of())) {
                add(chain, take, need, step);
            }
        }
        for (Segment chosen : List.copyOf(chain)) {
            extend(chain, chosen, need, step);
        }
        return chain;
    }

    private void add(List<Segment> chain, Segment segment, Need need, int step) {
        if (segment != null && chain.size() < MAX_MOMENTS && room(chain, need) < need.target()
                && chain.stream().noneMatch(s -> s.moment() == segment.moment())
                && chain.stream().noneMatch(s -> gate.backwards(s, segment)) && passes(segment, need, step)) {
            chain.add(segment);
        }
    }

    /** Back-to-back cuts that follow {@code last} in its source, while they pass the rules. */
    private void extend(List<Segment> chain, Segment last, Need need, int step) {
        Segment next = next(last);
        while (next != null && chain.size() < MAX_MOMENTS && room(chain, need) < need.target()
                && passes(next, need, step)) {
            Segment moment = next;
            if (chain.stream().anyMatch(s -> s.moment() == moment.moment() || gate.backwards(s, moment))) {
                break;
            }
            chain.add(next);
            next = next(next);
        }
    }

    private Segment next(Segment segment) {
        int index = position.get(segment.tile()) + 1;
        if (index >= segments.size()) {
            return null;
        }
        Segment next = segments.get(index);
        return next.source() == segment.source() && Math.abs(next.start() - segment.end()) <= 0.15 ? next : null;
    }

    private static double room(Segment segment) {
        return Math.max(0, segment.length() - 2 * EDGE);
    }

    static boolean montage(Need need) {
        return need.end() - need.start() >= MONTAGE_FROM;
    }

    /** The chain's usable length for this shot: in a montage the first moment counts only for its capped share. */
    private static double room(List<Segment> chain, Need need) {
        double sum = 0;
        for (int i = 0; i < chain.size(); i++) {
            double room = room(chain.get(i));
            sum += i == 0 && montage(need) ? Math.min(room, need.target() * FIRST_SHARE) : room;
        }
        return sum;
    }

    /**
     * How long each moment of the chain plays: the same share of each (so every cut inside keeps a little room to
     * move onto a beat). In a montage whose first moment would take more than {@link #FIRST_SHARE} of the shot, the
     * first plays exactly that and the others share the rest; if they are too short for it, the plain shares stay.
     */
    static List<Double> shares(Need need, List<Double> rooms) {
        double target = need.target();
        double total = rooms.stream().mapToDouble(Double::doubleValue).sum();
        double ratio = Math.min(1, target / total);
        List<Double> plain = rooms.stream().map(room -> room * ratio).toList();
        double first = target * FIRST_SHARE;
        if (!montage(need) || rooms.size() < 2 || plain.get(0) <= first + 1e-9) {
            return plain;
        }
        double others = total - rooms.get(0);
        double rest = target - first;
        if (first + Math.min(others, rest) < target * SLOWEST) {
            return plain;
        }
        double othersRatio = Math.min(1, rest / others);
        List<Double> takes = new ArrayList<>(List.of(first));
        rooms.stream().skip(1).forEach(room -> takes.add(room * othersRatio));
        return takes;
    }

    private Segment copy(Integer tile) {
        Segment segment = tile == null ? null : byTile.get(tile);
        return segment == null ? null : bestOf.get(segment.moment());
    }

    private boolean passes(Segment segment, Need need, int step) {
        int moment = segment.moment();
        if (blocked.contains(moment) || refused.contains(moment) || blockedForShot.getOrDefault(need.id(), Set.of()).contains(moment)
                || !gate.allows(segment, need)) {
            return false;
        }
        Segment before = before(need);
        Segment after = after(need);
        if (before != null && gate.backwards(before, segment) || after != null && gate.backwards(segment, after)) {
            return false;
        }
        List<Double> times = uses.getOrDefault(moment, List.of());
        if (times.size() >= maxUses || (step <= UNUSED_ANY && !times.isEmpty())) {
            return false;
        }
        if (times.stream().anyMatch(t -> Math.abs(t - need.start()) < MIN_REUSE_GAP)) {
            return false;
        }
        boolean mustBeClean = step == UNUSED_CLEAN_VARIED || step == UNUSED_CLEAN || step == SECOND_CLEAN_VARIED;
        return !mustBeClean || segment.clean();
    }

    private boolean sameSetUpNextTo(Segment segment, Need need) {
        for (Choice choice : placed) {
            List<Part> parts = choice.parts();
            if (Math.abs(choice.need().end() - need.start()) <= NEXT_TO
                    && parts.get(parts.size() - 1).segment().family() == segment.family()) {
                return true;
            }
            if (Math.abs(need.end() - choice.need().start()) <= NEXT_TO
                    && parts.get(0).segment().family() == segment.family()) {
                return true;
            }
        }
        return false;
    }

    /** Turns a chain into exact cuts, or nothing if it cannot cover the shot even played at the slowest speed. */
    private Optional<Choice> choice(Need need, List<Segment> chain, int step) {
        double target = need.target();
        double total = chain.stream().mapToDouble(FootagePlanner::room).sum();
        if (total < target * SLOWEST) {
            return Optional.empty();
        }
        List<Double> takes = shares(need, chain.stream().map(FootagePlanner::room).toList());
        List<Part> parts = new ArrayList<>();
        double covered = 0;
        for (int i = 0; i < chain.size(); i++) {
            Segment segment = chain.get(i);
            double room = room(segment);
            double take = takes.get(i);
            // A second use starts as late as still fits, so it does not show the same frames again.
            double skip = Math.min(consumed.getOrDefault(segment.moment(), 0.0), room - take);
            parts.add(new Part(segment, segment.start() + EDGE + Math.max(0, skip), take));
            covered += take;
        }
        return Optional.of(new Choice(need, covered >= target - 1e-6 ? onTheBeat(need, parts) : parts, step));
    }

    /**
     * The cuts between the moments of a montage, moved onto the nearest beat when it is close and every piece stays
     * long enough and inside its moment. Only for a clip that plays at normal speed (its times are video times).
     */
    List<Part> onTheBeat(Need need, List<Part> parts) {
        if (beats.isEmpty() || parts.size() < 2) {
            return parts;
        }
        List<Part> out = new ArrayList<>(parts);
        double at = need.start();
        for (int k = 0; k + 1 < out.size(); k++) {
            Part left = out.get(k);
            Part right = out.get(k + 1);
            double cut = at + left.seconds();
            Double beat = BeatGrid.nearest(beats, cut, BEAT_TOLERANCE);
            if (beat != null) {
                double shift = beat - cut;
                double leftSeconds = left.seconds() + shift;
                double rightSeconds = right.seconds() - shift;
                double leftEnd = left.segment().end() - EDGE;
                double rightEnd = right.segment().end() - EDGE;
                if (leftSeconds >= MIN_PIECE && rightSeconds >= MIN_PIECE && left.from() + leftSeconds <= leftEnd
                        && right.from() + rightSeconds <= rightEnd) {
                    out.set(k, new Part(left.segment(), left.from(), leftSeconds));
                    out.set(k + 1, new Part(right.segment(), right.from(), rightSeconds));
                }
            }
            at += out.get(k).seconds();
        }
        return out;
    }

    /** Video times of the cuts between the moments of a clip that starts at {@code start}. */
    static List<Double> cuts(double start, List<Part> parts) {
        List<Double> out = new ArrayList<>();
        double at = start;
        for (int k = 0; k + 1 < parts.size(); k++) {
            at += parts.get(k).seconds();
            out.add(Math.round(at * 1000) / 1000.0);
        }
        return out;
    }
}
