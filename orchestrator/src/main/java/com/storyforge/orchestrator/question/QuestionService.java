package com.storyforge.orchestrator.question;

import com.storyforge.orchestrator.provider.llm.LlmRouter;
import com.storyforge.orchestrator.run.Run;
import com.storyforge.orchestrator.run.RunService;
import com.storyforge.orchestrator.settings.PreferencesService;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageUsage;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** Three big human questions a film raises; the owner picks the one the video hangs on. */
@Service
public class QuestionService {

    /** {@code wayIn}: how the opening talks about it; {@code why}: why this film answers it like no other. */
    public record BigQuestion(String question, String wayIn, String why) {

        /** What the run keeps as its angle: the question on the first line, word for word. */
        public String angle() {
            return question.strip() + (wayIn == null || wayIn.isBlank() ? "" : "\nWay in: " + wayIn.strip());
        }
    }

    /** {@code film}: the title as it is known, with its year; {@code known}: false when the film was not recognised. */
    public record Questions(String film, boolean known, List<BigQuestion> questions) {
    }

    static final int COUNT = 3;

    private final LlmRouter llm;
    private final RunService runs;
    private final PreferencesService preferences;

    public QuestionService(LlmRouter llm, RunService runs, PreferencesService preferences) {
        this.llm = llm;
        this.runs = runs;
        this.preferences = preferences;
    }

    /** @param round 0 for the first three, then one more each time the owner asks for others */
    public Questions suggest(String film, int round, List<String> notThese) {
        if (film == null || film.isBlank()) {
            throw new IllegalArgumentException("Which film? Write its name.");
        }
        String brief = preferences.get().channelBrief();
        String used = runs.list().stream().map(Run::getAngle).filter(Objects::nonNull)
                .map(angle -> angle.strip().lines().findFirst().orElse("")).filter(line -> line.endsWith("?")).distinct()
                .map(line -> "- " + line).collect(Collectors.joining("\n"));
        String refused = notThese == null ? "" : notThese.stream().filter(q -> q != null && !q.isBlank())
                .map(q -> "- " + q.strip()).collect(Collectors.joining("\n"));
        Questions answer = llm.json(new StageUsage(), Math.max(0, round), Stage.DISCOVER, "questions", Map.of(
                "film", film.strip(),
                "channel_brief", brief == null || brief.isBlank() ? PreferencesService.DEFAULT_BRIEF : brief,
                "used", used.isEmpty() ? "(none yet)" : used,
                "refused", refused.isEmpty() ? "(none)" : refused), Questions.class);
        return clean(answer, film.strip());
    }

    static Questions clean(Questions answer, String film) {
        List<BigQuestion> questions = answer.questions() == null ? List.of() : answer.questions().stream()
                .filter(q -> q != null && q.question() != null && q.question().strip().endsWith("?")).limit(COUNT).toList();
        if (questions.isEmpty()) {
            throw new IllegalStateException("No question came back for \"" + film + "\". Try again, or write your own.");
        }
        return new Questions(answer.film() == null || answer.film().isBlank() ? film : answer.film().strip(),
                answer.known(), questions);
    }
}
