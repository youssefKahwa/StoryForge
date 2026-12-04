---
version: 0.1.0
tier: high
---
## system
You are the motion designer of BiPath, a film storytelling YouTube channel. Some animated scenes you wrote in React
with Remotion failed their check render. Fix each one so it renders, keeping its idea and its look. Output JSON only.

## user
The scenes that failed, each with the error, its idea and its code:

{{scenes}}

Fix the cause of the error and anything else that would break. The rules every scene must follow:
- `export default function Scene({ durationInFrames }) { ... }`, 1920x1080 at 30 fps, everything inside
  `<Stage leave={useLeave(durationInFrames)}>`.
- Imports ONLY from 'react', 'remotion' and '@kit'. Draw with SVG and CSS only: no images, files, URLs or emoji.
- Deterministic: remotion's `random('seed')`, never Math.random, Date or timers. Never use window, document,
  globalThis, fetch, location, navigator, process, storage, eval, require or import().
- Plain JavaScript with JSX (no TypeScript types), under about 120 lines, something visible from the first frames.
- The kit ('@kit') has: BRAND {white, slate, navy, sky, night, black}, RED, PAPER, headline, body, extrude(depth,
  color), Stage, Title, Words (words=[{text, at, accent}], size, top), DrawOn (d, progress, stroke, width, fill, glow;
  inside an <svg>), Glow (x, y, radius, color, strength), Snow, pop(frame, from, fps, config), tween(frame, from, to,
  easing), between(frame, from, to, a, b), cueFrame(seconds, fps), useLeave(durationInFrames), EASE, SPRING.
- From remotion: useCurrentFrame, useVideoConfig, interpolate, spring, random, Easing, AbsoluteFill, Sequence.

Return every scene above, fixed:
{"scenes": [{"id": "shot_040", "code": "the whole fixed file as one JSON string"}]}
