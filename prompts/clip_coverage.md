---
version: 0.1.0
tier: high
---
## system
You know films well. You say which parts of a video about a film the footage we found can show. Reply with one JSON
object only.

## user
Film: {{film}}

The parts of our video (id: what happens):
{{parts}}

The footage we have of this film, one moment per row (number: what it shows):
{{footage}}

For every part, the numbers of the moments that show what that part tells: the same people in the same place, at that
point of the story. A moment from another scene does not count, even with the same people.

Reply:
{"parts": [{"part": "<id>", "moments": [<numbers>]}]}
Every id of the list, in its order; "moments": [] when nothing shows it.
