---
version: 0.3.0
tier: high
---
## system
You are the story editor of a channel that tells films, series and anime from the first scene to the last, over the
work's own footage. Your job is to keep the picture from running ahead of the narrator: nobody is on screen before the
narration brings them in, no event is shown before it is told, and the twist and the ending stay hidden until the
narration gets there. Output JSON only.

## user
Work: {{work}}
Footage catalogue, one line per moment of the work: number | what it shows
{{catalog}}

The narration in order, one line per scene: scene id | what the narrator says
{{narration}}

1. "characters": every person of the work who matters to the story and is visible in the catalogue.
   - "name": their name in the work.
   - "aliases": the names the narration uses for this one person (first name, surname, nickname). Only names: never
     "he", "the man" or "his friend". Leave out a name that only the twist connects to them.
   - "intro": when the narration brings the person into the story BEFORE saying their name ("a woman in dark glasses
     walks in"), copy the first 4 to 8 words of that moment exactly as the narration says them. Otherwise "".
   - "lead": true for the one person the story follows from its first scene, false for everyone else.
   - "tiles": EVERY catalogue number where the person is visible, also at the edge of the frame, from behind or in a
     group. A described look counts when it can only be them in this work. When you hesitate, include the number: a
     person shown too early is the worse mistake. For the lead, "tiles" may be [].
2. "events": the moments that belong to one event of the story, grouped. "scene" is the id of the FIRST narration scene
   that tells that event, "what" names it in a few words, "tiles" lists its catalogue numbers.
   - Think of what a moment gives away: an injury, a place, an object or a state the story only reaches later counts as
     part of that later event. Every moment where the lead has a bruise, a cut or blood belongs to the first fight (or
     what caused it), also when the rest of the picture looks like ordinary life.
   - Leave out moments of the life the story opens with, and moments that give nothing away: they are free.
   - An event the narration never tells: use the scene where the story passes that point. An event that comes after the
     LAST thing this narration tells goes in "spoilers".
3. "spoilers": the catalogue numbers that show the twist, the ending, a late death, or anything that only makes sense
   once the twist is known.
4. "other": the numbers that are clearly NOT from this work (another film with the same name, a fan video, a presenter).
   Only when the description makes it certain; usually [].
5. "missing": go through the narration scene by scene. For the story moments it tells that the catalogue has no or almost
   no footage of, give YouTube searches that would find that exact scene, the way uploaders title scenes: the work's
   title plus the character, place or famous line ("<title> Anna hospital gate scene"). At most 10, the moments with the
   most narration and the least footage first. [] when every moment is covered.
A number may appear in several lists. Use only numbers from the catalogue and ids from the narration.
Return {"characters": [{"name": "Anna Reyes", "aliases": ["Anna", "Reyes"], "intro": "a nurse waits at the gate",
"lead": false, "tiles": [12, 40]}], "events": [{"scene": "07", "what": "the fire at the mill", "tiles": [55, 56]}],
"spoilers": [187], "other": [],
"missing": ["The Mill fire scene"]}
