package com.storyforge.orchestrator.script;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Critique.Flag;
import com.storyforge.orchestrator.model.Outline;
import java.util.List;
import org.junit.jupiter.api.Test;

class StoryCheckTest {

    /** Run 231's own lines: the detour after the intro, the flagged clues, then the payoff and its recap. */
    private static final String RUN_231 = """
            ## SCENE 01 | beat: part_1 | duration_target: 40s
            [VOICE: narrator_main] [TONE: serious]
            When was the last time you bought something, and the happiness lasted longer than the drive home? Stay to
            the end, because the last ten minutes change what the first ten were about.
            ## SCENE 02 | beat: part_1 | duration_target: 40s
            [VOICE: narrator_main] [TONE: playful]
            Fair warning, this one is long and dense, so focus with me. Tyler Durden is so masculine that watching him
            raises your testosterone, so please don't watch alone. But manosphere and far-right groups have adopted him
            as a model. People call Tyler an idol, a villain, even a Western plot.
            ## SCENE 03 | beat: part_2 | duration_target: 40s
            [VOICE: narrator_main] [TONE: serious]
            Now I need you to notice something, because the film slips it past you. This man has no name. People just
            call him the Narrator. Keep that in your mind.
            ## SCENE 04 | beat: part_5 | duration_target: 40s
            [VOICE: narrator_main] [TONE: tense]
            He works in a cinema, and he splices single frames into family films. Remember that one.
            ## SCENE 05 | beat: part_9 | duration_target: 40s
            [VOICE: narrator_main] [TONE: serious]
            A bartender says, yes sir, Mister Durden. And that's when it lands. That's why he never had a name. And
            that's why the film spliced Tyler in, for a single frame, before they ever meet. Remember that night?
            ## SCENE 06 | beat: part_10 | duration_target: 30s
            [VOICE: narrator_main] [TONE: serious]
            Some fans still call Tyler a hero. So when did you first suspect him?
            """;

    /** The same moments told as plain story. */
    private static final String TOLD = """
            ## SCENE 01 | beat: part_1 | duration_target: 40s
            [VOICE: narrator_main] [TONE: serious]
            When was the last time you bought something, and the happiness lasted longer than the drive home? Stay to
            the end, because the last ten minutes change everything you just watched.
            ## SCENE 02 | beat: part_1 | duration_target: 40s
            [VOICE: narrator_main] [TONE: serious]
            So it's three in the morning, and he's flipping through a furniture catalog in an apartment that looks like
            one. He has no name. Not at work, not in the support groups, not anywhere. And he hasn't slept in months.
            ## SCENE 03 | beat: part_5 | duration_target: 40s
            [VOICE: narrator_main] [TONE: tense]
            Tyler works nights in a cinema, and he splices single frames into family films, just to see who flinches.
            ## SCENE 04 | beat: part_9 | duration_target: 40s
            [VOICE: narrator_main] [TONE: serious]
            A bartender says, yes sir, Mister Durden. That's why he never had a name. Remember the cinema? That's why.
            """;

    private static Outline outline(String... payoffs) {
        List<Outline.Plant> plants = java.util.Arrays.stream(payoffs).map(p -> new Outline.Plant("clue", "part_2", p))
                .toList();
        return new Outline(1000, List.of(), new Outline.Spine(null, plants, List.of(), 0));
    }

    @Test
    void theDetourAfterTheIntroAndEveryFlaggedClueFailTheRound() {
        StoryCheck.Result result = StoryCheck.check(SfmParser.parse(RUN_231), "part_9");

        assertThat(result.hasMajor()).isTrue();
        List<String> majors = result.flags().stream().filter(f -> "major".equals(f.severity())).map(Flag::issue).toList();
        assertThat(majors).anyMatch(i -> i.contains("\"Fair warning\""))
                .anyMatch(i -> i.contains("\"far-right\"") || i.contains("\"manosphere\""))
                .anyMatch(i -> i.contains("\"People call Tyler an \""))
                .anyMatch(i -> i.contains("\"I need you to notice\""))
                .anyMatch(i -> i.contains("\"Keep that in your mind\""))
                .anyMatch(i -> i.contains("\"Remember that\""));
        // "People just call him the Narrator" is the story, not reception.
        assertThat(majors).noneMatch(i -> i.contains("just call him"));
        // The hook's promise, the payoff and its recap ("Remember that night?") and the ending are not checked.
        assertThat(result.flags()).noneMatch(f -> List.of("01", "05", "06").contains(f.sceneId()));
    }

    @Test
    void cluesToldAsPlainStoryPass() {
        assertThat(StoryCheck.check(SfmParser.parse(TOLD), "part_9").flags()).isEmpty();
    }

    @Test
    void withoutAPayoffBeatTheRuleHoldsUpToTheLastBeat() {
        assertThat(StoryCheck.storyEnd(SfmParser.parse(RUN_231), "part_9")).isEqualTo(4);
        assertThat(StoryCheck.storyEnd(SfmParser.parse(RUN_231), null)).isEqualTo(5);
        assertThat(StoryCheck.storyEnd(SfmParser.parse(RUN_231), "part_99")).isEqualTo(6);
    }

    @Test
    void thePayoffIsWhereMostCluesPayOff() {
        assertThat(StoryCheck.payoffBeat(outline("part_9", "part_9", "part_10"))).isEqualTo("part_9");
        assertThat(StoryCheck.payoffBeat(outline())).isNull();
        assertThat(StoryCheck.payoffBeat(new Outline(1000, List.of(), null))).isNull();
    }

    @Test
    void tooMuchTalkIsAMinorFlag() {
        String talk = """
                ## SCENE 01 | beat: part_1 | duration_target: 60s
                [VOICE: narrator_main] [TONE: serious]
                I think he is lost. Is he? I think so. Why? I think it's the catalog. Right? Who knows?
                ## SCENE 02 | beat: part_2 | duration_target: 30s
                [VOICE: narrator_main] [TONE: serious]
                So what would you miss?
                """;
        List<Flag> flags = StoryCheck.check(SfmParser.parse(talk), null).flags();

        assertThat(flags).extracting(Flag::severity).containsOnly("minor");
        assertThat(flags).anyMatch(f -> f.issue().startsWith("3 \"I think\" in 2 chapters"))
                .anyMatch(f -> f.issue().startsWith("4 questions"));
    }
}
