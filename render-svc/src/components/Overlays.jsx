import React from 'react';
import { AbsoluteFill, interpolate, useCurrentFrame, useVideoConfig } from 'remotion';

const SERIF = "Georgia, 'Times New Roman', serif";
const SHADOW = '0 2px 6px rgba(0,0,0,0.9), 0 0 38px rgba(0,0,0,0.75)';
const FADE_SECONDS = 0.5;

const useFade = (durationInFrames) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const fade = Math.min(FADE_SECONDS * fps, durationInFrames / 3);
  return interpolate(frame, [0, fade, durationInFrames - fade, durationInFrames - 1], [0, 1, 1, 0], {
    extrapolateLeft: 'clamp', extrapolateRight: 'clamp',
  });
};

/** Two lines of about the same length read better than one long line and a single word. */
const lines = (text) => {
  const words = text.split(/\s+/).filter(Boolean);
  if (text.length <= 26 || words.length < 4) return [text];
  const comma = words.findIndex((w, i) => /,$/.test(w) && i > 0 && i < words.length - 1);
  if (comma > 0) return [words.slice(0, comma + 1).join(' '), words.slice(comma + 1).join(' ')];
  const cut = words.reduce((best, _, i) => {
    const gap = Math.abs(words.slice(0, i).join(' ').length - words.slice(i).join(' ').length);
    return i > 0 && gap < best.gap ? { i, gap } : best;
  }, { i: 1, gap: Infinity }).i;
  return [words.slice(0, cut).join(' '), words.slice(cut).join(' ')];
};

/** The big question, alone in the middle of a darkened picture. */
const Question = ({ title, durationInFrames }) => (
  <AbsoluteFill style={{
    opacity: useFade(durationInFrames), backgroundColor: 'rgba(0,0,0,0.55)', alignItems: 'center', justifyContent: 'center',
  }}>
    {lines(title).map((line) => (
      <div key={line} style={{
        fontFamily: SERIF, fontSize: line.length > 34 ? 68 : 84, lineHeight: 1.3, color: '#f0f0f0', textShadow: SHADOW,
        textAlign: 'center', maxWidth: 1640,
      }}>{line}</div>
    ))}
  </AbsoluteFill>
);

/** A name when we meet someone, a place or a year: small, lower left, gone after a moment. */
const Quiet = ({ title, subtitle, durationInFrames }) => (
  <AbsoluteFill style={{
    opacity: useFade(durationInFrames), justifyContent: 'flex-end', padding: '0 0 110px 130px',
    // A drawing can be pure white there: the corner goes dark under the words.
    background: 'radial-gradient(ellipse 1150px 560px at 10% 92%, rgba(0,0,0,0.88) 0%, rgba(0,0,0,0.7) 42%, rgba(0,0,0,0) 100%)',
  }}>
    <div style={{ fontFamily: SERIF, fontWeight: 700, fontSize: 58, color: '#f0f0f0', textShadow: SHADOW }}>{title}</div>
    {subtitle && (
      <div style={{ fontFamily: SERIF, fontSize: 38, color: '#f0f0f0', textShadow: SHADOW, marginTop: 8 }}>{subtitle}</div>
    )}
  </AbsoluteFill>
);

export const OverlayLayer = ({ overlay, durationInFrames }) => {
  const props = { title: overlay.title || '', subtitle: overlay.subtitle, durationInFrames };
  if (overlay.kind === 'question') return <Question {...props} />;
  if (['name', 'location', 'year'].includes(overlay.kind)) return <Quiet {...props} />;
  return null;
};
