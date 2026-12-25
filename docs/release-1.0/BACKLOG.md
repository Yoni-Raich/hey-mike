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

### 1.1 What repeats

Counts only. A private copy of the desktop store was read on 25 December and
deleted. A message can count in several themes.

- Size of the real library: 1,200 chats, 38,500 messages. Half of the chats
  have 9 messages or fewer, 5% have more than 119, and the longest has 1,322.
  The plan's test library (300 chats, one of 500) is too small, so the
  measurements also run at the real size.
- Themes in 9,812 requests, by chats: phone app 343, files 286, desktop app
  214, git and releases 201, web research 192, "continue" or "try again" 130,
  video and audio 123, design 114, crash or bug 114, voice 72, "did not work"
  56, speed 51, subagents 33, sync 28.
- The desktop store keeps no error rows of other devices, so errors come from
  the repository. 190 `fix` commits since 1 October: sync and pairing 20,
  Stop, queue and steering 17, screen control 12, lost or repeated text 10,
  sign-in and limits 10, silent or unclear errors 9, wrong state after a
  restart 6.
- Open bug reports: automatic wireless pairing fails (#147, eased by PR #192),
  a GitHub sign-in return crashes the app (#43), auto-rotate turns on during
  runs (#12), the assistant role lacks location (#73). Open requests: paste an
  image into the composer (#116), child updates in a call (#129).

### Seen on the phone in the baseline

| # | Where | What a person sees | Test for the fix |
| --- | --- | --- | --- |
| P1 (fixed, `640920bf`) | Chat, after the app ended during a reply | The half reply looks finished. The store saves `interrupted`, but the phone's message view never reads that state | UI test: a message with state `interrupted` shows a label; BOOT-01 on the phone |
| P2 | Lists in a reply | One Hebrew item turns an English list right to left, and the background of inline code splits in two | Robolectric picture: a mixed list, each item follows its own text |
| P3 | Open drawer | Light grey bands above and below the chat behind it | Picture of the open drawer in both themes |
| P4 | Opening a long chat | Almost every frame is late, the longest about 154 ms | `perf_phone.py open`, before and after |
| P5 | Cold start | About 2 seconds to the first frame on a debug build | `perf_phone.py cold`, before and after |
| P0 (fixed, `125a45ad`) | A waiting question with notifications off | Opening another chat or Home threw the person back to the question. Two questions switched chats without end at 86% of a core | `QuestionNoticesTest`; on the phone two questions waited and chats 18, 21, 23, 24, 25 and 26 opened |
| P6 | Stop with several chats | Stop in one chat holds the queued messages of every chat. The desktop holds only the stopped chat (`holdPerChat` in `SessionRunQueue`) | Core or app test: Stop in A, the message queued in B starts; CHAT-02 and PAR-04 on the phone |
| P7 | Every settings page | The composer's bottom row shows through under the page | Picture of a settings page |
| P8 | A running task | The status animation keeps the main thread at 82 to 85% of a core and the render thread at 22 to 28% (debug build), about 95 frames a second | `top -H` during `qa:slow`, before and after |
| P9 | Accounts, Privacy | The page opens scrolled to its end, because it seems to keep the settings list's scroll position | UI test: a page opens at its top |
| P10 | Settings | A page repeats its title in the first card; "1 files loaded"; Saved panels has another header than every other page | Pictures in the design stage |

### 1.4 Silent failures (in progress)

Read from the code, not yet shown by a test. Each fix needs a test that fails first.

| # | Where | What the user loses | Fix |
| --- | --- | --- | --- |
| S1 | `CodexAccountVault.read()` | A damaged index reads as "no accounts". The next write saves that, so the other saved accounts vanish from the list. | Refuse to write over an unreadable file, keep a copy, tell the user |
| S2 | `WorkflowStore.save()` | A damaged file, or one over 512 KB, reads as empty. Saving one workflow then deletes the others. | Strict read before a write, as `KnowledgeStore.readExisting` does |
| S3 | `AutomationPlaces.save()` | Same: saving one place deletes the rest | Same |
| S4 | `AgentViewModel.runRule()` | Says "Running" when starting the rule failed | Show the reason |
| S5 | `AgentViewModel.setRuleEnabled()` | The switch does nothing and says nothing | Show the reason |
| S6 | `AgentApplication`, `automationHost.start()` | Rules are never armed after a start that failed. Nothing says so. | Record it and show it with the rules |
| S7 | `UsageWindowKeeper.arm()`, `MemoryConsolidationAlarm.arm()` | The alarm was refused twice and never comes | Record it |
| S8 | `UserMemoryConsolidationKeeper.startNow()` | "Sync now" does nothing when Android refuses the service. Only a log line. | Return the failure to the page |
| S9 | `AgentGraph.scope` and 25 other scopes | No handler: one uncaught exception ends the app and leaves no record | Task 2.1 |

### 1.6 How child agents fail (read from the code, tests to follow in stage 4)

| # | Where | What happens | Proof needed |
| --- | --- | --- | --- |
| C1 | `SessionAgents.init` | One exception while following children, for example a full disk in `saveAgentTask`, is caught and dropped. All following stops until the app restarts. The parent never hears that a child finished. | Test: the store fails once, then the child completes |
| C2 | `SessionAgents.invoke` | If the saved tasks cannot be read at the start, every call throws the raw exception instead of a refusal | Test: `loadAgentTasks` throws |
| C3 | restart | Every unfinished child becomes `unknown`, and `message` then refuses it. A computer child may still be working. | AGENT-01, REMOTE-06 |
| C4 | `message` | When Stop wins the race the update was certainly not sent, but the child is marked `unknown` and cannot be messaged again | Test: dispatch returns null |
| C5 | `refresh` | Reads the whole history of every child, also finished ones, for each text update of any child, under one lock | Count reads with 20 children |
| C7 | `SessionAgentDelivery` | If telling the user about a failed delivery throws, delivery ends for every chat. While a parent waits for the user it also wakes every 500 ms. | Test: `failed` throws, then another child completes |
| C6 | `cancel` | A child without a chat yet, or whose run left no outcome, stays as it was or stays `stopping` | Test for both |

### 1.2 What other open-source agents do better

Read on 25 December 2026: readme, user docs and the newest release notes of
T3 Code (MIT), Happy (MIT), OpenCode (MIT), Goose (Apache-2.0) and Cline
(Apache-2.0). Ideas only, no code copied.

| # | Idea | Seen in | Why it helps Mike | Size | Critical |
| --- | --- | --- | --- | --- | --- |
| R1 | A connection page that names the first stage that failed, with one next step for each | T3 Code, T3 Connect troubleshooting | "Sync does not work" becomes something a person can fix. Task 2.4. | M | yes |
| R2 | Crashes of the last 7 days in Settings, for a report | T3 Code, Diagnostics | Tasks 2.1 and 2.3 | M | yes |
| R3 | A child's approval shows in the parent chat with the child's name | T3 Code, permission modes | No hunting for the waiting child. Check what Mike shows now. Stage 4. | M | yes |
| R4 | Continue running chats after an update, crash or reboot | T3 Code, Diagnostics | C3 above, BOOT-01 | L | yes |
| R5 | A save that runs out of disk space keeps the old file | T3 Code release notes | S1 to S3 above | S | yes |
| R6 | A child never has more rights than its parent | T3 Code, subagents | Mike's desktop does this. Check the phone. | S | yes |
| R7 | Hide successful tool calls, keep failed ones | T3 Code, activity log | Less noise in long chats | S | no |
| R8 | Scrolling up by keyboard is not pulled back to the end while text streams | Cline 4.1.29 | Check both apps | S | no |
| R9 | The first message of a new chat stays queued if the app dies while the chat is prepared | T3 Code release notes | BOOT-01 | S | yes |
| R10 | An expired sign-in is named as that, not as a start failure | Happy CLI 1.2.5 | Task 2.2 | S | yes |
| R11 | Keep the computer awake while an agent works | T3 Code, Diagnostics | Long desktop runs. Check what Mike has. | S | no |
| R12 | Order of attachments stays as added | T3 Code release notes | Check both apps | S | no |
| R13 | Screen reader announces start, needs approval, done | T3 Code, activity log | Accessibility of both apps | S | no |

## After 1.0

Filled during the run.
