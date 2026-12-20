import React from 'react';
import { AbsoluteFill, Easing, Img, interpolate, useCurrentFrame, useVideoConfig } from 'remotion';
import { BRAND } from '../brand';

const clamp = { extrapolateLeft: 'clamp', extrapolateRight: 'clamp' };

/** The logo's blue eye opens in the dark, looks at you, and its pupil closes the picture. Silent. */
const Eye = () => {
  const frame = useCurrentFrame();
  const { fps, durationInFrames } = useVideoConfig();
  const t = frame / fps;
  const lid = interpolate(t, [0.15, 0.65], [0, 1], { ...clamp, easing: Easing.out(Easing.cubic) });
  const grow = Math.max(0, (t - 1.55) / (durationInFrames / fps - 1.6)) ** 2;
  // A quadratic curve through a control point twice as far: the lids are parabolas 350 px high when open.
  const open = 2 * 350 * lid;
  return (
    <AbsoluteFill style={{ backgroundColor: '#000' }}>
      <svg width={1920} height={1080}>
        <clipPath id="lids">
          <path d={`M 440 540 Q 960 ${540 - open} 1480 540 Q 960 ${540 + open} 440 540 Z`} />
        </clipPath>
        <g clipPath="url(#lids)">
          <circle cx={960} cy={540} r={330} fill={BRAND.navy} />
          <circle cx={960} cy={540} r={225} fill={BRAND.white} />
          <circle cx={960} cy={540} r={140} fill={BRAND.sky} />
          <circle cx={960} cy={540} r={62 + 1300 * grow} fill="#000" />
        </g>
      </svg>
    </AbsoluteFill>
  );
};

/**
 * The end: the logo in the dark, nothing that asks for anything. The middle stays empty for YouTube's end links (two
 * videos at 208-912 and 1008-1712, 300-696; the subscribe circle around 960, 860).
 */
const QuietEnd = ({ logo }) => {
  const frame = useCurrentFrame();
  const { fps, durationInFrames } = useVideoConfig();
  const opacity = Math.min(interpolate(frame, [0.4 * fps, 1.6 * fps], [0, 1], clamp),
    interpolate(frame, [durationInFrames - 1.2 * fps, durationInFrames - 2], [1, 0], clamp));
  return (
    <AbsoluteFill style={{ backgroundColor: '#000' }}>
      <Img src={logo} style={{
        position: 'absolute', left: 890, top: 100, width: 140, height: 140, borderRadius: '50%', objectFit: 'cover',
        opacity, boxShadow: `0 0 0 3px ${BRAND.sky}`,
      }} />
    </AbsoluteFill>
  );
};

export const ChannelIdent = ({ kind = 'intro', logo }) => (kind === 'outro' ? <QuietEnd logo={logo} /> : <Eye />);
