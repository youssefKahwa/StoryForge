package com.storyforge.orchestrator.stage.worker;

import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.format.FormatDefinition;
import com.storyforge.orchestrator.format.FormatRegistry;
import com.storyforge.orchestrator.inspiration.MainVideoReader;
import com.storyforge.orchestrator.model.Dossier;
import com.storyforge.orchestrator.model.InspirationIdeas;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.TopicBrief;
import com.storyforge.orchestrator.model.VideoTranscript;
import com.storyforge.orchestrator.provider.llm.LlmRouter;
import com.storyforge.orchestrator.run.RunService;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageContext;
import com.storyforge.orchestrator.stage.StageWorker;
import com.storyforge.orchestrator.voice.VoiceCalibration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class OutlineStage implements StageWorker {

    private static final Logger log = LoggerFactory.getLogger(OutlineStage.class);

    // Scripts now have few pauses (one per scene at most), so almost all the runtime is speech.
    private static final double SPEECH_SHARE = 0.97;

    private final LlmRouter llm;
    private final FormatRegistry formats;
    private final JsonMapper json;
    private final StoryForgeProperties properties;
    private final VoiceCalibration calibration;
    private final MainVideoReader mainVideos;
    private final RunService runs;
    private final ClipCoverage coverage;

    static final int MIN_SCENES = 5;
    static final int MAX_SCENES = 6;
    private static final int MIN_SCENES_SHORT = 3;
    /** The main video in stretches of this many seconds, each with what was said. */
    static final int TIMELINE_CHUNK = 30;
    /** A fast storyteller says about 100 words in a chunk; a lower limit cut off what the details mean (run 265). */
    private static final int CHUNK_WORDS = 120;
    /** The film's real ending and its answer are never rushed: at least this share of the video. */
    static final double ENDING_SHARE = 0.2;
    /** A stretch YouTube's "most replayed" curve rates at least this high is what viewers came back for. */
    static final double REPLAYED = 0.5;

    public OutlineStage(LlmRouter llm, FormatRegistry formats, JsonMapper json, StoryForgeProperties properties,
                        VoiceCalibration calibration, MainVideoReader mainVideos, RunService runs,
                        ClipCoverage coverage) {
        this.coverage = coverage;
        this.mainVideos = mainVideos;
        this.runs = runs;
        this.llm = llm;
        this.formats = formats;
        this.json = json;
        this.properties = properties;
        this.calibration = calibration;
    }

    @Override
    public Stage stage() {
        return Stage.OUTLINE;
    }

    @Override
    public List<String> outputs() {
        return List.of("outline.json");
    }

    @Override
    public void execute(StageContext context) {
        TopicBrief brief = context.files().read(Stage.SELECT, "topic_brief.json", TopicBrief.class);
        Dossier dossier = context.files().read(Stage.RESEARCH, "dossier.json", Dossier.class);
        FormatDefinition format = formats.get(context.run().format());
        InspirationIdeas ideas = context.files().exists(Stage.DISCOVER, DiscoverStage.INSPIRATION)
                ? context.files().read(Stage.DISCOVER, DiscoverStage.INSPIRATION, InspirationIdeas.class) : null;
        boolean blueprint = ideas != null && ideas.hasBlueprint();
        // The narrator's own measured speed (the critique uses the same), so a 10-minute plan is 10 minutes of voice.
        String voice = context.run().voice() != null ? context.run().voice() : properties.narration().voice();
        int wordsPerMinute = calibration.wordsPerMinute(voice);
        Optional<MainVideoReader.MainVideo> main = blueprint ? mainVideos.read(context.run().inspirationId())
                : Optional.empty();
        boolean timed = main.isPresent() && main.get().transcript().timed();
        Map<String, String> vars = new HashMap<>();
        vars.put("blueprint", blueprint ? json.writeValueAsString(ideas.blueprint()) : "[]");
        vars.put("topic", brief.title());
        vars.put("angle", brief.angle());
        vars.put("core_promise", brief.corePromise());
        // The owner's length is the floor; the story may take longer, up to the ceiling, when it has the moments.
        int floor = context.run().requestedSeconds();
        int ceiling = Math.max(properties.defaults().maxSeconds(), floor);
        vars.put("target_seconds", String.valueOf(floor));
        vars.put("min_seconds", String.valueOf(floor));
        vars.put("max_seconds", String.valueOf(ceiling));
        vars.put("min_minutes", minutes(floor));
        vars.put("max_minutes", minutes(ceiling));
        vars.put("words_per_minute", String.valueOf(wordsPerMinute));
        vars.put("total_words", String.valueOf(Math.round(floor * wordsPerMinute / 60.0 * SPEECH_SHARE)));
        vars.put("beats", json.writeValueAsString(format.beats()));
        vars.put("story", ideas != null && ideas.story() != null ? ideas.story() : "(none)");
        vars.put("timeline", timed ? timeline(main.get().transcript()) : "(none)");
        vars.put("extras", ideas != null && ideas.extras() != null && !ideas.extras().isEmpty()
                ? String.join("\n", ideas.extras()) : "(none)");
        vars.put("dossier", json.writeValueAsString(Map.of(
                "claims", dossier.claims(),
                "wowFacts", dossier.wowFacts() == null ? List.of() : dossier.wowFacts(),
                "timeline", dossier.timeline() == null ? List.of() : dossier.timeline())));
        vars.put("fix", "(none)");
        Outline draft = llm.json(context, stage(), "outline", vars, Outline.class);
        List<String> problems = problems(draft, floor);
        if (!problems.isEmpty()) {
            log.info("Run {}: the outline misses something, asking once more: {}", context.run().id(), problems);
            vars.put("fix", String.join("\n", problems));
            Outline second = llm.json(context, stage(), "outline", vars, Outline.class);
            if (problems(second, floor).size() < problems.size()) {
                draft = second;
            }
        }
        if (draft.beats() == null || draft.beats().isEmpty()) {
            throw new IllegalStateException("Outline has no beats");
        }
        draft = withQuestion(draft, OwnerQuestion.of(brief.angle()));
        int runtime = runtime(draft, floor, ceiling);
        log.info("Run {}: the story takes {} min ({} beats; asked {} min, up to {})", context.run().id(),
                minutes(runtime), draft.beats().size(), minutes(floor), minutes(ceiling));
        Outline written = normalize(draft, runtime, wordsPerMinute);
        context.files().write(Stage.OUTLINE, "outline.json", written);
        if (runtime != context.run().targetSeconds()) {
            // Every later stage re-reads the run: the script's budget, the trim, the time-fit and QA follow.
            runs.updateTargetSeconds(context.run().id(), runtime);
        }
        // Before any script, voice or picture: too few parts that can show the film stop here.
        coverage.check(context, written, brief.title());
    }

    /** The length the story asked for, kept between the owner's length and the ceiling; the floor when it gave none. */
    static int runtime(Outline draft, int floor, int ceiling) {
        if (draft.totalSeconds() <= 0) {
            return floor;
        }
        return Math.max(floor, Math.min(ceiling, draft.totalSeconds()));
    }

    private static String minutes(int seconds) {
        return seconds % 60 == 0 ? String.valueOf(seconds / 60)
                : String.format(Locale.ROOT, "%.1f", seconds / 60.0);
    }

    /** A video of this length or more has room for every part; a shorter one (a test) tells the same shape with less. */
    private static final int FULL_SHAPE_FROM = 300;

    /** What is missing from the shape every video has; empty when the outline can be written. */
    static List<String> problems(Outline outline, int floor) {
        List<String> found = new ArrayList<>();
        List<String> ids = outline.beats() == null ? List.of() : outline.beats().stream().map(Outline.Beat::beat).toList();
        boolean full = floor >= FULL_SHAPE_FROM;
        if (ids.isEmpty() || !Outline.QUESTION.equals(ids.get(0))) {
            found.add("The first beat must be \"" + Outline.QUESTION + "\".");
        }
        long scenes = ids.stream().filter(id -> id != null && id.startsWith(Outline.STORY)).count();
        if (scenes < (full ? MIN_SCENES : MIN_SCENES_SHORT) || scenes > MAX_SCENES) {
            found.add("There are " + scenes + " \"" + Outline.STORY + "\" beats: choose the "
                    + (full ? MIN_SCENES : MIN_SCENES_SHORT) + " to " + MAX_SCENES + " strongest scenes of the film.");
        }
        int end = ids.size();
        if (end < 2 || !Outline.ENDING.equals(ids.get(end - 2)) || !Outline.ANSWER.equals(ids.get(end - 1))) {
            found.add("The last two beats must be \"" + Outline.ENDING + "\" and \"" + Outline.ANSWER + "\".");
        }
        Outline.Spine spine = outline.spine();
        if (spine == null || blank(spine.question()) || blank(spine.idea()) || blank(spine.answer())) {
            found.add("The spine must have \"question\", \"idea\" and \"answer\".");
        }
        long speaks = spine == null || spine.speaks() == null ? 0
                : spine.speaks().stream().filter(speak -> ids.contains(speak.beat())).count();
        if (speaks < (full ? 2 : 1) || speaks > 3) {
            found.add("\"speaks\" has " + speaks + " usable film moments: give " + (full ? 2 : 1)
                    + " to 3, each with the id of an existing beat.");
        }
        if (spine == null || spine.people() == null || spine.people().isEmpty()) {
            found.add("\"people\" is empty: list everyone the viewer must meet.");
        }
        return found;
    }

    /** The question the owner picked is asked as they picked it. */
    static Outline withQuestion(Outline draft, Optional<String> chosen) {
        Outline.Spine s = draft.spine();
        return s == null || chosen.isEmpty() ? draft : new Outline(draft.totalSeconds(), draft.beats(),
                new Outline.Spine(s.arc(), s.plants(), s.hooks(), s.chosenHook(), s.people(), s.message(),
                        chosen.get(), s.idea(), s.answer(), s.twistIn(), s.speaks()));
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * The main video for the story editor: one line per TIMELINE_CHUNK seconds with what was said (any language,
     * shortened), and a star where YouTube's "most replayed" curve shows viewers came back.
     */
    static String timeline(VideoTranscript main) {
        List<VideoTranscript.Line> lines = main.segments();
        double end = lines.stream().mapToDouble(VideoTranscript.Line::end).max().orElse(0);
        StringBuilder out = new StringBuilder();
        for (double from = 0; from < end; from += TIMELINE_CHUNK) {
            double a = from;
            double b = from + TIMELINE_CHUNK;
            String said = String.join(" ", lines.stream().filter(l -> l.start() >= a && l.start() < b)
                    .map(VideoTranscript.Line::text).toList()).strip();
            if (said.isEmpty()) {
                continue;
            }
            String[] words = said.split("\\s+");
            if (words.length > CHUNK_WORDS) {
                said = String.join(" ", java.util.Arrays.copyOf(words, CHUNK_WORDS)) + " ...";
            }
            boolean replayed = main.heatmap() != null && main.heatmap().stream()
                    .anyMatch(h -> h.value() >= REPLAYED && h.start() < b && h.end() > a);
            out.append(String.format(Locale.ROOT, "[%d:%02d]%s %s%n", (int) a / 60, (int) a % 60,
                    replayed ? " ★ most replayed" : "", said));
        }
        return out.toString().strip();
    }

    static Outline normalize(Outline draft, int targetSeconds, int wordsPerMinute) {
        double total = draft.beats().stream().mapToInt(beat -> Math.max(1, beat.targetSeconds())).sum();
        int reveal = reveal(draft);
        double ending = draft.beats().stream().skip(reveal).mapToInt(beat -> Math.max(1, beat.targetSeconds())).sum()
                / total;
        boolean rushed = reveal > 0 && ending < ENDING_SHARE;
        List<Outline.Beat> beats = new java.util.ArrayList<>();
        for (int i = 0; i < draft.beats().size(); i++) {
            Outline.Beat beat = draft.beats().get(i);
            double share = Math.max(1, beat.targetSeconds()) / total;
            if (rushed) {
                share *= i >= reveal ? ENDING_SHARE / ending : (1 - ENDING_SHARE) / (1 - ending);
            }
            int seconds = (int) Math.round(share * targetSeconds);
            // While the film is heard, nobody talks.
            double talking = Math.max(seconds / 2.0, seconds - heard(draft, beat.beat()));
            beats.add(beat.withBudget(seconds, (int) Math.round(talking * wordsPerMinute / 60.0 * SPEECH_SHARE)));
        }
        return new Outline(targetSeconds, beats, draft.spine());
    }

    /** The index of the film's real ending; 0 when the outline has none. */
    private static int reveal(Outline draft) {
        return Math.max(0, draft.beats().stream().map(Outline.Beat::beat).toList().indexOf(Outline.ENDING));
    }

    private static double heard(Outline draft, String beat) {
        return draft.spine() == null || draft.spine().speaks() == null ? 0 : draft.spine().speaks().stream()
                .filter(speak -> beat != null && beat.equals(speak.beat())).mapToDouble(Outline.Speak::seconds).sum();
    }
}
