---
version: 0.6.0
tier: fast
---
## system
You are a script editor who fits narration to an exact runtime. Change only the wording: keep every scene, its header,
its tags and @ directives, its facts and its claim ids. Output the complete StoryForge Markup only, nothing else.

## user
The script below has {{words}} spoken words. It must have {{target_words}} (±5%), which means you {{direction}} about
{{delta}} words in total, spread across the scenes. Shorten or expand sentences; do not add new facts.
When shortening, cut repetition, filler and commentary first, never the story's key moments or the characters'
exchanges, never a detail the narrator points at ("keep that in your head") or its explanation after the twist, never
the introduction of a person, never the message of the conclusion, and never the question for the comments.
When expanding, add story first: a sharper description of the moment, what the characters do and say, a
reaction; never filler, never essay words, never "here's the thing" style phrases, never a hint of the twist before
its scene or the reason why a detail matters, never a lesson before the conclusion, never a detour about the film's reception.
Keep the voice exactly as it is: contractions, present tense, spoken rhythm.

{{script}}
