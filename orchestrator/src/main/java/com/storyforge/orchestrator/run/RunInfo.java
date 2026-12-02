package com.storyforge.orchestrator.run;

import com.storyforge.orchestrator.format.VideoFormat;

/**
 * targetSeconds: the video's length (the outline may lengthen it); requestedSeconds: what the owner asked for, the
 * floor the outline chooses from.
 */
public record RunInfo(long id, String topicTitle, VideoFormat format, String language, int targetSeconds,
                      int cacheSalt, Long inspirationId, String angle, String voice, int requestedSeconds) {

    public RunInfo(long id, String topicTitle, VideoFormat format, String language, int targetSeconds,
                   int cacheSalt, Long inspirationId, String angle, String voice) {
        this(id, topicTitle, format, language, targetSeconds, cacheSalt, inspirationId, angle, voice, targetSeconds);
    }

    public static RunInfo from(Run run) {
        return new RunInfo(run.getId(), run.getTopicTitle(), run.getFormat(), run.getLanguage(),
                run.getTargetSeconds(), run.getCacheSalt(), run.getInspirationId(), run.getAngle(), run.getVoice(),
                run.getRequestedSeconds() == null ? run.getTargetSeconds() : run.getRequestedSeconds());
    }
}
