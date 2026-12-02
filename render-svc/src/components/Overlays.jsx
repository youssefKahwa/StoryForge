import React from 'react';
import { AbsoluteFill, Img, spring, useCurrentFrame, useVideoConfig } from 'remotion';
import { BRAND, body, extrude, headline } from '../brand';
import { EASE, ENTER_FRAMES, EXIT_FRAMES, presence, tween } from '../motion';

/** Eased in, and out in about half the time: a graphic that leaves slowly looks like it is stuck. */
const useFade = (durationInFrames, enterFrames = ENTER_FRAMES, exitFrames = EXIT_FRAMES) => {
  const frame = useCurrentFrame();
  return presence(frame, durationInFrames, enterFrames, exitFrames);
};

/** Lower third with place and date: evil-eye pin, block letters, sky-blue date. */
export const LocationTag = ({ title, subtitle, durationInFrames }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const opacity = useFade(durationInFrames);
  const line = spring({ frame, fps, config: { damping: 30 } });
  const text = spring({ frame: frame - 6, fps, config: { damping: 20 } });
  return (
    <AbsoluteFill style={{ justifyContent: 'flex-end', padding: '0 0 110px 110px', opacity }}>
      <div style={{
        position: 'absolute', inset: 0,
        background: `linear-gradient(to top, ${BRAND.night}cc 0%, rgba(0,0,0,0) 38%)`,
      }} />
      <div style={{ position: 'relative', display: 'flex', alignItems: 'center', gap: 18 }}>
        <div style={{
          width: 20, height: 20, borderRadius: 10, backgroundColor: BRAND.navy, border: `5px solid ${BRAND.sky}`,
          boxShadow: `0 0 16px ${BRAND.sky}`,
        }} />
        <div style={{ height: 4, width: 110 * line, backgroundColor: BRAND.sky, borderRadius: 2 }} />
      </div>
      <div style={{ position: 'relative', marginTop: 16, opacity: text, transform: `translateY(${(1 - text) * 18}px)` }}>
        <div style={{
          fontFamily: headline, fontSize: 50, color: BRAND.white, textTransform: 'uppercase', textShadow: extrude(5),
        }}>
          {title}
        </div>
        {subtitle && (
          <div style={{ fontFamily: body, fontWeight: 700, fontSize: 28, color: BRAND.sky, letterSpacing: '0.32em', marginTop: 10 }}>
            {subtitle.toUpperCase()}
          </div>
        )}
      </div>
    </AbsoluteFill>
  );
};

/** Quotation card: dark blurred backdrop, big sky-blue block quote mark, words rising in one by one. */
export const QuoteCard = ({ title, subtitle, durationInFrames }) => {
  const frame = useCurrentFrame();
  const opacity = useFade(durationInFrames, 10);
  const words = title.split(/\s+/).filter(Boolean);
  // About 0.1 s apart, faster for a long quote, so the whole quote is up by 45% of the card and can be read.
  const perWord = Math.max(1, Math.min(3, Math.floor((durationInFrames * 0.45) / Math.max(1, words.length))));
  const size = words.length > 22 ? 50 : words.length > 12 ? 60 : 70;
  return (
    <AbsoluteFill style={{ opacity, alignItems: 'center', justifyContent: 'center', padding: '0 220px' }}>
      <div style={{
        position: 'absolute', inset: 0, backgroundColor: 'rgba(8,10,18,0.76)', backdropFilter: 'blur(10px)',
      }} />
      <div style={{ position: 'relative', maxWidth: 1400, textAlign: 'center' }}>
        <div style={{ fontFamily: headline, fontSize: 170, lineHeight: 0.7, color: BRAND.sky, textShadow: extrude(6, BRAND.navy) }}>“</div>
        <div style={{
          fontFamily: body, fontWeight: 600, fontSize: size, lineHeight: 1.3, color: BRAND.white,
          textShadow: '0 4px 24px rgba(0,0,0,0.9)', marginTop: 24,
        }}>
          {words.map((word, i) => {
            const rise = tween(frame, i * perWord, i * perWord + 10);
            return (
              <React.Fragment key={`${word}-${i}`}>
                <span style={{ display: 'inline-block', opacity: rise, transform: `translateY(${(1 - rise) * 22}px)` }}>
                  {word}
                </span>
                {' '}
              </React.Fragment>
            );
          })}
        </div>
        {subtitle && (
          <div style={{
            fontFamily: body, fontWeight: 700, fontSize: 28, letterSpacing: '0.3em', color: BRAND.sky, marginTop: 36,
            opacity: tween(frame, words.length * perWord, words.length * perWord + 12, EASE.enter),
          }}>
            {`— ${subtitle.toUpperCase()}`}
          </div>
        )}
      </div>
    </AbsoluteFill>
  );
};

/** Big year marker at a jump in time, in block letters. */
export const YearMarker = ({ title, durationInFrames }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const opacity = useFade(durationInFrames, 8);
  const enter = spring({ frame, fps, config: { damping: 18 } });
  return (
    <AbsoluteFill style={{ padding: '90px 0 0 110px', opacity }}>
      <div style={{ transform: `translateX(${(1 - enter) * -50}px)`, display: 'flex', alignItems: 'center', gap: 28 }}>
        <div style={{ width: 8, height: 130, backgroundColor: BRAND.sky, borderRadius: 4, boxShadow: `0 0 18px ${BRAND.sky}` }} />
        <div style={{ fontFamily: headline, fontSize: 140, color: BRAND.white, textShadow: extrude(10) }}>
          {title}
        </div>
      </div>
    </AbsoluteFill>
  );
};

/**
 * A key phrase over the moving film (it replaced the full-screen text cards): big block letters rising one by one in
 * the lower third, on a soft dark band so they read over any footage, a sky-blue line growing under them.
 */
export const Headline = ({ title, durationInFrames }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const opacity = useFade(durationInFrames, 8);
  const words = title.split(/\s+/).filter(Boolean);
  const size = title.length > 34 ? 64 : 80;
  const line = spring({ frame: frame - 4, fps, config: { damping: 30 } });
  return (
    <AbsoluteFill style={{ opacity, justifyContent: 'flex-end', alignItems: 'center', paddingBottom: 150 }}>
      <div style={{
        position: 'absolute', inset: 0,
        background: `linear-gradient(to top, ${BRAND.night}d9 0%, ${BRAND.night}80 22%, rgba(0,0,0,0) 46%)`,
      }} />
      <div style={{
        position: 'relative', display: 'flex', flexWrap: 'wrap', justifyContent: 'center', maxWidth: 1600,
        columnGap: Math.round(size * 0.3), rowGap: 6,
      }}>
        {words.map((word, i) => {
          const p = spring({ frame: frame - i * 3, fps, config: { damping: 14, stiffness: 140, mass: 0.8 } });
          return (
            <span key={`${word}-${i}`} style={{
              fontFamily: headline, fontSize: size, color: /\d/.test(word) ? BRAND.sky : BRAND.white,
              textTransform: 'uppercase', textShadow: extrude(Math.round(size / 13)), display: 'inline-block',
              opacity: Math.min(1, p * 1.4), transform: `translateY(${(1 - p) * 40}px)`,
            }}>{word}</span>
          );
        })}
      </div>
      <div style={{
        position: 'relative', marginTop: 20, height: 6, borderRadius: 3, backgroundColor: BRAND.sky,
        boxShadow: `0 0 18px ${BRAND.sky}`, width: 260 * line,
      }} />
    </AbsoluteFill>
  );
};

/**
 * The channel's callout (it replaced the masked host): the logo disc slides in from the left over the film with a
 * speech tag: a sky-blue label ("MY TAKE", "YOUR CALL?") and the point in white. Leaves faster than it came.
 */
export const Callout = ({ title, subtitle, durationInFrames, logo }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const enter = spring({ frame, fps, config: { damping: 16, stiffness: 160, mass: 0.8 } });
  const leave = tween(frame, durationInFrames - EXIT_FRAMES, durationInFrames - 1, EASE.exit);
  const tag = spring({ frame: frame - 5, fps, config: { damping: 18 } });
  const words = (subtitle || '').split(/\s+/).filter(Boolean);
  const bob = Math.sin(frame / 9) * 3;
  const x = (1 - enter) * -260 - leave * 320;
  return (
    <AbsoluteFill style={{ opacity: 1 - leave * 0.6 }}>
      <div style={{
        position: 'absolute', left: 110 + x, bottom: 190 + bob, display: 'flex', alignItems: 'center', gap: 26,
      }}>
        <div style={{
          width: 132, height: 132, borderRadius: 66, overflow: 'hidden', flexShrink: 0, backgroundColor: BRAND.navy,
          boxShadow: `0 0 0 6px ${BRAND.sky}, 0 0 34px ${BRAND.sky}, 0 14px 34px rgba(0,0,0,0.6)`,
          display: 'flex', alignItems: 'center', justifyContent: 'center',
        }}>
          {logo
            ? <Img src={logo} style={{ width: '100%', height: '100%', objectFit: 'cover' }} />
            : <span style={{ fontFamily: headline, fontSize: 70, color: BRAND.white }}>?</span>}
        </div>
        <div style={{
          position: 'relative', padding: '18px 30px 20px', borderRadius: 18, maxWidth: 900,
          backgroundColor: 'rgba(11,15,23,0.86)', border: `3px solid ${BRAND.sky}`,
          boxShadow: '0 16px 40px rgba(0,0,0,0.55)', opacity: tag,
          transform: `translateX(${(1 - tag) * -30}px) scale(${0.92 + tag * 0.08})`, transformOrigin: 'left center',
        }}>
          <div style={{
            position: 'absolute', left: -15, top: '50%', marginTop: -13, width: 0, height: 0,
            borderTop: '13px solid transparent', borderBottom: '13px solid transparent',
            borderRight: `15px solid ${BRAND.sky}`,
          }} />
          <div style={{ fontFamily: headline, fontSize: 30, color: BRAND.sky, letterSpacing: 2 }}>{title}</div>
          <div style={{ fontFamily: body, fontWeight: 700, fontSize: 40, color: BRAND.white, marginTop: 6, lineHeight: 1.2 }}>
            {words.map((word, i) => {
              const p = tween(frame, 8 + i * 2, 16 + i * 2);
              return <span key={`${word}-${i}`} style={{ opacity: p, marginRight: 11, display: 'inline-block' }}>{word}</span>;
            })}
          </div>
        </div>
      </div>
    </AbsoluteFill>
  );
};

export const OverlayLayer = ({ overlay, durationInFrames, logo }) => {
  const props = { title: overlay.title || '', subtitle: overlay.subtitle, durationInFrames };
  if (overlay.kind === 'location') return <LocationTag {...props} />;
  if (overlay.kind === 'quote') return <QuoteCard {...props} />;
  if (overlay.kind === 'year') return <YearMarker {...props} />;
  if (overlay.kind === 'headline') return <Headline {...props} />;
  if (overlay.kind === 'callout') return <Callout {...props} logo={logo} />;
  return null;
};
