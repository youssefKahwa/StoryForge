package com.storyforge.orchestrator.settings;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.format.VideoFormat;
import org.junit.jupiter.api.Test;

class PreferencesUpgradeTest {

    private static Preferences saved(String brief) {
        return new Preferences("am_michael", 12, VideoFormat.GREAT_STORIES, false, 0, false, false, "low", null, "09:30",
                "Europe/London", brief, null, null, null, null);
    }

    @Test
    void savedSettingsMoveToTheNewKindOfVideo() {
        for (String old : PreferencesService.OLD_DEFAULT_BRIEFS) {
            assertThat(PreferencesService.upgrade(saved(old)).channelBrief()).isEqualTo(PreferencesService.DEFAULT_BRIEF);
        }
        Preferences own = PreferencesService.upgrade(saved("Films my father loved."));
        assertThat(own.channelBrief()).isEqualTo("Films my father loved.");
        assertThat(own.defaultFormat()).isEqualTo(VideoFormat.FILM_QUESTION);
        assertThat(own.defaultVoice()).isEqualTo("am_michael");
        assertThat(own.musicVolume()).isEqualTo("low");
    }
}
