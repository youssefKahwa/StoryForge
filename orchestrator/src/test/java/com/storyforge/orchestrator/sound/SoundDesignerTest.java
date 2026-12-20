package com.storyforge.orchestrator.sound;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.Alignment.SceneSpan;
import com.storyforge.orchestrator.model.Alignment.Word;
import com.storyforge.orchestrator.model.LicenseRecord;
import com.storyforge.orchestrator.model.Scene;
import com.storyforge.orchestrator.script.SfmParser;
import com.storyforge.orchestrator.sound.SoundPlan.MusicSegment;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class SoundDesignerTest {

    private static final LicenseRecord LICENSE = new LicenseRecord("licensed", "test", null, "test", null);
    private static final Map<String, List<MusicLibrary.Track>> LIBRARY = Map.of(
            "dread", List.of(new MusicLibrary.Track("dread", Path.of("d.mp3"), "dread/d.mp3", LICENSE),
                    new MusicLibrary.Track("dread", Path.of("d2.mp3"), "dread/d2.mp3", LICENSE)),
            "hope", List.of(new MusicLibrary.Track("hope", Path.of("h.mp3"), "hope/h.mp3", LICENSE)));

    private static List<MusicSegment> music(List<Scene> scenes, Alignment alignment) {
        Map<String, SceneSpan> spans = alignment.scenes().stream()
                .collect(Collectors.toMap(SceneSpan::sceneId, Function.identity()));
        return SoundDesigner.music(scenes, spans, alignment.durationSec(), LIBRARY, 1, 0,
                SoundDesigner.silences(scenes, alignment));
    }

    @Test
    void mapsFreeTextMoods() {
        assertThat(MusicLibrary.canonicalMood("ominous")).isEqualTo("dread");
        assertThat(MusicLibrary.canonicalMood("Somber reflection")).isEqualTo("sad");
        assertThat(MusicLibrary.canonicalMood("epic")).isEqualTo("epic");
    }

    @Test
    void theMusicFollowsTheMoodOfTheScenes() {
        List<Scene> scenes = SfmParser.parse("""
                ## SCENE 01 | beat: a
                The signal stopped at dawn.
                @music: mood=ominous, intensity=0.5
                ## SCENE 02 | beat: b
                Nobody knew yet.
                ## SCENE 03 | beat: c
                Years later, hope returned.
                @music: mood=hopeful, intensity=1
                """);
        Alignment alignment = new Alignment("test", 90, List.of(), List.of(new SceneSpan("01", 0, 30),
                new SceneSpan("02", 30, 60), new SceneSpan("03", 60, 90)));

        List<MusicSegment> out = music(scenes, alignment);

        assertThat(out).extracting(MusicSegment::mood).containsExactly("dread", "hope");
        assertThat(out.get(0).end()).isEqualTo(60.75);
        assertThat(out.get(1).start()).isEqualTo(59.25);
        assertThat(out.get(1).gainDb()).isEqualTo(-14.0);
    }

    @Test
    void itIsSilentForTheEyeTheFilmAndTheLastImage() {
        List<Scene> scenes = SfmParser.parse("""
                ## SCENE 01 | beat: question
                Happy or true?
                @music: mood=ominous, intensity=0.5
                ## SCENE 02 | beat: scene_1
                She looks up and cries out.
                @film: she cries out, 4s
                ## SCENE 03 | beat: ending
                He walks out.
                ## SCENE 04 | beat: answer
                Your turn.
                """);
        Alignment alignment = new Alignment("test", 160, List.of(new Word("Happy", 1, 2, "01"),
                new Word("true?", 28, 29, "01"), new Word("out.", 65, 66, "02"), new Word("out.", 118, 119, "03"),
                new Word("turn.", 158, 159, "04")), List.of(new SceneSpan("01", 0, 30), new SceneSpan("02", 30, 70),
                new SceneSpan("03", 70, 120), new SceneSpan("04", 120, 160)));

        List<MusicSegment> out = music(scenes, alignment);

        assertThat(out).extracting(MusicSegment::start).containsExactly(0.0, 30.0, 70.0, 120.0);
        assertThat(out).extracting(MusicSegment::end).containsExactly(28.8, 63.5, 106.0, 160.0);
        // After a silence the music does not simply start the same track again.
        assertThat(out.get(1).file()).isNotEqualTo(out.get(0).file());
    }
}
