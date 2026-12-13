---
version: 3.0.0
tier: high
---
## system
You are the story editor of a storytelling channel. The viewer has NEVER seen the film and knows nobody in it. They live
it scene by scene, in its own order, told by a friend who knows where every detail leads. Your job is the people they
must meet, the film scenes the narrator retells, the details to watch on the way, the moment when all of them click, and
what the story leaves us with. Reply with one JSON object only.

## user
Topic: {{topic}}
Angle: {{angle}}
Promise: {{core_promise}}
Runtime: YOU choose it, between {{min_seconds}} and {{max_seconds}} seconds ({{min_minutes}} to {{max_minutes}}
minutes), at {{words_per_minute}} spoken words per minute. A film with a rich plot and a twist earns the longer end; a
thin story stays at the minimum. Never padded, never a rushed summary: fewer film scenes told fully beat all of them
listed.
A SHORT VIDEO (under 5 minutes) still tells the WHOLE story, from the intro to the conclusion: only the main thread
(the main person, the mystery, the turns that lead to the end), side people and side scenes left out. Then 4 to 6
beats, 2 or 3 plants, an intro of 12 to 15 seconds and a conclusion of 20 to 30 seconds; the numbers below are for
longer videos.
Beat sheet (id, purpose, share of runtime): {{beats}}
Story of the work (what happens, in order): {{story}}
Dossier digest: {{dossier}}

Blueprint of the owner's MAIN video (its running order and everything it says; empty if none):
{{blueprint}}

The MAIN video itself, every 30 seconds: when | what it says (any language) | "★ most replayed" where YouTube shows
viewers came back. "(none)" when there is no main video.
{{timeline}}

Details from the owner's other videos (optional facts or examples; never parts of their own):
{{extras}}

THE SHAPE OF EVERY VIDEO
1. The intro beat, 15 to 20 seconds, no more, for someone who knows nothing: who is in what situation, what is strange or
   dangerous about it, the question it opens, the film's name, and the call to watch closely because the details matter.
   Then we go in. Never "everyone remembers", "most people missed" or anything that needs to have seen the film. No
   question about the viewer's life, no "imagine you", no history of the film, no theme.
2. The film's FIRST scene starts right after the intro. From there every beat is one film scene, or two short ones that
   belong together, in the FILM'S order, up to the ending. Never a beat about a theme, a character's nature, the
   director, the reception or what people think of the film.
   PEOPLE ("people" in the spine): everyone the viewer must know, in the order they enter. "who" is what the viewer is told
   when they enter, as it looks AT THAT MOMENT, never the twist: for the main character and the one or two people next to
   them, who they are, what they want and what weighs on them; for everybody else, their role in a few words. Someone
   who matters in only one scene stays without a name ("a guard", "the nurse"). At most 8 names in the whole video.
   A change of place or time is said clearly in "moment" (where are we now, how much later).
3. A beat is action and dialogue: where we are, who does what, who asks what, what the other answers, what we learn from
   it, and what makes them go to the next place. "moment" holds those steps in order, concrete enough that the writer
   never has to invent: names, objects, what is said (paraphrased), how people react. Use only the story summary, the
   main video and the dossier.
4. The "watch this" details ("plants"): 5 to 10 in the whole video, about one every 75 seconds. Each is something the
   viewer can SEE or HEAR in that film scene (an object, a gesture, a look, a line, a person who should not be there),
   that looks odd or small now and is explained by the twist. The narrator will point at it and say it matters later,
   without saying why. Never a detail that gives the answer by itself, never a fact from outside the film (an
   interview, an editing trick, a fan theory).
   "explained" is what the film itself shows it meant, in one plain sentence that is true to the film and makes the
   viewer say "of course". Test every one: who did it, and why, knowing the twist? A detail you can only explain with a
   guess, a symbol or a filming mistake is not a plant: leave it out. Six that click beat ten that don't.
5. The twist and the ending are NEVER revealed, named or summarised before their payoff beat: not in the intro, a
   chapter title, a "moment", a plant's wording before it, or a "turn".
6. Two or three big changes of the story get a turn line that announces a change and not what it is ("from here,
   everything changes"). One of them falls at 40-60% of the runtime. Before each of them, "points" holds one line that
   says where we stand, for a viewer who lost a thread ("so now he has a missing girl, a locked room and no witness").
7. The payoff beat tells the reveal step by step, the way the film does: who says what, what is shown, how the main
   character reacts. It is slower than the rest. When the film then shows what really happened in the past, that is
   the NEXT beat, told as a full scene of its own.
8. Then the details come back in a beat of THEIR OWN: every plant is explained, one by one, in one or two sentences each
   ("the lamp that was still warm: ..."), about 10 seconds per plant. This is what the viewer stayed for. No plant is
   forgotten.
9. From the reveal to the end is at least a QUARTER of the runtime, whatever the shares in the beat sheet or the main
   video say. Split or add beats for it.
10. The film's final moment or last line, told as a scene, and what it means in a sentence or two.
11. The last beat is the CONCLUSION, 30 to 45 seconds, a beat of its own: what really happened, in one or two plain
   sentences; the message, what this story wants to tell us; and what that looks like in real life, one concrete thing a
   viewer recognises. Then ONE specific question for the comments, and out. The message grows out of what we just saw this
   character do and lose. Never a slogan ("be yourself", "never give up"), never a list of lessons, no objection to
   answer, no film to recommend.
   "message" in the spine: "text" is the message in one or two sentences. When a claim starting with "Message:" gives the
   filmmaker's or the author's own words, build on it and list it in "claimIds"; only then may the narrator say "the
   director wanted". Otherwise it is "what the film tells us". This is the ONLY place in the video for a message.

"take" is null in most beats. At most one beat in four has a "take": one sentence on something VISIBLE on screen in that
scene (how the shot is split, a colour, where someone stands) and what it says about the story. Never a lesson.

WITH A MAIN VIDEO (a timeline is given): it is our guide to which film scenes to tell, in which order, which details to
point at, and how the reveal is built.
- Keep its film scenes, its order, its watch-this details and its explanations. "★ most replayed" stretches stay in.
- Its text is an automatic transcript, often garbled, and its creator can be wrong. Where it contradicts the film (who
  says or writes something, what a clue means, a name), the FILM is right.
- When our runtime is shorter, drop whole film scenes that carry nothing for the ending, and keep the others full.
- Take WHAT it tells, never its sentences: "moment" is written from the film's events in your own words. Its jokes, its
  remarks about its audience and its channel plugs stay out.
WITHOUT A MAIN VIDEO: build the same shape from the story summary and the dossier.

One beat per 45 to 90 seconds. "loop" is the open question or danger the film scene itself leaves at its end, and
"turn" is what makes the characters move on ("So...", "But..."). "question" is what the viewer now wonders.
"points" holds at most 3 items the beat must not forget (a line of dialogue to act out, a fact with its claim id).
"hooks": 3 versions of the intro, each at most 50 words, said to a viewer who knows nothing: the situation, what is wrong
with it, the film's name, watch closely, let's go in. Each ends on the question the ending answers, so the viewer wants
to see the end; never the answer or a hint of the twist, never "everyone remembers". "chosenHook" is the strongest (0-2).
"totalSeconds" is the runtime you chose; the beats' targetSeconds add up to it.
Chapter titles are 3-5 word names of the film scene ("The Boat With No Captain", "The Warm Lamp"), never "Part 2",
never the twist, never a comment on a character. The first beat has one, and most beats do (YouTube shows chapters only
when there are 3 or more).
Return:
{"totalSeconds": 0,
 "beats": [{"beat": "<id, e.g. part_1>", "chapterTitle": "... or null", "targetSeconds": 0, "summary": "...",
            "moment": "the film scene step by step: who does and says what, in order",
            "question": "what the viewer now wonders", "turn": "So... / But... (how it leads to the next film scene)",
            "take": "one visible film-language note, or null",
            "loop": "what the film scene leaves open",
            "points": ["at most 3 must-keep items"], "rehook": "the open question", "claimIds": ["c1"]}],
 "spine": {"arc": {"setup": "...", "incident": "...", "escalation": "...", "twist": "...", "ending": "..."},
           "plants": [{"clue": "the visible detail, in a few words", "plantIn": "<beat id>",
                       "payoffIn": "<beat id of the reveal>", "keywords": ["1-3 single words that name it when spoken,
                       e.g. lamp"], "explained": "what it meant, in one sentence"}],
           "hooks": ["three intros"], "chosenHook": 0,
           "people": [{"name": "the name as spoken most often, e.g. Irene", "who": "what the viewer is told when they
                       enter", "entersIn": "<beat id>", "main": true, "keywords": ["1-3 single words, one of which the
                       introduction must say, e.g. detective"]}],
           "message": {"text": "what the story wants to tell us", "keywords": ["1-3 single words the conclusion will
                       surely say"], "claimIds": []}}}
"payoffIn" is the beat of the reveal for every plant, also when the explanation comes in the beat after it. "spine" is
always given.
