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
    void theDetourAfterTheIntroFailsTheRound() {
        StoryCheck.Result result = StoryCheck.storyFirst(SfmParser.parse(RUN_231), "part_9");

        assertThat(result.hasMajor()).isTrue();
        List<String> majors = result.flags().stream().filter(f -> "major".equals(f.severity())).map(Flag::issue).toList();
        assertThat(majors).anyMatch(i -> i.contains("\"Fair warning\""))
                .anyMatch(i -> i.contains("\"far-right\"") || i.contains("\"manosphere\""))
                .anyMatch(i -> i.contains("\"People call Tyler an \""));
        // Pointing at a detail is wanted: "Keep that in your mind", "Remember that one".
        assertThat(result.flags()).noneMatch(f -> List.of("03", "04").contains(f.sceneId()));
        // "People just call him the Narrator" is the story, not reception.
        assertThat(majors).noneMatch(i -> i.contains("just call him"));
        // The hook's promise, the payoff and its recap ("Remember that night?") and the ending are not checked.
        assertThat(result.flags()).noneMatch(f -> List.of("01", "05", "06").contains(f.sceneId()));
    }

    private static String scene(String id, String beat, String text) {
        return "## SCENE " + id + " | beat: " + beat + " | duration_target: 30s\n[VOICE: narrator_main] [TONE: tense]\n"
                + text + "\n";
    }

    private static Outline plants(Outline.Plant... plants) {
        return new Outline(1000, List.of(), new Outline.Spine(null, List.of(plants), List.of(), 0));
    }

    @Test
    void aDetailIsPointedAtBeforeTheTwistAndExplainedAfterIt() {
        Outline.Plant lamp = new Outline.Plant("the warm lamp", "part_1", "part_3", List.of("lamp"), "she never left");
        Outline.Plant key = new Outline.Plant("the key on his neck", "part_2", "part_3", List.of("key"), null);
        Outline.Plant unnamed = new Outline.Plant("no keywords", "part_2", "part_3");
        String before = scene("01", "part_1", "Most people missed this.")
                + scene("02", "part_1", "The lamps are still warm. Keep that in your head, we'll need it.")
                + scene("03", "part_2", "He locks the door. Focus with me on that key.");
        String reveal = scene("04", "part_3", "The lamp? She never left the house.");

        assertThat(StoryCheck.check(SfmParser.parse(before + reveal), plants(lamp, unnamed)).flags()).isEmpty();
        assertThat(StoryCheck.check(SfmParser.parse(before + reveal), plants(lamp, key)).flags()).singleElement()
                .satisfies(f -> {
                    assertThat(f.severity()).isEqualTo("major");
                    assertThat(f.issue()).contains("the key on his neck").contains("never explained");
                });
        Outline.Plant plate = new Outline.Plant("the third plate", "part_2", "part_3", List.of("plate"), null);
        assertThat(StoryCheck.check(SfmParser.parse(before + scene("04", "part_3", "The plate was hers.")), plants(plate))
                .flags()).singleElement().satisfies(f -> assertThat(f.issue()).contains("never pointed at"));
        // A script that stops before the twist has nothing to explain yet.
        assertThat(StoryCheck.check(SfmParser.parse(before), plants(lamp, key)).flags()).isEmpty();
    }

    private static Outline people(Outline.Message message, Outline.Person... people) {
        return new Outline(1000, List.of(), new Outline.Spine(null, List.of(new Outline.Plant("c", "part_1", "part_3")),
                List.of(), 0, List.of(people), message));
    }

    @Test
    void aPersonIsIntroducedWhereTheStoryFirstNamesThem() {
        Outline outline = people(null,
                new Outline.Person("Teddy", "a US marshal who lost his wife", "part_1", true, List.of("marshal")),
                new Outline.Person("Chuck", "his new partner", "part_1", true, List.of("partner")),
                new Outline.Person("Nobody", "never in the script", "part_2", false, List.of("guard")));
        String intro = scene("01", "part_1", "Teddy lands on an island.");

        assertThat(StoryCheck.check(SfmParser.parse(intro + scene("02", "part_1", "Meet Teddy. Teddy is a US marshal. He is "
                + "seasick. A man lights his cigarette. His name is Chuck, and he's the new partner.")), outline).flags())
                .isEmpty();
        // Run 265: "So Chuck hands him one", before anyone said who Chuck is.
        assertThat(StoryCheck.check(SfmParser.parse(intro + scene("02", "part_1", "Meet Teddy. Teddy is a US marshal. He is "
                + "seasick. He pats his pockets. So Chuck hands him one. They smoke. The island appears. They land.")
                + scene("03", "part_2", "His partner waits.")), outline).flags()).singleElement().satisfies(f -> {
                    assertThat(f.severity()).isEqualTo("major");
                    assertThat(f.sceneId()).isEqualTo("02");
                    assertThat(f.issue()).startsWith("Chuck is named without being introduced").contains("his new partner");
                });
    }

    @Test
    void theEndSaysWhatTheStoryWantsToTellUs() {
        Outline outline = people(new Outline.Message("guilt we don't face builds its own prison", List.of("guilt"),
                List.of()));
        String story = scene("01", "part_1", "A man lands on an island.") + scene("02", "part_2", "He asks her why.")
                + scene("03", "part_3", "He says his real name.");

        assertThat(StoryCheck.check(SfmParser.parse(story + scene("04", "part_4", "Guilt builds its own prison. What would "
                + "you do?")), outline).flags()).isEmpty();
        assertThat(StoryCheck.check(SfmParser.parse(story + scene("04", "part_4", "He walks away. Which clue did you see?")),
                outline).flags()).singleElement().satisfies(f -> assertThat(f.issue()).startsWith("The end has no message"));
        // A script that stops before the twist has no conclusion yet.
        assertThat(StoryCheck.check(SfmParser.parse(scene("01", "part_1", "A man lands.") + scene("02", "part_2", "He asks "
                + "why.")), outline).flags()).isEmpty();
    }

    @Test
    void aStoryWithoutDialogueOrWithALongIntroFailsTheRound() {
        String described = "The house stands at the end of the road and the snow keeps falling on it. ".repeat(25);
        String told = "Irene asks him where the girl is. He says nobody comes here in the cold winter. ".repeat(25);
        Outline outline = plants();

        assertThat(StoryCheck.check(SfmParser.parse(scene("01", "part_1", "Most people missed this.")
                + scene("02", "part_2", described) + scene("03", "part_3", "So who lit it?")), outline).flags())
                .anyMatch(f -> "major".equals(f.severity()) && f.issue().startsWith("Too little dialogue (0.0")
                        && f.issue().contains("scene 02"));
        assertThat(StoryCheck.check(SfmParser.parse(scene("01", "part_1", "Most people missed this.")
                + scene("02", "part_2", told) + scene("03", "part_3", "So who lit it?")), outline).flags()).isEmpty();
        assertThat(StoryCheck.check(SfmParser.parse(scene("01", "part_1", "Most people missed this one. ".repeat(14))
                + scene("02", "part_2", "He says no.")), outline).flags())
                .anyMatch(f -> f.issue().startsWith("The intro has 70 words"));
    }

    @Test
    void cluesToldAsPlainStoryPass() {
        assertThat(StoryCheck.storyFirst(SfmParser.parse(TOLD), "part_9").flags()).isEmpty();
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
        List<Flag> flags = StoryCheck.storyFirst(SfmParser.parse(talk), null).flags();

        assertThat(flags).extracting(Flag::severity).containsOnly("minor");
        assertThat(flags).anyMatch(f -> f.issue().startsWith("3 \"I think\" in 2 chapters"))
                .anyMatch(f -> f.issue().startsWith("4 questions"));
    }
}
