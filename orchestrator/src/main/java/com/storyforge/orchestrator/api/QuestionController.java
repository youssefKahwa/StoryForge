package com.storyforge.orchestrator.api;

import com.storyforge.orchestrator.question.QuestionService;
import com.storyforge.orchestrator.question.QuestionService.BigQuestion;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/questions")
public class QuestionController {

    /** {@code round}: how many times the owner asked for other questions; {@code notThese}: the ones already shown. */
    public record QuestionsRequest(String film, Integer round, List<String> notThese) {
    }

    /** {@code angle}: what to send as the angle when this question is picked. */
    public record QuestionDto(String question, String wayIn, String why, String angle) {

        static QuestionDto from(BigQuestion q) {
            return new QuestionDto(q.question(), q.wayIn(), q.why(), q.angle());
        }
    }

    public record QuestionsDto(String film, boolean known, List<QuestionDto> questions) {
    }

    private final QuestionService questions;

    public QuestionController(QuestionService questions) {
        this.questions = questions;
    }

    @PostMapping
    public QuestionsDto suggest(@RequestBody QuestionsRequest request) {
        QuestionService.Questions found = questions.suggest(request.film(),
                request.round() == null ? 0 : request.round(), request.notThese());
        return new QuestionsDto(found.film(), found.known(), found.questions().stream().map(QuestionDto::from).toList());
    }
}
