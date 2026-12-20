package com.storyforge.orchestrator.provider.clips;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.Outline;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.provider.clips.FootageIndex.Segment;
import com.storyforge.orchestrator.provider.clips.FootagePlanner.Need;
import com.storyforge.orchestrator.provider.clips.StoryGate.Cast;
import com.storyforge.orchestrator.provider.clips.StoryGate.FilmScene;
import com.storyforge.orchestrator.provider.clips.StoryGate.Person;
import com.storyforge.orchestrator.provider.clips.StoryGate.Told;
import com.storyforge.orchestrator.provider.media.MediaSvcClient;
import com.storyforge.orchestrator.script.SfmParser;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StoryGateTest {

    private static final String SCRIPT = """
            ## SCENE 01 | beat: part_1 | duration_target: 20s
            [VOICE: narrator_main] [TONE: serious]
            He hasn't slept in six months. Stay to the end.
            ## SCENE 02 | beat: part_2 | duration_target: 20s
            [VOICE: narrator_main] [TONE: serious]
            A woman in dark glasses walks in, smoking. Her name is Marla Singer.
            ## SCENE 03 | beat: part_3 | duration_target: 20s
            [VOICE: narrator_main] [TONE: tense]
            On the plane he sits down, and Tyler's soap is all over the tray.
            ## SCENE 04 | beat: part_4 | duration_target: 20s
            [VOICE: narrator_main] [TONE: serious]
            There was never anyone else.
            ## SCENE 05 | beat: part_5 | duration_target: 20s
            [VOICE: narrator_main] [TONE: serious]
            So who would you be?
            """;
    private static final List<Scene> SCENES = SfmParser.parse(SCRIPT);
    private static final double PAYOFF = 60;

    /** One word a second, every scene 20 s long. */
    private static Alignment alignment() {
        List<Alignment.Word> words = new ArrayList<>();
        List<Alignment.SceneSpan> spans = new ArrayList<>();
        for (int i = 0; i < SCENES.size(); i++) {
            Scene scene = SCENES.get(i);
            double start = i * 20;
            spans.add(new Alignment.SceneSpan(scene.id(), start, start + 20));
            for (String word : scene.narration().strip().split("\\s+")) {
                words.add(new Alignment.Word(word, start, start + 0.8, scene.id()));
                start++;
            }
        }
        return new Alignment("test", 100, words, spans);
    }

    /** Tile n is moment n + 100. */
    private static List<Segment> segments() {
        MediaSvcClient.Trailer source = new MediaSvcClient.Trailer(Path.of("a.mp4"), "a", "A", "c", "u", 100);
        List<Segment> segments = new ArrayList<>();
        for (int tile = 1; tile <= 9; tile++) {
            segments.add(new Segment(tile, source, tile * 10, tile * 10 + 5, tile + 100, tile, 40, false, true));
        }
        return segments;
    }

    @Test
    void theOpeningQuestionIsTalkedOverWithoutTheMainPerson() {
        Person lead = new Person("Jack", List.of("Jack"), "", true, List.of(1));
        FilmScene opening = new FilmScene("the town", List.of(1, 2), List.of(new Told("01", "He hasn't slept in six months")));
        StoryGate gate = StoryGate.of(new Cast(List.of(lead), List.of(opening), List.of(), List.of(), null), segments(),
                alignment(), PAYOFF, 20);

        assertThat(gate.allows(101, 5)).isFalse();
        assertThat(gate.allows(102, 5)).isTrue();
        assertThat(gate.allows(101, 20)).isTrue();

        List<Scene> scenes = SfmParser.parse(SCRIPT.replace("beat: part_1", "beat: question"));
        assertThat(StoryGate.meetAt(scenes, alignment())).isEqualTo(20);
        assertThat(StoryGate.meetAt(SCENES, alignment())).isZero();
    }

    private static StoryGate gate(List<Person> people, List<FilmScene> film, List<Integer> spoilers) {
        return StoryGate.of(new Cast(people, film, spoilers, List.of(3), null), segments(), alignment(), PAYOFF);
    }

    private static Person person(String name, List<String> aliases, String intro, Integer... tiles) {
        return new Person(name, aliases, intro, false, List.of(tiles));
    }

    private static final Person LEAD = new Person("The Narrator", List.of(), "", true, List.of(1, 2, 3));

    @Test
    void aCharacterOpensWhenTheirNameIsSaid() {
        // "Tyler's" is the 8th word of scene 03 (47 s).
        StoryGate gate = gate(List.of(LEAD, person("Tyler Durden", List.of("Tyler", "Durden"), "", 2)), List.of(),
                List.of());

        assertThat(gate.allows(102, 0)).isFalse();
        assertThat(gate.allows(102, 45.5)).isFalse();
        assertThat(gate.allows(102, 46)).isTrue();
        assertThat(gate.notYet(new Need("s", 40, 43))).containsExactly("Tyler Durden");
        assertThat(gate.notYet(new Need("s", 47, 50))).isEmpty();
        // The lead alone is free, also when the lead is listed on the moment he shares.
        assertThat(gate.allows(101, 0)).isTrue();
    }

    @Test
    void aCharacterDescribedBeforeTheirNameOpensOnThatLine() {
        Person named = person("Marla Singer", List.of("Marla"), "", 4);
        Person described = person("Marla Singer", List.of("Marla"), "A woman in dark glasses", 4);

        assertThat(gate(List.of(LEAD, named), List.of(), List.of()).allows(104, 20)).isFalse();
        assertThat(gate(List.of(LEAD, described), List.of(), List.of()).allows(104, 20)).isTrue();
        assertThat(gate(List.of(LEAD, described), List.of(), List.of()).allows(104, 10)).isFalse();
    }

    @Test
    void wordsThatNameNobodyNeverOpenACharacter() {
        // "he" is the first word of the narration; a person who is never named waits for the payoff.
        StoryGate gate = gate(List.of(LEAD, person("Angel Face", List.of("he", "the man"), "he", 5)), List.of(),
                List.of());

        assertThat(gate.allows(105, 40)).isFalse();
        assertThat(gate.allows(105, PAYOFF)).isTrue();
    }

    @Test
    void withoutAMarkedLeadTheMostSeenPersonIsTheLead() {
        StoryGate gate = gate(List.of(person("Jack", List.of(), "", 1, 2, 3), person("Tyler", List.of(), "", 4)),
                List.of(), List.of());

        assertThat(gate.allows(101, 0)).isTrue();
        assertThat(gate.allows(104, 0)).isFalse();
    }

    @Test
    void spoilersWaitForThePayoff() {
        StoryGate gate = gate(List.of(LEAD), List.of(), List.of(9, 999));

        assertThat(gate.allows(109, 40)).isFalse();
        assertThat(gate.allows(109, PAYOFF)).isTrue();
        assertThat(gate.allows(108, 0)).isTrue();
        // Footage of another film with the same name is never shown.
        assertThat(gate.allows(103, 99)).isFalse();
    }

    private static boolean shown(StoryGate gate, int tile, double start, double end) {
        return gate.allows(segments().get(tile - 1), new Need("s", start, end));
    }

    @Test
    void aMomentIsOnlyShownWhileItsFilmSceneIsTold() {
        // Scene 02: "A woman in dark glasses walks in, smoking." from 20 s, "Her name is Marla Singer." from 28 s.
        StoryGate gate = gate(List.of(LEAD), List.of(
                new FilmScene("the sleepless nights", List.of(1), List.of(new Told("01", "He hasn't slept in six"))),
                new FilmScene("the support group", List.of(4), List.of(new Told("02", "A woman in dark glasses"))),
                new FilmScene("the phone call", List.of(5), List.of(new Told("02", "her name is Marla"))),
                new FilmScene("the plane", List.of(6, 7), List.of(new Told("03", "words that are not there"),
                        new Told("05", "So who would you be"))),
                new FilmScene("never told", List.of(8), List.of(new Told("99", "unknown"))),
                new FilmScene("told nowhere", List.of(9, 1), null)), List.of());

        assertThat(shown(gate, 1, 0, 3)).isTrue();
        assertThat(shown(gate, 1, 24, 27)).isFalse();
        assertThat(shown(gate, 4, 20, 23)).isTrue();
        // Two film scenes in one narration scene: each has its own words.
        assertThat(shown(gate, 4, 29, 32)).isFalse();
        assertThat(shown(gate, 5, 22, 25)).isFalse();
        assertThat(shown(gate, 5, 28, 31)).isTrue();
        // A shot over the change belongs to the film scene that fills at least half of it.
        assertThat(shown(gate, 4, 25, 29)).isTrue();
        assertThat(shown(gate, 5, 25, 29)).isFalse();
        // Unknown words: from the start of the narration scene, until the next film scene starts.
        assertThat(shown(gate, 6, 40, 43)).isTrue();
        assertThat(shown(gate, 6, 70, 73)).isTrue();
        assertThat(shown(gate, 6, 95, 99)).isTrue();
        // Never told, or placed in no film scene: never shown.
        assertThat(shown(gate, 8, 50, 53)).isFalse();
        assertThat(shown(gate, 9, 90, 93)).isFalse();
        assertThat(shown(gate, 2, 0, 3)).isFalse();
    }

    @Test
    void theRecapMayGoBackToAnEarlierFilmScene() {
        StoryGate gate = gate(List.of(LEAD), List.of(
                new FilmScene("the sleepless nights", List.of(1), List.of(new Told("01", ""), new Told("04", ""))),
                new FilmScene("the plane", List.of(6), List.of(new Told("02", "")))), List.of());

        assertThat(shown(gate, 1, 5, 8)).isTrue();
        assertThat(shown(gate, 1, 30, 33)).isFalse();
        assertThat(shown(gate, 1, 62, 65)).isTrue();
        assertThat(shown(gate, 6, 62, 65)).isFalse();
    }

    @Test
    void thePayoffIsWhereTheCluesPayOffElseTheLastBeatAndNeverWhenItIsNotTold() {
        Outline twist = new Outline(100, List.of(), new Outline.Spine(null,
                List.of(new Outline.Plant("no name", "part_1", "part_4")), List.of(), 0));
        Outline elsewhere = new Outline(100, List.of(), new Outline.Spine(null,
                List.of(new Outline.Plant("no name", "part_1", "part_40")), List.of(), 0));

        assertThat(StoryGate.payoffAt(SCENES, twist, alignment())).isEqualTo(60);
        assertThat(StoryGate.payoffAt(SCENES, new Outline(100, List.of()), alignment())).isEqualTo(80);
        assertThat(StoryGate.payoffAt(SCENES, elsewhere, alignment())).isEqualTo(100);
    }

    @Test
    void withoutFilmScenesNothingIsTiedToOne() {
        assertThat(gate(null, null, null).allows(101, 0)).isTrue();
        assertThat(StoryGate.open().allows(102, 0)).isTrue();
    }
}
