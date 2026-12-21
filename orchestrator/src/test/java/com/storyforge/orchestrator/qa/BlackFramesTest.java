package com.storyforge.orchestrator.qa;

import static org.assertj.core.api.Assertions.assertThat;

import com.storyforge.orchestrator.provider.render.ChannelIdents;
import org.junit.jupiter.api.Test;

/** Black inside the silent eye or the quiet end screen is meant; black in the story is a fault. */
class BlackFramesTest {

    private static final ChannelIdents.Timeline IDENTS = new ChannelIdents.Timeline(62.333, 2.421, 10.021);
    private static final double DURATION = 195.588;

    @Test
    void theEyesFadeAndTheEndScreenAreNotFaults() {
        assertThat(QaService.inChannelParts(new double[] {64.209, 64.743}, IDENTS, DURATION)).isTrue();
        assertThat(QaService.inChannelParts(new double[] {185.583, 195.549}, IDENTS, DURATION)).isTrue();
    }

    @Test
    void blackInTheStoryStillIs() {
        assertThat(QaService.inChannelParts(new double[] {30.0, 31.0}, IDENTS, DURATION)).isFalse();
        // Starts in the eye but runs on into the story.
        assertThat(QaService.inChannelParts(new double[] {64.2, 66.0}, IDENTS, DURATION)).isFalse();
        assertThat(QaService.inChannelParts(new double[] {30.0, 31.0}, null, DURATION)).isFalse();
    }
}
