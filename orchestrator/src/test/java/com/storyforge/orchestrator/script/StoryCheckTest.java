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

    private static final String BIG_QUESTION = "Would you rather be happy, or know the truth?";

    private static Outline shaped(Outline.Person... people) {
        return new Outline(600, List.of(), new Outline.Spine(null, List.of(), List.of(), 0, List.of(people), null,
                BIG_QUESTION, "nobody checks a happy life", "he opens the door", null,
                List.of(new Outline.Speak("scene_1", "the host says his name", 4),
                        new Outline.Speak("scene_2", "the door shuts", 5))));
    }

    /** The first minute the owner approved, then the rest of the shape. */
    private static final String OPENING = scene("01", "question", "Would you rather be happy, or know the truth? Most people "
            + "say the truth. It's an easy thing to say when nobody's taking anything away from you. Do you plug in?");
    private static final String MEET = scene("02", "meet", "Meet Truman. He sells insurance in a pretty little town by the sea. "
            + "He has never left the island. This is The Truman Show. Then one day, something falls out of the sky.");
    private static final String SCENES = scene("03", "scene_1", "It's a light. Truman looks at it. Then he looks up, at a sky "
            + "with nothing in it. And then he goes to work. Because what else do you do?") + "@film: the host says his name, 4s\n"
            + scene("04", "scene_2", "He asks her where the bus is. She says it broke down.") + "@film: the door shuts, 5s\n";
    private static final String ENDING = scene("05", "ending", "He bows, and he walks out.");
    private static final String ANSWER = scene("06", "answer", "He had a perfect life, and he left it. Maybe you'd stay, and "
            + "maybe you'd be right. So would you rather be happy, or know?");

    private static List<Flag> flags(String script, Outline.Person... people) {
        return StoryCheck.check(SfmParser.parse(script), shaped(people), "The Truman Show (1998)").flags();
    }

    private static void singleMajor(List<Flag> flags, String scene, String issue) {
        assertThat(flags).singleElement().satisfies(flag -> {
            assertThat(flag.severity()).isEqualTo("major");
            assertThat(flag.sceneId()).isEqualTo(scene);
            assertThat(flag.issue()).contains(issue);
        });
    }

    @Test
    void theShapeTheOwnerApprovedPasses() {
        assertThat(flags(OPENING + MEET + SCENES + ENDING + ANSWER, new Outline.Person("Truman", "he sells insurance", "meet",
                true, List.of("insurance")))).isEmpty();
    }

    @Test
    void theBigQuestionOpensTheVideoAndTheFilmIsNamed() {
        singleMajor(flags(scene("01", "question", "There once was a machine. Do you plug in?") + MEET + SCENES + ENDING + ANSWER),
                "01", "must open on its big question");
        singleMajor(flags(OPENING + MEET.replace("This is The Truman Show. ", "") + SCENES + ENDING + ANSWER), "02",
                "not named");
        // A topic that is no film's name, or one with a number in it, is not looked for.
        assertThat(StoryCheck.filmName("The Truman Show (1998)")).isEqualTo("the truman show");
        assertThat(StoryCheck.filmName("Her - a love story")).isEqualTo("her");
        assertThat(StoryCheck.filmName("2001: A Space Odyssey")).isNull();
        assertThat(StoryCheck.filmName("The man who sold the same tower two times in Paris")).isNull();
    }

    @Test
    void theNarratorNeverPointsAtADetailBeforeTheEnding() {
        for (String line : List.of("Keep that light in your head, we'll need it.", "Remember that sky.", "So watch closely.",
                "This one matters later.", "You\u2019ll see why.", "And look closely at his hands.", "Trust me on this.")) {
            singleMajor(flags(OPENING + MEET + SCENES.replace("Truman looks at it.", line) + ENDING + ANSWER), "03",
                    "Points at a detail");
        }
        // People in the story may remember, look and pay attention; and the answer may come back to a detail.
        assertThat(flags(OPENING + MEET + SCENES.replace("Truman looks at it.", "He can't remember the way. He tells her to "
                + "keep the dog. She says he never pays attention.") + ENDING
                + ANSWER.replace("He had", "Remember the light? He had"))).isEmpty();
    }

    @Test
    void theFilmSpeaksTwoOrThreeTimes() {
        String silent = SCENES.replace("@film: the host says his name, 4s\n", "");
        singleMajor(flags(OPENING + MEET + silent + ENDING + ANSWER), "all", "\"@film: the host says his name, 4s\" (beat "
                + "scene_1)");
        String line = "@film: a door, 3s\n";
        singleMajor(flags(OPENING + MEET + line + SCENES + ENDING + line + ANSWER), "all", "4 film moments");
    }

    @Test
    void theRealEndingIsToldAndTheViewerDecides() {
        singleMajor(flags(OPENING + MEET + SCENES + ANSWER), "06", "real ending is missing");
        singleMajor(flags(OPENING + MEET + SCENES + ENDING), "05", "must end on the film's answer");
        singleMajor(flags(OPENING + MEET + SCENES + ENDING + ANSWER.replace("So would you rather be happy, or know?",
                "That is the film. He was free. The end. Good night.")), "06", "hand the question back");
    }

    @Test
    void aPersonIsIntroducedWhereTheStoryFirstNamesThem() {
        Outline.Person marlon = new Outline.Person("Marlon", "his best friend since school", "scene_2", false,
                List.of("friend"));

        singleMajor(flags(OPENING + MEET + SCENES.replace("He asks her where", "So Marlon brings beer. They sit down. He asks her "
                + "where") + ENDING + ANSWER, marlon), "04", "Marlon is named without being introduced");
        assertThat(flags(OPENING + MEET + SCENES.replace("He asks her where", "So Marlon, his best friend, brings beer. He asks "
                + "her where") + ENDING + ANSWER, marlon)).isEmpty();
    }

    @Test
    void aNameGivenToSomeoneAlreadyDescribedIsAnIntroduction() {
        Outline.Person host = new Outline.Person("Christof", "the man in the control room", "scene_2", false,
                List.of("control"));
        String described = SCENES.replace("It's a light.", "A man sits in a control room.");

        assertThat(flags(OPENING + MEET + described.replace("He asks her where", "She smiles. His name is *Christof*. "
                + "He asks her where") + ENDING + ANSWER, host)).isEmpty();
        singleMajor(flags(OPENING + MEET + SCENES.replace("He asks her where", "She smiles. His name is Christof. "
                + "He asks her where") + ENDING + ANSWER, host), "04", "Christof is named without being introduced");
    }

    @Test
    void theNarratorDoesNotAnnounceWhatTheFilmLetsUsHear() {
        singleMajor(flags(OPENING + MEET + SCENES.replace("She says it broke down.", "She says it broke down. She looks "
                + "up, and she cries *out*.") + ENDING + ANSWER), "04", "announces what the film");
    }

    @Test
    void scenesThatAreOnlyReportedFailTheRound() {
        String described = "The house stands at the end of the road and the snow keeps falling on it. ".repeat(25);
        String told = "Irene asks him where the girl is. Nobody comes here in the cold winter, so he shrugs. ".repeat(25);

        assertThat(flags(OPENING + MEET + SCENES + scene("04b", "scene_3", described) + ENDING + ANSWER))
                .anyMatch(f -> "major".equals(f.severity()) && f.issue().startsWith("The scenes are reported")
                        && f.issue().contains("04b"));
        assertThat(flags(OPENING + MEET + SCENES + scene("04b", "scene_3", told) + ENDING + ANSWER)).isEmpty();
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
        // With a big question: where the film gives its twist away, or else its ending.
        assertThat(StoryCheck.payoffBeat(shaped())).isEqualTo("ending");
        Outline.Spine s = shaped().spine();
        Outline.Beat reveal = new Outline.Beat("scene_4", null, 60, 0, "s", List.of(), null, List.of());
        assertThat(StoryCheck.payoffBeat(new Outline(600, List.of(reveal), new Outline.Spine(null, List.of(), List.of(), 0,
                List.of(), null, s.question(), s.idea(), s.answer(), "scene_4", s.speaks())))).isEqualTo("scene_4");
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
