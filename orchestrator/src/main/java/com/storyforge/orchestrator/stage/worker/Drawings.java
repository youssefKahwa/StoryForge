package com.storyforge.orchestrator.stage.worker;

import com.storyforge.orchestrator.config.StoryForgeProperties;
import com.storyforge.orchestrator.format.FormatDefinition;
import com.storyforge.orchestrator.model.Alignment;
import com.storyforge.orchestrator.model.AssetManifest.Asset;
import com.storyforge.orchestrator.model.ShotList.Shot;
import com.storyforge.orchestrator.model.VisualBible;
import com.storyforge.orchestrator.provider.image.ImageProvider;
import com.storyforge.orchestrator.provider.image.ImageRequest;
import com.storyforge.orchestrator.provider.image.ImageResult;
import com.storyforge.orchestrator.provider.image.InkPalette;
import com.storyforge.orchestrator.provider.image.QuotaExhaustedException;
import com.storyforge.orchestrator.provider.image.QuotaWaiter;
import com.storyforge.orchestrator.revision.RevisionService;
import com.storyforge.orchestrator.stage.Stage;
import com.storyforge.orchestrator.stage.StageContext;
import com.storyforge.orchestrator.visual.DrawingCheck;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The drawings for the shots without a film clip. Every one is looked at: a wrong one is drawn once more from a better
 * description, and one that is still wrong is not shown. The caller decides what fills a shot that got none.
 */
@Component
public class Drawings {

    /** Average brightness (0-255) under which a picture reads as black on screen, and the level it is lifted to. */
    static final double DARK_MEAN = 42;
    static final double DARK_TARGET = 70;
    /** Pictures kept back from the daily free quota for the three thumbnails. */
    private static final int THUMBNAIL_RESERVE = 3;
    /** Drawings made at the same time (Cloudflare answers each in ~5 s; more would only queue there). */
    private static final int THREADS = 3;
    /** A second drawing starts from other noise, or the same mistakes come back. */
    private static final int REDRAW_SEED = 7919;
    private static final Logger log = LoggerFactory.getLogger(Drawings.class);

    private final ImageProvider images;
    private final QuotaWaiter quotaWaiter;
    private final DrawingCheck check;
    private final StoryForgeProperties.Video video;

    public Drawings(ImageProvider images, QuotaWaiter quotaWaiter, DrawingCheck check, StoryForgeProperties properties) {
        this.images = images;
        this.quotaWaiter = quotaWaiter;
        this.check = check;
        this.video = properties.video();
    }

    /** The shots that got a drawing good enough to show. */
    public Map<String, Asset> draw(StageContext context, List<Shot> shots, FormatDefinition.Style style) {
        if (shots.isEmpty()) {
            return Map.of();
        }
        Map<String, Asset> good = make(context, shots, style, budget(context, shots, style));
        Map<String, String> wrong = wrong(context, shots, style, good);
        if (wrong.isEmpty()) {
            return good;
        }
        wrong.keySet().forEach(good::remove);
        List<Shot> again = shots.stream().filter(shot -> wrong.containsKey(shot.id()))
                .map(shot -> shot.withPrompt(style.promptPrefix() + ", " + wrong.get(shot.id()),
                        shot.seed() + REDRAW_SEED)).toList();
        int left = Math.max(0, images.remainingToday() - THUMBNAIL_RESERVE);
        Set<String> allowed = new HashSet<>(again.stream().filter(shot -> !images.isCached(request(shot, style)))
                .limit(left).map(Shot::id).toList());
        Map<String, Asset> second = make(context, again, style, allowed);
        Set<String> stillWrong = Set.copyOf(wrong(context, again, style, second).keySet());
        int drawnAgain = second.size();
        stillWrong.forEach(second::remove);
        log.info("Run {}: {} of {} drawings were wrong; {} drawn again, {} of those not used", context.run().id(),
                wrong.size(), good.size() + wrong.size(), drawnAgain, stillWrong.size());
        good.putAll(second);
        return good;
    }

    private Map<String, String> wrong(StageContext context, List<Shot> shots, FormatDefinition.Style style,
                                      Map<String, Asset> made) {
        if (made.isEmpty()) {
            return Map.of();
        }
        Alignment alignment = context.files().read(Stage.ALIGN, "alignment.json", Alignment.class);
        VisualBible bible = context.files().exists(Stage.VISUAL_PLAN, VisualPlanStage.BIBLE)
                ? context.files().read(Stage.VISUAL_PLAN, VisualPlanStage.BIBLE, VisualBible.class) : VisualBible.empty();
        return check.wrong(context, shots.stream().filter(shot -> made.containsKey(shot.id()))
                .map(shot -> new DrawingCheck.Drawing(shot.id(), context.files().root().resolve(made.get(shot.id()).file()),
                        RevisionService.spoken(alignment, shot), description(shot, style))).toList(), bible);
    }

    private Map<String, Asset> make(StageContext context, List<Shot> shots, FormatDefinition.Style style,
                                    Set<String> allowed) {
        Map<String, Future<ImageResult>> pictures = new HashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        for (Shot shot : shots) {
            ImageRequest request = request(shot, style);
            if (allowed.contains(shot.id()) || images.isCached(request)) {
                Path file = context.files().path(Stage.ASSETS, shot.id() + ".png");
                pictures.put(shot.id(), pool.submit(() -> generate(context, request, file, style)));
            }
        }
        pool.shutdown();
        Map<String, Asset> out = new HashMap<>();
        for (Shot shot : shots) {
            if (!pictures.containsKey(shot.id())) {
                continue;
            }
            try {
                ImageResult result = picture(pictures.get(shot.id()));
                if (result.costUsd().signum() > 0) {
                    context.usage().call(result.provider(), 0, 0, result.costUsd());
                } else {
                    context.usage().provider(result.provider());
                }
                out.put(shot.id(), new Asset(shot.id(), context.files().relative(context.files().path(Stage.ASSETS,
                        shot.id() + ".png")), shot.type(), result.provider(), result.model(), shot.prompt(), shot.seed(),
                        result.costUsd(), result.realistic() || style.realistic(), result.license(), "ai", null));
            } catch (RuntimeException e) {
                log.warn("Run {} {}: no drawing: {}", context.run().id(), shot.id(), e.getMessage());
            }
        }
        return out;
    }

    private ImageRequest request(Shot shot, FormatDefinition.Style style) {
        return new ImageRequest(prompt(shot.prompt(), style), style.negativePrompt(), shot.seed(), video.width(),
                video.height(), shot.type(), shot.type() + " / scene " + shot.sceneId());
    }

    /** What FLUX needs to hear at the end: without it, the one blue thing colours the whole picture. */
    static String prompt(String prompt, FormatDefinition.Style style) {
        if (!style.inked() || prompt == null) {
            return prompt;
        }
        return prompt.strip().replaceAll("[.,;]+$", "") + (prompt.toLowerCase(Locale.ROOT).contains("cobalt blue")
                ? ". Everything is black and white except that one vivid cobalt blue object."
                : ". Everything is black and white.") + " No text, no letters, no signature, no speech bubbles.";
    }

    /** The director's description without the style words. */
    private static String description(Shot shot, FormatDefinition.Style style) {
        String prompt = shot.prompt() == null ? "" : shot.prompt();
        String prefix = style.promptPrefix() + ", ";
        return prompt.startsWith(prefix) ? prompt.substring(prefix.length()) : prompt;
    }

    /** The shots that may use today's free quota; spread over the video when it is not enough for all. */
    private Set<String> budget(StageContext context, List<Shot> shots, FormatDefinition.Style style) {
        List<Shot> misses = shots.stream().filter(shot -> !images.isCached(request(shot, style))).toList();
        int remaining = images.remainingToday() - THUMBNAIL_RESERVE;
        if (misses.size() > remaining && misses.size() <= images.dailyLimit() - THUMBNAIL_RESERVE) {
            quotaWaiter.waitForReset(context, misses.size() + " new pictures needed, " + Math.max(0, remaining)
                    + " left in today's free quota");
            remaining = images.remainingToday() - THUMBNAIL_RESERVE;
        }
        remaining = Math.max(0, remaining);
        Set<String> allowed = new HashSet<>();
        if (misses.size() <= remaining) {
            misses.forEach(shot -> allowed.add(shot.id()));
            return allowed;
        }
        for (int i = 0; i < remaining; i++) {
            allowed.add(misses.get((int) ((long) i * misses.size() / remaining)).id());
        }
        log.warn("Run {}: {} new drawings needed but only {} left in today's free quota; spreading them",
                context.run().id(), misses.size(), remaining);
        return allowed;
    }

    private static ImageResult picture(java.util.concurrent.Future<ImageResult> picture) {
        try {
            return picture.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while making pictures", e);
        } catch (java.util.concurrent.ExecutionException e) {
            throw e.getCause() instanceof RuntimeException runtime ? runtime : new IllegalStateException(e.getCause());
        }
    }

    /** One drawing; if the free quota runs out mid-way (used elsewhere today), waits for the reset once. */
    private ImageResult generate(StageContext context, ImageRequest request, Path file, FormatDefinition.Style style) {
        ImageResult result;
        try {
            result = images.generate(request, file);
        } catch (QuotaExhaustedException e) {
            quotaWaiter.waitForReset(context, "the free picture quota ran out while making pictures");
            result = images.generate(request, file);
        }
        if (style.inked()) {
            InkPalette.apply(file);
        } else {
            brightenIfDark(file);
        }
        return result;
    }

    /**
     * "Low-key" AI pictures can come out nearly black (a small lit object in darkness): on screen that reads as a
     * black frame. Their shadows are lifted (gamma) until the average brightness is readable.
     */
    static void brightenIfDark(Path file) {
        try {
            java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(file.toFile());
            if (image == null) {
                return;
            }
            long sum = 0;
            int samples = 0;
            for (int y = 0; y < image.getHeight(); y += 8) {
                for (int x = 0; x < image.getWidth(); x += 8) {
                    int rgb = image.getRGB(x, y);
                    sum += (((rgb >> 16) & 255) * 299 + ((rgb >> 8) & 255) * 587 + (rgb & 255) * 114) / 1000;
                    samples++;
                }
            }
            double mean = samples == 0 ? 128 : (double) sum / samples;
            if (mean >= DARK_MEAN) {
                return;
            }
            double gamma = Math.max(0.45, Math.log(DARK_TARGET / 255.0) / Math.log(Math.max(1, mean) / 255.0));
            byte[] table = new byte[256];
            for (int i = 0; i < 256; i++) {
                table[i] = (byte) Math.min(255, Math.round(255 * Math.pow(i / 255.0, gamma)));
            }
            java.awt.image.BufferedImage rgbImage = new java.awt.image.BufferedImage(image.getWidth(),
                    image.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
            rgbImage.getGraphics().drawImage(image, 0, 0, null);
            java.awt.image.BufferedImage lifted = new java.awt.image.LookupOp(
                    new java.awt.image.ByteLookupTable(0, table), null).filter(rgbImage, null);
            String name = file.getFileName().toString();
            javax.imageio.ImageIO.write(lifted, name.toLowerCase(java.util.Locale.ROOT).endsWith(".png") ? "png"
                    : "jpg", file.toFile());
            log.info("Brightened dark picture {} (average {} -> about {})", name, Math.round(mean), DARK_TARGET);
        } catch (IOException | RuntimeException e) {
            log.debug("Brightness check skipped for {}: {}", file, e.getMessage());
        }
    }
}
