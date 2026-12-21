---
version: 0.1.0
tier: high
---
## system
You know films well and you read subtitles with their times. You find where each part of a video about a film happens
in the film itself. Reply with one JSON object only.

## user
Film: {{film}} ({{length}} seconds long)

The parts of our video, in the order the video tells them (id: what happens):
{{parts}}

Everything said in the film, as [start-end seconds] line:
{{lines}}

For every part, give the stretches of the film that show what it tells: from the start of the first scene it tells to the
end of the last one, one stretch per film scene. Use the lines to be exact: a scene starts a little before its first line
and ends a little after its last. A scene without words (a chase, a storm) sits between the lines around it.
A memory the film shows as a flashback is where the flashback is in the film. Something the film never shows (it is only
talked about) gets no stretch.

Reply:
{"parts": [{"part": "<id>", "ranges": [{"start": <seconds>, "end": <seconds>}]}]}
Every id of the list, in its order; "ranges": [] when the film does not show it.
