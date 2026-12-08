package com.storyforge.orchestrator.provider.render;

import com.storyforge.orchestrator.model.Edl;
import com.storyforge.orchestrator.model.Edl.EdlShot;
import com.storyforge.orchestrator.model.MotionGraphic;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The rendered pieces of a video ({@link FastLane}), kept under a fingerprint of everything they show: the pictures'
 * contents, the moves, the words and their times inside the piece, and the code that draws them. When a part of the
 * video changes, every piece with the same fingerprint is used again as it is. Times count from the start of the piece,
 * so a piece that only moved along the timeline is the same piece.
 */
final class PieceCache {

    static final String DIR = "render-cache/pieces";
    /** Bump when the FFmpeg side of the fast lane draws differently in a way its filter text does not show. */
    private static final String VERSION = "1";
    private static final String RENDERS = "renders.json";
    /** The pieces of this many renders are kept, so going back and trying again stay quick. */
    static final int RENDERS_KEPT = 6;
    private static final Set<String> STILL_BACKDROPS = Set.of("map", "host");

    private final Path runRoot;
    private final Path dir;
    private final JsonMapper json;
    private final String look;
    private final Map<Path, String> hashes = new HashMap<>();

    /** @param look the settings every piece is encoded with */
    PieceCache(Path runRoot, JsonMapper json, String look) {
        this.runRoot = runRoot;
        this.dir = runRoot.resolve(DIR);
        this.json = json;
        this.look = look;
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Where this plain piece is kept, rendered or not. */
    Path plain(FastLane.Piece piece, int width, int height, int fps) {
        EdlShot shot = piece.shot();
        return file("p", List.of(VERSION, look, FastLane.filter(piece, width, height, fps), shot.media(),
                String.valueOf(shot.credit()), piece.from() - piece.shotFrom(), piece.frames(), content(shot.asset())));
    }

    /** Where this designed range is kept. {@code code}: the version of the Remotion templates. */
    Path designed(Edl edl, FastLane.Range range, String code) {
        int fps = edl.fps();
        int total = FastLane.frame(edl.durationSec(), fps);
        Map<String, Object> shown = new LinkedHashMap<>();
        shown.put("frames", range.frames());
        shown.put("size", List.of(edl.width(), edl.height(), fps));
        shown.put("style", edl.style() == null ? "" : edl.style());
        if (range.to() > total - FastLane.OUTRO_FRAMES) {
            shown.put("end", total - range.from());
        }
        List<EdlShot> shots = edl.shots();
        List<Object> pictures = new ArrayList<>();
        for (int i = 0; i < shots.size(); i++) {
            EdlShot shot = shots.get(i);
            int from = FastLane.frame(shot.start(), fps);
            int to = FastLane.frame(shot.end(), fps) + FastLane.OVERLAP_FRAMES;
            if (to <= range.from() || from >= range.to()) {
                continue;
            }
            Map<String, Object> picture = picture(shot, range.from(), fps);
            picture.put("first", i == 0);
            picture.put("next", i + 1 < shots.size() ? String.valueOf(shots.get(i + 1).transition()) : "none");
            if (FastLane.GRAPHIC_TYPES.contains(shot.type())) {
                EdlShot behind = backdrop(shots, i);
                picture.put("behind", behind == null ? "" : behind.media() + " " + content(behind.asset()));
            }
            pictures.add(picture);
        }
        shown.put("pictures", pictures);
        List<Object> over = new ArrayList<>();
        for (int i = 1; edl.chapters() != null && i < edl.chapters().size(); i++) {
            int from = FastLane.frame(edl.chapters().get(i).start(), fps);
            if (from < range.to() && from + FastLane.CHAPTER_FRAMES > range.from()) {
                over.add(List.of("chapter", i + 1, from - range.from(), edl.chapters().get(i).title()));
            }
        }
        String logo = edl.host() == null ? null : edl.host().logo();
        for (var overlay : edl.overlays() == null ? List.<com.storyforge.orchestrator.model.Overlay>of() : edl.overlays()) {
            boolean subscribe = "subscribe".equals(overlay.kind());
            logo = subscribe ? overlay.title() : logo;
            int from = FastLane.frame(overlay.start(), fps);
            int to = FastLane.frame(overlay.end(), fps);
            if (from < range.to() && to > range.from()) {
                over.add(List.of(overlay.kind(), from - range.from(),
                        Math.round((overlay.end() - overlay.start()) * fps),
                        subscribe ? content(overlay.title()) : String.valueOf(overlay.title()),
                        String.valueOf(overlay.subtitle())));
            }
        }
        if (edl.host() != null && edl.host().appearances() != null) {
            for (Edl.HostAppearance host : edl.host().appearances()) {
                int from = FastLane.frame(host.start(), fps);
                int to = FastLane.frame(host.end(), fps);
                if (from < range.to() && to > range.from()) {
                    over.add(List.of("host", from - range.from(), to - from, String.valueOf(host.open()),
                            String.valueOf(host.shape()), String.valueOf(host.frames()),
                            String.valueOf(edl.host().framePattern()), edl.host().size()));
                }
            }
        }
        shown.put("over", over);
        shown.put("logo", over.isEmpty() || logo == null ? "" : content(logo));
        return file("d", List.of(VERSION, look, code, shown));
    }

    private Map<String, Object> picture(EdlShot shot, int base, int fps) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("at", FastLane.frame(shot.start(), fps) - base);
        out.put("frames", FastLane.frame(shot.end(), fps) - FastLane.frame(shot.start(), fps));
        out.put("is", List.of(shot.type(), shot.media(), String.valueOf(shot.motion()), String.valueOf(shot.text()),
                String.valueOf(shot.transition()), String.valueOf(shot.credit()), String.valueOf(shot.map())));
        // The light leak of a "burn" is drawn from the shot's number.
        out.put("seed", "burn".equals(shot.transition()) ? shot.id() : "");
        out.put("asset", content(shot.asset()));
        if (shot.punch() != null) {
            out.put("punch", List.of(FastLane.punchFrame(shot, fps), shot.punch().x(), shot.punch().y(),
                    shot.punch().zoom()));
        }
        MotionGraphic graphic = shot.animation();
        if (graphic != null) {
            out.put("graphic", List.of(graphic.template(), String.valueOf(graphic.title()),
                    String.valueOf(graphic.accent()), graphic.items().stream().map(item -> item.label() + "|"
                            + item.detail() + "|" + (item.at() == null ? "" : Math.round((item.at() - shot.start()) * fps)))
                            .toList()));
        }
        if (shot.scene() != null) {
            out.put("scene", content("assets/scenes/" + shot.scene() + ".jsx"));
        }
        return out;
    }

    /** The picture a text card or an animation sits on, as LongForm.jsx chooses it. */
    private static EdlShot backdrop(List<EdlShot> shots, int index) {
        for (int i = index - 1; i >= 0; i--) {
            if (canBack(shots.get(i))) {
                return shots.get(i);
            }
        }
        return shots.stream().skip(index + 1L).filter(PieceCache::canBack).findFirst().orElse(null);
    }

    private static boolean canBack(EdlShot shot) {
        return shot.asset() != null && !FastLane.GRAPHIC_TYPES.contains(shot.type())
                && !STILL_BACKDROPS.contains(shot.media());
    }

    /** These pieces made the latest video; pieces no recent video used are deleted. */
    void finished(List<Path> pieces) {
        Path file = dir.resolve(RENDERS);
        try {
            List<Set<String>> renders = new ArrayList<>(Files.isRegularFile(file)
                    ? json.readValue(file.toFile(), new TypeReference<List<Set<String>>>() { }) : List.of());
            Set<String> names = new TreeSet<>();
            pieces.forEach(piece -> names.add(piece.getFileName().toString()));
            renders.add(names);
            List<Set<String>> recent = renders.subList(Math.max(0, renders.size() - RENDERS_KEPT), renders.size());
            json.writeValue(file.toFile(), recent);
            Set<String> used = new HashSet<>();
            recent.forEach(used::addAll);
            try (Stream<Path> files = Files.list(dir)) {
                for (Path old : files.filter(f -> f.getFileName().toString().endsWith(".mp4"))
                        .filter(f -> !used.contains(f.getFileName().toString())).toList()) {
                    Files.deleteIfExists(old);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Path file(String kind, Object shown) {
        MessageDigest digest = sha();
        digest.update(json.writeValueAsString(shown).getBytes(StandardCharsets.UTF_8));
        return dir.resolve(kind + "_" + HexFormat.of().formatHex(digest.digest(), 0, 12) + ".mp4");
    }

    /** A fingerprint of a file of the run (its contents, not its name). */
    private String content(String relative) {
        if (relative == null) {
            return "";
        }
        return hashes.computeIfAbsent(runRoot.resolve(relative), file -> {
            if (!Files.isRegularFile(file)) {
                return "missing";
            }
            MessageDigest digest = sha();
            try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
                in.transferTo(java.io.OutputStream.nullOutputStream());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return HexFormat.of().formatHex(digest.digest());
        });
    }

    private static MessageDigest sha() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
