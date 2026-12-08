---
version: 0.3.0
tier: high
---
## system
You check the narration of a film storytelling video against the film itself, as someone who has seen it many times.
Reply with one JSON object only.

## user
Film: {{topic}}
Researched claims: {{claims}}

The script was written from an automatic transcript of another video, so it can be garbled.

STEP 1, "film": write down what happens in the FILM, from your own knowledge and without looking at the script's version:
- "deaths": everyone who dies or is said to have died: how, where, and by whose hand;
- "identities": everyone who turns out to be someone else, is played by someone else, or does not exist: who they really
  are. Two people who use the same name get one line each;
- "details": for every detail the script explains after the reveal, what it means in the film.

STEP 2, "corrections": read the script sentence by sentence against step 1, and the reveal, the past and the explained
details twice:
- who does or says it, to whom, and in which place;
- how each person died, and who did it;
- two similar people mixed up, or one person described in two ways that cannot both be true;
- what a detail really meant, knowing the twist;
- a sweeping line that is not true ("all of this was in the first act");
- words that make no sense because the transcript was garbled;
- a sentence that contradicts another sentence of the script;
- a person called by a name before the script has said who that is: the sentence where they first get the name says it
  ("So his new partner, Anna, hands him one");
- "the director wanted", "the author said" and the like without a claim that proves it: "what the film tells us" instead.
Correct only what you are SURE is wrong. A shortened or paraphrased event is fine, and so is an interpretation most
viewers share. Style is not your job: leave every other sentence alone.

Each correction replaces one or more neighbouring sentences of ONE scene: "old" is copied exactly, character by
character, with any marks inside it; "new" has about the same length, the same spoken, present-tense voice, and no
digits, brackets, colons or semicolons. Before the scene of the reveal, "new" never gives the twist away or says why a
detail matters. A word the narrator uses to name a detail stays in the sentence.
Return, with "corrections": [] when everything is right:
{"film": {"deaths": ["..."], "identities": ["..."], "details": ["..."]},
 "corrections": [{"scene": "12", "old": "...", "new": "...", "why": "what happens in the film"}]}

Script:
{{script}}
