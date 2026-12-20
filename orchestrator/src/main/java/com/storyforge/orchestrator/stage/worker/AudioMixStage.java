package com.storyforge.orchestrator.stage.worker;

import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.media.FfmpegService;
import com.storyforge.orchestrator.media.LoudnessStats;
import com.storyforge.orchestrator.media.WavAudio;
import com.storyforge.orchestrator.model.AudioQa;
import com.storyforge.orchestrator.model.LicenseRecord;
import com.storyforge.orchestrator.model.NarrationManifest;
import com.storyforge.orchestrator.sound.MusicLibrary;
import com.storyforge.orchestrator.sound.MusicPlanner;
import com.storyforge.orchestrator.sound.SoundMixer;
import com.storyforge.orchestrator.sound.SoundPlan;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageContext;
import com.storyforge.orchestrator.stage.StageWorker;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** The soundtrack: the voice, and the music that follows the story ({@link MusicPlanner}). No effects. */
@Component
public class AudioMixStage implements StageWorker {

    public static final String MIX = "mix.wav";
    public static final String PLAN = "sound_plan.json";
    /** Owner revision "no music at all" is stored as a music gain at or below this. */
    public static final double MUSIC_OFF_DB = MusicPlanner.MUSIC_OFF_DB;
    private static final int SAMPLE_RATE = 48_000;
    /** Loudness normalisation overshoots the true-peak target by up to ~0.8 dB (run 132: -0.73 for -1.5). */
    private static final double PEAK_MARGIN_DB = 1.2;
    private static final Logger log = LoggerFactory.getLogger(AudioMixStage.class);

    private final FfmpegService ffmpeg;
    private final SoundMixer mixer;
    private final MusicPlanner musicPlanner;
    private final StoryForgeProperties.Qa qa;
    private final boolean soundEnabled;

    public AudioMixStage(FfmpegService ffmpeg, SoundMixer mixer, MusicPlanner musicPlanner,
                         StoryForgeProperties properties) {
        this.ffmpeg = ffmpeg;
        this.mixer = mixer;
        this.musicPlanner = musicPlanner;
        this.qa = properties.qa();
        this.soundEnabled = properties.sound().enabled();
    }

    @Override
    public Stage stage() {
        return Stage.AUDIO_MIX;
    }

    @Override
    public List<String> outputs() {
        return List.of(MIX, "audio_qa.json");
    }

    @Override
    public void execute(StageContext context) {
        var files = context.files();
        NarrationManifest narration = files.read(Stage.NARRATE, "narration.json", NarrationManifest.class);
        Path voice = files.path(Stage.NARRATE, NarrateStage.NARRATION);
        Path mix = files.path(Stage.AUDIO_MIX, MIX);
        List<AudioQa.Track> tracks = new ArrayList<>(List.of(new AudioQa.Track("narration", narration.file(),
                "Narration", LicenseRecord.generated(narration.provider()))));
        Path loudnessInput = voice;
        if (soundEnabled) {
            // The same music plan the visual plan and the footage were cut to (their cuts sit on its beat).
            SoundPlan plan = new SoundPlan(musicPlanner.segments(files, context.run().id()), List.of());
            if (plan.music().isEmpty()) {
                log.warn("Run {}: no music, the voice alone", context.run().id());
            }
            files.write(Stage.AUDIO_MIX, PLAN, plan);
            loudnessInput = files.path(Stage.AUDIO_MIX, "premix.wav");
            mixer.mix(voice, plan, loudnessInput);
            tracks.addAll(musicTracks(plan, musicPlanner.inputs(files).library()));
            context.usage().provider("sound-designer");
        }
        LoudnessStats stats = ffmpeg.normalizeLoudness(loudnessInput, mix, qa.loudnessTarget(),
                qa.truePeakMax() - PEAK_MARGIN_DB, SAMPLE_RATE);
        boolean passed = Math.abs(stats.integratedLufs() - qa.loudnessTarget()) <= qa.loudnessTolerance()
                && stats.truePeakDb() <= qa.truePeakMax();
        context.usage().provider("ffmpeg-loudness");
        files.write(Stage.AUDIO_MIX, "audio_qa.json", new AudioQa(stats.integratedLufs(), stats.truePeakDb(),
                WavAudio.durationSec(mix), passed, tracks));
    }

    private static List<AudioQa.Track> musicTracks(SoundPlan plan, Map<String, List<MusicLibrary.Track>> library) {
        Map<String, MusicLibrary.Track> byFile = new LinkedHashMap<>();
        library.values().forEach(list -> list.forEach(track -> byFile.put(track.file().toString(), track)));
        Map<String, AudioQa.Track> unique = new LinkedHashMap<>();
        plan.music().forEach(segment -> {
            MusicLibrary.Track track = byFile.get(segment.file());
            unique.putIfAbsent(segment.file(), new AudioQa.Track("music", segment.track(), segment.track(),
                    track == null ? null : track.license()));
        });
        return new ArrayList<>(unique.values());
    }
}
