package com.storyforge.orchestrator.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public record AssetManifest(boolean realisticImagery, List<Asset> assets) {

    /** scene: set when the shot is a short animation Claude wrote for a moment with no footage (media "scene"). */
    public record Asset(String shotId, String file, String kind, String provider, String model, String prompt,
                        long seed, BigDecimal costUsd, boolean realistic, LicenseRecord license, String media,
                        String credit, SceneRef scene) {

        public Asset {
            media = media == null ? "ai" : media;
        }

        public Asset(String shotId, String file, String kind, String provider, String model, String prompt,
                     long seed, BigDecimal costUsd, boolean realistic, LicenseRecord license, String media,
                     String credit) {
            this(shotId, file, kind, provider, model, prompt, seed, costUsd, realistic, license, media, credit, null);
        }
    }

    /**
     * A Claude-written animation: its component id in the run's scene registry (shared by every shot it spans, which
     * the edit merges into one), what it shows, and the short line shown instead if it cannot be drawn.
     */
    public record SceneRef(String id, String idea, String line) {
    }

    public Optional<Asset> forShot(String shotId) {
        return assets.stream().filter(asset -> asset.shotId().equals(shotId)).findFirst();
    }
}
