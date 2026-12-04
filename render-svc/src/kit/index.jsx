import React from 'react';
import { AbsoluteFill, interpolate, spring, useCurrentFrame, useVideoConfig } from 'remotion';
import { BRAND, Snow, body, extrude, headline } from '../brand';
import { EASE, ENTER_FRAMES, EXIT_FRAMES, SPRING, presence, tween } from '../motion';

/**
 * The channel's design kit (imported as `@kit`): what the animated explainers and the scenes Claude writes are both
 * built from, so everything on screen has one look. BiPath: white block letters (Bungee) with a slate extrusion,
 * sky blue and night, motion that decelerates into place and leaves faster than it came.
 */
export { BRAND, Snow, body, extrude, headline, EASE, ENTER_FRAMES, EXIT_FRAMES, SPRING, presence, tween };

export const RED = '#e0483c';
export const PAPER = '#efe9dd';

const clamp = { extrapolateLeft: 'clamp', extrapolateRight: 'clamp' };

/** 0 -> 1 spring from a frame; 0 before it. */
export const pop = (frame, from, fps, config = SPRING.settle) => (frame < from ? 0
  : Math.min(1, spring({ frame: frame - from, fps, config })));

/** The frame (inside the scene) of a moment given in seconds from the scene's start. */
export const cueFrame = (seconds, fps = 30) => Math.max(0, Math.round(seconds * fps));

/** Seconds since the scene started. */
export const useSeconds = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  return frame / fps;
};

/** 1 while the scene shows, easing to 0 over its last EXIT_FRAMES: fade or move things out with it. */
export const useLeave = (durationInFrames) => {
  const frame = useCurrentFrame();
  return tween(frame, durationInFrames - EXIT_FRAMES, durationInFrames - 1, EASE.exit);
};

/**
 * The stage every graphic sits on: a soft slate-blue glow in the middle over the blurred footage, darker at the edges.
 * The glow keeps the centre readable whatever the footage behind it (a plain dark veil went black on run 198).
 */
export const Stage = ({ children, leave = 0 }) => (
  <AbsoluteFill style={{
    background: 'radial-gradient(ellipse at 50% 45%, rgba(48,72,96,0.42) 0%, rgba(30,45,62,0.42) 45%, rgba(11,15,23,0.62) 100%)',
    opacity: 1 - leave,
  }}>
    {children}
  </AbsoluteFill>
);

/** A title in block letters with an underline that grows in the accent colour. */
export const Title = ({ text, frame, fps, accent = BRAND.sky, top = 96 }) => {
  if (!text) return null;
  const p = pop(frame, 0, fps);
  return (
    <div style={{ position: 'absolute', top, left: 0, right: 0, textAlign: 'center' }}>
      <div style={{
        display: 'inline-block', fontFamily: headline, fontSize: 64, color: BRAND.white, letterSpacing: 2,
        textTransform: 'uppercase', textShadow: extrude(5), opacity: p, transform: `translateY(${(1 - p) * -30}px)`,
      }}>{text}</div>
      <div style={{
        margin: '18px auto 0', height: 5, borderRadius: 3, backgroundColor: accent, boxShadow: `0 0 16px ${accent}`,
        width: pop(frame, 6, fps, { damping: 30 }) * 220,
      }} />
    </div>
  );
};

/**
 * Words in block letters that pop in one by one, each on its spoken cue: words = [{text, at}] with `at` in seconds
 * from the scene's start. `accent` words (accent: true) are sky blue and a little bigger.
 */
export const Words = ({ words, size = 96, top = null, color = BRAND.white, accent = BRAND.sky, align = 'center' }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  return (
    <div style={{
      position: 'absolute', left: 140, right: 140, top: top == null ? '50%' : top,
      transform: top == null ? 'translateY(-50%)' : 'none', display: 'flex', flexWrap: 'wrap',
      justifyContent: align === 'center' ? 'center' : 'flex-start', columnGap: Math.round(size * 0.3), rowGap: 8,
    }}>
      {(words || []).map((word, i) => {
        const p = pop(frame, cueFrame(word.at || 0, fps), fps, word.accent ? SPRING.pop : SPRING.settle);
        const big = word.accent ? 1.15 : 1;
        return (
          <span key={`${word.text}-${i}`} style={{
            display: 'inline-block', fontFamily: headline, fontSize: Math.round(size * big), textTransform: 'uppercase',
            color: word.accent ? accent : color, textShadow: extrude(Math.round(size / 12)),
            opacity: Math.min(1, p * 1.4), transform: `translateY(${(1 - p) * 40}px) scale(${0.85 + p * 0.15})`,
          }}>{word.text}</span>
        );
      })}
    </div>
  );
};

/**
 * An SVG path drawn on like a pen stroke: progress 0 -> 1 (use pop or tween). Put it inside an <svg>.
 */
export const DrawOn = ({ d, progress, stroke = BRAND.white, width = 6, fill = 'none', glow = false }) => (
  <path d={d} pathLength={1} fill={fill} stroke={stroke} strokeWidth={width} strokeLinecap="round"
    strokeLinejoin="round" strokeDasharray="1 1" strokeDashoffset={1 - Math.max(0, Math.min(1, progress))}
    style={glow ? { filter: `drop-shadow(0 0 10px ${stroke})` } : undefined} />
);

/** A soft light that breathes in the accent colour, behind a focal object. */
export const Glow = ({ x = 960, y = 540, radius = 420, color = BRAND.sky, strength = 0.35 }) => {
  const frame = useCurrentFrame();
  const breathe = 0.85 + 0.15 * Math.sin(frame / 18);
  return (
    <div style={{
      position: 'absolute', left: x - radius, top: y - radius, width: radius * 2, height: radius * 2,
      borderRadius: '50%', background: `radial-gradient(circle, ${color} 0%, transparent 70%)`,
      opacity: strength * breathe,
    }} />
  );
};

/** Eased value between two numbers over a frame range (clamped), for any property. */
export const between = (frame, from, to, a, b, easing = EASE.move) => interpolate(frame, [from, to], [a, b],
  { ...clamp, easing });
