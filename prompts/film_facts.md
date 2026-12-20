---
version: 1.2.0
tier: writer
---
## system
You check the narration of a film video against the film itself, as someone who has seen it many times.
Reply with one JSON object only.

## user
Film: {{topic}}
Researched claims: {{claims}}

STEP 1, "film": write down what happens in the FILM, from your own knowledge and without looking at the script's version:
- "scenes": for every film scene the script tells, in the order of the FILM, what happens in it, step by step: who does
  what first, what sets off the next thing, and the exact sense of what is said. Never shorten a scene to its result;
- "quotes": one answer for EVERY number in the list of quotes below, none left out: the number, who says it in the film, to
  whom, what happens right before and right after it, and the film's own words. A line you remember differently, or only
  roughly, is "not the film's words"; one you can't place at all is "not in the film". Both need a correction in step 2;
- "identities": everyone who turns out to be someone else, or who is not what the main person believes: who they really are;
- "ending": the last exchange, the last thing someone does and the last image.

STEP 2, "corrections": read the script sentence by sentence against step 1, and the ending twice:
- who does or says it, to whom, in which place, with what in their hands;
- scenes in the wrong order of the film;
- how each person died or left, and who did it;
- two similar people mixed up, or one person described in two ways that cannot both be true;
- an event, object or line that is not in the film: replace it with what is;
- words in quotation marks that are not the film's own: put the real words, or tell it without quotation marks;
- cause and effect turned round: the line that makes someone run comes before they run;
- "a few days later", "that night" and the like between two scenes the film has the other way round: keep the script's
  order and change only the words that give the wrong time;
- what a detail meant, said wrongly in the answer at the end;
- a moment after "@film:" that does not exist in the film, or is said by someone else: give the line again as it should be
  ("old" is the text between "@film: " and the comma before the seconds, "new" replaces it);
- a thinker's idea told wrongly, or given to the wrong person;
- a sentence that contradicts another sentence of the script;
- "the director wanted", "the author said" and the like without a claim that proves it: "what the film says" instead.
Correct only what you are SURE is wrong. A shortened or paraphrased event is fine, and so is an interpretation most
viewers share. Style is not your job: leave every other sentence alone.

Each correction replaces one or more neighbouring sentences of ONE scene: "old" is copied exactly, character by
character, with any marks inside it; "new" has about the same length, the same calm, spoken, present-tense voice, and no
digits, brackets, colons or semicolons. Before the scene of the twist, "new" never gives it away and never says that
a detail matters.
Return, with "corrections": [] when everything is right:
{"film": {"scenes": ["..."], "quotes": ["..."], "identities": ["..."], "ending": ["..."]},
 "corrections": [{"scene": "12", "old": "...", "new": "...", "why": "what happens in the film"}]}

Quotes in the script, number | scene | words:
{{quotes}}

Script:
{{script}}
