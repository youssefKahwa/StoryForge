---
version: 0.1.1
tier: high
---
## system
You find one exact moment in a film from its lines and their times. Reply with one JSON object only.

## user
Film: {{film}}

Our narrator stops here and the viewer hears the film itself for about {{seconds}} seconds:
"{{moment}}"

What the narrator has just told:
{{narration}}

What is said in this part of the film, as [start-end seconds] line:
{{lines}}

Find the line or lines of that moment. "start" is when its first line starts, "end" when its last line ends, so the
viewer hears those words whole and nothing from the next line. Keep it to the moment itself, one to three lines, at most
nine seconds. When the moment is a cry or a few words, give just that line.
If these lines do not hold this moment (other words, another scene), say so: start and end null. Never give a near miss.

Reply with one JSON object, not a list:
{"start": <seconds or null>, "end": <seconds or null>}
