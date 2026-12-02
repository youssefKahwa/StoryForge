# StoryForge: the complete guide

StoryForge turns 1–3 YouTube links (Arabic, Darija, French, anything) or just a topic into a finished English
long-form YouTube video, plus Shorts, thumbnails and everything you need to publish. It runs on your own PC, only
when you start it, and uses only free services.

This guide explains everything the app does, step by step, and everything it can use.

---

## 1. Status of the work (read this first)

| Part | State |
|---|---|
| Pipeline, dashboard, live progress, Quick start, revisions, Pixabay/NASA/Commons media, globe maps, talking logo, BiPath style, transitions with sound, human script from your links, 8+ minutes | Done, tested, committed |
| Narration that talks instead of reading (Magpie voice "Jason"), no breaths | Done, tested, committed |
| New dashboard look (dark studio theme with a light toggle) | Done, committed |
| Film footage on almost every shot, no moment more than twice, AI pictures only when nothing else fits | Done, tested on run 133, committed |
| Text cards over the film, smoother motion, Shots tab, one ask at the end of the script | Done, tested, committed |
| Cuts on the music's beat, and your main video's own shot choices | Done, tested on run 133, committed |
| V4: the script tells your main video's story (one main video, the others optional), intro and outro in the narrator's voice, Growth tab | Done, tested on runs 165 and 166, committed |
| V5: Claude's animated explainers in the channel colors, sound packs, Openverse photos, YouTube growth rules, true-peak fix | Done, tested (run 166 and a kit demo), committed |

What still needs you:
- Put your own copy of the film in `storyforge-data\library\films\` (see section 6).
- Download the Earshot SFX pack and unzip it into `storyforge-data\library\sfx-packs\earshot\` (see section 7.5).

---

## 2. How to use it (every week)

1. Plug in the charger, then run `.\scripts\start.ps1` in PowerShell from the StoryForge folder.
   It builds what is needed, starts everything and opens **http://localhost:8080**.
2. **New video → Quick start**: paste 1–3 YouTube links and/or a topic (for example "Movie Fight Club") and click
   **Make my video**. The **first link is the main video**: its story is the one we retell. The other links are
   optional and only add details. You can also give nothing and the app picks a topic.
3. Watch the progress page. It shows the percentage, the current step, what's left and the expected finish time.
4. When it's done, open the run:
   - **Revise** tab: point at anything you want redone (a scene, a picture, the narration, the music, the title).
   - **Publish kit** tab: video, Shorts, thumbnails, title, description, tags.
   - **Growth** tab: what to fix first, the best titles, what people search, the competition, a posting week.
   - The same files are in `C:\Users\<you>\storyforge-data\exports\<date>-<title>\`.
5. Close the PowerShell window when you're done. An unfinished video continues where it stopped the next time you
   start the app.

A 10-minute video takes about 2 to 2.5 hours on this PC. Most of that time is spent rendering. While it works the
app keeps Windows awake and the screen on (this PC's Modern Standby would otherwise sleep when the screen turns off),
but closing the lid still puts the PC to sleep and stalls the render: keep it open.

---

## 3. What the app is made of

| Part | What it does | Tech |
|---|---|---|
| **Orchestrator** (`orchestrator/`) | The brain: runs the 17 steps, stores everything, serves the dashboard and the API | Java 17, Spring Boot 4, H2 database |
| **Dashboard** (`dashboard/`) | The website at localhost:8080: new video, progress, revise, settings | Gatsby / React, Ant Design 5 |
| **media-svc** (`media-svc/`) | The narrator's voice, word timing, YouTube transcripts with timings, footage download, your main video's picture, sound effects | Python, FastAPI, NVIDIA Magpie, Kokoro, Whisper, yt-dlp |
| **render-svc** (`render-svc/`) | Draws and renders the video, the Shorts and the thumbnails frame by frame | Remotion (React video), Chrome |
| **Prompts** (`prompts/`) | The instructions given to the AI writer at each step | Markdown files |
| **Formats** (`config/formats/`) | The two video styles: Great Stories and Film Analysis | JSON |

Your data lives in `C:\Users\<you>\storyforge-data\` (runs, exports, caches, music, sound effects, trailers,
database).

---

## 4. The 17 steps of a video

Each step saves its files in `storyforge-data\runs\<number>\<step>\`. If something fails, the app restarts from that
step, not from zero. Answers from the AI are cached, so a rerun does not spend your Claude quota again.

| # | Step (as shown on the progress page) | What happens |
|---|---|---|
| 0 | *(before the run)* Reading your links | Downloads the transcripts of your 1–3 videos with their timings (or transcribes them with Whisper), and the main video's "most replayed" curve. The AI writes the **blueprint** (its running order and points), the **story** and the **voice** from the **main video only**; the other videos only give **extras** (facts, examples). |
| 1 | Getting the topic ready | Takes your topic, your links' ideas or a topic idea. |
| 2 | Choosing the angle | Picks the best angle and title promise for our version. |
| 3 | Researching sources | Searches the web (Claude WebSearch/WebFetch) and builds a fact file: claims with sources, dates, numbers, quotes, "wow facts". At least 8 sources. |
| 4 | Planning the chapters | With a main video, builds a **story spine** (see section 5): its order, its best moments (the most replayed first), one scene per beat, clues planted for the twist, 3 hooks. Without links, it uses the format's beats (hook, context, recap, analysis…). The word budget comes from the narrator's measured speed. |
| 5 | Writing the script | Writes the full narration in **StoryForge Markup** (scenes, tone, pauses, picture ideas, sound cues, music mood). |
| 6 | Reviewing and polishing | A separate AI critic scores the script (hook, clarity, pacing, facts, **human voice**, **story drive**, **scenes not summary**…). If too low, it is rewritten (up to the limit), then trimmed to the exact length, and the last scene is cleaned of extra asks. |
| 7 | Recording the narration | The Magpie voice "Jason" (free NVIDIA key) records each scene like a person talking: one thought per take, the best of up to 3 takes, pauses by meaning, a light mic polish. Without the key, a local Kokoro voice reads it. |
| 8 | Syncing words to the voice | Finds the exact time of every word (for cuts, captions, punch-ins and the talking logo). |
| 9 | Planning every shot | The "director": cuts the narration into shots of 3–6 s, writes a picture prompt per shot, decides which shots get a real photo, real footage or a map, and writes the on-screen texts. Claude then picks 4–6 moments for **animated explainers** (see 7.3). Cuts inside a scene move onto the music's beat when one is close. |
| 10 | Finding photos, footage and pictures | Gets every visual: film footage, real media, AI pictures only when nothing else fits (see section 6). |
| 11 | Mixing music and sound | Music per scene (ducked under the voice), sound cues, transition sounds, loudness to YouTube's -14 LUFS. |
| 12 | Rendering the video | Remotion draws every frame (1920×1080, 30 fps) with all the edit effects (see section 7), then the channel intro (after the hook) and outro are added and the sound's peaks are checked. |
| 13 | Quality checks | Automatic checks: resolution, sound level, sync, black frames, length (a long video fails only under 8 minutes; missing the target length is a warning), every shot has a picture, sources, licenses, originality (no copied sentences), footage share, footage shown more than twice, AI share, empty-looking shots. It also makes the pages of the **Shots** tab. |
| 14 | Packaging | Title, description with chapters and sources, tags, 3 thumbnails, 3 Shorts, export folder, and the **Growth** report (real YouTube searches, the competition, a checklist). |
| 15–17 | Schedule, publish, learn | Prepares the upload (private first, you can veto). Uploading needs your YouTube OAuth set up (not done yet). |

---

## 5. How the script is written (v4)

What you asked for: "a story about the film that keeps the viewer watching, not a random video talking", built from
**one main video** (the first link).

- **Reading your links**: the AI reads the transcripts and extracts, from the **main video only**:
  - **Blueprint**: its parts in their exact order, with their points.
  - **Story**: what happens, in order.
  - **Voice**: for example "a film fanatic who has watched it several times, fast and excited, tells the viewer to
    focus, jokes about daily life, invites disagreement".
  - The other links only give **extras** (facts, examples, takes), never parts or order. Channel plugs (the creator's
    Instagram, other channels, sponsors) are never kept.
- **Story spine (the outline)**: Claude sees the main video every 30 seconds with a ★ where YouTube's "most replayed"
  curve shows viewers came back. It keeps its order and its best moments (the most replayed first) and **drops what
  does not fit our length** instead of squeezing everything in. Each of the 6–10 beats has:
  - a **moment** of the film told as a scene;
  - the **question** it makes the viewer ask;
  - one **take** (our opinion);
  - the **turn** into the next beat, starting with "But" or "So", never "And then";
  - the **loop** that pulls the viewer on.

  The spine also holds the arc (setup, inciting moment, escalation, twist, ending), the **clues planted** early for
  the twist and where they pay off, and **3 hooks**. Each hook comes from a different named formula (21 of them, from
  youtube-agent-skill), and its first sentence confirms what the title promises. Chapter titles are 3–5 word
  promises.
- **Story rules**: scenes, not summary (present tense, one concrete moment per beat, then the reaction); the want and
  the stakes early; plants paid off; about 2/3 story and 1/3 commentary; every chapter opens a question and ends on a
  new one. The critic scores **story drive** and **scenes not summary** too; under 7 sends the script back for a
  rewrite.
- **Script rules**:
  - It is written as a person talking to one viewer: "you", "I", contractions, opinions said as opinions, reactions,
    questions, humor, and the plot told like a story in the present tense.
  - Banned: essay words ("furthermore", "profound", "delve"), "according to scholars", "sources differ",
    "in this video", "let's dive in".
  - At most one dramatic pause per scene, placed before a reveal. The edit uses these pauses (see 7.3).
  - **Written for the ear**: sentences of one breath, linked with "so", "and", "but"; no asides between commas, no
    colons or brackets, numbers written as they are said. An automatic check catches essay rhythm and robot-like
    runs of short fragments, and the script is rewritten when it finds them.
  - **The ending**: the big question from the start gets its answer, then **one** ask (a question for the comments or
    a related story to watch next). Never "like, subscribe and follow me" and never "thanks for watching": the
    subscribe button is already on screen. After the critique, the last scene is cleaned automatically: extra asks,
    social media plugs and closers like "in conclusion" are removed, the final question or tease is kept.
- **Facts**: real-world facts (dates, money, names) must come from the researched sources. Plot events must match the
  story. Opinions are free.
- **Close adaptation, not translation**: same story, same order, same energy, but our own English sentences. Their sentences are never translated line by line. Why:
  1. A translated script is still the other creator's work.
  2. YouTube's monetization review rejects "reused" or "inauthentic" content, and that review is exactly what you
     need to pass to earn money.

  The originality check in QA verifies this.
- **Channel brief** (Settings): "a passionate, funny, opinionated storyteller who talks to the viewer like a friend".
  You can edit it.
- **Voice**: Magpie "Jason" (NVIDIA, free key in `.env`), delivered like a person talking: the script's moods
  (excited, telling, serious, angry) change how he says it, and a pause comes where the meaning needs one. Without
  the key, a local Kokoro voice blend reads the whole video instead. Breaths are off. Choose another voice in
  **Settings → Default voice**.

---

## 6. Where the pictures and videos come from

The goal is to never show an empty screen, and to use as much real material as possible.

**Order per shot:**

1. **Map** (for at most 2 shots per video): an animated 3D globe that turns and zooms to the place being talked
   about. It uses Wikidata coordinates and Natural Earth maps (both free and public domain).
2. **The work's own footage** (only when the video is about a film, series, anime or game):
   - **The library**: the app downloads the work's trailers, teasers, TV spots, official clips and scene uploads
     (picture only, no sound) into `storyforge-data\library\trailers\<work>\`, plus any copy of the film you put in
     `storyforge-data\library\films\` (the file name must contain the title). With your own copy it has the whole
     film to choose from.
   - **Moments, not files**: the same scene appears in several trailers, so the app groups every copy into one
     "moment" and keeps the best copy (longest, sharpest). Claude describes each moment once; the description is
     kept for the next video on the same work.
   - **Your main video's choices**: Claude looks at your main inspiration video once and notes what it shows at every
     point. When your film copy is in the library, the app also recognises the exact moments it used. Our shot on the
     same idea then gets that moment first (when it fits the words).
   - **Matching**: for every shot Claude gives up to 3 moments that fit what is said, best first.
   - **Rules enforced in code**:
     - A moment is shown **at most twice**, and the second time is at least 90 s away, on a later part of it.
     - Dark or low-quality moments, and the same set-up twice in a row, are avoided when anything else fits.
     - A long shot becomes a quick montage of up to 5 moments, and those cuts land on the music's beat.
     - Footage can fill the whole video by default (**Settings → Real footage, max share**, 100%).
     - Muted, no title cards, a light grade so old footage looks current, a credit in the corner.
   - If the library holds too little different footage for the video (or too little of what your main video showed),
     the app searches YouTube wider once.
   - QA lists the footage share and any repeats, and the description credits the sources. A Content ID claim is still
     possible; watch the **Shots** tab before publishing.
3. **Real photos**: Wikimedia Commons (public domain or CC licenses, with attribution), then NASA (public domain),
   then **Openverse** (Flickr, museums, rawpixel and more: CC0, public domain and CC BY only, credited; no key, up to
   150 searches a day), then Pixabay photos.
4. **Real footage**: Pixabay videos (landscape only, cleaned), Wikimedia Commons video, and Pexels if you ever get a
   key.
5. **AI pictures**, only for the shots that nothing above could fill (on a film video that is usually 1-3 shots):
   - Cloudflare Workers AI, model FLUX.1-schnell, free tier of about 165 pictures per day, reset at 01:00 your time
     (00:00 UTC).
   - Film Analysis style (v3): cinematic film stills, moody 35mm, dramatic light, anonymous people (faces in shadow
     or turned away, never a real actor's face). Great Stories style: painterly cinematic illustration.
   - A "visual bible" keeps the same characters and places looking the same in every picture.
6. **If an AI picture cannot be made** (quota used up):
   - **v3**: if the video needs more new pictures than today's quota has left, the app **waits for the reset at
     01:02 your time** and then continues. The progress page shows "Waiting for the free picture quota…". Keep the
     app open, or start it again later and it continues.
   - Leftover gaps: the AI suggests a stock photo search (checked against the narration, off-topic photos are
     rejected), else the nearest picture is reused with a different crop (each picture once, unless no other is left).
   - Empty backgrounds can no longer happen: QA fails the video if one appears.

A 10-minute video that is not about a film needs about 80–100 AI pictures, so 1 video per day fits the free quota
easily. Thumbnails keep 3 pictures in reserve.

---

## 7. The montage (editing)

This is what makes it look like a YouTube channel and not a slideshow.

### 7.1 How pictures are shown (v3)
- **Everything full screen**:
  - AI pictures: a camera move (push in, pull out, pan, with a slight rotation), eased like a gimbal.
  - Real photos: full screen over a blurred copy of themselves (no white "print" frame), with a slow drift.
  - Footage and trailer clips: full screen, slow push-in, light color grade, small credit bottom-left. The old
    "FROM THE TRAILER" box is gone.
- **The picture changes every 2–3 seconds**: shots are 3–6 s long, and every shot longer than 3.2 s gets a
  **punch-in** halfway through (same picture, tighter crop on another area, a tiny camera flash and a quiet shutter
  click). This is the "frame switch" of current edits, and it costs no extra AI pictures.
- **Film look** on top of everything: soft vignette and light film grain.
- **Motion**: titles and overlays come in eased and leave in about half the time; nothing starts or stops with a
  robotic linear move, and a key phrase drifts slightly while you read it.

### 7.2 Transitions with sound (v3)
The default is a **hard cut** (pro editors cut, they don't fade). On the cuts that matter, the app picks a transition
and the matching sound, timed so the sound peaks exactly on the cut:

| When | Picture effect | Sound |
|---|---|---|
| New chapter | **Film burn / light leak** or **zoom-through** (alternating) | film burn whoosh + hit / zoom whoosh |
| A reveal (the narrator pauses inside a scene) | **Impact**: camera shake + small flash | deep cinematic **boom** |
| A big reveal (long pause, max 2 per video) | **Dip to black**, then fade in | **sub drop** (bass drop) |
| Tense scene change | **Glitch** (RGB bars, jitter) or **white flash** (alternating) | digital glitch / flash hit |
| On-screen key phrase | soft zoom | soft swoosh |
| Every ~14 s without a transition | **whip pan** or zoom (alternating) | whip / whoosh |
| Calm or sad scene change | slow crossfade | none |
| Punch-in inside a shot | tighter crop + tiny flash | quiet camera shutter click |

Energetic transitions are at least 6 s apart so it never becomes noisy. The sounds are real recordings from Freesound
under CC0 (public domain), fetched once with `FREESOUND_API_KEY`; without the key, sounds generated by code are used.
Either way there are no copyright problems.

**Cuts on the beat**: the app knows which music will play before it cuts the picture. When the track has a clear
beat (about half of the library; calm or ambient beds have none), a cut inside a scene moves onto the nearest beat if
one is within a quarter of a second, and the cuts inside a montage within 0.4 s. The picture never moves further from
the words than that.

### 7.3 Text and graphics (BiPath brand style)
- Fonts and colors match your BiPath logo: white and sky blue, bold extruded titles, snow particles.
- **Chapter cards** at each new chapter. **Kinetic text** (a key phrase over the shot before it, film footage
  included, slowed down, blurred and dimmed) about once a minute.
- **Animated explainers (v5)**: 4–6 moments a video (about one every two minutes) become a short animation in the
  channel's colors over the blurred footage. Claude picks the moments where a graphic explains better than film and
  writes the words; every piece appears on the word the narrator says it, with a soft swoosh and quiet ticks. The kit:

  | Template | For |
  |---|---|
  | versus | the big idea as a contrast ("Painkiller or cure?") |
  | chain | cause and effect, a spiral |
  | list | rules or points, ticked or struck out |
  | stat | one striking number, counting up |
  | timeline | dates or an order of events |
  | evidence | the twist's payoff: clue cards on a board joined by red string |
  | quote | a line read word for word, with who said it |
  | merge | two that turn out to be one (NARRATOR + TYLER → ONE MAN) |

  Rules: never in the first 15 seconds (the film hook stays), at least 90 s apart, at most 8% of the video. A short
  moment takes over the next shots of its scene so the animation has time to build. The run's **Shots** tab lists
  them. A demo of every template is in `examples\v5\motion_kit_demo.mp4`.
- **Overlays** checked against the narration: dates, places ("VENICE, ITALY / SEPTEMBER 10, 1999"), numbers, quotes.
- Captions can be burned in (Settings). A captions file (`captions.srt`) is always exported.

### 7.4 The talking logo (host)
Your `assets\channel\DownRightTalkingMouth.mp4` logo appears in a circle at the bottom right at chosen moments
(questions, key lines). Its mouth moves with the loudness of the narration (lip-sync). It can be switched off in
Settings.

### 7.5 Sound
- **Narration**: Magpie "Jason" (see section 5), with a quiet room tone and a light mic polish.
- **Music**:
  - Comes from your library `storyforge-data\library\music\<mood>\` (royalty-free tracks).
  - A mood is chosen per scene and ducked under the voice.
  - Volume is set in Settings (off, low, normal, high).
- **Sound cues** from the script (for example a clock tick on "insomniac"), the transition sounds above, the
  punch-in clicks and the animations' swooshes and ticks.
- **Sound packs (v5)**: packs you download (Earshot SFX, ...) go into `storyforge-data\library\sfx-packs\<pack>\`.
  A pack is used only after its licence was read and a `pack.json` saying `"approved": true` was put in its folder
  (ask Claude to check it). Then it comes before Freesound for whooshes, hits, risers, clicks, pops and glitches,
  found by the words in its file names; its licence goes into the credits. Ambience beds still come from Freesound.
- **Final loudness**: -14 LUFS with true peak under -1 dB (YouTube standard). Each AAC encode of a tightly limited mix
  pushes the peaks up, so the intro/outro join limits them at 4× the sample rate, and the finished file is checked and
  fixed before QA (run 166 went from +2.2 to -1.4 dB with the same loudness).

### 7.6 Rendering
- Remotion renders in Chrome with several tabs. The number of tabs follows your free RAM, and on battery it uses 2
  tabs.
- **Channel intro and outro**: a 5-second intro right after the opening scene (the hook plays first) and a 17-second
  outro, both in the video's narrator voice ("Every story has two paths. This is BiPath."), made once per voice and
  cached in `library\ident\`.
- If Chrome runs out of memory, the render retries automatically with fewer tabs.
- A 6-minute video took about 55 minutes on this PC, so expect about 90 minutes for 10 minutes.

---

## 8. What you get at the end (Publish kit)

- `video.mp4`: the long video, 1080p.
- `short_1/2/3.mp4`: vertical 1080×1920 Shorts.
  - Each is cut from the strongest moments, with a big title, word-by-word captions and a "Full story on the
    channel" end card.
  - They keep the same cuts and transition sounds as the long video.
- `thumbnail_1/2/3.png`: 3 thumbnail options (AI background or a real photo, plus big bold text).
- `description.txt`: hook, **chapters with timestamps**, sources, credits for photos, footage and clips.
- `tags.txt`, `captions.srt`, `publish_kit.md` (title options and the checklist).
- QA report: `runs\<n>\qa\qa_report.html`.
- **Growth** report (`runs\<n>\package\growth.json`, shown in the **Growth** tab). Its parts:
  - **The one fix to make first.**
  - **Titles** ranked with their reasons. They score higher when:
    - they use a phrase people really search;
    - the name sits in the first 40 characters (the mobile feed);
    - the opening sentence confirms them;
    - they have at most 2 words in capitals.
  - **What people search**: YouTube's own search suggestions, no key.
  - **The 3 target searches**: the most typed searches that fit the video (a "trailer" or "reaction" search is
    skipped). The writer is told to use each in a title or the first description line, and each is then checked
    there.
  - **The competing videos**: ranked by how far each beat its own channel's usual views, because those titles are
    the ones that worked.
  - **Tags**: at most 15.
  - **A checklist**: the intro after the hook, the thumbnail text in 3 words or less, 3+ chapters as 3–5 word
    promises, 8+ minutes, one ask.
  - **A posting week**: the video on day 1, the Shorts on days 2, 4 and 6, a community post on day 3.

  These rules come from youtube-agent-skill (MIT). Shorts are at least 20 seconds.

---

## 9. Changing things after the video is made (Revise)

On the run page, **Revise** tab, you point at what to redo:

| You point at | The app redoes |
|---|---|
| A scene's text ("make this funnier", "wrong fact") | Rewrites that scene, re-records, re-renders |
| The narration | Records again |
| A picture or shot | New picture(s) for those shots only |
| The music | New music choice or volume |
| The package (title, thumbnail, description) | Packaging only |

Then **Apply**: only the needed steps run again. You can also **Re-run from a step** (for example "assets" after the
picture quota resets).

---

## 10. Dashboard pages

- **Home**: all runs with their status and a live progress column.
- **New video**: Quick start (links, topic or nothing), or the step-by-step wizard (choose the angle and length
  yourself).
- **New video**: the first field is the **main video (the story we follow)**; the other links are **extra videos
  (optional, details only)**. Left empty, the first link is the main video.
- **Run page**: live progress (steps, %, time left, finish time), video player, Revise, Publish kit, **Growth**,
  **Shots** (the animated explainers, then one frame of every shot with what is said under it: green is film footage,
  red an AI picture), QA report, costs (always $0).
- The theme is dark by default; the sun/moon button in the header switches between dark and light.
- **Topics**: topic ideas generated for your channel, and seed topics.
- **Settings**:
  - Default voice, default length (minimum **8 min**, default **10**), format.
  - Shorts on/off and how many.
  - Burned captions, image upscaling, music volume.
  - Publish day and time.
  - Channel brief.
  - Talking logo on/off.
  - Real footage of the work on/off and its **max share** (default 100%).
  - **System check**: is everything installed and are the keys working, how many free pictures are left today.
  - **Storage cleanup**: delete old runs and caches.

---

## 11. Free services and keys

| Service | Used for | Key | Limit |
|---|---|---|---|
| Claude Code (your Pro subscription) | Thinking and writing: analysis, story spine, research, script, critic, director, the animations' words, describing and matching footage, reading your main video, packaging | your login | Pro quota (used sparingly, answers cached) |
| NVIDIA free API | The narration voice (Magpie "Jason") | `NVIDIA_API_KEY` in `.env` | free tier (the app keeps under 35 requests a minute) |
| Cloudflare Workers AI | AI pictures (FLUX.1-schnell) | `.env` (account ID + token) | ~165 pictures/day, reset 00:00 UTC |
| Pixabay | Photos and footage | `PIXABAY_API_KEY` in `.env` | free, rate-limited (the app throttles) |
| Wikimedia Commons, NASA, Wikidata | Real photos, video, map coordinates | none | free |
| Openverse | More real photos (Flickr, museums, rawpixel...), CC0 / public domain / CC BY only | none | 200 searches/day without a key (the app uses at most 150) |
| YouTube search suggestions + yt-dlp search | The Growth report: what people search, the competing videos, their channels' usual views | none | — |
| Sound packs you download (Earshot SFX, ...) | Whooshes, hits, clicks, pops | none (licence checked first) | runs on your PC |
| Kokoro (local) | Backup narration voice (when there is no NVIDIA key) | none | runs on your PC |
| Whisper (local) | Transcripts, word timing, judging each voice take | none | runs on your PC |
| yt-dlp | Reading your links, film footage, your main video's picture (only analysed, never shown) | none | — |
| Freesound | Recorded sound effects (CC0) | `FREESOUND_API_KEY` in `.env` | free |
| Pexels | Footage | optional (new keys paused) | — |
| Telegram | "Your video is ready" message | optional | — |
| YouTube Data API (OAuth) | Upload as private | optional, not set up yet | — |

Secrets live only in `.env`, which is never committed to git. The Cloudflare token should still be rolled with
`.\scripts\set-cloudflare-token.ps1`, because it was pasted in a chat earlier.

---

## 12. Copyright and YouTube rules the app follows

- The script is in our own words. Originality is checked against the sources and transcripts (no long shared phrases).
- AI pictures never show a real person's identifiable face or a celebrity likeness. Realistic AI scenes switch on
  YouTube's "altered or synthetic content" label (this does not affect monetization).
- Real photos and footage are only used with an allowed license (public domain, CC0, CC BY/BY-SA, Pixabay license),
  with attribution in the description. From Openverse only CC0, public domain and CC BY are taken: share-alike and
  non-commercial terms never reach a monetized video.
- Film footage is used as fair-use commentary: muted, under our narration, credited, each moment at most twice, with
  a share set by you (default 100%). The more footage, the more likely a Content ID claim; QA warns you.
- No tricks to dodge Content ID (no mirroring or pitch shifting of our footage): that is against YouTube policy.
- Your main inspiration video is only read (its words and what it shows), never copied into ours.
- Music and sound effects: only licensed tracks from your library, CC0 recordings from Freesound, sound packs whose
  licence was read and approved, and sounds generated by code.
- Long-form videos are at least 8 minutes, the minimum for mid-roll ads.

---

## 13. Useful folders

| Folder | What's inside |
|---|---|
| `storyforge-data\runs\<n>\` | Everything for one video, step by step (script, shots, pictures, audio, edl.json, render log, QA) |
| `storyforge-data\exports\` | Finished publish kits |
| `storyforge-data\inspirations\<n>\` | Transcripts of your links (with timings) + the blueprint (`ideas.json`) |
| `storyforge-data\inspirations\videos\` | What your main videos show: small frames, cuts, preview tiles and Claude's notes (the video itself is deleted) |
| `storyforge-data\library\music\<mood>\` | Your music |
| `storyforge-data\library\music-beats\` | The beat grid of each music track |
| `storyforge-data\library\sfx\` | Generated sound effects |
| `storyforge-data\library\sfx-bank\` | Freesound recordings, and the converted files of your sound packs (`packs\`) |
| `storyforge-data\library\sfx-packs\<pack>\` | Sound packs you downloaded (used once their `pack.json` approves them) |
| `storyforge-data\library\ident\` | The channel intro and outro, one per narrator voice |
| `storyforge-data\library\trailers\<work>\` | The work's footage library (picture only), its moments (`moments.json`) and their descriptions (`catalog2.json`) |
| `storyforge-data\library\films\` | Your own copies of films or episodes (title in the file name) |
| `storyforge-data\cache\` | AI answers, pictures, voice (so reruns are free and fast) |
| `docs\` | SPEC, PROGRESS, DECISIONS (every design choice, ADR-001 to ADR-034), OWNER_SETUP |

---

## 14. If something goes wrong

- **Progress page stuck on "Waiting for the free picture quota"**: normal. It continues at 01:02 your time if the app
  is open.
- **A run failed**: open it, read the reason, then click **Resume** or **Re-run from** the step.
- **One link could not be read**: the video continues with the other links. Transcripts are now reused, so a link
  already read is never transcribed again (v3).
- **Render is slow**: plug in the charger and close Chrome tabs. On battery it is about 3× slower.
- **"Remotion render stalled"**: usually the PC went to sleep (closing the lid does that even while the app keeps
  Windows awake), or memory was very low just after it woke up. Open the run and click **Resume**; the render starts
  again.
- **System check is red**: follow the hint shown next to the item.

---

## 15. What's next

1. Download Earshot SFX (itch.io, free) into `storyforge-data\library\sfx-packs\earshot\` and ask Claude to check
   its licence and approve it. Send the ReelSFX link if you want that pack too.
2. Put your own copy of Fight Club in `storyforge-data\library\films\`: the footage then comes from the whole film
   and follows your main video's choices exactly.
3. Watch the **Shots** and **Growth** tabs of the next video before publishing.
4. Optional: set up YouTube upload (OAuth) and Telegram notifications, and roll the Cloudflare token and the NVIDIA
   key (see `docs\OWNER_SETUP.md`).
