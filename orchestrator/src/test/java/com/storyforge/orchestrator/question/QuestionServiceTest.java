package com.storyforge.orchestrator.question;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.storyforge.orchestrator.question.QuestionService.BigQuestion;
import com.storyforge.orchestrator.question.QuestionService.Questions;
import java.util.List;
import org.junit.jupiter.api.Test;

class QuestionServiceTest {

    @Test
    void threeRealQuestionsReachTheOwner() {
        BigQuestion good = new BigQuestion("Would you rather be happy, or know the truth? ", "a machine", "he leaves");
        Questions answer = new Questions(null, true, List.of(good, new BigQuestion("Happiness and truth.", null, null),
                new BigQuestion(null, null, null), good, good, good));

        Questions clean = QuestionService.clean(answer, "The Truman Show");
        assertThat(clean.questions()).hasSize(3).containsOnly(good);
        assertThat(clean.film()).isEqualTo("The Truman Show");
        assertThatThrownBy(() -> QuestionService.clean(new Questions("x", false, null), "x"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("write your own");
    }

    @Test
    void theAngleOfARunStartsWithTheQuestion() {
        assertThat(new BigQuestion("Do you plug in? ", "a machine", "why").angle()).isEqualTo("Do you plug in?\nWay in: a machine");
        assertThat(new BigQuestion("Do you plug in?", " ", null).angle()).isEqualTo("Do you plug in?");
    }
}
