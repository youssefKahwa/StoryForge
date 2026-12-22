package com.storyforge.orchestrator.stage.worker;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.model.Critique;
import com.storyforge.orchestrator.model.Dossier;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.provider.llm.LlmRouter;
import com.storyforge.orchestrator.run.RunService;
import com.storyforge.orchestrator.script.NarrationStyle;
import com.storyforge.orchestrator.script.SfmParseException;
import com.storyforge.orchestrator.script.SfmParser;
import com.storyforge.orchestrator.script.SpokenCheck;
import com.storyforge.orchestrator.script.StoryCheck;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageContext;
import com.storyforge.orchestrator.stage.StageWorker;
import com.storyforge.orchestrator.voice.VoiceCalibration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class CritiqueStage implements StageWorker {

    private static final Logger log = LoggerFactory.getLogger(CritiqueStage.class);

    /** @param faults major findings of the measured checks, which judge every version alike; the critic does not. */
    record Version(String markup, List<Scene> scenes, Critique critique, long faults) {
    }

    public record Correction(String scene, String old, @JsonProperty("new") String fixed, String why) {
    }

    public record Corrections(List<Correction> corrections) {
    }

    /** The whole script of a preview run, for the owner to read. */
    static final String FULL_SCRIPT = "script_full.sfm.md";
    private static final Pattern SCENE_HEADER = Pattern.compile("^##\\s*SCENE\\s",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);
    private static final Pattern QUOTE = Pattern.compile("[\"\u201c][^\"\u201c\u201d]{2,}[\"\u201d]");
    private static final double LENGTH_MARGIN = 0.8;
    // Scripts now have few pauses (one per scene at most), so almost all the runtime is speech.
    private static final double SPEECH_SHARE = 0.97;

    private final LlmRouter llm;
    private final JsonMapper json;
    private final StoryForgeProperties properties;
    private final VoiceCalibration calibration;
    private final NarrationStyle style;
    private final RunService runs;

    public CritiqueStage(LlmRouter llm, JsonMapper json, StoryForgeProperties properties,
                         VoiceCalibration calibration, NarrationStyle style, RunService runs) {
        this.runs = runs;
        this.calibration = calibration;
        this.style = style;
        this.llm = llm;
        this.json = json;
        this.properties = properties;
    }

    @Override
    public Stage stage() {
        return Stage.CRITIQUE;
    }

    @Override
    public List<String> outputs() {
        return List.of("critique.json", "script.sfm.md", "scenes.json");
    }

    @Override
    public void execute(StageContext context) {
        Outline outline = context.files().read(Stage.OUTLINE, "outline.json", Outline.class);
        Dossier dossier = context.files().read(Stage.RESEARCH, "dossier.json", Dossier.class);
        String outlineJson = json.writeValueAsString(outline.spine() == null ? outline.beats() : outline);
        String claimsJson = json.writeValueAsString(dossier.claims());
        String markup = context.files().readText(Stage.SCRIPT, "script.sfm.md");

        String voice = context.run().voice() != null ? context.run().voice() : properties.narration().voice();
        int wordsPerMinute = calibration.wordsPerMinute(voice);
        int preview = properties.defaults().preview();
        // The outline knows the story's length. A preview shortens the run's target after this stage, so the run's own
        // target is only used without an outline length: the full video made after a preview (run 65) was otherwise
        // trimmed from 2172 to 453 words, to the preview's three minutes.
        int plannedSeconds = outline.totalSeconds() > 0 ? outline.totalSeconds() : context.run().targetSeconds();
        int floor = context.run().requestedSeconds();
        int targetSeconds = lengthTarget(estimatedSeconds(SfmParser.parse(markup), wordsPerMinute), floor,
                plannedSeconds);
        double tolerance = properties.qa().durationTolerance() * LENGTH_MARGIN;
        Version best = null;
        String story = style.vars(context).get("story");
        int maxRewrites = properties.llm().maxRewrites();
        for (int round = 0; round <= maxRewrites; round++) {
            Critique critique = llm.json(context, stage(), "critique",
                            Map.of("script", markup, "outline", outlineJson, "claims", claimsJson, "story", story),
                            Critique.class)
                    .evaluated(properties.qa().criticAverage(), properties.qa().criticHook(), round);
            List<Scene> scenes = SfmParser.parse(markup);
            targetSeconds = lengthTarget(estimatedSeconds(scenes, wordsPerMinute), floor, plannedSeconds);
            critique = critique.withLength(wordCount(scenes), estimatedSeconds(scenes, wordsPerMinute), targetSeconds,
                    tolerance, wordsPerMinute);
            SpokenCheck.Result spoken = SpokenCheck.check(scenes);
            critique = critique.withSpoken(spoken.flags(), spoken.hasMajor());
            StoryCheck.Result told = StoryCheck.check(scenes, outline, context.run().topicTitle());
            critique = critique.withSpoken(told.flags(), told.hasMajor());
            log.info("Run {} critique round {}: spoken check {} ({} flags), story check {} flag(s)", context.run().id(),
                    round, spoken.stats(), spoken.flags().size(), told.flags().size());
            Version version = new Version(markup, scenes, critique, Stream.concat(spoken.flags().stream(),
                    told.flags().stream()).filter(flag -> "major".equals(flag.severity())).count());
            if (best == null || better(version, best)) {
                best = version;
            }
            if (critique.passed() || round == maxRewrites) {
                break;
            }
            log.info("Run {} critique round {} below threshold (avg {}, hook {}), rewriting", context.run().id(),
                    round, critique.average(), critique.hook());
            Map<String, String> vars = new HashMap<>(style.vars(context));
            vars.putAll(Map.of(
                    "script", markup,
                    "critique", json.writeValueAsString(critique),
                    "outline", outlineJson,
                    "claims", claimsJson,
                    "total_words", String.valueOf(Math.round(targetSeconds * wordsPerMinute / 60.0 * SPEECH_SHARE))));
            String rewritten = llm.text(context, Stage.SCRIPT, "rewrite", vars);
            try {
                if (keepsScenes(scenes, SfmParser.parse(rewritten))) {
                    markup = rewritten;
                } else {
                    log.warn("Run {}: the rewrite lost or changed scenes, keeping the version before it",
                            context.run().id());
                }
            } catch (SfmParseException e) {
                log.warn("Rewrite produced invalid markup, keeping previous version: {}", e.getMessage());
            }
        }
        targetSeconds = best.critique().targetSeconds();
        if (!best.critique().lengthOk()) {
            best = trimmed(context, best, targetSeconds, tolerance, wordsPerMinute);
        }
        best = endingCleaned(context, best, targetSeconds, tolerance, wordsPerMinute);
        if (outline.spine() != null) {
            best = corrected(context, best, claimsJson);
        }
        context.files().write(Stage.CRITIQUE, "critique.json", best.critique());
        String kept = best.markup();
        List<Scene> scenes = best.scenes();
        if (preview > 0) {
            int count = previewScenes(scenes, preview, wordsPerMinute);
            context.files().writeText(Stage.CRITIQUE, FULL_SCRIPT, kept);
            kept = firstScenes(kept, count);
            scenes = SfmParser.parse(kept);
            int seconds = (int) Math.round(estimatedSeconds(scenes, wordsPerMinute));
            log.info("Run {}: preview of {} of {} scenes, about {} s; the whole script is in {}", context.run().id(),
                    count, best.scenes().size(), seconds, FULL_SCRIPT);
            runs.updateTargetSeconds(context.run().id(), seconds);
        } else if (targetSeconds != context.run().targetSeconds()) {
            runs.updateTargetSeconds(context.run().id(), targetSeconds);
        }
        context.files().writeText(Stage.CRITIQUE, "script.sfm.md", kept);
        context.files().write(Stage.CRITIQUE, "scenes.json", scenes);
    }

    /**
     * The length a script is held to. The outline may plan more than the owner asked for; a script that ends up between
     * the two is finished, not short. Run 265 (asked 15 min, planned 20, written 18) was padded with "Her hair catches
     * the light. It made no difference."
     */
    static int lengthTarget(double seconds, int floor, int planned) {
        return Math.min(planned, Math.max(floor, (int) Math.round(seconds)));
    }

    /** An edit of the wording keeps every scene: run 265 lost its intro in a length edit. */
    static boolean sameScenes(List<Scene> before, List<Scene> after) {
        return before.stream().map(Scene::id).toList().equals(after.stream().map(Scene::id).toList());
    }

    /** A rewrite keeps every scene in its order; it may add one, when the critique said a part is missing. */
    static boolean keepsScenes(List<Scene> before, List<Scene> after) {
        List<String> old = before.stream().map(Scene::id).toList();
        return after.stream().map(Scene::id).filter(old::contains).toList().equals(old);
    }

    /** The last look at the plot: single lines that contradict the film are replaced, nothing else can change. */
    private Version corrected(StageContext context, Version best, String claimsJson) {
        try {
            Corrections answer = llm.json(context, Stage.CRITIQUE, "film_facts", Map.of(
                    "topic", context.run().topicTitle(), "claims", claimsJson, "script", best.markup(),
                    "quotes", quotes(best.scenes())),
                    Corrections.class);
            String markup = best.markup();
            for (Correction correction : answer.corrections() == null ? List.<Correction>of() : answer.corrections()) {
                String next = apply(markup, correction);
                log.info("Run {}: scene {} {}: \"{}\" -> \"{}\" ({})", context.run().id(), correction.scene(),
                        next.equals(markup) ? "correction not usable" : "corrected", correction.old(),
                        correction.fixed(), correction.why());
                markup = next;
            }
            return new Version(markup, SfmParser.parse(markup), best.critique(), best.faults());
        } catch (RuntimeException e) {
            log.warn("Run {}: the script was not checked against the film: {}", context.run().id(), e.getMessage());
            return best;
        }
    }

    /** Every line the script puts in someone's mouth, numbered: a checker asked for "all quotes" skips some. */
    static String quotes(List<Scene> scenes) {
        List<String> out = new ArrayList<>();
        for (Scene scene : scenes) {
            Matcher quote = QUOTE.matcher(scene.narration() == null ? "" : scene.narration());
            while (quote.find()) {
                out.add((out.size() + 1) + " | scene " + scene.id() + " | " + quote.group().replaceAll("\\s+", " "));
            }
        }
        return out.isEmpty() ? "(none)" : String.join("\n", out);
    }

    /** The markup with this one correction; unchanged when its line is not there exactly once or is not narration. */
    static String apply(String markup, Correction correction) {
        String old = correction.old() == null ? "" : correction.old().strip();
        String fixed = correction.fixed() == null ? "" : correction.fixed().strip();
        int at = old.isEmpty() ? -1 : markup.indexOf(old);
        if (at < 0 || fixed.isEmpty() || markup.indexOf(old, at + 1) >= 0 || (old + fixed).matches("(?s).*[\\n@#].*")) {
            return markup;
        }
        String line = markup.substring(markup.lastIndexOf('\n', at) + 1, at + old.length()).strip();
        // Only what is said may change, and which moment of the film is heard.
        if (line.startsWith("@") && !line.startsWith("@film:") || line.startsWith("#")) {
            return markup;
        }
        String next = markup.substring(0, at) + fixed + markup.substring(at + old.length());
        try {
            return sameScenes(SfmParser.parse(markup), SfmParser.parse(next)) ? next : markup;
        } catch (SfmParseException e) {
            return markup;
        }
    }

    /** How many whole scenes from the start come closest to this length; at least one. */
    static int previewScenes(List<Scene> scenes, int seconds, int wordsPerMinute) {
        int best = 1;
        for (int count = 2; count <= scenes.size(); count++) {
            if (Math.abs(estimatedSeconds(scenes.subList(0, count), wordsPerMinute) - seconds)
                    < Math.abs(estimatedSeconds(scenes.subList(0, best), wordsPerMinute) - seconds)) {
                best = count;
            }
        }
        return best;
    }

    /** The markup up to the scene after the first {@code count}. */
    static String firstScenes(String markup, int count) {
        Matcher header = SCENE_HEADER.matcher(markup);
        for (int i = 0; header.find(); i++) {
            if (i == count) {
                return markup.substring(0, header.start()).stripTrailing() + "\n";
            }
        }
        return markup;
    }

    /** One ask at the end, whatever the rewrites did (see SpokenCheck.cleanEnding). */
    private Version endingCleaned(StageContext context, Version best, int targetSeconds, double tolerance,
                                  int wordsPerMinute) {
        String cleaned = SpokenCheck.cleanEnding(best.markup());
        if (cleaned.equals(best.markup())) {
            return best;
        }
        try {
            List<Scene> scenes = SfmParser.parse(cleaned);
            log.info("Run {}: extra asks removed from the last scene", context.run().id());
            return new Version(cleaned, scenes, best.critique().withLength(wordCount(scenes),
                    estimatedSeconds(scenes, wordsPerMinute), targetSeconds, tolerance, wordsPerMinute), best.faults());
        } catch (SfmParseException e) {
            log.warn("Ending clean-up produced invalid markup, kept the script as it was: {}", e.getMessage());
            return best;
        }
    }

    private Version trimmed(StageContext context, Version best, int targetSeconds, double tolerance,
                            int wordsPerMinute) {
        int words = wordCount(best.scenes());
        int goal = (int) Math.round(words * targetSeconds / Math.max(1.0, best.critique().estimatedSeconds()));
        String markup = llm.text(context, Stage.CRITIQUE, "trim", Map.of(
                "script", best.markup(),
                "words", String.valueOf(words),
                "target_words", String.valueOf(goal),
                "direction", goal < words ? "cut" : "add",
                "delta", String.valueOf(Math.abs(words - goal))));
        try {
            List<Scene> scenes = SfmParser.parse(markup);
            Critique critique = best.critique().withLength(wordCount(scenes), estimatedSeconds(scenes, wordsPerMinute),
                    targetSeconds, tolerance, wordsPerMinute);
            double before = Math.abs(best.critique().estimatedSeconds() - targetSeconds);
            double after = Math.abs(critique.estimatedSeconds() - targetSeconds);
            if (!sameScenes(best.scenes(), scenes)) {
                log.warn("Run {}: the length edit lost or changed scenes, keeping the version before it",
                        context.run().id());
            } else if (after < before) {
                log.info("Run {} trimmed script from {} to {} words", context.run().id(), words, critique.words());
                return new Version(markup, scenes, critique, best.faults());
            }
        } catch (SfmParseException e) {
            log.warn("Trim produced invalid markup, keeping previous version: {}", e.getMessage());
        }
        return best;
    }

    static double estimatedSeconds(List<Scene> scenes, int wordsPerMinute) {
        double total = 0;
        for (Scene scene : scenes) {
            double speed = scene.speed() > 0 ? scene.speed() : 1.0;
            total += scene.words().size() * 60.0 / (wordsPerMinute * speed);
            total += (scene.silenceBeforeMs() + scene.holdAfterMs()) / 1000.0;
            total += scene.segments().stream().filter(Scene.Segment::silent).mapToInt(Scene.Segment::pauseMs).sum()
                    / 1000.0;
        }
        return total;
    }

    static int wordCount(List<Scene> scenes) {
        return scenes.stream().mapToInt(scene -> scene.words().size()).sum();
    }

    /** Fewer measured faults win; the critic names new ones every round, so its list only decides between equals. */
    static boolean better(Version candidate, Version current) {
        return candidate.faults() != current.faults() ? candidate.faults() < current.faults()
                : better(candidate.critique(), current.critique());
    }

    /**
     * Which version to keep: the one with fewer open major problems first (a rewrite that fixes them is never thrown
     * away for a slightly higher score), then the right length (a trim can still fix that), then the score.
     */
    static boolean better(Critique candidate, Critique current) {
        long candidateMajors = openMajors(candidate);
        long currentMajors = openMajors(current);
        if (candidateMajors != currentMajors) {
            return candidateMajors < currentMajors;
        }
        if (candidate.lengthOk() != current.lengthOk()) {
            return candidate.lengthOk();
        }
        return candidate.average() > current.average();
    }

    /** Major and critical flags still open; the length flag is left out (a trim fixes it after the rewrites). */
    static long openMajors(Critique critique) {
        return critique.flags() == null ? 0 : critique.flags().stream()
                .filter(flag -> !(flag.issue() != null && flag.issue().startsWith("Script runs about")))
                .filter(flag -> !flag.resolved()
                        && ("major".equalsIgnoreCase(flag.severity()) || "critical".equalsIgnoreCase(flag.severity())))
                .count();
    }
}
