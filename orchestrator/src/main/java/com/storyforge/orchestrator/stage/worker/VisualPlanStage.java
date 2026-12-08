package com.storyforge.orchestrator.stage.worker;

import com.storyforge.orchestrator.artifact.RunOverrides;
import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.format.FormatDefinition;
import com.storyforge.orchestrator.format.FormatRegistry;
import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.MapPin;
import com.storyforge.orchestrator.edl.EdlBuilder;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Overlay;
import com.storyforge.orchestrator.model.RealMedia;
import com.storyforge.orchestrator.provider.geo.WikidataGeo;
import com.storyforge.orchestrator.sound.BeatGrid;
import com.storyforge.orchestrator.sound.MusicPlanner;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.model.ShotList.Shot;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageContext;
import com.storyforge.orchestrator.stage.StageWorker;
import com.storyforge.orchestrator.visual.BeatSnap;
import com.storyforge.orchestrator.visual.ShotDirector;
import com.storyforge.orchestrator.visual.ShotPlanner;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

@Component
public class VisualPlanStage implements StageWorker {

    public static final String SHOTLIST = "shotlist.json";
    public static final String OVERLAYS = "overlays.json";
    public static final String BIBLE = "visual_bible.json";
    public static final String REAL_MEDIA = "real_media.json";
    public static final String MAPS = "maps.json";
    private static final long REVISION_SEED_STEP = 7919;
    private static final Logger log = LoggerFactory.getLogger(VisualPlanStage.class);

    private final FormatRegistry formats;
    private final ShotPlanner planner;
    private final ShotDirector director;
    private final WikidataGeo geo;
    private final MusicPlanner music;
    private final BeatGrid beats;
    private final int fps;

    private final com.storyforge.orchestrator.visual.MotionDirector motion;

    public VisualPlanStage(FormatRegistry formats, StoryForgeProperties properties, ShotDirector director,
                           WikidataGeo geo, MusicPlanner music, BeatGrid beats,
                           com.storyforge.orchestrator.visual.MotionDirector motion) {
        this.motion = motion;
        this.music = music;
        this.beats = beats;
        this.geo = geo;
        this.formats = formats;
        this.director = director;
        this.fps = properties.video().fps();
        StoryForgeProperties.Shots shots = properties.shots();
        this.planner = new ShotPlanner(new ShotPlanner.Rules(shots.minSeconds(), shots.maxSeconds(),
                shots.maxSameType(), shots.interruptEverySeconds()));
    }

    @Override
    public Stage stage() {
        return Stage.VISUAL_PLAN;
    }

    @Override
    public List<String> outputs() {
        return List.of(SHOTLIST);
    }

    @Override
    public void execute(StageContext context) {
        List<Scene> scenes = context.files().read(Stage.CRITIQUE, "scenes.json", new TypeReference<List<Scene>>() { });
        Alignment alignment = context.files().read(Stage.ALIGN, "alignment.json", Alignment.class);
        FormatDefinition.Style style = formats.get(context.run().format()).style();
        ShotList plan = planner.plan(scenes, alignment, style, context.run().id() * 10_000L);
        context.usage().provider("shot-planner");
        ShotDirector.Result directed = director.direct(context, context.run().topicTitle(), scenes, alignment, plan,
                style);
        RunOverrides overrides = context.files().overrides();
        com.storyforge.orchestrator.visual.MotionDirector.Result animated = motion.animate(context, scenes, alignment,
                applyRevisions(directed.shots(), overrides, style));
        ShotList shots = onTheBeat(context, animated.shots());
        Map<String, RealMedia> real = new HashMap<>(directed.realMedia());
        Map<String, Integer> perScene = new HashMap<>();
        for (Shot shot : shots.shots()) {
            String key = shotKey(shot.sceneId(), perScene.merge(shot.sceneId(), 1, Integer::sum));
            if (overrides.shots().containsKey(key) || shot.animation() != null) {
                real.remove(shot.id());
            }
        }
        Map<String, MapPin> maps = new HashMap<>();
        real.entrySet().removeIf(entry -> {
            if (!RealMedia.MAP.equals(entry.getValue().kind())) {
                return false;
            }
            geo.locate(entry.getValue().query()).ifPresent(pin -> maps.put(entry.getKey(), pin));
            return true;
        });
        context.files().write(Stage.VISUAL_PLAN, REAL_MEDIA, real);
        context.files().write(Stage.VISUAL_PLAN, MAPS, maps);
        context.files().write(Stage.VISUAL_PLAN, BIBLE, directed.bible());
        // Overlays are placed clear of the chapter cards here, where the audio mix later finds them for their sounds.
        Outline outline = context.files().read(Stage.OUTLINE, "outline.json", Outline.class);
        List<double[]> cards = EdlBuilder.cardWindows(EdlBuilder.chapters(scenes, alignment, outline), fps);
        context.files().write(Stage.VISUAL_PLAN, OVERLAYS,
                overlays(shots, directed.overlays(), animated.callouts(), cards,
                        headline -> said(headline, alignment.words())));
        context.files().write(Stage.VISUAL_PLAN, SHOTLIST, shots);
    }

    static final double HEADLINE_LEAD = 0.2;
    static final double HEADLINE_SECONDS = 3.2;
    static final double CALLOUT_LEAD = 0.3;
    static final double CALLOUT_SECONDS = 3.6;

    /**
     * Everything drawn over the film, in time order, never two at once, never on an animation and never under a
     * chapter card (one that would be is moved to just after the card):
     * <ol>
     *   <li>the director's own overlays (places, quotes, years);</li>
     *   <li>the headlines: a shot's key phrase in big letters over the moving film (they replaced the full-screen
     *   text cards that interrupted run 198 every 25 s), only where the narrator says it;</li>
     *   <li>the callouts: the channel's logo with a short tag at an opinion or a question to the viewer (they replaced
     *   the masked host).</li>
     * </ol>
     */
    static List<Overlay> overlays(ShotList shots, List<Overlay> directed,
                                  List<com.storyforge.orchestrator.visual.MotionDirector.Callout> callouts,
                                  List<double[]> cards, java.util.function.Predicate<Overlay> said) {
        Map<String, Shot> byId = new HashMap<>();
        shots.shots().forEach(s -> byId.put(s.id(), s));
        List<double[]> animations = shots.shots().stream().filter(s -> s.animation() != null)
                .map(s -> new double[] {s.start(), s.end()}).toList();
        double end = shots.durationSec();
        List<Overlay> out = new ArrayList<>();
        for (Overlay overlay : directed) {
            Shot shot = overlay.shotId() == null ? null : byId.get(overlay.shotId());
            if (overlay.shotId() == null || shot != null && shot.animation() == null) {
                place(out, overlay, cards, animations, end);
            }
        }
        for (Shot shot : shots.shots()) {
            if (shot.text() == null || shot.text().isBlank() || shot.animation() != null || shot.graphic()) {
                continue;
            }
            double from = shot.start() + HEADLINE_LEAD;
            Overlay headline = new Overlay(Overlay.HEADLINE, shot.id(), from, from + HEADLINE_SECONDS, shot.text(), null);
            if (said.test(headline)) {
                place(out, headline, cards, animations, end);
            }
        }
        for (var callout : callouts) {
            Shot shot = byId.get(callout.shotId());
            if (shot == null || shot.animation() != null) {
                continue;
            }
            double from = shot.start() + CALLOUT_LEAD;
            place(out, new Overlay(Overlay.CALLOUT, shot.id(), from, from + CALLOUT_SECONDS, callout.label(),
                    callout.text()), cards, animations, end);
        }
        out.sort(java.util.Comparator.comparingDouble(Overlay::start));
        return out;
    }

    /** Words this long before or after a headline still belong to it. */
    static final double HEADLINE_REACH = 1.0;

    /**
     * Does the narrator say at least half of the headline's words while it is on screen? Run 265 showed "Who lit that?"
     * over the wife, 14 seconds before the cigarette. Numbers are not compared: 1954 is spoken in words.
     */
    static boolean said(Overlay headline, List<Alignment.Word> words) {
        List<String> wanted = java.util.Arrays.stream(plain(headline.title()).split(" "))
                .filter(w -> !w.isEmpty() && w.chars().noneMatch(Character::isDigit)).toList();
        java.util.Set<String> heard = words.stream().filter(w -> w.end() > headline.start() - HEADLINE_REACH
                        && w.start() < headline.end() + HEADLINE_REACH)
                .flatMap(w -> java.util.Arrays.stream(plain(w.text()).split(" ")))
                .collect(java.util.stream.Collectors.toSet());
        return wanted.stream().filter(heard::contains).count() * 2 >= wanted.size();
    }

    private static String plain(String text) {
        return text.toLowerCase(java.util.Locale.ROOT).replaceAll("['\u2019]", "").replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    /** The shortest an overlay may be shown once it is cut at the end of the video. */
    static final double MIN_OVERLAY_SECONDS = 1.5;

    /**
     * Adds the overlay where it is free: past any chapter card it would sit under; left out if it then meets an
     * animation, another overlay or a card, or has too little time before the end.
     */
    private static void place(List<Overlay> out, Overlay overlay, List<double[]> cards, List<double[]> animations,
                              double end) {
        double length = overlay.end() - overlay.start();
        double start = overlay.start();
        for (double[] card : cards) {
            if (start < card[1] && start + length > card[0]) {
                start = card[1];
            }
        }
        double from = start;
        double to = Math.min(from + length, end);
        boolean free = to - from >= MIN_OVERLAY_SECONDS
                && cards.stream().noneMatch(card -> from < card[1] && to > card[0])
                && animations.stream().noneMatch(span -> from < span[1] && to > span[0])
                && out.stream().noneMatch(other -> other.overlaps(from, to));
        if (free) {
            out.add(new Overlay(overlay.kind(), overlay.shotId(), round(from), round(to), overlay.title(),
                    overlay.subtitle()));
        }
    }

    private static double round(double seconds) {
        return Math.round(seconds * 1000) / 1000.0;
    }

    /** Cuts inside a scene move onto the music's beat when one is close (the music is known before the mix). */
    private ShotList onTheBeat(StageContext context, ShotList shots) {
        try {
            List<Double> grid = beats.videoBeats(music.segments(context.files(), context.run().id()));
            ShotList snapped = BeatSnap.shots(shots, grid);
            List<Double> cuts = snapped.shots().stream().skip(1).map(Shot::start).toList();
            log.info("Run {}: {} beat(s) in the music, {}% of the shot cuts on the beat", context.run().id(),
                    grid.size(), Math.round(BeatSnap.onBeat(cuts, grid, 0.06) * 100));
            return snapped;
        } catch (RuntimeException e) {
            log.warn("Run {}: shot cuts left off the beat: {}", context.run().id(), e.getMessage());
            return shots;
        }
    }

    /** Owner image revisions: new prompt and a new seed, so only those images are generated again. */
    static ShotList applyRevisions(ShotList shots, RunOverrides overrides, FormatDefinition.Style style) {
        if (overrides.shots().isEmpty()) {
            return shots;
        }
        Map<String, Integer> perScene = new HashMap<>();
        List<Shot> out = new ArrayList<>();
        for (Shot shot : shots.shots()) {
            String key = shotKey(shot.sceneId(), perScene.merge(shot.sceneId(), 1, Integer::sum));
            RunOverrides.ShotOverride override = overrides.shots().get(key);
            if (override == null || shot.graphic()) {
                out.add(shot);
                continue;
            }
            String prompt = override.prompt() == null || override.prompt().isBlank() ? shot.prompt()
                    : style.promptPrefix() + ", " + override.prompt();
            out.add(shot.withPrompt(prompt, shot.seed() + REVISION_SEED_STEP * Math.max(1, override.attempt())));
        }
        return new ShotList(shots.durationSec(), out);
    }

    public static String shotKey(String sceneId, int indexInScene) {
        return sceneId + "#" + indexInScene;
    }
}
