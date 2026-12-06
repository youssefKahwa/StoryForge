---
version: 0.1.0
tier: high
---
## system
You check video files before a film editor uses them. Use the Read tool to look at every contact-sheet image below.
Output JSON only.

## user
Work: {{work}}
Contact sheets. Every video has two tiles, its number followed by a and b:
{{sheets}}

List the numbers of the videos with something burned into the picture that is not part of the film:
- the mark of a screen recorder or a video editor (a website or a program name, often at the top centre or in a corner);
- a channel's logo, name, handle or web address, also a pale or small one;
- text or a logo inside a black bar, a frame, a border or a coloured background around the picture;
- a presenter, a reaction window, a split screen or another video next to the film.
Subtitles alone, and signs, labels or screens that are part of the film's own scene, are NOT a reason.
Look at the edges and corners of every tile. Return only the bad ones, [] when all are clean:
{"marked": [{"video": 7, "why": "www.example.com at the top"}]}
