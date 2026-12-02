package com.storyforge.orchestrator.settings;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class PreferencesTest {

    @Test
    void preferencesSavedBeforeTheMaskedHostSwitchKeepTheLogoAndDropTheMaskedHost() {
        String saved = "{\"defaultVoice\":\"magpie:Jason\",\"defaultMinutes\":10,\"shortsEnabled\":false,"
                + "\"shortsCount\":0,\"burnCaptions\":false,\"upscaleImages\":false,\"musicVolume\":\"normal\","
                + "\"hostMascot\":true}";

        Preferences p = JsonMapper.builder().build().readValue(saved, Preferences.class);

        assertThat(p.hostEnabled()).isTrue();
        assertThat(p.maskedHostEnabled()).isFalse();
        assertThat(new Preferences("magpie:Jason", 10, null, false, 0, false, false, "normal", null, null, null, null,
                null, null, null).maskedHostEnabled()).isFalse();
        assertThat(new Preferences("magpie:Jason", 10, null, false, 0, false, false, "normal", null, null, null, null,
                false, null, null, true).maskedHostEnabled()).isTrue();
    }
}
