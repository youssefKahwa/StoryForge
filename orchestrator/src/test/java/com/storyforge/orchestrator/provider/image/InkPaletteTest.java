package com.storyforge.orchestrator.provider.image;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

class InkPaletteTest {

    private static int[] channels(int rgb) {
        return new int[] {(rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255};
    }

    @Test
    void everythingThatIsNotBlueBecomesInkOrPaper() {
        assertThat(channels(InkPalette.colour(0xFFFFFF))).containsExactly(240, 240, 240);
        assertThat(channels(InkPalette.colour(0x202020))).containsExactly(0, 0, 0);
        // Red, skin and green keep no colour at all.
        for (int rgb : new int[] {0xC03020, 0xE0B090, 0x40A040, 0x808080}) {
            int[] c = channels(InkPalette.colour(rgb));
            assertThat(c[0]).isEqualTo(c[1]).isEqualTo(c[2]);
        }
    }

    @Test
    void blueBecomesTheLogosBlue() {
        int[] dark = channels(InkPalette.colour(0x0000A0));
        assertThat(dark[2]).isGreaterThan(120).isLessThan(150);
        assertThat(dark[0]).isLessThan(40);
        int[] light = channels(InkPalette.colour(0x60A0FF));
        assertThat(light[2]).isGreaterThan(190);
        assertThat(light[0]).isLessThan(light[1]).isLessThan(120);
    }

    @Test
    void aWholePictureKeepsItsSizeAndLosesItsTransparency() {
        BufferedImage image = new BufferedImage(5, 3, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(4, 2, 0xFFFFFFFF);
        BufferedImage out = InkPalette.apply(image);

        assertThat(out.getWidth()).isEqualTo(5);
        assertThat(out.getHeight()).isEqualTo(3);
        assertThat(out.getRGB(4, 2) & 0xFFFFFF).isEqualTo(0xF0F0F0);
        assertThat(out.getRGB(0, 0) & 0xFFFFFF).isZero();
    }
}