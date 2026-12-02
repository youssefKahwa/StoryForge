package com.storyforge.orchestrator.settings;

import com.storyforge.orchestrator.format.VideoFormat;
import java.time.DayOfWeek;

public record Preferences(
        String defaultVoice,
        double defaultMinutes,
        VideoFormat defaultFormat,
        boolean shortsEnabled,
        int shortsCount,
        boolean burnCaptions,
        boolean upscaleImages,
        String musicVolume,
        DayOfWeek publishDay,
        String publishTime,
        String publishZone,
        String channelBrief,
        Boolean hostMascot,
        Boolean fairUseClips,
        Integer clipSharePercent,
        Boolean maskedHost) {

    /** Saved before the masked host had its own switch: it is off (the owner removed him after run 198). */
    public Preferences(String defaultVoice, double defaultMinutes, VideoFormat defaultFormat, boolean shortsEnabled,
                       int shortsCount, boolean burnCaptions, boolean upscaleImages, String musicVolume,
                       DayOfWeek publishDay, String publishTime, String publishZone, String channelBrief,
                       Boolean hostMascot, Boolean fairUseClips, Integer clipSharePercent) {
        this(defaultVoice, defaultMinutes, defaultFormat, shortsEnabled, shortsCount, burnCaptions, upscaleImages,
                musicVolume, publishDay, publishTime, publishZone, channelBrief, hostMascot, fairUseClips,
                clipSharePercent, null);
    }

    public static final int DEFAULT_CLIP_SHARE = 100;
    public static final int MAX_CLIP_SHARE = 100;
    public static final double MIN_LONG_MINUTES = 8;

    /** Short muted trailer clips for stories about a film/series/anime (owner chose this mode; on by default). */
    public boolean fairUseClipsEnabled() {
        return fairUseClips == null || fairUseClips;
    }

    /** Most of the video that may be the work's own footage (fair-use commentary), as a fraction (all of it by default). */
    public double clipShare() {
        int percent = clipSharePercent == null ? DEFAULT_CLIP_SHARE : clipSharePercent;
        return Math.max(0, Math.min(MAX_CLIP_SHARE, percent)) / 100.0;
    }

    /** The talking channel logo pops in during the video (on unless switched off). */
    public boolean hostEnabled() {
        return hostMascot == null || hostMascot;
    }

    /**
     * The masked character (the man in the hoodie) takes over a few shots: off unless switched on. The channel's
     * callouts over the film take those moments instead.
     */
    public boolean maskedHostEnabled() {
        return maskedHost != null && maskedHost;
    }

    public double musicGainOffsetDb() {
        return switch (musicVolume == null ? "normal" : musicVolume) {
            case "off" -> Double.NEGATIVE_INFINITY;
            case "low" -> -4;
            case "high" -> 3;
            default -> 0;
        };
    }
}
