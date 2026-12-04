package com.storyforge.orchestrator.visual;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SceneCodeTest {

    private static final String CLEAN = """
            import React from 'react';
            import {
              useCurrentFrame, useVideoConfig, random,
            } from 'remotion';
            import { BRAND, Stage, Words, DrawOn, pop, cueFrame, useLeave } from '@kit';

            // A window of light on the wall: the words on screen may say anything.
            export default function Scene({ durationInFrames }) {
              const frame = useCurrentFrame();
              const { fps } = useVideoConfig();
              const frames = [0, 1, 2].map((i) => pop(frame, cueFrame(0.5 + i * 0.3, fps), fps));
              const jitter = random('seed-1') * 10;
              return (
                <Stage leave={useLeave(durationInFrames)}>
                  <svg width={1920} height={1080} style={{ position: 'absolute' }}>
                    <DrawOn d="M100 100 L400 100" progress={frames[0]} stroke={BRAND.sky} />
                  </svg>
                  <Words words={[{ text: 'The window', at: 0.4 }, { text: 'process', at: 0.9 }]} />
                </Stage>
              );
            }
            """;

    @Test
    void aSceneThatOnlyDrawsPasses() {
        assertThat(SceneCode.problems(CLEAN)).isEmpty();
    }

    @Test
    void anythingBeyondDrawingIsRefusedWithItsReason() {
        assertThat(SceneCode.problems(CLEAN.replace("from '@kit'", "from 'fs'")))
                .anyMatch(p -> p.contains("imports 'fs'"));
        assertThat(SceneCode.problems(CLEAN.replace("const jitter", "fetch('/x'); const jitter")))
                .contains("no network access");
        assertThat(SceneCode.problems(CLEAN.replace("const jitter", "window.open('x'); const jitter")))
                .contains("no window, document or globalThis");
        assertThat(SceneCode.problems(CLEAN.replace("random('seed-1')", "Math.random()")))
                .anyMatch(p -> p.startsWith("deterministic only"));
        assertThat(SceneCode.problems(CLEAN.replace("const jitter", "const m = require('child_process'); const jitter")))
                .contains("no require() or dynamic import()");
        assertThat(SceneCode.problems(CLEAN.replace("const jitter", "const u = 'https://x.io/a.png'; const jitter")))
                .anyMatch(p -> p.startsWith("no URLs"));
        assertThat(SceneCode.problems(CLEAN.replace("<Stage", "<img src='a.png' /><Stage")))
                .anyMatch(p -> p.startsWith("no media files"));
        assertThat(SceneCode.problems(CLEAN.replace("export default function", "function")))
                .anyMatch(p -> p.startsWith("no default export"));
        assertThat(SceneCode.problems("x".repeat(SceneCode.MAX_CHARS + 1))).isNotEmpty();
        assertThat(SceneCode.problems(null)).containsExactly("no code");
    }
}
