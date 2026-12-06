package com.storyforge.orchestrator.config;

import com.storyforge.orchestrator.format.VideoFormat;
import com.storyforge.orchestrator.model.LicenseRecord;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("storyforge")
public record StoryForgeProperties(
        String dataDir,
        String promptsDir,
        String configDir,
        List<String> corsOrigins,
        Defaults defaults,
        Worker worker,
        Budget budget,
        Media media,
        Video video,
        Shots shots,
        Providers providers,
        Llm llm,
        Qa qa,
        Publish publish,
        MediaSvc mediaSvc,
        Narration narration,
        Cloudflare cloudflare,
        RenderSvc renderSvc,
        Sound sound,
        String dashboardUrl,
        YouTube youtube,
        Telegram telegram,
        Autopilot autopilot,
        Upscaler upscaler,
        boolean keepAwake,
        Shorts shorts) {

    public record Upscaler(boolean enabled, String executable, String model, int scale) {
    }

    public record Shorts(boolean enabled, int count, double maxSeconds) {
    }

    public record YouTube(String clientId, String clientSecret, String redirectUri, String categoryId,
                          String language, boolean notifySubscribers) {
    }

    public record Telegram(String botToken, String chatId) {
    }

    public record Autopilot(boolean enabled, String cron) {
    }

    public record Sound(boolean enabled, String libraryDir, LicenseRecord defaultMusicLicense) {
    }

    public record RenderSvc(String dir, String source, String node, long timeoutSeconds, int concurrency,
                            boolean burnCaptions) {
    }

    public record Cloudflare(String accountId, String apiToken, String imageModel, int steps, long timeoutSeconds,
                             int dailyImageLimit) {
    }

    public record MediaSvc(String url, long timeoutSeconds, boolean autostart, String python, String dir) {
    }

    /**
     * fallbackVoice: the Kokoro voice used for a whole run when the Magpie voice is unavailable; pace scales the
     * pauses of the human delivery (1 = a storyteller, 0.9 = a fast recap); breaths are off unless set to true (the owner
     * does not want them); polish (room tone and a mic chain on the finished narration) is on unless false.
     */
    public record Narration(String voice, double speed, String lang, double maxWer, double retrySpeedFactor,
                            String fallbackVoice, Double pace, Boolean breaths, Boolean polish, Boolean flow) {

        /**
         * Flow delivery (on unless false): each whole thought is kept as the voice said it instead of every sentence
         * being cut out and re-joined, which made run 198 sound assembled.
         */
        public boolean flowing() {
            return flow == null || flow;
        }

        public String fallback() {
            return fallbackVoice == null || fallbackVoice.isBlank() ? "am_michael:60+am_fenrir:40" : fallbackVoice;
        }

        public double deliveryPace() {
            return pace == null || pace <= 0 ? 0.9 : pace;
        }

        public boolean withBreaths() {
            return breaths != null && breaths;
        }

        public boolean polished() {
            return polish == null || polish;
        }
    }

    /**
     * minTargetSeconds: floor for long-form runs (480 = 8 min, the mid-roll threshold); 0 in the mock profile.
     * maxTargetSeconds: the longest the outline may make a video when the story has the moments for it (the requested
     * length is the floor; a longer request is never shortened).
     * previewSeconds: for tests. The script is written in full, but only its first scenes, up to about this long, are
     * narrated and rendered. 0 or nothing: the whole video.
     */
    public record Defaults(int targetSeconds, VideoFormat format, String language, Integer minTargetSeconds,
                           Integer maxTargetSeconds, Integer previewSeconds) {

        public int preview() {
            return previewSeconds == null ? 0 : previewSeconds;
        }

        public int minSeconds() {
            return minTargetSeconds == null ? 480 : minTargetSeconds;
        }

        public int maxSeconds() {
            return maxTargetSeconds == null ? 1200 : maxTargetSeconds;
        }
    }

    public record Worker(boolean enabled, long pollMs) {
    }

    public record Budget(BigDecimal maxUsdPerVideo) {
    }

    public record Media(String ffmpeg, String ffprobe, long timeoutSeconds) {
    }

    public record Video(int width, int height, int fps, int wordsPerMinute) {
    }

    public record Shots(double minSeconds, double maxSeconds, int maxSameType, double interruptEverySeconds) {
    }

    public record Providers(String tts, String image, String alignment, String render, String publish) {
    }

    public record Llm(boolean cache, String only, List<String> defaultRoute, Map<String, List<String>> routes,
                      int maxRepairs, int maxRewrites, ClaudeCode claudeCode) {

        public record ClaudeCode(boolean enabled, String command, String workDir, long timeoutSeconds,
                                 boolean subscription, Map<String, String> models, Map<String, String> efforts,
                                 Map<String, String> stageTools) {
        }

        public List<String> routeFor(String stage) {
            if (only != null && !only.isBlank()) {
                return List.of(only);
            }
            return routes != null && routes.containsKey(stage) ? routes.get(stage) : defaultRoute;
        }
    }

    public record Qa(double loudnessTarget, double loudnessTolerance, double truePeakMax,
                     double durationTolerance, int minSources, double criticAverage, double criticHook) {
    }

    public record Publish(DayOfWeek day, LocalTime time, String zone, int vetoHours) {
    }
}
