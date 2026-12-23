package com.storyforge.orchestrator.packaging;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.VideoPackage.ScoredTitle;
import java.util.List;
import org.junit.jupiter.api.Test;

class TitleScorerTest {

    @Test
    void ranksShortCuriousKeywordTitlesFirstAndDropsDuplicates() {
        List<ScoredTitle> top = TitleScorer.top(List.of(
                "Mary Celeste",
                "Why the Mary Celeste Was Never Really Solved",
                "Why the Mary Celeste Was Never Really Solved",
                "An Extremely Long Title About A Ship That Goes On And On Well Past Sixty Characters",
                "THE GHOST SHIP"), "The Mary Celeste", 3);

        assertThat(top).hasSize(3);
        assertThat(top.get(0).title()).isEqualTo("Why the Mary Celeste Was Never Really Solved");
        assertThat(top).extracting(ScoredTitle::title).doesNotHaveDuplicates();
        assertThat(top).noneMatch(title -> title.title().startsWith("An Extremely Long"));
    }

    @Test
    void theChannelsQuestionThenFilmShapeScoresHigher() {
        java.util.Set<String> film = java.util.Set.of("truman", "show");
        assertThat(TitleScorer.channelShape("Would You Leave a Perfect Life? | The Truman Show", film)).isTrue();
        // The film before the bar, a question too long for the feed, or no film after the bar: not the shape.
        assertThat(TitleScorer.channelShape("The Truman Show | Would You Leave?", film)).isFalse();
        assertThat(TitleScorer.channelShape("Would You Leave Everything You Have Ever Known? | The Truman Show", film))
                .isFalse();
        assertThat(TitleScorer.channelShape("Would You Leave? | Tonight", film)).isFalse();

        List<ScoredTitle> top = TitleScorer.top(List.of("The Ending of The Truman Show",
                "Would You Leave a Perfect Life? | The Truman Show"), "The Truman Show", 2);
        assertThat(top.get(0).title()).isEqualTo("Would You Leave a Perfect Life? | The Truman Show");
        assertThat(top.get(0).reasons()).contains("the channel's shape: question | film");
    }

    @Test
    void formatsChapterTimestamps() {
        assertThat(DescriptionBuilder.timestamp(0)).isEqualTo("0:00");
        assertThat(DescriptionBuilder.timestamp(75.9)).isEqualTo("1:15");
        assertThat(DescriptionBuilder.timestamp(3725)).isEqualTo("1:02:05");
    }
}
