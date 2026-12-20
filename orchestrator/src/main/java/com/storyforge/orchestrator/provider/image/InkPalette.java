package com.storyforge.orchestrator.provider.image;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * The channel's drawings have four colours and nothing else: black ink, white paper, and the two blues of the logo. The
 * picture model only comes close, so every drawing is pulled to them: what is clearly blue becomes the logo's blue,
 * everything else black or white with soft edges.
 */
public final class InkPalette {

    private static final float PAPER = 240 / 255f;
    private static final float[] NAVY = {16 / 255f, 0, 128 / 255f};
    private static final float[] SKY = {112 / 255f, 192 / 255f, 224 / 255f};

    private InkPalette() {
    }

    public static void apply(Path png) {
        try {
            BufferedImage image = ImageIO.read(png.toFile());
            if (image == null) {
                throw new IOException("not a picture: " + png);
            }
            ImageIO.write(apply(image), "png", png.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static BufferedImage apply(BufferedImage image) {
        int width = image.getWidth();
        BufferedImage out = new BufferedImage(width, image.getHeight(), BufferedImage.TYPE_INT_RGB);
        int[] row = new int[width];
        for (int y = 0; y < image.getHeight(); y++) {
            image.getRGB(0, y, width, 1, row, 0, width);
            for (int x = 0; x < width; x++) {
                row[x] = colour(row[x]);
            }
            out.setRGB(0, y, width, 1, row, 0, width);
        }
        return out;
    }

    static int colour(int rgb) {
        float r = ((rgb >> 16) & 255) / 255f;
        float g = ((rgb >> 8) & 255) / 255f;
        float b = (rgb & 255) / 255f;
        float blue = clamp((b - Math.max(r, g * 0.9f) - 0.08f) / 0.12f);
        float light = 0.299f * r + 0.587f * g + 0.114f * b;
        float ink = clamp((light - 0.28f) / 0.44f);
        float paper = ink * ink * (3 - 2 * ink) * PAPER;
        float tone = clamp(light / 0.75f);
        int out = 0;
        for (int channel = 0; channel < 3; channel++) {
            float sign = NAVY[channel] * (1 - tone) + SKY[channel] * tone;
            out = out << 8 | Math.round(clamp(paper * (1 - blue) + sign * blue) * 255);
        }
        return out;
    }

    private static float clamp(float value) {
        return Math.max(0, Math.min(1, value));
    }
}