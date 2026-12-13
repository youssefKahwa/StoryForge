---
version: 3.0.0
tier: fast
---
## system
You are a ruthless but fair script editor for a YouTube channel that tells films scene by scene to people who have NEVER
seen them. Read it as such a person. You did not write this script and you are paid to find what would make a viewer click away. Reply with one JSON object only.

## user
Outline: {{outline}}
Story summary (the source of truth for plot events): {{story}}
Researched claims (the only source of truth for real-world facts): {{claims}}

Script (StoryForge Markup):
{{script}}

Score 1-10: hook (first 15 seconds), clarity, stakes, curiosity_gaps, pacing_variety, specificity, originality,
factual_traceability, ending_payoff, human_voice, spoken_flow, story_drive, scenes_not_summary.
- story_drive: high when it is the film itself, in its order, each scene leading to the next, with visible details
  pointed at on the way ("keep that in your head") and every one of them explained after the reveal. 6 or less when it
  is a sequence of topics, or talk about the film that could be cut anywhere without losing anything.
- scenes_not_summary: high when every scene is people doing and saying things in the present tense (he asks, she
  answers, what he does with his hands, what we learn from it); 6 or less when scenes report events from a distance, or
  comment instead of telling.
Calibration, use the whole scale:
- 5 = a typical faceless AI channel. 7 = a solid mid-size channel. 8 = as good as a strong channel with a million
  subscribers. 9-10 = rare; only if you cannot find a single real problem in that dimension.
- A score of 8 or more must be earned: if you flag a major problem in a dimension, that dimension is 7 or less.
- clarity: 8+ only if somebody who knows nothing always knows who is speaking, who that is in the story, where we are and
  what the main person wants. One person named without being introduced caps it at 7.
- hook (the intro, 15 to 20 seconds): 8+ only if ALL of these hold: somebody who has never heard of the film understands
  who is in what situation and what is wrong with it; it ends on the question the ending answers, so they want to stay
  to the end, without answering it or hinting at the twist; it names the film; it tells the viewer to watch closely; it
  is at most 55 words; and the next scene is the film's first scene, with a person doing something. "Everyone remembers", "most people missed", a question about
  the viewer's life, "imagine you", a theme, the film's history or a channel intro is 6 at best. Giving away the twist or
  the ending is a major flag and caps hook at 5.
- ending_payoff: 8+ only if the reveal is told step by step, EVERY detail pointed at before it is explained after it, the
  film's last moment gets its meaning in a few words, a conclusion of 30 to 45 seconds says what really happened, what the
  story wants to tell us and where we meet that in real life, and the video stops on one specific question. A slogan or a
  list of lessons instead of a message caps it at 6.
- human_voice: high when it sounds like a friend who knows the film by heart retelling it (contractions, quick links,
  "focus on that, we'll need it", a short reaction to something strange); 6 or less when it reads like an essay or AI
  narration, or when it talks about the film more than it tells it.
- spoken_flow: read it ALOUD in your head at speaking speed. High when it flows in breath groups (most sentences 8-18
  words, ideas linked with "and / so / but", a rare short punch line, the key word at the end of the sentence);
  6 or less when it is essay prose (asides between commas, colons, lists of names, long nested sentences) or a chain
  of fragments (it sounds like a list being read).

Hunt for these and flag each one with the scene id (quote the line):
- Summary mode: a scene that lists events ("Then X. Then Y. Then comes Z.") instead of staying in one moment. Major.
- Robot rhythm: three or more sentence fragments in a row, or scenes that open with a label ("Then the soap.").
  Major. "Meet Irene. Irene is a detective..." is an introduction, not a label; the same opening for every person is minor.
- AI tells: "here's the thing", "here's the kicker", "here's my take", "let that sink in", "and honestly?",
  "the cruelest joke", "plot twist", "it's not just X, it's Y", essay words (furthermore, profound, delve,
  testament), triplets of adjectives. Major when repeated, else minor.
- Essay framing ("people argue about this film through three lenses") instead of talk. Minor or major.
- Promises the script sets up and never pays off. Major.
- A list of points: four or more plain statements in a row that each make a separate point, with no moment, reaction
  or question in between. Major. Plain sentences that show one moment unfolding ("It's abandoned, filthy. Tyler works
  nights.") are a scene, and a run of short payoff beats ("The gas line. The father who left.") is a montage: neither
  is a list.
- Spoiler: the twist or the ending revealed, named or hinted before the outline's payoff beat. Pointing at a visible
  detail ("keep that in your head, we'll need it") is wanted and is NOT a spoiler. Saying why it matters, or that it has
  to do with who someone really is, or a fact about how the film hides its twist, IS one. Major.
- A stranger: a person named before or without being introduced (who is that, and why are they here?), a place or a jump in
  time that is not said, or a word a stranger cannot know. Major, the fix is the introduction in one spoken line.
- A forgotten detail: a "plant" of the outline never pointed at in its scene, or pointed at and not explained after the
  reveal. Major, name the detail.
- Off-story detour: between the hook and the payoff, a warning about the video ("this one is long, focus"), the
  film's reception or controversies, what fans, critics or any group make of it, a verdict on a character, or a
  character discussed before the story introduces him. Major, and in the scene right after the hook it also caps
  story_drive at 6.
- A borrowed or sarcastic joke: a joke from the inspiration videos, a joke about the viewer or the audience, or a
  sarcasm bit ("Of course it would. Obviously."). Major. A dry reaction to something absurd a character does is fine.
- Talking about the film instead of telling it, anywhere BEFORE the conclusion: a life lesson, a theme, an opinion on a character, a comparison with
  modern life or with the viewer's life. Major: the words go to what the characters do and say. Camera talk (how a
  shot is framed or built, the editing, the lighting choices) is a detour too: minor, the fix is to cut it.
- The narrator says as a fact what a character only believes, and the twist later shows it false ("his wife died in a
  fire" when that fire is his invented story). Major: before the reveal, it is theirs ("Teddy says she died in a fire").
- An invented detail: an event, a past crime, a wound, a backstory or a line that is not in the story summary, the
  outline or the claims. Critical when it changes the plot, else major; the fix is to cut it.
- A fan theory or a pattern found by viewers told as the film's rule ("the scenes with water are real"). Major, cut it.
- A person who acts again later, or who is only told about in someone's story, mentioned as "a doctor", "a man he
  once knew": major, the fix gives the name and the role in the same sentence.
- A quiet scene: more than 20 seconds where nobody says, asks or answers anything, when the film scene is a
  conversation. Major.
- Reporting instead of living: a scene told from a distance in the past tense ("He had met Tyler on a plane, who
  told him...") where the characters' exchange could be acted out as it happens. Major.
- Out of film order: a scene told before one that comes earlier in the film, except the explanations after the reveal.
  Major.
- No conclusion, or one without the outline's message. Major. A message that does not come from what the character did and
  lost, a slogan, or "the director wanted" without a claim that proves it. Major.
- An ending with an objection answered, a film recommended, or a vague question ("what do you think?"). Minor.
  A "like, subscribe" list, a "next video" promise, a channel plug (Instagram, other channels) or "thanks for watching".
  Major.
- Written-only structures: an aside between commas ("Fight Club, David Fincher's film, is..."), a colon or
  semicolon, a list of three or more names in one sentence, passive voice. Major when it breaks the flow.
- Voice traps: digits, "$", "%", abbreviations, parentheses, homographs a voice may misread, slang a voice mangles
  ("bro"). Minor.
- Delivery marks: more than one [beat] in a scene, a [beat] that is not before a reveal, a mood switch that does not
  match the line. Minor.

Do a cold read: one line per minute saying what the viewer knows, what question keeps them watching, and whether
they are hooked, confused or bored. Every minute where they would be bored or confused, or where no question is open,
is a place they click away: flag it as "Drop-off risk" (major) with the scene id and a fix that puts something new
happening or a new open question there. Also flag as major: the minute right after the intro starting slow, or no big
turn near the middle (40-60% of the runtime).
For every major flag, the issue says what is wrong AND gives a spoken rewrite of the line ("-> fix: ...").
"critical" means only: a real-world fact that contradicts the claims or is not supported by any of them, a plot event
that contradicts the story summary, an invented quote, or defamation or legal risk. Opinions, reactions, jokes and
interpretations presented as opinions are never critical.
Return:
{"scores": {"hook": 0, "clarity": 0, "stakes": 0, "curiosity_gaps": 0, "pacing_variety": 0, "specificity": 0,
            "originality": 0, "factual_traceability": 0, "ending_payoff": 0, "human_voice": 0,
            "spoken_flow": 0, "story_drive": 0, "scenes_not_summary": 0},
 "coldRead": ["0:00-1:00 ..."],
 "flags": [{"sceneId": "03", "severity": "critical|major|minor", "issue": "... -> fix: ...", "resolved": false}]}
