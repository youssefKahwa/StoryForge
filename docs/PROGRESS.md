# Progress

## Done
### M0: Skeleton + mock end-to-end (2026-10-17)
- Spring Boot 4.1 orchestrator: Flyway schema (`seed_topic`, `run`, `stage_execution`, `cost_entry`, `app_setting`),
  17-stage state machine, DB-backed queue with a single worker, kill switch, cost guard ($0 cap), resume, cancel,
  re-run from any stage (LLM cache keeps re-runs free).
- Provider interfaces + mocks: `LlmProvider` (router with per-stage fallback + cache), `TtsProvider`,
  `AlignmentProvider`, `ImageProvider`, `RenderProvider` (FFmpeg slideshow), `PublishProvider`.
- Real logic already in place: StoryForge Markup parser, shot planner, caption/SRT builder, EDL builder, FFmpeg
  loudness normalisation (−14 LUFS), QA gate (technical, content, factual, legal), title scorer, description with
  chapters + sources + AI disclosure, schedule slot, learning plan.
- Versioned prompt templates in `prompts/`, format plugins in `config/formats/`.
- Gatsby dashboard: run list with stage chips, run detail (executions, video player, thumbnail, titles,
  description, QA table, script, files), re-run/resume/cancel, seed topics, settings + kill switch.
- Tests: 19 unit tests + 2 end-to-end mock pipeline tests.
- Demo: `scripts/e2e-mock.ps1` (about 70 s placeholder 1080p MP4 + QA report, zero API keys).

### M1 (in progress): Claude Code brain (2026-10-17)
- `ClaudeCodeLlmProvider` is the only AI provider (ADR-012): haiku/low effort for light stages, sonnet/medium for
  research (WebSearch + WebFetch only), script and rewrite. Prompt on stdin, system prompt as file, `--safe-mode`.
- Research gate repair: one follow-up call finds second sources; claims still single-sourced become "contested".
- Length control: estimated narrated seconds (words, speed, pauses) feed the critique/rewrite loop; max 1 rewrite.
- Critic judges facts only against dossier claims (it once "corrected" a true date from memory).
- First real run (#33, Mary Celeste, 90 s target): 10 real sources, QA passed, ~51k input / ~52k output tokens,
  most of it in critique + one sonnet rewrite.

### M2: Voice (2026-10-18)
- `media-svc` (FastAPI): Kokoro TTS + faster-whisper alignment on CPU, venv and models outside OneDrive (ADR-013).
- `KokoroTtsProvider`, `WhisperAlignmentProvider`, `AlignmentAssembler`; `local` profile uses them.
- Mispronunciation check: per-scene WER after synthesis; above 0.15 the scene is re-synthesized at 0.92x and the
  better take is kept. Word timings reuse the verification pass (no second transcription).
- Length fit: critique trims via a cheap haiku pass when still off; narration re-synthesizes at up to ±12% speed.
- Loudness: gain + peak limiter loop (2-pass loudnorm could not lift peaky TTS speech without falling back to dynamic).
- Run #33 (Mary Celeste, 90 s target) completed with real voice: 97.3 s, −14.22 LUFS, −3.3 dBTP, QA passed.

### M3–M5 + Publish Kit (2026-10-18)
- Images: Cloudflare FLUX + Real-ESRGAN 2× upscale; daily quota budget; stable cache keys; reuse fallback.
- Remotion editing: camera motion, crossfades, kinetic text, chapter cards, film look; Shorts (9:16) and thumbnails.
- Sound: synthesized SFX, mood music library with ducking, −14 LUFS.
- Narration: TTS cache, instant atempo length fit, voice pace calibration (af_heart ≈ 151 wpm), keep-awake.
- Publish Kit per run in `storyforge-data/exports/…` + dashboard tab; YouTube upload/veto/Telegram/autopilot (M5)
  built and unit-tested, but not yet exercised against a real channel (needs the owner's Google client).
- Full-length proof: run #65 "Dyatlov Pass", 11.5 min, QA passed, 8 sources, critic 9.0, 3 Shorts, 3 thumbnails.
  Timings plugged in: AI ~10 min, narration 12 min, images ~6 min, render ~40 min, Shorts ~10 min.

### Recheck + quality-of-life upgrades (2026-10-18)
- Fixes: API binds to 127.0.0.1 only; keep-awake helper exits with the API (no orphan PowerShell); unknown enum
  values in stored JSON read as null instead of failing; media-svc starts automatically when a run needs it.
- One command: `scripts/start.ps1` builds the dashboard when its sources changed, and Spring serves it at :8080
  (Gatsby folder pages and `/run?id=` deep links work, so Telegram links open directly).
- Preferences (Settings, stored in DB): default voice/length/format, Shorts on/off and count, burned captions,
  AI upscale, music volume (off/low/normal/high), publish day/time/audience zone. Used by new runs and stages.
- System check card: Claude Code, FFmpeg, media-svc, Remotion, Real-ESRGAN, Cloudflare quota left, music per mood,
  free disk, YouTube, Telegram, each with a fix hint.
- Storage card: free disk, run/export sizes, cleanup of media in completed runs older than N days (exports kept).
- QA warning `audio.music` when a video ends up without background music.
- Tests: 43 passing (new: preferences E2E, system check, storage cleanup).

### Music library (2026-10-19)
- 21 CC BY 4.0 tracks (Kevin MacLeod, incompetech.com), 3 per mood, chosen from the incompetech catalog by mood
  tags (instrumental only). `licenses.json` gives each one type `cc-by-4.0`, so the attribution goes into
  the description. ISRC proof is in `MUSIC_CREDITS.txt`. System check: music OK.
- `scripts/set-cloudflare-token.ps1`: hidden prompt, verifies with Cloudflare, writes `.env`.

### V2: premium look + near-zero interaction (2026-10-19)
- Shot director with visual bible: a distinct, story-matched prompt per image and consistent recurring characters.
- Documentary overlays in Remotion: location/date lower thirds, quote cards, year markers (narration-verified).
- Revise tab: mark a moment, note picture/narration/music/title changes, apply; targeted re-run with caches.
- Quick start (links, topic or nothing), channel brief, AI topic ideas; autopilot fills its own backlog.
- Script prompt 0.3.0: cold open, open loops per chapter, re-hooks every 60–90 s, spoken places/years.
- Tests: 48 passing (new: director overlays E2E + unit, revisions E2E, quick start E2E).

### Real media + talking host (2026-10-20)
- Real photos (Wikimedia Commons) and stock footage (Pexels, optional key) mixed with illustrations, license-filtered,
  relevance-checked, credited on screen and in the description. Live probe: real 1959 Dyatlov tent photo (PD),
  Flannan Isles lighthouse (CC BY-SA), Mary Celeste 1861 painting (PD); a same-name island was correctly rejected.
- Talking logo host with loudness lip-sync at the opening, questions and outro.

### BiPath style, transitions, clips (2026-10-20)
- All text in the BiPath look (Bungee block letters, slate extrusion, evil-eye blues, snow on cards).
- Transitions with synthesized swish/impact sounds timed to the cut (whip, zoom, flash, crossfade).
- Footage from Pixabay (key) and Wikimedia Commons (keyless) since Pexels stopped issuing keys.
- Automatic fair-use trailer clips for film/series/anime stories, chosen by Claude from trailer contact sheets.

### Live progress + maps + more real media (2026-10-20)
- Run page progress card (percent, current step and its own progress, elapsed, time left, ready-at, all steps)
  and a progress column in the runs list; Quick start follows the inspiration analysis and opens the run.
- Animated globe maps (Wikidata + Natural Earth) for the story's main place; NASA and Pixabay photos.

### Human narration, film footage without repeats, V3 edit (2026-11-05 to 2026-11-14)
- Narration talks instead of reading: NVIDIA Magpie "Jason" through media-svc's delivery engine (`/speak`), Kokoro
  blend fallback, no breaths by default; scripts written for the ear (`SpokenCheck`), ending on one ask (ADR-028).
- Dashboard on antd 5 with a dark studio theme and a light toggle; a Shots tab shows every shot of the final video.
- Footage: moments index, ranked picks, at most 2 uses per moment, montages for long shots, light grade, footage
  share 100% by default, AI pictures only when nothing else fits (ADR-030). Run 133 (Fight Club, 10 min), ASSETS
  redone: footage 419 s → 505 s of 600, AI pictures 68 s → 3 s, no moment above 2 uses.
- Text cards over the film, one set of motion curves, review pages and `video.flat_shots` in QA (ADR-031).
- V3 (ADR-032): cuts on the music's beat (29 of 61 tracks have a usable grid); the main inspiration video's shot
  choices, matched exactly when the owner's film copy is in `library/films`, described by Claude otherwise.
- Tests: 150 passing.

### V4: a story from one main video, intro and outro, Growth (2026-11-15)
- The first link is the main video; a story spine from its timed transcript and "most replayed" curve; scenes, plants
  and payoffs; story scores in the critique; one ask at the end; intro and outro voiced again (ADR-033).
- Run 165 re-run from assembly: intro at 0:33, outro added, 8.3 minutes, QA passed, packaged with Growth. Script A/B
  on its inputs: 1,335 → 1,687 words, a cold open inside a moment, 6 planted clues paid off.
- Run 166 (first full v4 video): 10.4 minutes, 4% AI pictures; blocked on true peak, fixed in V5.

### V5: animated explainers, sound packs, Openverse, growth rules (2026-11-20)
- The motion kit (8 templates) placed by Claude: on run 166 a versus, two chains and the evidence board on the
  twist's payoff (`examples\v5\`). Sound packs behind a licence approval, Openverse photos, youtube-agent-skill rules
  in packaging and the Growth tab, the true-peak guard (ADR-034).
- Run 166 re-run from assembly: -1.36 dBTP at -14.33 LUFS, QA passed, packaged with 3 Shorts.
- Run 198 (first full V5 video), completed: 10.4 minutes, 4 animations (versus, quote, chain, evidence board), 0.7%
  AI pictures, -14.49 LUFS / -3.09 dBTP, QA passed, packaged with 3 Shorts and the Growth report (best title 13/15).
  On the way it showed the keep-awake had never worked (Modern Standby stalls), a dark quote frame read as black,
  a working render killed on battery by the stall watchdog, and off-intent target searches; all fixed (ADR-034).
- Tests: 186 passing.

## Next
- Owner: download Earshot SFX into `storyforge-data\library\sfx-packs\earshot\`, then have its licence checked and
  approved; send the ReelSFX link.
- Owner: put your own copy of the film in `storyforge-data\library\films\` for the Fight Club videos (exact main-video
  matching and the whole film as footage).
- Owner steps in `docs/OWNER_SETUP.md` (roll the Cloudflare token and the NVIDIA key, YouTube client, Telegram).
- First real YouTube upload test once the Google client exists.
- M6: analytics pulls + retention-based learning.

## Blocked / needs owner
- NVIDIA API key in `.env`: used for the Magpie narration voice (images use Cloudflare, ADR-015).
- See docs/OWNER_SETUP.md. Docker Desktop is optional (the `h2` profile works without it).
