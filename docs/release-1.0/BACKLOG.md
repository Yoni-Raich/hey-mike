# Backlog for 1.0.0

One ordered list. Stage 1 fills and reorders it. Each item needs a module, a
check and a stage. States: open, doing, done, blocked, after 1.0.

## Seed items, known before the research

| # | Item | Module or area | Check | Stage | State |
| --- | --- | --- | --- | --- | --- |
| 1 | Merge PR #193 smoother scrolling and PR #192 ADB pairing hint | app, tools | affected tests | 0 | open |
| 2 | Separate test package `dev.androidagent.app.v1` | app build | package metadata | 0 | open |
| 3 | Scripted engine on the phone, debug only | app, core | one test per state | 0 | open |
| 4 | Status for all 67 P0 cases | E2E catalog | E2E_RESULTS.md | 0 | open |
| 5 | Crash and exit record on Android | app | redaction and crash tests | 2 | open |
| 6 | One error model for both apps | core, ui-logic | test per category | 2 | open |
| 7 | Problems page and sync health | app, desktop | canary test | 2 | open |
| 8 | Silent failures in 977 `runCatching` calls: find those that matter | app and modules | regression tests | 2 | open |
| 9 | DESIGN.md, tokens in code, phone theme out of `AndroidAgentScreen.kt` | app, desktop | literal colour check | 3 | open |
| 10 | Component review with the screen matrix | app, desktop | images looked at | 3 | open |
| 11 | Child agents continue after a disconnect | core, remote, node | AGENT-01, REMOTE-03 to 06 | 4 | open |
| 12 | One place to see and control all children | app, desktop | scripted flow | 4 | open |
| 13 | Merge `exp/desktop-chat-parity` | desktop, node, ui-logic | module tests | 5 | open |
| 14 | Signed roster history, frame codec, legacy export isolation, shared records and merge | core, node | tests on both stores | 6 | open |

## Findings from research

Filled in stage 1.

## After 1.0

Filled during the run.
