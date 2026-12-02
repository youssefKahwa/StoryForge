# Decisions (ADRs)

Short records: decision, options, why, date. Newest last.

---

## ADR-001 Zero-cost provider stack (2026-10-17)
**Decision.** Every provider must be free to run. Paid providers stay possible behind the same interfaces, but the
budget cap defaults to **$0** (`storyforge.budget.max-usd-per-video: 0`), so any paid call blocks the run.

| Concern | Free choice | Fallback / notes |
|---|---|---|
| AI brain | Claude Code CLI on the owner's existing **Pro** login (no extra cost) | NVIDIA hosted API (free developer tier) |
| Research sources | Free public APIs fetched by Java (Wikipedia/MediaWiki, Wikidata, Internet Archive, Library of Congress, Chronicling America) | LLM extracts claims; LLM web search only as a fallback |
| TTS | Kokoro-82M (Apache-2.0), local on CPU via media-svc | Piper (local) |
| Alignment | faster-whisper / WhisperX on CPU (int8) | — |
| Images | NVIDIA hosted FLUX.1-schnell (model page says commercial use OK) | Cloudflare Workers AI free daily allocation; Java2D placeholders |
| Motion video | None in v1: stills with camera motion + Remotion graphics | M7 |
| Music/SFX | Local library: YouTube Audio Library, Pixabay, Freesound CC0, Incompetech CC-BY, each with a license JSON | — |
| Render | FFmpeg slideshow now, Remotion (free for individuals) in M3 | — |
| DB | PostgreSQL 16 in Docker Desktop | H2 file DB (`h2` profile) when Docker is off |
| Discovery / publish | YouTube Data API free quota (10k units/day), Wikipedia Pageviews, Wikidata SPARQL | — |
| Notifications | Telegram bot | email |
| Remote veto | Tailscale free plan | — |

**Excluded:** FLUX.1-dev (non-commercial license on its model page), ElevenLabs/Google TTS (paid beyond tiny free tiers).

## ADR-002 LLM routing: Claude Code for writing, NVIDIA for bulk (2026-10-17)
**Options.** (a) Claude Code for everything, (b) NVIDIA for everything, (c) route per stage with fallback.
**Decision.** (c). `LlmRouter` reads a route per stage from `storyforge.llm.routes`, tries providers in order, and falls
back on error. Defaults: `script` and `rewrite` go to Claude Code first (quality matters most, about 2 calls per week).
`select`, `research` extraction, `outline`, `critique` and `package` go to NVIDIA first. A different model family as
critic also gives a genuinely fresh read.
**Token rules (Pro has usage limits):**
- Content-addressed **LLM cache**: SHA-256 of (route, stage, prompt version, tier, system, user, cache salt). Re-runs
  with unchanged inputs cost zero tokens. "Fresh" re-run bumps the run's `cache_salt`.
- Prompts send compact JSON digests, never whole dossiers. Shot timing is done in Java (ADR-006), not by the LLM.
- Claude Code headless flags (verified with `claude --help`, v2.1.287, 2026-10-17): `-p --output-format json
  --model <alias> --tools "" --system-prompt <stage prompt> --json-schema <schema> --strict-mcp-config
  --disable-slash-commands --no-session-persistence --permission-mode dontAsk`. Replacing the default system prompt
  and skipping MCP, skills and CLAUDE.md keeps each call small. `--bare` cannot be used: it requires an API key and
  ignores the Pro OAuth login.
- Unattended auth: logged in via claude.ai (Pro). `claude setup-token` provides a long-lived token if the orchestrator
  ever runs in a container. To verify in M1.
**Sources.** `claude --help` output (v2.1.287, 2026-10-17).
NVIDIA endpoints: `https://integrate.api.nvidia.com/v1/chat/completions` (OpenAI-compatible, `Authorization: Bearer
nvapi-…`). Image: `https://ai.api.nvidia.com/v1/genai/black-forest-labs/flux.1-schnell`
(https://build.nvidia.com/black-forest-labs/flux_1-schnell, read 2026-10-17; governed by the NVIDIA API Trial ToS).
Free-tier limits (about 40 requests/min) come only from secondary sources. Re-verify on build.nvidia.com in M1.

## ADR-003 Spring Boot 4.1.1 instead of 3.x (2026-10-17)
Spring Initializr no longer offers 3.x. Boot 4.1.1 still supports JDK 17 (installed). Consequences: Jackson 3
(`tools.jackson.*`), Hibernate 7, modular starters (`spring-boot-starter-webmvc`, `-flyway`). Jackson 3 defaults
`FAIL_ON_NULL_FOR_PRIMITIVES=true`, which breaks on sloppy LLM JSON, so it is disabled in `application.yml`.

## ADR-004 Dashboard: Gatsby 5 + React 18 + antd 4 + Redux Saga (2026-10-17)
The owner asked for Gatsby. Gatsby 5.16 allows React 18/19. antd 4 relies on `ReactDOM.render` for static
message/modal APIs, so React is **pinned to 18.3.1**. Run detail uses `/run?id=` (static page + client fetch), so no
client-only route plugin is needed. react-intl is pinned to 7.1.14 for React 18 compatibility.

## ADR-005 Run state vs run status (2026-10-17)
The spec's state machine has `FAILED`/`BLOCKED` as states. They are modelled as **`run.status`** (QUEUED, RUNNING,
COMPLETED, FAILED, BLOCKED, CANCELLED) next to **`run.state`** (last milestone reached). Resume then simply continues
at `Stage.after(state)`. The job queue is the `run` table itself, polled by a single worker thread. That is enough
for one video per week, with no broker.

## ADR-006 Deterministic shot planner in Java (2026-10-17)
The spec has Claude create the shot list. Instead, the LLM writes the visual intent per scene (`@visual`, `@onscreen`)
inside the script, and `ShotPlanner` does the timing: 3–6 s shots, cuts on phrase boundaries, at most 3 of a type in a
row, and a pattern interrupt every ≤ 60 s. This is cheaper (zero tokens), testable and exact. The LLM can still refine
prompts in M3 if needed.

## ADR-007 Orchestrator runs on the host in v1 (2026-10-17)
It shells out to the owner's logged-in `claude` CLI and to the host FFmpeg. Compose runs Postgres now; media-svc and
render-svc join in M2/M3. Containerising the orchestrator later needs `claude setup-token`.

## ADR-008 Run data outside OneDrive (2026-10-17)
`storyforge.data-dir` defaults to `${user.home}/storyforge-data` (not synced). Gigabytes of intermediate media must
not sync. Postgres data lives in a Docker named volume.

## ADR-009 Machine constraints (2026-10-17)
Windows 11, 16 GB RAM, **no NVIDIA GPU**, about 42 GB free disk. Local image generation is impossible, so images are
hosted (ADR-001). TTS and alignment run on CPU (Kokoro and whisper int8 are fine on CPU for one video per week).
A retention policy for heavy intermediates matters early because of the disk.

## ADR-010 Default publish slot (2026-10-17)
Saturday 14:00 America/New_York (English-speaking audience). Upload happens at the end of the pipeline; publish time
is the first slot after the 24 h veto window. The Learn stage will replace this with the learned best slot (M6).

## ADR-011 NVIDIA free key: what actually works (verified 2026-10-17)
Key created (expires 2027-10-17), stored only in `.env` (git-ignored). `GET /v1/models` lists 81 models, but **being
listed is not the same as being callable**:
- `nvidia/nemotron-3-super-120b-a12b`: works, ~2 s for a small JSON reply. It is a reasoning model (84 of 120
  completion tokens were reasoning), so `max_tokens` needs generous headroom or the JSON gets truncated.
- `moonshotai/kimi-k2.6`: 404 "Function not found for account" (not enabled for this key).
- `deepseek-ai/deepseek-v4.1-flash`: no response within 90 s.
- `flux.1-schnell` image endpoint: no response within 280 s (two tries). **Not usable for now.** The M3 image provider
  needs another free source (candidates: Cloudflare Workers AI free tier, Pollinations). Re-test before M3.
**Consequence for M1:** `NvidiaLlmProvider` takes an ordered model list per tier, with a short connect timeout, and
skips models that return 404 or time out. Tier `fast` = nemotron-3-super first.

## ADR-012 Claude Code is the only AI provider (2026-10-17, owner request)
Supersedes the routing split in ADR-002. Every LLM stage routes to `claude-code` (`default-route: [claude-code]`,
and the `local` profile pins `llm.only: claude-code`). NVIDIA stays out of the route; the key in `.env` is unused.
- Models by prompt tier: `fast` = haiku (select, outline, critique, package), `high` = sonnet (research, script,
  rewrite).
- Least privilege: `--tools ""` for every stage except research, which gets `--tools WebSearch,WebFetch
  --allowedTools WebSearch,WebFetch`. Always `--safe-mode --strict-mcp-config --disable-slash-commands
  --no-session-persistence --permission-mode dontAsk`, with the system prompt passed as a file (no Windows quoting
  issues) and the user prompt on stdin (no command-line length limit).
- Measured 2026-10-17 (v2.1.287, Pro login): a minimal haiku call costs ~600 input tokens and ~1.7 s. On a
  subscription the cost is recorded as $0; the notional API price is ignored by the cost guard.

## ADR-013 Local voice: Kokoro (kokoro-onnx) + faster-whisper in media-svc (2026-10-18)
- `media-svc/` (FastAPI, Python 3.12) runs natively on 127.0.0.1:8090. Its venv lives in
  `%USERPROFILE%\.storyforge\media-venv` and its models in `%USERPROFILE%\storyforge-data\models`, both outside OneDrive.
  Start it with `scripts/media-svc.ps1` (`-Install` the first time).
- TTS: `kokoro-onnx` (MIT) with the Kokoro-82M v1.0 model (Apache-2.0), CPU, 24 kHz mono.
  Docs: https://github.com/thewh1teagle/kokoro-onnx (examples/save.py), voices graded at
  https://huggingface.co/hexgrad/Kokoro-82M/blob/main/VOICES.md (read 2026-10-18). Default voice `af_heart` (grade A);
  `am_michael` is the best-graded male option (C+). Measured: ~133 wpm at speed 1.0, ~1.5-2x real time on this CPU,
  so `local` sets `video.words-per-minute: 135`.
- Alignment: `faster-whisper` 1.2.1 `base.en`, int8 on CPU (https://github.com/SYSTRAN/faster-whisper, 2026-10-18).
  Audio is decoded with soundfile and resampled to 16 kHz in numpy, because the current PyAV rejects faster-whisper's
  `metadata_errors` argument. Script words are matched to heard words with difflib, so captions keep the script's
  spelling and the timing comes from Whisper. The word error rate per scene drives the mispronunciation check: above
  `narration.max-wer` (0.15), the scene is re-synthesized at 0.92x speed and the better take is kept. Measured WER
  0.04-0.08 on a test sentence (proper nouns are the usual misses).

## ADR-014 Inspiration videos: read transcripts, firewall the wording (2026-10-18, owner request)
The owner gives 1-3 YouTube links (often Darija/Arabic). Titles alone miss the details, so the app reads transcripts.
- `media-svc /transcript` uses yt-dlp (2026.08.19) metadata + caption tracks only (no video download). It prefers
  manual captions in the video's language, then YouTube's original-language ASR (`<lang>-orig`). Without captions it
  downloads the audio only, transcribes it with multilingual faster-whisper `small`, and deletes the audio. Pasting a
  transcript is always possible. YouTube's ToS restrict automated access; this is personal research use and the owner
  was told.
- Firewall: the `inspire` prompt turns transcripts into English ideas + leads (own words). Discover keeps only the
  ideas file in the run; research must confirm leads in independent sources and never cite the video; the script
  writer never sees transcripts. QA `legal.originality` (critical) compares the script with the transcripts: the
  longest shared word run must be < 12 words and the share of shared 6-word phrases must be ≤ 5%.

## ADR-015 Images: Cloudflare Workers AI FLUX.1-schnell (2026-10-18)
- Pollinations (tested): anonymous output has a watermark, the API now needs a key, and credits and image license are
  not documented (https://raw.githubusercontent.com/pollinations/pollinations/refs/heads/main/APIDOCS.md, 2026-10-18).
  Rejected.
- Cloudflare: `POST https://api.cloudflare.com/client/v4/accounts/{account}/ai/run/@cf/black-forest-labs/flux-1-schnell`,
  `{prompt, steps<=8, seed}` → base64 `image` (https://developers.cloudflare.com/workers-ai/models/flux-1-schnell/).
  Free 10,000 neurons/day; schnell = 4.80 per 512² tile + 9.60 per step, about 58 neurons per 1024² image at 4 steps,
  so about 170 images/day (https://developers.cloudflare.com/workers-ai/platform/pricing/, 2026-10-18).
  FLUX.1-schnell is Apache-2.0. Needs a free Cloudflare account ID + API token (owner input).
- Verified 2026-10-18 with the owner's token: 1024×1024 JPEG in ~1.4 s, no watermark. The model **rejects a `seed`
  field** (error 5006), despite the docs example, so consistency relies on the Style Bible prompt plus a content-hash
  image cache (`storyforge-data/cache/images`); re-runs cost no quota. Images are cover-cropped to 1920×1080 PNG on
  save, because FFmpeg's concat input cannot mix codecs or frame sizes. A failed image falls back to a placeholder card
  and QA raises the `content.real_images` warning.

## ADR-016 Remotion editing (render-svc) (2026-10-18)
- Remotion 4.0.536. License (LICENSE.md, read 2026-10-18): free for "an individual", including use "commercially
  for the purpose of creating videos and images". Docs: https://www.remotion.dev/docs/ssr-node and /docs/bundle.
- Source lives in `render-svc/`; it is installed and run from `%USERPROFILE%\.storyforge\render-svc` (outside
  OneDrive, 277 MB of node_modules). `RemotionRenderer` syncs changed sources before each render, then runs
  `node render.mjs <edl> <runDir> <out>`. render.mjs serves the run folder on a private 127.0.0.1 port (Range
  support for audio) instead of copying gigabytes into Remotion's public dir.
- LongForm composition: Ken Burns motion on every still, 10-frame crossfades, kinetic key phrases (Cinzel) over a
  blurred previous image, chapter cards from chapter 2 on (the opening title covers chapter 1), vignette plus a
  shifting pre-generated grain tile, 0.4 s fade-out (below the 0.5 s black-frame QA threshold), optional burned
  captions (off; YouTube gets captions.srt).
- Speed on the i7-1255U: 97 s of video renders in 401 s at concurrency 8 (≈4× real time), so about 60 minutes for a
  15-minute video. The per-frame SVG turbulence grain was the main cost (587 s before).

## ADR-017 Sound design and thumbnails (2026-10-18)
- SFX are synthesized by media-svc `/sfx` (numpy: whoosh, low_hit, riser, wind, tick, paper), so we own them and there
  is no third-party license. They are cached in `storyforge-data/library/sfx`. `@sfx` cues map to presets by keyword
  and are placed on the anchor word's Whisper time; every chapter change gets a whoosh; cues are at least 6 s apart.
- Music comes only from the owner's library `storyforge-data/library/music/<mood>/` (dread, tension, mystery, calm,
  hope, sad, epic). Free-text `@music` moods map to these folders. Consecutive scenes with the same mood form one
  segment (merged if under 20 s), with 1.5 s fades and the bed at −20…−14 dB by intensity. The music is ducked under
  the voice with FFmpeg `sidechaincompress`, and the final mix runs through the gain + limiter loudness loop.
  Default license: YouTube Audio Library "attribution not required". `licenses.json` overrides it per file, and CC-BY
  credits are added to the description automatically. An empty library mixes voice + SFX only.
- Thumbnails: Claude proposes 3 concepts (≤ 4 words + scene), Cloudflare paints each background (1280×720), and the
  Remotion `Thumbnail` still (Anton font, accent last word, dark gradient) renders them. #1 is the thumbnail and #2-#3
  are kept as alternates.

## ADR-018 Sharper images, gentler motion, better encode (2026-10-18)
- Cloudflare FLUX.1-schnell only returns 1024×1024: `width`/`height` are rejected (error 5006, verified).
  `ImageFinisher` crops 16:9 → AI-upscales 2× with Real-ESRGAN ncnn-vulkan (`realesr-animevideov3`, v0.2.5.0
  release, BSD-3; runs on the Iris Xe iGPU, ~2.6 s per image) → Lanczos to 1920×1080. If the upscaler is missing or
  fails, it falls back to Lanczos + unsharp. Finished images are cached. The x4plus model was rejected: 125 s/image.
- Prompts ask for a "wide cinematic composition, main subject in the center" so the 16:9 crop keeps the subject.
- Ken Burns zoom reduced to ~1.08–1.09 (less visible softness); Remotion crf 20 → 18.

## ADR-019 Narration timing: cache, time-stretch, calibration, keep-awake (2026-10-18)
Found by the first 12-minute run (#65): Kokoro read 596 s for a 720 s target, and the old fix re-synthesized every
scene at 0.88× (30+ min), still missing QA's ±10%.
- Every Kokoro clip is cached by (voice, speed, lang, segments); re-runs never re-synthesize.
- Length fit = pitch-preserving FFmpeg `atempo` on each clip (0.85–1.15×) + word timings scaled by 1/tempo:
  seconds instead of half an hour.
- `VoiceCalibration` learns each voice's real pace (EMA of measured words per minute, stored in
  `storyforge-data/calibration/voices.json`), and the critique/trim length check uses it, so scripts get sized right.
- `KeepAwake`: while a run is active, a PowerShell helper calls `SetThreadExecutionState(ES_CONTINUOUS |
  ES_SYSTEM_REQUIRED)`. Run #65 lost 4 hours to sleep and ran ~10× slower on battery.

## ADR-020 Publish Kit and Shorts (2026-10-18, owner request)
- The owner posts manually; every run ends with a kit in `storyforge-data/exports/<date>-<slug>/`: video.mp4,
  thumbnail_1..3.png, captions.srt, description.txt, tags.txt, publish_kit.md, short_N.mp4 (hard links when
  possible). `kit.json` drives the dashboard "Publish kit" tab, with copy buttons.
- YouTube limits enforced in code: tags ≤ 500 chars (deduplicated, no commas or angle brackets); chapters only if ≥ 3,
  first at 0:00, each ≥ 10 s; description ≤ 5000 chars; three hashtags at the end of the description.
- The kit includes a Studio checklist: not made for kids, altered-content answer derived from the QA disclosure flag,
  Education category, captions upload, end screen, pinned comment, community post one day later, Shorts schedule.
- Shorts: up to 3 moments from strong beats (cold open, midpoint twist, climax…), at most 52.5 s + a 2.5 s end card
  ("Full story on the channel"), rendered by the Remotion `Short` composition (1080×1920, hook title, 3-word kinetic
  captions with the active word highlighted). The audio is a slice of the final mix (`trimBefore`).

## ADR-021 Preferences in the DB, one-process start, storage cleanup (2026-10-18, owner request)
- Context: weekly use by one person; changing YAML for everyday choices and juggling three windows is friction.
- Decision: user-facing defaults live in `app_setting` key `preferences` (JSON) and override `application.yml`
  defaults at the point of use (run creation, Package, Assemble, ImageFinisher, AudioMix, Schedule). YAML stays the
  source of the factory defaults (`POST /api/preferences/reset`). Spring serves the built dashboard from
  `../dashboard/public` (custom `PathResourceResolver`: file, then `<path>/index.html`, then `404.html`); the
  dashboard uses same-origin API calls when served on :8080 and `GATSBY_API_URL` in `gatsby develop`.
  Cleanup deletes only media files (wav/mp3/png/jpg/webp/mp4…) of COMPLETED runs older than N days; failed and
  cancelled runs keep everything so they stay resumable; exports are separate hard links and survive.
- Consequences: `dashboard-url` defaults to http://localhost:8080 (`dev.ps1` sets :8000). Rebuild the dashboard
  after dashboard changes (`start.ps1` does it automatically when sources are newer than the build).

## ADR-022 V2: directed shots, overlays, owner revisions, zero-input start (2026-10-19, owner request)
- Context: images within a scene all used the scene's single @visual line (near-duplicates in a row), recurring
  people changed look, there were no documentary graphics, and the only correction tool was "re-run a stage".
- Decision:
  - Shot director (VISUAL_PLAN): one Haiku call writes a visual bible (era, light, fixed looks of recurring people and
    places); chunked Haiku calls (40 shots) write one prompt per image from the words spoken during it. Any failure
    falls back to the rule-based prompts. `prompt_memory.json` (run root) keys prompts by scene, shot index and scene
    text, so a narration revision in one scene does not re-prompt (and re-generate) the others.
  - Overlays (location/date lower third, quotation card, year marker) are proposed by the director but kept only
    when the narration says them verbatim (place, quote, numbers), at most one per 40 s, 20 s apart.
  - Revisions: table `revision`; notes are turned into inputs, never patched into outputs: scene rewrite
    (Sonnet, claims-only) into critique/scenes.json with a history copy; image notes into `overrides.json` (new
    prompt via Haiku + new seed); music mood/none/volume into overrides; package notes into the package prompt.
    Then `rerunFrom(earliest stage)`. Refused while the video is live on YouTube (veto first).
  - Quick start: links → inspiration with `auto_start`; an `InspirationFinished` event starts the run with the
    strongest angle. Nothing given → next backlog topic; empty backlog → `topics` prompt fills it from the channel
    brief (Preferences). Autopilot uses the same path.
- Consequences: about 4–6 more Haiku calls per video (subscription, $0). Shot ids are positional, so overrides use
  `sceneId#n` keys. Mock LLM answers per prompt (`mock/llm/prompt-<name>.json|md`) with `{{var}}` filling.

## ADR-023 On-demand use, not an always-on server (2026-10-20, owner clarification)
- Context: the owner starts StoryForge only when making a video (1–3 per week) and closes it afterwards.
- Decision: everything must work from "start → input → wait → review → close". Interrupted runs re-queue on startup
  (`RunWorker.recover`) and continue from the stage they were in; YouTube's own `publishAt` handles scheduled
  publishing while the app is closed; `start.ps1` reuses an already-open instance. The cron autopilot stays in the
  code but off by default and out of the owner guide (it needs the app running all week). Quick start with no
  input replaces it: one click picks the next topic (AI ideas when the backlog is empty).

## ADR-024 Real photos and footage, talking logo host, no film clips by default (2026-10-20, owner request)
- Context: all-AI stills looked fake; the owner wanted real material "from the story itself" and suggested short
  film/anime clips "under 3 seconds". Research (2026-10-20): YouTube lists "a few seconds is fine" as a copyright
  myth (support.google.com/youtube/answer/2797449); Content ID can claim any length, music fastest; fair use is a
  defense, not a permission. YouTube's July 2025 YPP update demonetizes "mass-produced, repetitive" content.
- Decision:
  - Real media, licensed: Wikimedia Commons photos (public domain, CC0, CC BY, CC BY-SA; no NC/ND/GFDL-only, no
    "Restrictions") and Pexels video (Pexels license, `PEXELS_API_KEY`). The director marks shots "photo"/"footage"
    with an unambiguous query; the finder needs >= 75% of the query words in the file's title/description; one
    Haiku `verify_media` pass rejects off-topic picks (same-name places). Max half the pictures real. Credits on
    screen (corner caption) and in the description ("Photos and footage", compact form if over 5,000 chars).
    Photos render as prints over a blurred copy; footage is cut to the shot length, muted, graded.
  - Film/anime clips stay out of the automatic pipeline (`legal.no_film_material` remains CRITICAL).
  - Talking logo host from `assets/channel/DownRightTalkingMouth.mp4`: circle-cropped frames cached once; mouth
    frame per video frame chosen from narration loudness (openness measured from dark/red mouth pixels); pops in at
    the opening, rhetorical questions (>= 45 s apart) and the outro, <= 20% of runtime. Preference `hostMascot`.
- Consequences: more authentic, less "AI slop" risk; Commons photos are often small (600-1600 px), hence the print
  style. Without a Pexels key only photos are real. One extra Haiku call per video.

## ADR-025 BiPath brand, sound-designed transitions, Pixabay, automatic fair-use trailer clips (2026-10-20)
- Brand: all on-screen text uses Bungee (closest Google font to the BiPath logo lettering) with a slate (#304860)
  3D extrusion, white (#f0f0f0), evil-eye blues (#100080, #70c0e0) and snow on chapter/end cards
  (`render-svc/src/brand.jsx`). Thumbnails, Shorts, captions and the host bubble follow it.
- Transitions: `TransitionPlanner` (deterministic, shared by AUDIO_MIX and ASSEMBLE) gives chapters a whip or
  zoom with a synthesized swish (`whip`, `zoom_in`), tense scene changes a flash with `flash_hit`, kinetic text a
  soft zoom (`swoosh_soft`), and a whip about every 20 s; the rest crossfade. Sounds peak on the cut (lead time).
- Footage: Pexels stopped issuing keys; Pixabay (`PIXABAY_API_KEY`, Content License, search cached 24 h) and
  keyless Wikimedia Commons video are added. Order: Pexels, Pixabay, Commons.
- Fair-use clips (owner's choice, automated): only when `clip_work` says the story is about a screen work. The
  official trailer is found with yt-dlp and downloaded picture-only; scene cuts become numbered contact sheets that
  Claude reads (Read tool, ASSETS stage) to pair trailer shots with narration moments (`clip_match`). Hard limits
  in code: <= 15% of runtime, <= 4.5 s of source per clip (slowed to >= 0.75x to fill the shot), >= 15 s apart, no
  text/logo tiles, muted, framed as a screen with credit, QA warning listing them, credits in the description.
  Not done on purpose: mirroring, pitch/noise tricks or other Content ID circumvention (against YouTube policy).
  Downloading trailers with yt-dlp is outside YouTube's download options; the owner accepted this trade-off.
- Rendering robustness (same day): per-frame timeout 120 s; tabs = min(configured, free RAM / 0.9 GB), 2 on battery
  (`PowerStatus`), automatic retry with 2 tabs when Chrome runs out of memory; clips use one video layer.

## ADR-026 Live progress, globe maps, NASA and Pixabay photos (2026-10-20)
- Progress: `GET /api/runs/{id}/progress` gives overall percent, the current step in plain words, progress inside
  the step read from its files (scene clips, shot files, Remotion "progress N%", Shorts), elapsed, remaining and
  expected finish. Estimates are medians of this PC's own completed non-mock runs (cache hits excluded), scaled by
  video length for media stages, x3 on battery; defaults until there is history. Shown on the run page (card with
  steps) and in the runs list; the browser tab title shows the percent. Quick start with links waits on the
  inspiration and opens the run when it starts.
- Maps: the director can mark one shot (max 2 per video, >= 60 s apart, place must be said) as "map"; Wikidata
  (keyless, CC0) gives coordinates (search + P625, cached); Remotion draws an orthographic globe (d3-geo 3.1.1,
  topojson-client 3.1.0, world-atlas 2.0.2 = Natural Earth 1:50m, public domain) that turns, zooms and pins it.
- Photos: Commons, then NASA Image Library (public domain, third-party/copyright items skipped), then Pixabay
  photos (`PIXABAY_API_KEY`). Library of Congress was tried but its API is behind a bot challenge (403).
- Dashboard API base: same origin unless served by Gatsby dev/serve (8000/9000).


## ADR-027 Human script, 8+ minutes, no empty screens, YouTube-style edit (2026-10-20)
- Script: the inspiration analysis (`inspire` v0.2) now extracts a `blueprint` (the creators' running order and every
  point, take, joke and question per part) and their `voice`. The outline follows the blueprint; the script
  (`script` v0.4) is written as a person talking to one viewer (contractions, opinions as opinions, present-tense
  storytelling, no essay words) with the channel brief and voice; the critic scores `human_voice` and no longer
  treats opinions as critical. Close adaptation, not translation: same order, points and energy, our own English
  sentences. The owner offered to copy the scripts; declined because a translated script is still the creator's
  work and YouTube's reused/inauthentic-content review is exactly what monetization depends on.
- Channel brief default is now a passionate, conversational storyteller; the old documentary default is upgraded
  automatically when it was never edited.
- Length: long-form runs are at least 8 minutes (mid-roll ads); default 10 (fits the daily free picture quota and
  renders in about 90 min); inspire suggests 8-12.
- Free picture quota: when a video needs more new pictures than today's quota has left (3 kept for thumbnails), or
  Cloudflare answers 429 mid-way, the ASSETS stage waits until 00:02 UTC (progress page shows when) instead of
  filling shots. Leftover gaps reuse the nearest picture (the renderer reframes it); the empty backdrop only remains
  for a run with no picture at all, and QA `content.empty_shots` fails the run if one appears.
- Edit: film analysis art direction is cinematic film stills (anonymous figures, realistic = disclosure on). Photos,
  footage and trailer clips are full screen (no print frames, no "from the trailer" box). Hard cuts by default;
  `TransitionPlanner` adds film burn / zoom-through at chapters, impact (shake + boom) or dip to black (sub drop) on
  a reveal pause inside a scene, glitch / flash on tense scene changes, a whip or whoosh every ~14 s, crossfades only
  into reflective scenes, and punch-ins (same picture, tighter crop, quiet shutter click) in shots over 3.2 s, so the
  picture changes every 2-3 s without more AI pictures. Shorts carry the same cuts so their borrowed sound matches.
  New synthesized SFX: shutter, glitch, boom, sub_drop, film_burn, whoosh.
- Fair-use clips: share is a setting (`clipSharePercent`, default 20%, max 25%), >= 8 s apart, up to 4 trailers.
  Superseded by ADR-030.

## ADR-028 Human narration: NVIDIA Magpie through a delivery engine (2026-11-05, owner request)
- The narrator read instead of talking. The `local` profile now uses `tts: delivery` with `magpie:Jason` (NVIDIA free
  API, `NVIDIA_API_KEY`, handed to media-svc by `MediaSvcLauncher`). The NVIDIA key is used for this voice only; text
  stays on Claude Code (ADR-012).
- media-svc `/speak` (`delivery.py`): one thought (at most 26 words) per take, up to 3 takes judged by Whisper and
  voiced time per word, cuts on silences, pauses by meaning, moods mapped to Magpie's emotions. Magpie ignores SSML
  rate, pitch and breaks, so the engine does the pacing itself. `NarrateStage` adds room tone and a light mic chain.
- Without the key the whole run uses the Kokoro blend `am_michael:60+am_fenrir:40` (never mixed with Magpie).
- Breaths are off by default (`narration.breaths: false`, owner choice).
- Scripts are written for the ear: `SpokenCheck` flags essay rhythm, written-only asides and punctuation, robot
  fragments, digits; its major flags fail the critique round, so the existing rewrite pass fixes them.

## ADR-029 Dashboard on Ant Design 5 (2026-11-05, owner request)
Dark studio theme with a light toggle (`src/theme/`), antd 5 with `extractStyle` in `gatsby-ssr.js`. Supersedes the
antd 4 choice of ADR-004.

## ADR-030 Footage: moments, at most two uses, AI pictures last (2026-11-14, owner request)
- The same moment sits in several trailers and scene uploads, so "each catalogue entry once" still repeated footage.
  `FootageIndex` groups every cut into moments (same footage, small-frame correlation both ways >= 0.93) and set-ups
  (>= 0.8), finds cuts the scene detector missed, keeps each moment's best copy; cached as `moments.json` per work.
- `clip_describe` 0.2 describes one copy per moment (`catalog2.json`); `clip_match` gives up to 3 ranked picks;
  `FootagePlanner` takes the best pick that respects `storyforge.clips.max-uses` (2, a second use >= 90 s from any
  other, on a later part), prefers clean and varied footage, and builds long shots (up to 14 s) as a montage of up to
  5 moments. Shots still empty continue the previous scene, then get one more matching pass, then real media, then AI.
- Footage share defaults to 100% (max 100). A library with too little different footage searches YouTube wider once.
- Clips get a light grade (denoise, lift for dark moments, contrast, colour, sharpness).
- `assets/footage_report.json`; QA warnings `assets.repeats` and `assets.ai_share` (over 15% on a screen work).

## ADR-031 Ideas from open-source Claude skills, ported not installed (2026-11-14, owner request)
The owner proposed nine skill packs and repos. They are instructions for an interactive session; StoryForge runs on
its own, so only their rules were ported: text cards over the shot before them (footage included), one set of motion
curves (`render-svc/src/motion.js`: eased entrances, exits in about half the time), review pages of every shot
(`qa/review_*.jpg`, the dashboard's Shots tab, QA warning `video.flat_shots`), and a script that ends on one ask
(`script` 0.9, checked by `SpokenCheck`).

## ADR-032 V3: cuts on the beat, and the main video's shot choices (2026-11-14, owner request)
- `MusicPlanner` computes the music plan AUDIO_MIX will play (it is deterministic), so the visual plan and the footage
  can be cut to it. `BeatGrid` finds a track's beats (spectral flux, grid search 70-180 BPM leaning to 120, cached in
  `library/music-beats/`); only tracks with confidence >= 2.0 get a grid (29 of the 61 library tracks; ambient beds
  none). Cuts between shots of one scene move onto a beat within 0.25 s; cuts inside a montage within 0.4 s.
- The main inspiration video: media-svc `/transcript` keeps timed segments, `/video` fetches its picture at 480p for
  analysis only (deleted after). `CreatorShots` matches its cuts against the library frame by frame (normal and
  mirrored, fine score >= 0.9) and has Claude describe it once (`creator_describe`, cached in
  `inspirations/videos/`). `clip_match` 0.6 sees what it showed every ~10 s and takes those moments first when they
  fit. Calibration on run 133's main video: it shows mostly full-film scenes, so exact matching needs the owner's
  copy of the film in `library/films`; when the library holds under half of its footage, YouTube is searched wider.

## ADR-033 V4: the script tells one main video's story (2026-11-15, owner request)
- Run 165's script read like a list: "keep about 80% of the main video" squeezed a 24-minute video into 9 minutes of
  points. The first link is now the main video (`InspirationService.mainUrl`); `inspire` 0.4 takes the blueprint,
  story and voice from it only and the other videos give `extras`; channel plugs are never points.
- Story spine (`outline` 1.1): the main video's timed transcript every 30 s with YouTube's "most replayed" stretches
  (media-svc `/transcript` returns `heatmap`; `MainVideoReader` refetches old transcripts once). Beats carry moment,
  question, turn ("But"/"So"), take and loop; `Outline.Spine` holds the arc, planted clues with their payoff and 3
  hooks from 21 named formulas. What does not fit the runtime is dropped.
- `script` 1.0, `rewrite` 0.6, `critique` 0.8: scenes not summary, the critic's `story_drive` and
  `scenes_not_summary` must reach 7 (`Critique.MIN_STORY`). `SpokenCheck.cleanEnding` keeps one ask in the last scene.
  The list-rhythm flag is advice only: on run 165 it could not tell scene-telling from a list.
- Length: the outline's word budget uses the narrator's measured speed (`VoiceCalibration`); QA fails a long video
  only under 8 minutes, missing the target is a warning.
- The channel intro and outro were silently skipped (a Magpie voice sent to Kokoro's `/tts`): `ChannelIdents` now
  voices them through `/speak`.
- Growth: `GrowthResearch` reads YouTube's search suggestions (no key) and media-svc `/search`; `package` gets the
  searched phrases and the competition; `package/growth.json` and the dashboard Growth tab.

## ADR-034 V5: Claude's animated explainers, sound packs, Openverse, growth rules (2026-11-20, owner request)
- Animations: Claude picks and fills a kit (owner's choice over Claude writing animation code: on-brand, no broken
  renders, one call). render-svc `components/motion/MotionGraphic.jsx`: versus, chain, list, stat, timeline, evidence,
  quote, merge, in the BiPath colors over the blurred footage. `direct_motion` 0.2 sees every shot after the hook
  (text cards preferred; a film shot only for the strongest moments) and the spine's twist and plants; 4-6 per 10
  minutes (owner's choice). `MotionDirector` validates, keeps them 90 s apart and under 8% of the runtime, lengthens a
  moment to at least 5 s (up to 9) inside its scene, and times each item on its cue word with the last one readable
  for 1.6 s. `ShotList.Shot.animation` / `Edl.EdlShot.animation`; `AudioMixStage` adds a swoosh and ticks.
- Sound packs: `SoundPacks` indexes `library/sfx-packs/<pack>/` only when its `pack.json` says `"approved": true`
  (written after reading the pack's licence) and serves transitions, hits and UI sounds before Freesound, never
  ambience. Earshot SFX (royalty-free, itch.io) needs a browser download; ReelSFX could not be found.
- Openverse photos (`RealMediaFinder.openverse`) after Commons and NASA: CC0, PDM and CC BY only (BY-SA would bind
  the video, NC forbids monetizing), 1000 px wide and landscape, 24 h cache, at most 150 searches a day (anonymous
  limit 200). Its audio is Freesound plus mostly non-commercial Jamendo music, so it is not used.
- youtube-agent-skill (Jakeschincariol, MIT), rules ported: 21 hook formulas, the opening confirms the title, the
  name in the first 40 characters, thumbnail text of at most 3 words, at most 2 capitalised words, 3 target searches in
  the title or the first 2 description lines, at most 15 tags, chapters as 3-5 word promises, competitors by views ÷
  their channel's median (media-svc `/channel`, 5 channels), one fix first, a posting week, Shorts of 20-55 s
  (`GrowthAdvisor`, `TitleScorer`). Not ported: dead-air editing (generated voice), comment replies and retention
  analysis (need a published channel).
- True peak: run 166 was blocked at +2.24 dBTP although the mix peaked at -2.7 dBFS: each AAC encode of a brickwalled
  mix overshoots. `ChannelIdents.encode` limits at 4x the sample rate (-2.5 dB ceiling) and
  `FfmpegService.truePeakGuard` re-encodes the finished file's audio when it is over -1.2 dBTP: -1.36 dBTP at -14.33
  LUFS.
- Keep-awake: run 198's render stalled three times overnight in Modern Standby (Kernel-Power 506/507). `KeepAwake`'s
  PowerShell loop had never worked: passed as a plain argument the quotes around "kernel32.dll" were lost, so the
  type never compiled (its output was discarded). It now runs as `-EncodedCommand`, with the flags in decimal
  (Windows PowerShell reads 0x80000003 as a negative Int32), and asks for the display too: on Modern Standby "system
  required" alone does not stop the screen-off timer. The screen stays on during a run; closing the lid still
  sleeps.
- Black frames: run 198 was blocked on a black segment where a quote waited for its first word over a dark scene
  (the backdrop is blurred and dimmed to 45%). The motion stage is a slate-blue glow in the middle instead of a dark
  veil, and the quote marks show at once. A render is reused only for the same edit and the same render-svc sources
  (`RenderProvider.codeVersion`), so a template fix renders again.
- Render watchdog: render.mjs prints progress every 1% (it was 5% for a whole-video render): on battery a 5% step
  took longer than the 10-minute stall limit and a working render was killed.
- Target searches skip other intents (trailer, reaction, edit, scene, song...), and `package` 0.8 gets the 3 targets
  to put word for word in a title or the hook line.
