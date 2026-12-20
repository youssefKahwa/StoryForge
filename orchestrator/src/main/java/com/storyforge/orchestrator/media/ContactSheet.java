package com.storyforge.orchestrator.media;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/** Numbered pictures on sheets of nine, so Claude can look at many of them in one go. */
public final class ContactSheet {

    public static final int TILE_W = 480;
    public static final int TILE_H = 270;
    public static final int COLS = 3;
    public static final int ROWS = 3;

    public record Tile(String label, Path picture) {
    }

    private ContactSheet() {
    }

    public static List<Path> draw(List<Tile> tiles, Path dir, String prefix) throws IOException {
        List<Path> sheets = new ArrayList<>();
        int perSheet = COLS * ROWS;
        for (int first = 0; first < tiles.size(); first += perSheet) {
            BufferedImage sheet = new BufferedImage(COLS * TILE_W, ROWS * TILE_H, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = sheet.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            for (int i = first; i < Math.min(tiles.size(), first + perSheet); i++) {
                Tile tile = tiles.get(i);
                int x = ((i - first) % COLS) * TILE_W;
                int y = ((i - first) / COLS) * TILE_H;
                g.drawImage(ImageIO.read(tile.picture().toFile()), x, y, TILE_W, TILE_H, null);
                g.setColor(new Color(0, 0, 0, 190));
                g.fillRect(x, y, 80, 40);
                g.setColor(Color.WHITE);
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 28));
                g.drawString(tile.label(), x + 8, y + 30);
                g.setStroke(new BasicStroke(2));
                g.drawRect(x, y, TILE_W - 1, TILE_H - 1);
            }
            g.dispose();
            Path out = dir.resolve(prefix + tiles.get(first).label() + ".png");
            ImageIO.write(sheet, "png", out.toFile());
            sheets.add(out);
        }
        return sheets;
    }
}
