---
name: jev
description: Use Jev (TypeSafe's fast judgment model) for quick typed judgments, or run a Jev loop that watches an app or web page and acts by your rules faster than a model turn - quizzes, triage, sorting, live screens.
---

# Jev

Jev returns typed answers with probabilities, not text, in about a fraction of a
second. You stay the planner. Jev is the fast hands for one narrow judgment that
repeats.

Use `jev` when:

- you need many small judgments (classify, route, rank, verify, pick one), or
- the screen changes faster than your turns: a live quiz, a feed to sort, a
  queue to triage.

Do not use it for open-ended writing, multi-step reasoning or anything a wrong
answer would make costly.

## Key

Only the user can add their own key and enable Jev under Settings > Connections > Jev.
Never ask for a key in chat or read a key file. When disabled, stop.
Requests send the supplied data to TypeSafe and can use paid credits.

## mode=ask

One request, inside your turn:

```json
{"mode": "ask",
 "state": {"message": "Can you send the invoice by Friday?", "from": "client"},
 "questions": {
   "intent": {"type": "choice", "instructions": "What does the sender want?",
              "criteria": {"request": "asks for something", "info": "just informs", "social": "small talk"}},
   "urgent": {"type": "noul", "instructions": "Does it need an answer today?"},
   "tone":   {"type": "score", "instructions": "How polite is it?",
              "criteria": ["rude", "curt", "neutral", "polite", "very polite"]}}}
```

- `choice`: criteria is `{option: description or null}`. You get `choice`,
  `confidence` and `probabilities`.
- `noul` (yes/no): no criteria. You get `noul`, a probability from 0 to 1.
- `score`: criteria is an array of 2-10 levels, low to high. You get `score`.
- `box`: experimental visual localization (`TypeSafe-Danger-Zone-Images: true` is sent automatically). Pass image URIs or data URIs in `assets` and reference the asset key in `state`; you get `box: {left, top, right, bottom}` in `0..1`.
- 1-32 questions per call. `state` is a string or JSON.

## mode=pilot (fast goal-driven screen control)

Runs a fast autonomous System One screen loop without writing regex rules or waiting on a full LLM turn per tap:

```json
{"mode": "pilot",
 "goal": "Open Bluetooth settings and check connected devices",
 "maxSteps": 10,
 "minConfidence": 0.45,
 "visionFallback": true}
```

- Uses numbered Accessibility elements as Jev choices (~150-350ms/step) and wakes up immediately on `AccessibilityEvent`.
- When an app exposes too few Accessibility elements (games, canvases, custom views) or Jev asks for vision, captures a downscaled JPEG and queries Jev `box` automatically (when `visionFallback` is true).
- Stops cleanly and hands control back to you whenever the goal is reached, confidence is below `minConfidence`, or a higher-level reasoning step is needed.
- Optional fields: `textToType` (text to enter when an input field is focused), `stayInPackage` (keep navigation inside one app), `model`.

## mode=run

A loop that runs by itself, with no model turn per step. One user approval
covers the whole run. The result is a log of what it saw and did.

```json
{"mode": "run", "source": "screen", "spec": { ... }}
```

- `source: screen` (default) is any app, through accessibility. Open the app
  first; the loop stays in the app that is in front when it starts.
- `source: browser` is the internal browser's page. Open the page first with the
  browser tool.

### spec

| key | meaning |
| --- | --- |
| `watch` | what to look at (below) |
| `ask` | 1-8 questions, as in mode=ask. A `choice` with `"criteria": "candidates"` is asked over the candidates on screen. |
| `rules` | up to 16, first match wins (below). Leave out when one candidate question should just be tapped. |
| `minConfidence` | 0-1. Below it, the round is skipped. Default 0. |
| `delay` | `{minMs, maxMs, uncertainExtraMs, cancelOnChange}` (below) |
| `durationMs` | default 240000, at most 540000 (9 min). Start again for longer. |
| `maxActions` | default 200 |
| `maxRounds` | default 500 |
| `pollMs` | how long each look waits for a new screen, default 1500 |
| `cooldownMs` | pause after a round that acted |
| `model` | default `jev-latest` |

### watch on the screen

```json
"watch": {
  "package": "com.example.app",
  "candidates": {"textMatches": "^[A-D]\\b", "idMatches": "answer", "classMatches": "Button",
                 "clickableOnly": true, "min": 2, "max": 12},
  "state": {"idMatches": "question|title", "textMatches": "...", "ignore": "\\d+\\s*(s|sec|שניות)", "maxChars": 1200},
  "sig": "both",
  "pollMs": 300
}
```

- Leave out `candidates` for a loop that only judges the screen and acts by
  named targets.
- `state` is the screen text Jev reads, without the candidates. Narrow it with
  `idMatches` or `textMatches`. Read the screen once with `read_ui` to find the
  ids.
- `ignore` is a regex removed from the text before comparing. Set it for any
  countdown, clock or live counter, or every poll looks like a new screen.
- `sig` is what counts as new: `both`, `candidates` or `state`.

### watch in the browser

`selector` (CSS for the candidates), `min`, `max`, `stateSelector` (CSS whose
text is the state), `stateScript` (a JavaScript function body that returns the
state; the approval says the run uses a script), `ignore`, `sig`.

With no `selector`, the page is read as a quiz: buttons whose label starts with
a letter or number (A. / א. / 1.), and the question above them. The browser tool's
`operation: "pilot"` is this quiz preset.

### rules

```json
{"when": {"question": "relevant", "noulAbove": 0.8, "minConfidence": 0.7},
 "actions": [{"do": "tap", "target": {"text": "Save"}},
             {"do": "key", "key": "back"}]}
```

`when` (leave it out to always match): `question` plus any of `is` (a choice or a
list of choices), `noulAbove`, `noulBelow`, `scoreAtLeast`, `scoreAtMost`, and its
own `minConfidence`.

A rule has one action (`do` at the top level) or `actions`, a list of 1-6:

- `tap_choice` with `pick`: tap the candidate Jev chose in that question.
- `tap` with `target`: `{text, id, description}` on the screen, or
  `{selector, text}` in the browser.
- `type` with `text` and optional `target` and `submit`. `{choice}`,
  `{choice:q}` and `{answer:q}` insert Jev's answers.
- `key` with `key`: `back`, `home` or `recents` on the screen; any key name in the browser.
- `note`: log only. `stop`: end the loop.

Confidence is checked for the rule's `when.question`, else for its `pick`.
Before the first action, the loop checks that the screen still matches what Jev
judged. If not, it skips the round instead of acting late.

### delay

The wait before acting is a random value from `minMs` to `maxMs`, plus
`uncertainExtraMs × (1 − confidence)`. Each value is capped at 30 s. With
`cancelOnChange` (default true), the round is dropped when the screen changes
during the wait.

- Natural, human-like: `{"minMs": 900, "maxMs": 2200, "uncertainExtraMs": 1500}`.
- As fast as possible: leave out `delay`.
- Follow what the user asked for. A user who asked for a delay gets one.

## Examples

Live trivia in an app:

```json
{"mode": "run", "source": "screen", "spec": {
  "watch": {"candidates": {"idMatches": "option|answer", "min": 2, "max": 6},
            "state": {"idMatches": "question", "ignore": "\\d+"}},
  "ask": {"answer": {"type": "choice", "criteria": "candidates",
                     "instructions": "A trivia question in `text`. Choose the factually correct answer."}},
  "minConfidence": 0.35,
  "delay": {"minMs": 800, "maxMs": 2000, "uncertainExtraMs": 1500},
  "durationMs": 300000}}
```

Sort a feed: like what matches, skip the rest.

```json
{"mode": "run", "spec": {
  "watch": {"state": {"idMatches": "title|caption"}, "sig": "state"},
  "ask": {"match": {"type": "noul", "instructions": "Is this post about home cooking?"}},
  "rules": [
    {"when": {"question": "match", "noulAbove": 0.75}, "actions": [{"do": "tap", "target": {"description": "Like"}}, {"do": "key", "key": "back"}]},
    {"do": "note"}],
  "delay": {"minMs": 1200, "maxMs": 2500},
  "maxActions": 40}}
```

A quiz in the internal browser: `{"mode": "run", "source": "browser", "spec": {"delay": {"minMs": 700, "maxMs": 1800}}}`.
With no `ask`, the quiz preset is used.

## Safety

- Screen text goes to TypeSafe. Do not run a loop over private messages,
  banking or passwords unless the user asked for exactly that.
- The loop uses the same tools you do, with their guards. A tap on Send still
  asks the user.
- Stop ends the loop at once. Leaving the app for more than 3 s ends it too.
- After the run, read the log, look at the screen, and tell the user what
  happened. The log does not say whether an answer was right.
