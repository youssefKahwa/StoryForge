package com.storyforge.orchestrator.visual;

import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.AssetManifest.SceneRef;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.model.ShotList;
import com.storyforge.orchestrator.model.ShotList.Shot;
import com.storyforge.orchestrator.provider.llm.LlmRouter;
import com.storyforge.orchestrator.provider.render.RemotionRenderer;
import com.storyforge.orchestrator.provider.render.RemotionRenderer.SceneCheck;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageContext;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;

/**
 * Moments of a film video with no footage of their own become short animations Claude writes in the channel's design
 * kit (render-svc src/kit), instead of AI pictures. Claude writes them {@link #BATCH} at a time, each call knowing what
 * the earlier ones drew; each scene is checked for safety ({@link SceneCode}), then rendered for three frames
 * (render-svc scenes.mjs). What fails goes back to Claude once with its error; what still fails shows the narrator's
 * line as kinetic text. Only with the Remotion renderer.
 */
@Component
public class SceneDirector {

    private static final Logger log = LoggerFactory.getLogger(SceneDirector.class);

    /** The folder (inside the assets stage) of the scenes and their registry, as render.mjs looks for it. */
    public static final String DIR = "scenes";
    /** A safety cap only: every moment without footage should be animated. */
    static final int MAX_SCENES = 48;
    /** Scenes per Claude call (writing or repairing), so each answer stays well inside the output limit. */
    static final int BATCH = 10;
    /** Gap shots of one script scene merge into one animation up to this long. */
    static final double MAX_SECONDS = 12;
    static final int FPS = 30;
    /** A check frame whose luma varies less than this (0-255 standard deviation) is one flat colour: nothing drawn. */
    static final double BLANK_STDDEV = 2;
    static final int LINE_WORDS = 6;
    private static final Pattern SCENE_FILE = Pattern.compile("scenes[\\\\/](shot_[A-Za-z0-9_]+)\\.jsx");

    private final LlmRouter llm;
    private final ObjectProvider<RemotionRenderer> renderer;

    public SceneDirector(LlmRouter llm, ObjectProvider<RemotionRenderer> renderer) {
        this.llm = llm;
        this.renderer = renderer;
    }

    /** One moment to animate: one or more consecutive shots of the same script scene. Its id is its first shot's. */
    public record Gap(String id, String sceneId, List<Shot> shots) {

        public double start() {
            return shots.get(0).start();
        }

        public double end() {
            return shots.get(shots.size() - 1).end();
        }

        public double seconds() {
            return end() - start();
        }
    }

    public record Draft(String id, String idea, String line, String code) {
    }

    public record Answer(List<Draft> scenes) {
    }

    /** What a gap shot shows: the scene (null id if it could not even be planned) and its picture for other tools. */
    public record Made(SceneRef ref, Path poster) {
    }

    /**
     * A part of a finished video drawn another way.
     *
     * @param suffix   added to the new scenes' ids, so they never write over the ones the video already has
     * @param keep     the scenes the rest of the video uses: id -> code
     * @param onScreen what those show
     * @param refused  what the owner did not want here
     */
    public record Again(String suffix, Map<String, String> keep, List<String> onScreen, List<String> refused,
                        String note) {
        static final Again NONE = new Again("", Map.of(), List.of(), List.of(), "");

        /** For the prompt, after the scenes this call already drew. */
        String lines() {
            StringBuilder out = new StringBuilder();
            if (!onScreen.isEmpty()) {
                out.append("\nElsewhere in this video: ").append(String.join("; ", onScreen));
            }
            if (!refused.isEmpty()) {
                out.append("\nThe owner did NOT like these here, draw something clearly different: ")
                        .append(String.join("; ", refused));
            }
            if (note != null && !note.isBlank()) {
                out.append("\nThe owner asks for this: ").append(note.strip());
            }
            return out.toString();
        }
    }

    public boolean enabled() {
        return renderer.getIfAvailable() != null;
    }

    /**
     * Consecutive gap shots of the same script scene, joined into one moment up to {@link #MAX_SECONDS}; at most
     * {@link #MAX_SCENES} moments, the longest first (a long moment loses most as a still), back in time order.
     */
    static List<Gap> gaps(List<Shot> shots, Set<String> gapIds) {
        List<Gap> out = new ArrayList<>();
        List<Shot> current = new ArrayList<>();
        for (Shot shot : shots) {
            boolean gap = gapIds.contains(shot.id());
            boolean joins = gap && !current.isEmpty() && shot.sceneId() != null
                    && shot.sceneId().equals(current.get(0).sceneId())
                    && Math.abs(current.get(current.size() - 1).end() - shot.start()) < 0.05
                    && shot.end() - current.get(0).start() <= MAX_SECONDS;
            if (!joins && !current.isEmpty()) {
                out.add(new Gap(current.get(0).id(), current.get(0).sceneId(), List.copyOf(current)));
                current = new ArrayList<>();
            }
            if (gap) {
                current.add(shot);
            }
        }
        if (!current.isEmpty()) {
            out.add(new Gap(current.get(0).id(), current.get(0).sceneId(), List.copyOf(current)));
        }
        if (out.size() <= MAX_SCENES) {
            return out;
        }
        return out.stream().sorted(Comparator.comparingDouble(Gap::seconds).reversed()).limit(MAX_SCENES)
                .sorted(Comparator.comparingDouble(Gap::start)).toList();
    }

    /**
     * The scenes for these gap shots: shot id -> what it shows. Shots left out (over the cap, or no scene could be
     * written at all) keep the usual path (AI pictures).
     */
    public Map<String, Made> direct(StageContext context, ShotList shots, Set<String> gapIds, String promptPrefix) {
        return direct(context, shots, gapIds, promptPrefix, Again.NONE);
    }

    public Map<String, Made> direct(StageContext context, ShotList shots, Set<String> gapIds, String promptPrefix,
                                    Again again) {
        RemotionRenderer remotion = renderer.getIfAvailable();
        List<Gap> gaps = gaps(shots.shots(), gapIds).stream()
                .map(gap -> new Gap(gap.id() + again.suffix(), gap.sceneId(), gap.shots())).toList();
        if (remotion == null || gaps.isEmpty()) {
            return Map.of();
        }
        try {
            Alignment alignment = context.files().read(Stage.ALIGN, "alignment.json", Alignment.class);
            List<Scene> scenes = context.files().read(Stage.CRITIQUE, "scenes.json", new TypeReference<List<Scene>>() { });
            Outline outline = context.files().read(Stage.OUTLINE, "outline.json", Outline.class);
            Map<String, Draft> drafts = new LinkedHashMap<>();
            for (List<Gap> batch : batches(gaps, BATCH)) {
                Map<String, String> vars = new HashMap<>();
                vars.put("topic", context.run().topicTitle());
                vars.put("count", String.valueOf(batch.size()));
                vars.put("gaps", batch.stream().map(gap -> describe(gap, shots.shots(), alignment, scenes, outline,
                        promptPrefix)).collect(Collectors.joining("\n\n")));
                vars.put("made", made(drafts.values()) + again.lines());
                Set<String> ids = batch.stream().map(Gap::id).collect(Collectors.toSet());
                try {
                    Answer answer = llm.json(context, Stage.ASSETS, "direct_scenes", vars, Answer.class);
                    if (answer != null && answer.scenes() != null) {
                        answer.scenes().stream().filter(d -> d != null && d.id() != null && ids.contains(d.id()))
                                .forEach(d -> drafts.putIfAbsent(d.id(), d));
                    }
                } catch (RuntimeException e) {
                    log.warn("Run {}: {} scene(s) not written: {}", context.run().id(), batch.size(), e.getMessage());
                }
            }
            if (drafts.isEmpty()) {
                log.warn("Run {}: no Claude scene was written, AI pictures kept", context.run().id());
                return Map.of();
            }
            Path dir = context.files().path(Stage.ASSETS, DIR);
            Files.createDirectories(dir);
            Map<String, String> passed = check(context, remotion, dir, gaps, drafts, again.keep());
            Map<String, Made> out = new HashMap<>();
            int fallback = 0;
            for (Gap gap : gaps) {
                Draft draft = drafts.get(gap.id());
                String line = line(draft, gap, alignment);
                String idea = draft == null || draft.idea() == null ? "" : draft.idea();
                String id = passed.containsKey(gap.id()) ? gap.id() : "line_" + gap.id();
                if (!passed.containsKey(gap.id())) {
                    fallback++;
                }
                Path poster = passed.containsKey(gap.id()) ? dir.resolve(gap.id() + ".png") : null;
                gap.shots().forEach(shot -> out.put(shot.id(), new Made(new SceneRef(id, idea, line), poster)));
            }
            log.info("Run {}: {} moment(s) without footage animated by Claude ({} as a kinetic line instead)",
                    context.run().id(), gaps.size() - fallback, fallback);
            return out;
        } catch (IOException | RuntimeException e) {
            log.warn("Run {}: Claude scenes skipped, AI pictures kept: {}", context.run().id(), e.getMessage());
            return Map.of();
        }
    }

    /**
     * Writes the scenes that pass the safety check, renders them, and sends the failures back to Claude once. Returns
     * the scenes that render (id -> code), which the final registry holds; it compiled as a set in the last check.
     */
    private Map<String, String> check(StageContext context, RemotionRenderer remotion, Path dir, List<Gap> gaps,
                                      Map<String, Draft> drafts, Map<String, String> known) throws IOException {
        Map<String, Integer> frames = new HashMap<>();
        gaps.forEach(gap -> frames.put(gap.id(), (int) Math.max(1, Math.round(gap.seconds() * FPS))));
        Map<String, String> failed = new LinkedHashMap<>();
        Map<String, String> candidates = new LinkedHashMap<>();
        for (Gap gap : gaps) {
            Draft draft = drafts.get(gap.id());
            List<String> problems = draft == null ? List.of("no scene was written") : SceneCode.problems(draft.code());
            if (problems.isEmpty()) {
                candidates.put(gap.id(), draft.code());
            } else {
                failed.put(gap.id(), String.join("; ", problems));
            }
        }
        Map<String, String> passed = render(remotion, dir, candidates, frames, known, failed);
        if (!failed.isEmpty()) {
            Map<String, String> fixed = repair(context, failed, drafts);
            Map<String, String> repaired = new LinkedHashMap<>();
            Map<String, String> stillFailed = new LinkedHashMap<>();
            fixed.forEach((id, code) -> {
                List<String> problems = SceneCode.problems(code);
                if (problems.isEmpty()) {
                    repaired.put(id, code);
                } else {
                    stillFailed.put(id, String.join("; ", problems));
                }
            });
            if (!repaired.isEmpty()) {
                passed = render(remotion, dir, repaired, frames, passed, stillFailed);
            }
            log.info("Run {}: scene repair: {} fixed, {} not", context.run().id(),
                    repaired.keySet().stream().filter(passed::containsKey).count(),
                    failed.size() - repaired.keySet().stream().filter(passed::containsKey).count());
        }
        writeRegistry(dir, passed);
        return passed;
    }

    /**
     * Writes {@code candidates} next to the scenes already known to work, renders the candidates and returns every
     * scene that works. A candidate that breaks the bundle is found from the compiler's message and left out (the
     * rest are checked again without it); failures land in {@code failed}.
     */
    private Map<String, String> render(RemotionRenderer remotion, Path dir, Map<String, String> candidates,
                                       Map<String, Integer> frames, Map<String, String> known,
                                       Map<String, String> failed) throws IOException {
        Map<String, String> pending = new LinkedHashMap<>(candidates);
        Map<String, String> passed = new LinkedHashMap<>(known);
        for (int attempt = 0; attempt < 2 && !pending.isEmpty(); attempt++) {
            Map<String, String> all = new LinkedHashMap<>(known);
            all.putAll(pending);
            for (Map.Entry<String, String> scene : pending.entrySet()) {
                Files.writeString(dir.resolve(scene.getKey() + ".jsx"), scene.getValue(), StandardCharsets.UTF_8);
            }
            Path registry = writeRegistry(dir, all);
            List<Map<String, Object>> checks = pending.keySet().stream()
                    .map(id -> Map.<String, Object>of("id", id, "durationInFrames", frames.get(id))).toList();
            Map<String, SceneCheck> results = remotion.checkScenes(registry, checks, dir.resolve("check"));
            Map<String, String> retry = new LinkedHashMap<>();
            boolean bundleFailed = results.values().stream().allMatch(r -> !r.ok() && r.error() != null
                    && r.error().startsWith("does not compile"));
            if (bundleFailed) {
                String message = results.values().stream().findFirst().map(SceneCheck::error).orElse("");
                Set<String> culprits = culprits(message, pending.keySet());
                for (Map.Entry<String, String> scene : pending.entrySet()) {
                    if (culprits.isEmpty() || culprits.contains(scene.getKey())) {
                        failed.put(scene.getKey(), shorten(message));
                    } else {
                        retry.put(scene.getKey(), scene.getValue());
                    }
                }
            } else {
                for (Map.Entry<String, String> scene : pending.entrySet()) {
                    SceneCheck result = results.get(scene.getKey());
                    String problem = result == null ? "no check result" : !result.ok() ? shorten(result.error())
                            : blank(result.frames()) ? "the scene draws nothing visible (the frames are one flat colour)"
                            : null;
                    if (problem == null) {
                        passed.put(scene.getKey(), scene.getValue());
                        poster(dir, scene.getKey(), result.frames());
                    } else {
                        failed.put(scene.getKey(), problem);
                    }
                }
            }
            pending = retry;
        }
        return passed;
    }

    /** The scene files a bundle error names. */
    static Set<String> culprits(String message, Set<String> ids) {
        Set<String> out = new java.util.LinkedHashSet<>();
        Matcher m = SCENE_FILE.matcher(message == null ? "" : message);
        while (m.find()) {
            if (ids.contains(m.group(1))) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    /** One repair call per {@link #BATCH} failed scenes; a scene never written has nothing to repair. */
    private Map<String, String> repair(StageContext context, Map<String, String> failed, Map<String, Draft> drafts) {
        List<String> ids = failed.keySet().stream()
                .filter(id -> drafts.get(id) != null && drafts.get(id).code() != null).toList();
        Map<String, String> out = new LinkedHashMap<>();
        for (List<String> batch : batches(ids, BATCH)) {
            try {
                String broken = batch.stream().map(id -> {
                    Draft draft = drafts.get(id);
                    return "### " + id + "\nError: " + failed.get(id) + "\nIdea: "
                            + (draft.idea() == null ? "" : draft.idea()) + "\nCode:\n" + draft.code();
                }).collect(Collectors.joining("\n\n"));
                Answer answer = llm.json(context, Stage.ASSETS, "fix_scenes", Map.of("scenes", broken), Answer.class);
                if (answer != null && answer.scenes() != null) {
                    answer.scenes().stream().filter(d -> d != null && d.id() != null && batch.contains(d.id())
                            && d.code() != null).forEach(d -> out.putIfAbsent(d.id(), d.code()));
                }
            } catch (RuntimeException e) {
                log.warn("Run {}: scene repair failed: {}", context.run().id(), e.getMessage());
            }
        }
        return out;
    }

    static <T> List<List<T>> batches(List<T> items, int size) {
        List<List<T>> out = new ArrayList<>();
        for (int from = 0; from < items.size(); from += size) {
            out.add(List.copyOf(items.subList(from, Math.min(items.size(), from + size))));
        }
        return out;
    }

    /** The scenes earlier calls drew, so the next ones vary the pictures and keep the look. */
    static String made(java.util.Collection<Draft> drafts) {
        String list = drafts.stream().filter(d -> d.idea() != null && !d.idea().isBlank())
                .map(d -> "- " + d.id() + ": " + d.idea().strip()).collect(Collectors.joining("\n"));
        return list.isEmpty() ? "(none yet: these are the first)" : list;
    }

    /** The registry render-svc bundles as `@scenes`: every working scene by id. */
    public static Path writeRegistry(Path dir, Map<String, String> scenes) throws IOException {
        StringBuilder out = new StringBuilder("// Written by StoryForge: the scenes Claude made for this run.\n");
        List<String> ids = new ArrayList<>(scenes.keySet());
        for (int i = 0; i < ids.size(); i++) {
            out.append("import scene").append(i).append(" from './").append(ids.get(i)).append(".jsx';\n");
        }
        out.append("export const SCENES = {");
        for (int i = 0; i < ids.size(); i++) {
            out.append(i == 0 ? " " : ", ").append(ids.get(i)).append(": scene").append(i);
        }
        out.append(ids.isEmpty() ? "};\n" : " };\n");
        Path registry = dir.resolve("index.jsx");
        Files.writeString(registry, out.toString(), StandardCharsets.UTF_8);
        return registry;
    }

    /** The middle check frame, kept as the scene's picture for tools that need a still. */
    private static void poster(Path dir, String id, List<String> frames) {
        if (frames == null || frames.size() < 2) {
            return;
        }
        try {
            Files.copy(Path.of(frames.get(1)), dir.resolve(id + ".png"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.debug("No poster for {}: {}", id, e.getMessage());
        }
    }

    /** True when the middle frame is one flat colour. */
    static boolean blank(List<String> frames) {
        if (frames == null || frames.size() < 2) {
            return false;
        }
        try {
            java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(Path.of(frames.get(1)).toFile());
            if (image == null) {
                return false;
            }
            return stddev(image) < BLANK_STDDEV;
        } catch (IOException e) {
            return false;
        }
    }

    static double stddev(java.awt.image.BufferedImage image) {
        double sum = 0;
        double squares = 0;
        int n = 0;
        for (int y = 0; y < image.getHeight(); y += 2) {
            for (int x = 0; x < image.getWidth(); x += 2) {
                int rgb = image.getRGB(x, y);
                double luma = ((rgb >> 16) & 255) * 0.299 + ((rgb >> 8) & 255) * 0.587 + (rgb & 255) * 0.114;
                sum += luma;
                squares += luma * luma;
                n++;
            }
        }
        double mean = sum / Math.max(1, n);
        return Math.sqrt(Math.max(0, squares / Math.max(1, n) - mean * mean));
    }

    /** The short line shown if the scene cannot be drawn: Claude's, else the first words said over the moment. */
    static String line(Draft draft, Gap gap, Alignment alignment) {
        if (draft != null && draft.line() != null && !draft.line().isBlank()) {
            return draft.line().strip();
        }
        List<String> said = said(gap, alignment.words()).stream().map(Alignment.Word::text).toList();
        return String.join(" ", said.subList(0, Math.min(LINE_WORDS, said.size())));
    }

    private static List<Alignment.Word> said(Gap gap, List<Alignment.Word> words) {
        return words.stream().filter(w -> w.start() >= gap.start() - 0.05 && w.start() < gap.end()).toList();
    }

    /** One gap for the prompt: its length, its mood and take, the words with their times, and what is around it. */
    static String describe(Gap gap, List<Shot> shots, Alignment alignment, List<Scene> scenes, Outline outline,
                           String promptPrefix) {
        Scene scene = scenes.stream().filter(s -> s.id().equals(gap.sceneId())).findFirst().orElse(null);
        String take = scene == null || outline == null ? null : outline.beats().stream()
                .filter(b -> b.beat().equals(scene.beat())).map(Outline.Beat::take).filter(t -> t != null)
                .findFirst().orElse(null);
        String words = said(gap, alignment.words()).stream()
                .map(w -> String.format(Locale.ROOT, "%s@%.1f", w.text(), Math.max(0, w.start() - gap.start())))
                .collect(Collectors.joining(" "));
        int index = shots.indexOf(gap.shots().get(0));
        int last = shots.indexOf(gap.shots().get(gap.shots().size() - 1));
        String before = index > 0 ? picture(shots.get(index - 1), promptPrefix) : "(the video starts)";
        String after = last >= 0 && last + 1 < shots.size() ? picture(shots.get(last + 1), promptPrefix)
                : "(the video ends)";
        return String.format(Locale.ROOT, "id: %s | %.1f seconds (%d frames) | mood: %s%n"
                        + "the moment was meant to show: %s%n"
                        + "the take on this part of the story: %s%n"
                        + "said (word@seconds from the scene's start): %s%n"
                        + "the film just before: %s | just after: %s",
                gap.id(), gap.seconds(), Math.round(gap.seconds() * FPS),
                scene == null || scene.tone() == null ? "neutral" : scene.tone().toLowerCase(Locale.ROOT),
                picture(gap.shots().get(0), promptPrefix), take == null ? "(none)" : take, words, before, after);
    }

    private static String picture(Shot shot, String promptPrefix) {
        String prompt = shot.prompt() == null ? shot.type() : shot.prompt();
        String prefix = promptPrefix == null ? "" : promptPrefix + ", ";
        String plain = !prefix.isEmpty() && prompt.startsWith(prefix) ? prompt.substring(prefix.length()) : prompt;
        return plain.length() > 220 ? plain.substring(0, 220) + "..." : plain;
    }

    private static String shorten(String error) {
        if (error == null) {
            return "unknown error";
        }
        String flat = error.replaceAll("\\s+", " ").strip();
        return flat.length() > 600 ? flat.substring(0, 600) + "..." : flat;
    }
}
