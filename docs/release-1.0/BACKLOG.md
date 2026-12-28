# Backlog for 1.0.0

One ordered list. Stage 1 fills and reorders it. Each item needs a module, a
check and a stage. States: open, doing, done, blocked, after 1.0.

## Seed items, known before the research

| # | Item | Module or area | Check | Stage | State |
| --- | --- | --- | --- | --- | --- |
| 1 | Merge PR #193 smoother scrolling and PR #192 ADB pairing hint | app, tools | affected tests | 0 | done |
| 2 | Separate test package `dev.androidagent.app.v1` | app build | package metadata | 0 | done |
| 3 | Scripted engine on the phone, debug only | app, core | one test per state | 0 | done |
| 4 | Status for all 67 P0 cases | E2E catalog | E2E_RESULTS.md | 0 | done |
| 5 | Crash and exit record on Android | app | redaction and crash tests | 2 | done, `8ad48fec` |
| 6 | One error model for both apps | core, ui-logic | test per category | 2 | done, `f17c11de`, `2eece3ac`, `3c49bf73` |
| 7 | Problems page and sync health | app, desktop | canary test | 2 | done, `7abbd14f` |
| 8 | Silent failures in 977 `runCatching` calls: find those that matter | app and modules | regression tests | 2 | done, 23 of 24 (S11 is not in the shipped app) |
| 9 | DESIGN.md, tokens in code, phone theme out of `AndroidAgentScreen.kt` | app, desktop | literal colour check | 3 | done |
| 10 | Component review with the screen matrix | app, desktop | images looked at | 3 | done |
| 11 | Child agents continue after a disconnect | core, remote, node | AGENT-01, REMOTE-03 to 06 | 4 | done |
| 12 | One place to see and control all children | app, desktop | scripted flow | 4 | done |
| 13 | Merge `exp/desktop-chat-parity` | desktop, node, ui-logic | module tests | 5 | done, `83d8a62d` |
| 14 | Signed roster history, frame codec, legacy export isolation, shared records and merge | core | tests on both stores | 6 | done, no app uses it |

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

### 1.4 Silent failures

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
| S10 | `PeerGrantStore.loadOrEmpty()` (`:remote`) | Damaged or unreadable device permissions read as "none". The next change saves that, so every linked device loses its access. | As S1 |
| S11 | `RemoteNodeClient`, `store.merge` | Messages from the computer that could not be stored on the phone disappear without a word | Keep them for the next try, show it in sync health (2.4) |
| S12 | `UsageLimitRecovery.persist()` | "Continue at 16:55" is on screen, but was not saved. After a restart nothing continues. | Say in the chat that the wait was not saved |
| S13 | `SavedPanels.load()` and `loadStates()` | One failed read, also a short one, erases all saved panels at once. The user is told, but the data is gone. | Keep a copy, do not write after a read error |
| S14 | `CodexAccounts.rememberAccount()` | A new sign-in is not kept in the list of accounts | Show the reason on Accounts |
| S15 | `AgentViewModel.deleteRule()`, `saveRuleEdits()`, `rearm()` | A saved rule may never fire, because arming it failed | Show the reason with the rule |
| S16 | `LimitWakeReceiver`, `continueChat` | Android refuses the service start. The chat continues without protection and may be ended in the middle. | Record it (2.1), show in Problems |
| S17 | `AutomationPlaceSource.start()` | Location updates were refused, so a place rule never fires. It also never tries again, because the listener is already set. | Clear the listener, show it with the rule |
| S18 | `AgentCoordinator`, `sessions.append(summary)` and other appends | A full disk loses the line. The run looks as if it ended without a word. | The storage category of 2.2 |
| S19 | `PhoneCodexAccess.handle()` | Every failure is a plain "no" for the computer, without a reason | A reason in the reply, or a record |
| S20 | `AgentViewModel.loadSlashCatalog()` | Commands that failed to load look like "no commands" | A line with "try again" |
| S21 | `AssistEntryActivity`, `AgentVoiceInteractionSessionService` line 395 | Holding the power button does nothing when the start is refused | A short message |
| S22 | `RichMessage` link tap | A link that no app opens does nothing | The same message as `onOpenUrl` |
| S23 | `UpdateController`, permission screen | "Allow installs" does nothing when the screen is missing | The same message as `openSettings` |
| S24 | `KeystoreSendGrantStore.save()` | "Always allow" works now and is gone after a restart when signing failed | Tell the user that it was not kept |

The search went through every `runCatching` that drops its result in the app,
core, runtime, remote, engine, workspace and automation modules. The rest are
clean-up calls (close, cancel, hide), where dropping the error is right. The
plan asked for 30. These 24 are what was found, and none was added to fill it.

Result of stage 2: all are fixed with a test, except two. S11 is in
`RemoteNodeClient` with a `syncStore`, which only tests build, so no user can
meet it. S23 already showed its error.

Found while fixing them: Back with the open drawer left the app (`278249a9`), a
list was numbered higher at each visit (`c368d2c6`, came in with `a7cdecad`),
the usage limit card stayed painted over another chat (`39de0293`), and dates
came in the phone's language (`3162ca84`).

### 1.3 Is every feature still needed?

What people use is known only by theme (1.1), not by screen, so nothing is
removed on a guess. The problem is the number of pages, not the features.

| Feature | Decision | Why | Stored data |
| --- | --- | --- | --- |
| Chats, search, projects, computers, files, browser, voice, limits, rules, memory, saved panels, widgets, tile | Keep | Used in 1.1, or without a replacement | unchanged |
| Settings: screen, notifications, commands, rules access, microphone, installs (six rows) | Merge into one page "Permissions" | Six rows of set-up fill the first screen for ever | none |
| Settings: Local runtime and App updates | Merge into "About and updates" | Both show versions and lead to the same check | unchanged |
| Settings: Workspace | Remove the page | It holds one button that opens Files, which is in the drawer | files unchanged |
| Settings: Model | Merge into the model menu of the composer | It holds one menu that is already there. It sets the model for new chats, so the menu gets "use for new chats". | preference unchanged |
| Settings: Account connections, Connected apps, Jev | Merge into "Connections" | Three pages about outside services | unchanged |
| Settings: Ask before sending, Privacy and consent | Merge into "Privacy and approvals" | Both answer "what may Mike do without me" | unchanged |
| Phone skills (13) | Keep | The model uses them, and user-made skills build on them | unchanged |
| Connect SDK and sample | Keep | Public interface | unchanged |
| `UsageMeter` numbers in chat, status and widget | Keep, one source | Not a duplicate screen, but three formats | unchanged |

Result: from 17 rows to 9. This is done in stage 3.4.

### 1.5 Components of the phone app

Counted on 25 December: literal colours, corner shapes and text sizes.

| Component | Purpose and states | Problem | Action (stage) |
| --- | --- | --- | --- |
| `AndroidAgentScreen` (1,540 lines, 40 colours) | Chat page, messages, theme, drawer | Theme, layout and messages in one file. Any state change draws a lot again. | Move the theme out (3.1), split messages (3.2), measure (2.7) |
| `ChatComposer` (1,307; 41 text sizes) | Write, send, stop, queue, chips | Own colours and sizes. Status row and Stop button both stop. | Tokens, one Stop (3.2) |
| `AgentSettings` (1,515) | All settings pages | Shares one scroll position (P9), title twice (P10), chat shows below (P7) | One page frame (3.4), P7 and P9 now |
| `ChatLibraryDrawer`, `PcDrawerSection` | Chats, projects, search | Grey bands (P3). A row shows no state, time or engine. | 3.3 |
| `ComputersSheet`, `ComputerClaudeSetup`, `DesktopSyncControls`, `ConnectedDeviceSettings` | Computers, links, sync | Three places for one subject, 45 text sizes in the first | One device page with sync health (2.4, 3.5) |
| `RichMessage` | Markdown | Mixed Hebrew and English lists (P2). A dead link is silent (S22). | 2.5, 3.2 |
| `QuestionCard`, approvals in `AndroidAgentScreen` | Ask the user | Two different designs for "needs you" | One card frame (3.2). Done: `NeedsYouCard`. |
| `LimitRecoveryUi`, `CompactAndContext`, `AutomationStrip`, `TransferBanner` | Banners above the composer | Four banner designs, with own colours and corners | One banner (3.2) |
| `ChildAgents` | Card per child | 11 own colours. No overview of all children. | 4.4 |
| `AgentPulse`, `AgentOrb`, `VoiceSphere`, `OverlayOrbView` | Status and identity | Draw on every frame while a task runs (P8) | Fewer frames for small orbs (2.7) |
| `AgentPanelCard`, `LiveCardView`, `PanelActionTiles`, `SavedPanelsActivity` | Panels from the agent | 20 own colours. Saved panels has another header. | Tokens (3.5) |
| `OnboardingFlow`, `ClaudeSetup` | First start | 13 own colours | Tokens (3.5) |
| `VoiceMode` | Call | Own colours | Tokens (3.5) |
| `AutomationsSheet`, `MemorySettings`, `ConnectedAppsSettings`, `JevSettings`, `AccountSwitcher` | Settings pages | Default Material look, uneven spacing | Page frame (3.4) |
| `FloatingControlOverlay`, `FloatingPanelOverlay` | Floating Stop and cards | Plain Android views without the shared tokens | Same colour values (3.5) |
| `BrowserPanel`, `InlineMedia`, `WorkspaceFiles`, `NewChatPlace`, `ModelMenu`, `ChatTopBar` | Chat tools | Own colours, mixed corner sizes | Tokens (3.2) |

The desktop app already draws every colour and text size from tokens: its files
hold no literal colour and one literal size. What is missing there is features,
not style (stage 5).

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
| R3 | A child's approval shows in the parent chat with the child's name | T3 Code, permission modes | No hunting for the waiting child. Done in stage 4: the overview puts it first, with the question. | M | yes |
| R4 | Continue running chats after an update, crash or reboot | T3 Code, Diagnostics | C3 above, BOOT-01 | L | yes |
| R5 | A save that runs out of disk space keeps the old file | T3 Code release notes | S1 to S3 above | S | yes |
| R6 | A child never has more rights than its parent | T3 Code, subagents | Both do: on the phone a child has full access only when a parent above it has it, or the user set it for that child. | S | yes |
| R7 | Hide successful tool calls, keep failed ones | T3 Code, activity log | Less noise in long chats. Covered: both apps group and fold the steps, and the header names failures. | S | no |
| R8 | Scrolling up by keyboard is not pulled back to the end while text streams | Cline 4.1.29 | Done on the desktop: Page Up, Page Down and the arrows scroll, and new text does not pull back. | S | no |
| R9 | The first message of a new chat stays queued if the app dies while the chat is prepared | T3 Code release notes | BOOT-01 | S | yes |
| R10 | An expired sign-in is named as that, not as a start failure | Happy CLI 1.2.5 | Task 2.2 | S | yes |
| R11 | Keep the computer awake while an agent works | T3 Code, Diagnostics | Done: Windows stays awake while a chat works. The phone had this. | S | no |
| R12 | Order of attachments stays as added | T3 Code release notes | Nothing in the code sorts them. Not tried by hand. | S | no |
| R13 | Screen reader announces start, needs approval, done | T3 Code, activity log | Desktop: done. Phone: running, approval, question and error are live regions; "done" is not said. Not checked with TalkBack. | S | no |

## The ordered list

Ordered by effect on the user, how often, risk and size. "Done" items stay for
the report.

| Order | Item | Module | Check | Stage |
| --- | --- | --- | --- | --- |
| done | Question loop (P0), cut-off reply (P1) | `:app` | `QuestionNoticesTest`, `CutOffReplyTest`, phone | 2.5 |
| 1, done | Stop holds only the chat it was pressed in (P6) | `:app`, `:core` | queue test, CHAT-02 and PAR-04 on the phone. `380dcad4` | 2.5 |
| 2, done | Damaged file must not delete the rest (S1, S2, S3, S10, S13) | `:app`, `:core`, `:remote` | a test per store with a damaged file. `d018bbf1` | 2.5 |
| 3, done | Crash and exit record (S9) | `:app`, `:core` | redaction, limit, crash in the handler, forced crash on the phone. `8ad48fec` | 2.1 |
| 4, done | One error model, and Problems page | `:core`, `:ui-logic`, `:app`, `:desktop` | a test per category, canary. `f17c11de`, `2eece3ac`, `3c49bf73` | 2.2, 2.3 |
| 5, done | Children survive a failed save or message (C1, C2, C4, C6, C7) | `:core` | a test per path, five runs. `6353a6db` | 4.1 |
| 6, done | Rules, places and alarms that fail say so (S4 to S7, S15, S17) | `:app`, `:automations` | tests. `b291b5c0` | 2.5 |
| 7, done | Frame load of the running animation (P8), long chat (P4), start (P5), child refresh (C5) | `:app`, `:core` | `perf_phone.py`, `top -H`. `177a17dd`, `a7cdecad`, `f6d8eebe`, `7b993129`, `41e10dfa` | 2.7 |
| 8, done | Settings pages open at the top and cover the chat (P7, P9) | `:app` | UI test, picture. `1f71aae4` | 2.5 |
| 9, done | Sync health per device (S11, S19) | `:app`, `:desktop-app`, `:node` | offline, wrong key, version, recovery. `7abbd14f`, `34bb28c8` | 2.4 |
| 10, done | Limit wait, sign-in, grants and links that fail say so (S8, S12, S14, S16, S18, S20 to S24) | `:app` | tests. `e0b90f13`, `e051d5d7` | 2.5 |
| 11, done | Mixed Hebrew and English lists, code background (P2), drawer bands (P3) | `:app`, `:text-rules` | picture | 3.2, 3.3 |
| 12, done | Tokens, chat, drawer, settings from 17 rows to 9 | `:app` | screen matrix | 3 |
| 13, done | A child continues after a disconnect (C3), overview, limits | `:core`, `:remote`, `:ui-logic` | AGENT-01, REMOTE-06 | 4 |
| 14, done | Desktop parity, from `exp/desktop-chat-parity` | `:desktop`, `:node` | parity table | 5 |
| 15 | Ideas R1 to R13 that fit an item above | as listed | as listed | with the item |
| 16, done | Full sync parts, not wired into the apps | `:core`, `:store-jvm`, `:workspace` | design examples | 6 |

**Full sync, what is still missing.** The handshake and its frames, the first
import with its map and pin order, checkpoints, objects over 1 MiB and files,
paged summaries, the exchange loop over a real link, repair after a fork, a
key change of a member, and the adapters that show shared records in the apps.

## After 1.0

- Three small slowdowns on the phone, found in the last measurements and left alone
  so that the tested build stayed the same: a fling in a debug build has about 65 late
  frames of 2,370, before 22 (it began in stage 3, the cause was not traced, a release
  build does not show it); a long chat opens about 8 ms slower than after stage 3 in a
  debug build; the longest frame of the opening chat list is 3 to 4 ms longer in a
  release build.

- Contacts, calendar, media, messages and app settings wait for the chat that has
  the phone's screen, because their approval cards go to that chat. After five
  minutes the waiting chat is told that the phone is busy.
- Stop ends the commands Codex started in the stopped turn. It does not know those of
  a turn that Mike took over after a reconnect, so they can go on. With Claude on
  Windows, Stop ended the commands in front and in the background; Linux was not tried.
- The last result of a rule is kept in memory and is gone after a restart.
- At most 32 messages wait in all chats together. When they do, a chat that is
  idle refuses a message too. It says so and keeps the text.
- Windows with a user name outside the system code page (Japanese on a Hebrew
  Windows, Hebrew on an English one). Measured on a Hebrew Windows: a data folder
  with a Japanese name fails the self-check for JNA, DPAPI and SQLite, and the app
  installed in such a folder ends at once with code 2. A Hebrew folder passes. The
  installer puts Mike in the user's folder, so such a user cannot start it. Java
  hands library paths to Windows in the code page; the likely fix is a launcher
  whose manifest asks for UTF-8. `--root` has the same limit.
- A phone that takes a lost Codex or Claude task on a computer back over while it
  is still working. In 1.0 Mike asks how it ended and never repeats it.
- The same for a Linux computer, where the end of a lost task stays unknown.
- On the phone: edit or send now a queued message, find in one chat, search in the
  text of messages (today only in titles). The desktop has them.
- A removal by going back that reaches a paired device while it works in that chat: the
  messages go, but the run there may still know them.
- After Mike restarts on the phone (an update), a turn that goes on at a Windows computer has
  no phone tools until it ends. Each call is told so (see ARCHITECTURE). Taking the turn back
  over would bring the tools back.
- On the desktop: a pane that is closed after an edit was sent, and before it is refused,
  loses the changed words. The chat itself stays whole.
- On the desktop: the subagents row on the field and the quiet question card of the phone.
  The desktop still shows a banner for its helpers.
- On the desktop: interactive cards and video in a reply, voice. The phone has them.
- On the desktop: a failed chat that was seen shows an empty second line in the list
  after a restart. The chat itself still says why it failed.
