# Mike Desktop 2C: The Node (`:node`) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `LocalMikeNode`, the one implementation of `LocalNode` (`:node-contract`) on top of `:core`, in a new JVM module `:node`; a second new module `:node-conformance` with a shared fake engine and the one suite every node passes; and the additive changes in `:core` and the two engines that the node needs.

**Architecture:** The node owns everything a UI must not decide: chat status, the composer's state, delivery, queue holds, stops, picks, limits, permission, files. It is built from the classes the phone already runs (`SessionStore`, `SessionRunQueue`, `AgentRuns`, `AgentCoordinator`, `UsageLimitRecovery`, `SessionAgents`, `UserMemoryStore`, `CodexAccountVault`) and projects their state into the contract's `NodeState` and `ChatState`. Everything that differs between a phone and a computer comes in through one value, `NodePlatform`. This plan tests against a fake engine and a temporary store; the desktop's `NodePlatform` is built in plan 2E, and the phone moves onto the node in stage 3.

**Tech Stack:** Kotlin 2.1.0 on JVM 17, kotlinx-coroutines 1.9.0, kotlinx-serialization-json 1.7.3, JUnit 4.13.2, kotlinx-coroutines-test 1.9.0. No new library.

**Spec:** `docs/superpowers/specs/2026-12-07-mike-node-contract-design.md` (all of it, with "Amendments after plan 2A"), `docs/superpowers/specs/2026-12-07-mike-desktop-design.md` (sections 1 to 3a), `docs/superpowers/plans/2026-12-07-desktop-stage2-roadmap.md` (rulings 1, 8, 9, 10 and "For 2C Node"). Facts about the existing code, with file and line: `.superpowers/sdd/2c-facts.md` in the main checkout (the dispatch gives its absolute path). The reference behaviour is the fake: `node-testkit/src/main/kotlin/dev/androidagent/node/testkit/RunHandling.kt`, `DefaultHandling.kt` and `NodeInvariants.kt`. Read the facts file and those three before any task of part C.

## Rulings this plan is built on

These settle what the specs left open. They are decided; do not reopen them. If one turns out to be impossible, stop and report.

**Modules and tests**

1. **Two new modules.** `:node` (package `dev.androidagent.node.local`) holds the node. `:node-conformance` (package `dev.androidagent.node.conformance`) holds the fake engine, the harness and the suite, in *main* sources, in the shape of `:store-testkit`. — The suite cannot live in `:node-testkit`: the desktop app ships that module for its sample mode, and JUnit must not ride along. — One more module to list in CI.
2. **`:node` knows no platform.** It depends on `:node-contract`, `:core` and `:remote` (`api`; `:remote` for `SecretBox`, `ExternalChatgptTokens` and, through it, the engines). It may use `:ui-logic` (`implementation`) for the parsing that module already has (`ApprovalSummary`, the composer command names). It does not depend on `:runtime-desktop` or `:store-jvm` (the store only in tests). — Plan 2B-2 is not merged, and the phone's node in stage 3 must use the same class. — The small adapter from `DesktopClaudeHost.startChat` to `ClaudeComputer` is written in 2E, not here.
3. **One suite, three nodes.** `:node-conformance` runs its suite against `ScriptedNode` (so the fake the UI is built on stays honest), `:node` runs it against `LocalMikeNode` with the fake engine, and stage 3 runs it against the phone's node. Where the fake and the spec disagree, the spec wins and the fake is corrected in the same task; say so in the report.
4. **The fake and the spec are the behaviour.** Where the phone's `AgentViewModel` differs from them, the node follows the fake and the spec. The phone changes in stage 3, not here.

**Phone code**

5. **Every change to `:core` and the engines is additive and off by default.** A new constructor parameter with today's behaviour as its default, a new method with a default body, a new field with a default value. No existing test is edited. `:core:animalsnifferMain`, `:engine-codex:animalsnifferMain`, `:engine-claude:animalsnifferMain` stay green. — Roadmap ruling 1. — The phone keeps two code paths until stage 3.
6. **No phone bug is fixed in this plan.** The two found (a steer during STARTING or STOPPING is dropped silently; plan mode is one flag for all chats) are avoided inside the node and reach the phone in stage 3.

**Runs**

7. **A stop may stay unconfirmed.** With `keepUnconfirmedStop = true` a run whose interrupt was not confirmed stays `STOPPING` with `stopConfirmed = false`: its slot is not freed, so its queue does not run and it takes no steer. `CheckStop` asks again; a `TurnFinished` for that turn confirms by itself. — The contract's `STOP_UNCONFIRMED`. — A chat can stay stuck until the user acts; that is the point.
8. **`ForceStop` is always carried out.** It ends the engine process of that chat (`AgentEngine.endProcess(threadId)`); the run ends `UNCERTAIN`. Claude has one process per chat, so only that chat ends. Codex has one app-server for all its chats: every other running Codex chat ends `UNCERTAIN` too, with a failure sentence that says why. — A stuck app-server is the case this exists for. — Note for 2D: the confirm dialog of "Force stop" names the other running Codex chats.
9. **Queue holds are per chat, with a reason, and are not saved.** With `holdPerChat = true`: loading a saved queue holds every chat that has turns (`RESTARTED`); a stop holds that chat (`STOPPED`); "Stop all" holds every chat with turns. A hold ends on `ResumeQueue`, on `SendQueuedNow`, or when the chat's queue becomes empty. A held chat that is idle still starts a new `SEND` at once; a new `QUEUE` item joins held. — This is what the fake does. — After a restart a `STOPPED` hold reads `RESTARTED`.
10. **Steering that cannot be delivered becomes a queued turn.** The node never passes a steer to the coordinator while the run is STARTING or STOPPING, when files are attached, or when the engine cannot steer: `composer.forced` says why and the turn is queued.
11. **The steered mark is the node's data.** `AgentCoordinator` gains `onSteered(sessionId, messageId)`; the node keeps the ids in `ChatMeta.steered`, the latest 200 per chat. — The message table must stay at the phone's version 9, and `ChatMessage` has no free field. — A steered message older than 200 steers ago shows as a plain message.
12. **A run's start time and last result are kept.** `RunState.startedAt` is new. `ChatMeta.liveRun` is written when a run starts and cleared when it ends; `ChatMeta.lastResult` is written when it ends. A chat found at start-up with `liveRun` set gets `lastResult = UNCERTAIN` ("Mike closed while this ran").

**Engines**

13. **The node routes engines itself.** `NodeEngineRouter` is an `AgentEngine` over `Map<EngineKind, AgentEngine>`. `RoutingAgentEngine` is not used. — It needs a `RemoteHub`, finds the chat by folder name (a Claude chat in a project folder would go to Codex), and cannot tell two chats in one folder apart. — Request-id tagging is written a second time.
14. **The engine learns which chat it opens.** New in `:core`: `ChatContext(sessionId, kind, fullAccess)` and `AgentEngine.openSession(chat, workspace, threadId, model, tools)`, whose default calls today's `openSession`. `AgentCoordinator` calls the new one.
15. **Permission is a real engine setting, per chat** (2B-2 leftover). Codex: `ASK` = sandbox `workspace-write` with approvals `on-request`; `FULL` = `danger-full-access` with `on-request` — the values `:remote` sends to a computer today. Claude: `ASK` = `--permission-mode acceptEdits` and ask the user; `FULL` = `bypassPermissions`, no ask. Both engines take the level from `ChatContext.fullAccess`, on by a switch that the phone leaves off. — Rejected: one engine instance per level; two processes would then hold one Claude session and one Codex thread. — A level change applies to the chat's next turn, and an idle Claude process is started again for it.
16. **Permission is signed.** `ChatMeta.permission = "v1.<LEVEL>.<base64url(HMAC-SHA256(key, "<chatId>|<LEVEL>"))>"`. The key is 32 random bytes, sealed by the platform's `SecretBox`, in `<dataRoot>/permission.key`. A value that does not verify reads `ASK`. The default level in the settings file is signed the same way with `"default"` as the chat id. A chat created by a remote UI starts `ASK` whatever the default. A helper chat is `FULL` when it or any ancestor is. A lost or unreadable key makes every chat `ASK` and the node says so once (`UiRequest.Notice`).
17. **Two Codex engines, one `AgentEngine`** (2B-2 leftover). `CodexPair(account, chat, signIn, supply)`: the account engine (on the host with `codexHome = <root>\codex-home`) serves sign-in, sign-out, account and usage; the chat engine (on the host with `codexHome = null`) serves threads and turns, and before every connect it is given Mike's token (`PhoneAccountTokens.current` → `CodexEngine.ensureExternalAuth`). The chat server is never sent `account/logout` or a login of another type. `CodexAccountVault(paths.codexHome, paths.codexAccounts)` works on Mike's own home only. There is no fallback to the user's own Codex CLI login at run time: when Mike is signed out, a Codex chat is `NOT_READY`. — Desktop design §3a. — If the chat server refuses external tokens, Codex does not work on the desktop until the design's fallback is built as its own change.
18. **Engines and tools of this release** (roadmap ruling 8): Codex and Claude. `Engine.ANTIGRAVITY` and any engine not in `NodePlatform.engines` is refused with `UNSUPPORTED`. Tools: `ask_user`, `show_media`, `set_chat_title`, `show_ui`, user memory, helper chats. No SSH computers, voice, rules, browser or device tools; `NodeInfo.capabilities` holds `PROJECT_FOLDERS` only.

**State and intents**

19. **Intents run in the node's own scope, in order, once.** `perform` hands the intent to one serial gate and waits for its result; cancelling the caller cancels only the wait. A handler validates, changes state, starts long work (a download, a sign-in, a compact, the wait for a stop) in the node's scope, and answers; progress shows in state. A second `perform` with an id already seen returns the remembered result and does nothing. Results are kept while they are younger than 10 minutes or among the latest 1,000; the memory never exceeds 20,000.
20. **Origin.** `LocalMikeNode.perform(intent)` is the local UI. `perform(intent, Origin.Remote(uiId))` is what a later stage's server calls; `scope.allowedFrom` and `folderAllowedFrom` are checked there and answer `LOCAL_ONLY`.
21. **The chat list does not follow streamed text.** The projector of `NodeState.chats` reads a small key of each run (`phase`, `runId`, tool, `controlling`, card ids, `stopConfirmed`), never the text; a summary whose inputs did not change is the same instance (`===`).
22. **Unread.** `unread = markedUnread || lastResult.at > seenUntil`. `MarkSeen` sets `seenUntil = now` and clears the mark; `MarkUnread` sets the mark. `statusSince` is kept in memory and is the last result's time after a restart.
23. **Mike's own files stay out of the user's project.** `SessionStore.privateFolder(id)` (default: `workspace(id)`); generated images, trace artifacts and staged attachments go there. The `PROJECT` root of `FileRef` is `workspace(id)` when the chat has a folder; the `CHAT` root is `privateFolder(id)`. In an `ASK` chat with a project folder the Codex sandbox cannot read the private folder unless it is told: the node passes staged files by absolute path in the prompt, as the phone does, and the private folder is added to the turn's writable roots.
24. **`FileEntry.change` stays null in this plan.** — The engines report file changes as text (`ItemActivity.title/detail`), with no path a node could trust. — The files view shows no "changed by this chat" mark until an engine change brings structured events.
25. **Chat search is a scan.** Titles first, then the messages of the 200 most recent chats, case-insensitive, stopping at `limit`. No index, no change to the store's tables.
26. **Commands in `Submit`.** `/compact` → compact. `/plan` → toggle plan mode. `/status` → post the status note. `/rename <text>` → rename; with no text `Refused(INVALID, "Type the new name after /rename.")`. `/limits`, `/new`, `/model` are the UI's: accepted with no effect, as in the fake. A command from the engine's own catalog is sent to the engine as the turn's text when `composer.canRunEngineCommands`. Any other `/word` is plain text.
27. **Settings.** One file, `<dataRoot>/settings.json`, written whole through a temporary file and a move. `NodePlatform.defaults` gives the first values; the desktop passes `NodeSettings()` (so `longContext = false`, the contract's default), the phone will pass its own. `SetMemoryNightlyHour(null)` turns the nightly review off in this file and leaves `UserMemoryStore`'s hour as it is.
28. **Model picks.** A pick for the chat's own engine changes `ChatSession.model`/effort at once and applies to the next turn. A pick for another engine while the chat runs or has queued turns is saved in `ChatMeta.pendingPick` and applied through `SessionRunQueue.ifIdle` when the chat is free and its queue is empty. `PickModel` never changes the default engine.

## Global Constraints

- **The phone app behaves exactly as before.** Phone code is touched only as the Files lists of tasks 1 to 4 say. `:app`, `:workspace`, `:remote`, `:ui-logic`, `:runtime` and every Android module are not edited. After each of tasks 1 to 4 run `gradlew.bat :core:test :engine-codex:test :engine-claude:test :remote:test :store-jvm:test :app:testDevDebugUnitTest :core:animalsnifferMain :engine-codex:animalsnifferMain :engine-claude:animalsnifferMain --no-daemon`; expected: BUILD SUCCESSFUL with no existing test edited.
- A class of `:app` with no Android import may be moved to `:core`, never copied. Nothing in this plan needs such a move; if a task finds it does, stop and report.
- `:node` and `:node-conformance` are plain JVM modules: no `android.*`, no `androidx.*`. No Animal Sniffer on them yet (stage 3 adds it when the phone uses them); still, use nothing from the JDK that Android API 30 lacks when an equal choice exists.
- **No test starts a real engine, signs in or out of anything, or reads, writes, lists or copies anything under `%USERPROFILE%\.codex`, `%USERPROFILE%\.claude` or any other folder of the user's Codex or Claude installs.** Every test root is a JUnit temporary folder. There is no manual live check in this plan; the first real turn is plan 2E's.
- No test waits on wall time. A test waits with the harness's `quiet()` (task 5) or the node's `settled()` (task 8), under `runTest`.
- Every text a user may see (a refusal message, a status, a note, a failure sentence) is short English with no stack trace, no path outside the chat's folders and no secret.
- Every time the node gives a UI is epoch milliseconds. `:core` values in seconds (`UsageLimit`, `ResetCredit`, `LimitReached`) are converted in `Mapping.kt` only.
- Paths with spaces and non-ASCII letters must work: this user's projects live under a folder with a Hebrew name. Tests that touch files use such a name.
- Every source file starts with the repository's licence header (copy it from `core/src/main/kotlin/dev/androidagent/core/Contracts.kt`).
- Build with `JAVA_HOME=C:\Program Files\Android\Android Studio\jbr`, `gradlew.bat`, `--no-daemon`. Wait for every build in the foreground.
- Do not edit `.github/workflows/android.yml`, `AGENTS.md`, `docs/ARCHITECTURE.md` or `PROGRESS.md`: other work is changing them. Put what belongs there in your report; the architect adds it at merge.
- In `settings.gradle.kts` add one new line, `include(":node", ":node-conformance")`, as the last line of the file. Task 5 adds it; if task 6 runs first it adds it. Change no other line.
- Commits: conventional messages, no `git commit -s`, files staged by path, ending with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and `Signed-off-by: Claude Opus 5.5 <noreply@anthropic.com>`. No push, no pull request.

## Review Focus

1. The engine never confirms a stop: the chat shows `STOP_UNCONFIRMED`, its queued turns do not start, a steer is not offered, `CheckStop` and `ForceStop` end it; and with the switch off the phone's stop ends exactly as today. (Tasks 2 and 11.)
2. `ASK` limits the engine, not only Mike's card: an `ASK` chat opens with `workspace-write` or `acceptEdits`; a `ChatMeta.permission` copied from another chat or edited by hand reads `ASK`; a remote UI cannot set `FULL` or create a `FULL` chat. (Tasks 4 and 9.)
3. Nothing of Mike's lands in the user's project folder, and no `FileRef` leaves its root: `..`, a drive letter, a UNC path, `CON`, a trailing dot or space, a name Windows folds to another. (Tasks 3 and 6.)
4. A reply of 200 streamed pieces causes no new `NodeState` after the run's stage settles; an intent whose caller was cancelled still takes effect once, and its result can be asked for. (Tasks 7 and 8.)
5. The Codex chat server never receives a sign-out or a login of another type; after an account switch the next turn carries the new account's token, and a signed-out Mike gives `NOT_READY`, not a turn on the user's own login. (Task 13.)

## Order of work

```
first, side by side:    [1 queue]    [2 stop → 3 store → 4 engines]    [5 conformance and fake engine]
then, in a row:         6 module → 7 what a UI sees → 8 skeleton
then, side by side:     [9 chat intents]
                        [10 submit → 11 stops, queue, cards → 12 picks, limits]
                        [13 engines, accounts, settings]
                        [14 files, search, memory → 15 helpers, panels]
last:                   16 the whole node
```

- **May run at the same time, each in its own checkout:** task 1, the chain 2 → 3 → 4, and task 5. Tasks 2, 3 and 4 all edit `Contracts.kt` and `AgentCoordinator.kt` and must follow one another. Task 5 creates new files only.
- Tasks 6, 7 and 8 follow one another, after 1 to 5 are merged.
- **After task 8, four lines may run at the same time:** task 9; the chain 10 → 11 → 12; task 13; the chain 14 → 15. Task 8 creates one handler file per line with every intent of that line answering `Refused(UNSUPPORTED, "Not built yet.")`, so no later task edits the dispatch or another line's files.
- Task 16 is last.
- One Opus implementer per task, one session each. Tasks 2, 8 and 11 are the largest; if one cannot end tested in a session, stop at the last green step and report what is left.

---

## Part A: `:core` and the engines

### Task 1: The queue holds a chat, edits a turn, sends one now

**Files:**
- Modify: `core/src/main/kotlin/dev/androidagent/core/SessionRunQueue.kt`
- Test: `core/src/test/kotlin/dev/androidagent/core/SessionRunQueueHoldTest.kt` (new; the existing queue tests are not edited)

**Interfaces:**
- Consumes: `SessionRunQueue`, `QueuedTurn`, `TurnRunner` as they are.
- Produces:

```kotlin
enum class QueueHold { STOPPED, RESTARTED }

class SessionRunQueue(scope, coordinator, store, clock, onExpired,
    /** Hold chats one by one instead of pausing the whole queue when a saved queue is loaded. */
    private val holdPerChat: Boolean = false)

/** The chats whose queued turns wait for the user, with why. Always empty when `holdPerChat` is false. */
val holds: StateFlow<Map<String, QueueHold>>
/** Hold [sessionId]'s queued turns, and any turn queued for it later. Kept also when it has none yet. */
fun hold(sessionId: String, reason: QueueHold)
/** Hold every chat that has queued turns. */
fun holdAll(reason: QueueHold)
fun release(sessionId: String)
/** Drop the hold when the chat has no queued turn, in one step with the check. True when it was dropped. */
fun releaseIfEmpty(sessionId: String): Boolean
/** Replace the text of a waiting turn. False when it is gone or has started. */
suspend fun edit(id: String, prompt: String): Boolean
/** Start a waiting turn ahead of its chat's other turns, or steer it into the chat's run. */
suspend fun sendNow(id: String): SentNow
enum class SentNow { STARTED, STEERED, CANNOT_NOW, GONE }
```

Rules: a held chat's turns are skipped by `dispatch()`; other chats go on. `hold` and `release` call `dispatch()` after. A hold is dropped when its chat's last turn leaves the queue (started, cancelled, expired, `cancelSession`), and by `releaseIfEmpty`. A hold placed on a chat with no turns stays until one of those: the node places it before it stops a run, so a turn queued during the stop cannot start in the moment the run ends, and calls `releaseIfEmpty` after. `sendNow`: chat not running → release that chat's hold, move the turn to the front of its chat's turns and dispatch (`STARTED`); chat running and the turn can be steered (no images, phase is neither STARTING nor STOPPING) → `coordinator.steer`, remove the turn (`STEERED`); otherwise `CANNOT_NOW`. `edit` keeps `id`, position, model, effort, engine, skill and plan mode, and clears `displayPrompt`. With `holdPerChat = false` every existing behaviour, the global `paused` on load included, is unchanged; with it `true` loading sets no global pause.

- [ ] **Step 1: Failing tests** (`SessionRunQueueHoldTest`, with a recording `TurnRunner` and an in-memory `SessionStore` as the existing queue tests build them):
  - `a held chat waits and another runs`: turns for A and B, `hold("A", STOPPED)`, the runner is free → B's turn starts, A's does not; `holds.value == mapOf("A" to STOPPED)`.
  - `release starts the held chat`.
  - `a hold placed before any turn catches the next one`: `hold("A", STOPPED)` with no turns, then a turn for A is queued and the runner is free → it does not start.
  - `releaseIfEmpty drops a hold with no turns and keeps one with turns`: true and `holds.value` empty; false and the hold stays.
  - `the run ending never starts a held chat's turn`: A runs, `hold("A", STOPPED)`, a turn for A is queued, the runner reports A free and emits `freed` → nothing starts.
  - `the hold ends when the last turn is cancelled`.
  - `loading a saved queue holds each chat with turns`: build a queue over a store that holds turns for A and B with `holdPerChat = true` → both `RESTARTED`, `paused.value == false`, nothing starts.
  - `loading without the switch pauses as before`: same store, default constructor → `paused.value == true`, `holds.value` empty.
  - `holdAll holds every chat with turns and no other`.
  - `edit changes the text and nothing else`; `edit of a started turn is false`.
  - `sendNow on an idle chat starts that turn first`: A has turns 1, 2, 3, held; `sendNow(3)` → the runner gets 3; 1 and 2 are no longer held.
  - `sendNow on a running chat steers`: the runner reports A as THINKING → `STEERED`, the runner's `steer` got the text, the turn is gone.
  - `sendNow cannot steer a turn with images, or while starting or stopping`: `CANNOT_NOW`, the turn stays.
  - `sendNow of an unknown id is GONE`.
  - `a new turn for a held chat joins the hold`: `submit` with QUEUE semantics for held A → it waits.
- [ ] **Step 2: Run `gradlew.bat :core:test --tests "*SessionRunQueueHoldTest" --no-daemon`; expected: FAIL to compile. Implement. Run `gradlew.bat :core:test :core:animalsnifferMain --no-daemon`; expected: PASS, every older queue test included.**
- [ ] **Step 3: Commit** — `feat(core): per-chat queue holds, edit and send-now`.

---

### Task 2: A stop that can stay unconfirmed, a re-check, a force

**Files:**
- Modify: `core/src/main/kotlin/dev/androidagent/core/AgentCoordinator.kt` (`stop()` at about :918), `AgentRuns.kt`, `Contracts.kt` (`AgentEngine`)
- Modify: `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngine.kt` (`endProcess`)
- Test: `core/src/test/kotlin/dev/androidagent/core/UnconfirmedStopTest.kt` (new), `engine-claude/src/test/.../ClaudeEndProcessTest.kt` (new)

**Interfaces:**
- Produces:

```kotlin
// Contracts.kt, in AgentEngine
/** End the process that runs [threadId], without waiting for it. The default closes the whole engine. */
suspend fun endProcess(threadId: String) { close() }

// AgentCoordinator: one more constructor parameter, last
/** Keep a run in STOPPING with stopConfirmed = false when its interrupt was not confirmed, instead of ending it. */
private val keepUnconfirmedStop: Boolean = false

/** For a stop that is not confirmed: ask the engine again. True when the run has now ended. */
suspend fun checkStop(): Boolean
/** For a stop that is not confirmed: end the engine's process and end the run with an unknown outcome. */
suspend fun forceStop()

// AgentRuns
suspend fun checkStop(sessionId: String): Boolean   // false when that chat has no unconfirmed stop
suspend fun forceStop(sessionId: String): Boolean   // false when that chat has no unconfirmed stop
```

Rules with the switch on: `stop()` does today's steps 1 to 4 (revoke independent tools, revoke device tools, cancel the job, interrupt). Confirmed → today's end. Not confirmed → `RunState(phase = STOPPING, status = "Stop not confirmed", stopConfirmed = false, stopped = false)` with the same `runId`, `sessionId`, and the thread and turn kept; revoked tools stay revoked. While in that state the coordinator keeps listening to the engine's events for that thread: a `TurnFinished` or a `Failure` of that turn ends the run as a confirmed stop. `checkStop()` sends `engine.interrupt` again when thread and turn are known and waits the same grace; when they are not known it only reports the current state. `forceStop()` calls `engine.endProcess(threadId)` (or `engine.close()` when no thread is known) and ends at `RunState(phase = IDLE, stopped = true, stopConfirmed = false, status = "Stopped; what the last step did is not known")`, whose `outcome` is `UNKNOWN`. A second `stop()` during an unconfirmed stop is `checkStop()`. With the switch off, nothing changes. `ClaudeCodeEngine.endProcess` ends only that chat's `claude` process; `CodexEngine` keeps the default.

- [ ] **Step 1: Failing tests** (`UnconfirmedStopTest`; copy the private `FakeEngine`, `FakeStore`, `FakeTools`, `FakeOverlay` pattern of `AgentCoordinatorTest` into this file — do not edit that test):
  - `without the switch an unconfirmed stop ends as today`: phase IDLE, `stopConfirmed == false`, the old status text.
  - `with the switch an unconfirmed stop stays stopping`: phase STOPPING, `stopConfirmed == false`, same `runId`; `AgentRuns.phaseOf(chat) == STOPPING`; `canStart()` for that chat's next turn is false.
  - `a confirmed stop ends as today with the switch on`.
  - `the turn's own end confirms the stop`: after the unconfirmed state, the fake emits `TurnFinished` for that thread and turn → phase IDLE, `stopped`, `stopConfirmed == true`.
  - `checkStop interrupts again and confirms`: the fake confirms the second interrupt → true, IDLE; the fake saw two interrupts.
  - `checkStop that is not confirmed changes nothing`: false, still STOPPING.
  - `forceStop ends the process and the run is unknown`: the fake's `endProcess` got the thread id; `outcome == RunOutcome.UNKNOWN`; the slot is free (`AgentRuns.freed` emitted, `phaseOf == null`).
  - `no tool call is accepted during an unconfirmed stop`: a `ToolCall` event for that thread is answered as revoked.
  - `checkStop and forceStop on a chat with no unconfirmed stop are false`.
  - `ClaudeEndProcessTest`: with the test set's `FakeClaude`, two live chats; `endProcess(threadOfA)` ends A's process and B's is alive.
- [ ] **Step 2: Run; expected: FAIL. Implement. Run the Global Constraints gate line; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(core): a stop can stay unconfirmed, with re-check and force`.

---

### Task 3: A private folder, a chosen id, a start time, and what the node saves per chat

**Files:**
- Modify: `core/src/main/kotlin/dev/androidagent/core/Contracts.kt` (`SessionStore`, `RunState`), `ChatMeta.kt`, `AgentCoordinator.kt` (the writers at about :1468 and :2160; where a run starts; `steer` at about :845)
- Modify: `store-jvm/src/main/kotlin/dev/androidagent/store/JvmSessionStore.kt`, `ChatMetaPayload.kt`
- Modify: `store-testkit/src/main/kotlin/dev/androidagent/store/testkit/SessionStoreContract.kt` (one new test)
- Test: `core/src/test/kotlin/dev/androidagent/core/PrivateFolderTest.kt`, `RunStartTimeTest.kt` (new); `store-jvm/src/test/.../ChosenIdTest.kt`, `ChatMetaKeepsUnknownTest.kt` (new)

**Interfaces:**
- Produces:

```kotlin
// SessionStore
/** Where Mike keeps its own files for a chat. Never the user's project folder. */
fun privateFolder(sessionId: String): File = workspace(sessionId)
/** A new chat with the id the caller (the node) chose. Fails when the id is taken or is not a plain id. */
suspend fun createSession(engine: EngineKind, id: String): ChatSession =
    throw UnsupportedOperationException("This store does not take a chosen id.")

// RunState: one more field, with a default
val startedAt: Long? = null      // epoch millis, set when the run starts, kept until it ends

// AgentCoordinator: one more constructor parameter, last
private val onSteered: suspend (sessionId: String, messageId: String) -> Unit = { _, _ -> }

// ChatMeta: new fields, each with a default
val markedUnread: Boolean = false
val lastResult: SavedResult? = null
val liveRun: LiveRun? = null
val steered: List<String> = emptyList()

@Serializable data class SavedResult(val outcome: RunOutcome, val at: Long, val runId: String? = null, val failure: String? = null)
@Serializable data class LiveRun(val runId: String, val startedAt: Long)
```

Rules: the two writers (`images/`, `trace-artifacts/`) use `sessions.privateFolder(sessionId)`; on the phone that is the same folder as before. `JvmSessionStore.privateFolder` becomes an `override`. `JvmSessionStore.createSession(engine, id)` accepts ids matching `[A-Za-z0-9][A-Za-z0-9_-]{0,63}` and fails with `IllegalArgumentException` otherwise or when the id exists. `startedAt` uses the coordinator's own clock (add `now: () -> Long = System::currentTimeMillis` only if it has none). `onSteered` is called after the steered user message is appended. `JvmSessionStore.update` keeps keys it does not know: it reads the saved payload as a `JsonObject`, lays the new `ChatMeta`'s fields over it, and writes that — so an older build does not erase what a newer build wrote. `RunOutcome` gets `@Serializable` if it lacks it.

- [ ] **Step 1: Failing tests:**
  - `PrivateFolderTest` · `a generated image goes to the private folder`: a store whose `workspace` and `privateFolder` differ; a `GeneratedImage` event → the file is under `privateFolder/images`, and `workspace` holds nothing new. · `trace artifacts go to the private folder`. · `a store that does not override it keeps today's folder`.
  - `RunStartTimeTest` · `a run carries its start time from STARTING to its end` (clock fixed at 1_000 → every `RunState` of the run has `startedAt == 1_000`); `an idle state has none`. · `a steer reports the message it appended`: `onSteered` got the chat id and the id of the user message now in the store.
  - `ChosenIdTest` · `a chosen id is used`; `a taken id fails`; `"../x"`, `""`, `"a b"`, a 65-character id fail; the chat's folders are under the store's root.
  - `ChatMetaKeepsUnknownTest` · write a payload with an extra key `"future": 7` straight into `chat_meta`; `update { it.copy(pinned = true) }`; the saved payload still has `"future": 7` and `pinned`. · `new fields read with their defaults from an old payload`.
  - `SessionStoreContract` · `the private folder of a general chat exists and is inside the store`: `privateFolder(id)` equals `workspace(id)` for a chat with no project folder. (Passes on the phone's store through the default.)
- [ ] **Step 2: Run; expected: FAIL. Implement. Run the Global Constraints gate line plus `:store-testkit:compileKotlin :workspace:testDebugUnitTest`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(core): private folder, chosen chat id, run start time, node fields in ChatMeta`.

---

### Task 4: The engine knows the chat, and permission is per chat

**Files:**
- Modify: `core/src/main/kotlin/dev/androidagent/core/Contracts.kt` (`AgentEngine`, new `ChatContext`), `AgentCoordinator.kt` (the `openSession` call at about :561)
- Modify: `engine-codex/src/main/kotlin/.../CodexEngine.kt` (`EngineProfile`; thread start and resume at about :254; turn start at about :1054 and :1077)
- Modify: `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeComputer.kt`, `ClaudeCodeEngine.kt` (`startOnComputer` at about :939, :1132)
- Test: `core/src/test/.../ChatContextTest.kt`, `engine-codex/src/test/.../CodexChatPermissionTest.kt`, `engine-claude/src/test/.../ClaudeChatPermissionTest.kt` (all new)

**Interfaces:**
- Produces:

```kotlin
// Contracts.kt
/** The chat a thread is opened for. */
data class ChatContext(val sessionId: String, val kind: EngineKind, val fullAccess: Boolean)

// AgentEngine
suspend fun openSession(chat: ChatContext, workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String =
    openSession(workspace, threadId, model, tools)        // return type: whatever openSession returns today

// EngineProfile: one more field
/** Take sandbox and approvals from the chat (ASK or FULL) instead of from this profile. */
val permissionPerChat: Boolean = false

// ClaudeComputer: two more members with defaults
fun permissionMode(fullAccess: Boolean): String = permissionMode
fun askUser(fullAccess: Boolean): Boolean = askUser
```

Rules: `AgentCoordinator` calls `engine.openSession(ChatContext(sessionId, kind, fullAccess(sessionId)), …)`. `CodexEngine` with `permissionPerChat`: remembers `threadId → fullAccess` at every `openSession(chat, …)`, and sends `workspace-write`/`on-request` for `ASK`, `danger-full-access`/`on-request` for `FULL`, at thread start, thread resume and every turn start of that thread; a thread it never saw through the new overload uses the profile's values. `ClaudeCodeEngine` on a computer: uses `computer.permissionMode(full)` and `computer.askUser(full)` for the chat; when an idle live process of the chat was started with another level, it is ended and the next turn starts it again with `--resume`; a level change during a turn waits for the next turn. With the switch off and the defaults in place, both engines send what they send today.

- [ ] **Step 1: Failing tests:**
  - `ChatContextTest` · `the coordinator opens the thread with the chat's id, engine and level`: `fullAccess = { it == "a" }` → the fake engine recorded `ChatContext("a", CODEX, true)`; for chat "b" `false`. · `an engine that does not override it gets the old call`.
  - `CodexChatPermissionTest` (with the test set's fake app-server) · `ASK opens with workspace-write and on-request`; `FULL opens with danger-full-access and on-request`; `the turn start carries the same values`; `a level change applies to the next turn of the same thread`; `with the switch off the profile's values are sent` (the phone's `danger-full-access`/`never`).
  - `ClaudeChatPermissionTest` (with `FakeClaude`, a `ClaudeComputer` fake that overrides the two new members) · `ASK starts claude with acceptEdits and the ask tool`; `FULL starts it with bypassPermissions and no ask tool`; `an idle process is started again when the level changed`, with `--resume` and the same session id; `a computer that overrides nothing behaves as before`.
- [ ] **Step 2: Run; expected: FAIL. Implement. Run the Global Constraints gate line; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(engines): open a thread for a chat, with its permission level`.

---

## Part B: the suite and the fake engine

### Task 5: `:node-conformance`

**Files:**
- Modify: `settings.gradle.kts` (one line, see Global Constraints)
- Create: `node-conformance/build.gradle.kts`
- Create: `node-conformance/src/main/kotlin/dev/androidagent/node/conformance/FakeAgentEngine.kt`, `NodeHarness.kt`, `NodeConformance.kt` (the six suites; split by suite if the file grows), `ScriptedNodeHarness.kt`
- Test: `node-conformance/src/test/kotlin/dev/androidagent/node/conformance/FakeAgentEngineTest.kt`, `ScriptedNodeConformanceTest.kt`
- Modify, only if needed: `node-testkit` (make the per-chat checker public; correct the fake where it disagrees with the spec)

**Interfaces:**
- Consumes: `:node-testkit` (`ScriptedNode`, `ScriptedRun`, `nodeViolations`), `:core` (`AgentEngine`, `EngineEvent`).
- Produces:

```kotlin
/** An AgentEngine that plays scripts. No process, no network, no file. */
class FakeAgentEngine(val kind: EngineKind, private val scope: CoroutineScope) : AgentEngine {
    /** The script of the next turn of a thread; with none queued a turn replies "ok". */
    fun script(threadId: String?, run: ScriptedRun)
    var signedIn: Boolean                      // account() and AccountChanged follow it
    var confirmsInterrupt: Boolean             // false: interrupt() returns and no TurnFinished follows
    var canSteer: Boolean
    var models: List<AgentModel>
    val opened: List<Opened>                   // every openSession: workspace, threadId, model, tool names, ChatContext?
    val turns: List<Turn>                      // every startTurn: threadId, prompt, images, model, effort, plan mode, skill
    val steers: List<Pair<String, String>>     // threadId to text
    val interrupts: List<String>
    val ended: List<String>                    // endProcess thread ids
    val logins: Int; val logouts: Int
    fun emit(event: EngineEvent)               // anything a script cannot say
}

/** What a conformance test needs from a node, whichever node it is. */
interface NodeHarness : AutoCloseable {
    val node: LocalNode
    fun now(): Long
    fun advance(millis: Long)
    /** The next turn of [chatId] plays [run]. */
    fun script(chatId: String, run: ScriptedRun)
    var stopConfirms: Boolean
    /** Nothing is in flight; values read now were true at one instant. */
    suspend fun quiet()
    /** Close the node and open it again on the same storage. False when this node cannot. */
    suspend fun restart(): Boolean
}

abstract class ChatListConformance  { protected abstract fun harness(scope: TestScope): NodeHarness }
abstract class SubmitConformance    { … }
abstract class CardConformance      { … }
abstract class QueueConformance     { … }
abstract class StopConformance      { … }
abstract class PickLimitConformance { … }
```

`opened` records the `ChatContext` through the overload of task 4. When this task runs in a checkout that does not have task 4 yet, leave that one field and its override out; task 6 adds them with a test.

How the fake engine plays a `ScriptedRun` step: `Thinking` → `Activity`; `Activity` → `ItemActivity`; `Approval` → `EngineEvent.Approval`, then wait for `answerApproval`; `Question` → a `ToolCall` of `ask_user`, then wait for `answerTool`; `Reply` → `TextDelta`s, `MessageCompleted`, `TurnFinished("completed")`; `Fail` → `Failure`; `LimitReached` → `TurnFinished` with `limitReached`. Every turn starts with `TurnStarted`. Pacing uses the script's own delays on the scope's scheduler. `interrupt` with `confirmsInterrupt` ends the turn with `TurnFinished("interrupted")`. Engine events carry seconds where `:core` says seconds.

Every suite: each test ends with `quiet()` and `assertEquals(emptyList<String>(), nodeViolations(node, everyChatOfTheTest))`; an `@After` does the same and closes the harness. Tests that need a restart start with `assumeTrue(harness.restart())` placed so a node that cannot restart skips them.

The tests (name: what is asserted):

- **`ChatListConformance`** — `a new chat is blank, idle and first in the list`; `CreateChat answers the new chat's id, and the same intent id sent twice makes one chat`; `closing a blank chat removes it, closing a started chat keeps it`; `rename shows at once and clears titlePending`; `pin orders are unique and MovePin puts a chat before another or last`; `a finished run makes the chat unread, MarkSeen clears it, MarkUnread sets it`; `delete is BUSY while the chat runs and works after`; `plan mode is per chat`; `a draft comes back with a new version`.
- **`SubmitConformance`** — `SEND on an idle chat appends the user message, clears the draft and the staged files, and the chat goes STARTING then WORKING then DONE`; `the composer in each stage has no violations and the choices the spec lists` (idle: SEND; starting: QUEUE forced by RUN_STARTING; running: STEER and QUEUE; stopping: QUEUE forced by STOPPING); `AUTO takes the composer's delivery`; `a delivery the composer does not offer is INVALID`; `a queued turn keeps the model, effort and plan mode of the moment it was sent, after the pick changes`; `a steer during a run appends a steered message`; `a skill the chat does not have is INVALID`; `/compact on an idle chat compacts, and is BUSY on a running one`.
- **`CardConformance`** — `an approval shows NEEDS_APPROVAL and the card; ALLOW clears it and the run goes on`; `DENY clears it`; `a choice that was not offered is INVALID`; `an answer to a card that is gone is NOT_FOUND`; `a question shows NEEDS_ANSWER, composer.answersRequest is true, and typed text answers it`; `a skipped question (answer = null) clears the card`; `a card wins over WORKING in the status`.
- **`QueueConformance`** — `QUEUE during a run waits and starts when the run ends`; `EditQueued changes the text of a waiting turn; of a started one it is NOT_FOUND`; `CancelQueued removes it`; `SendQueuedNow during a run that can take a steer steers it; on an idle chat it starts it`; `after a stop the chat's queue is held with STOPPED, shows QUEUE_HELD, and QueuedItem.held equals queueHeld`; `a held chat that is idle still takes a SEND at once`; `ResumeQueue starts the first held turn`; `the hold ends when the queue empties`; `after a restart every chat with turns is held with RESTARTED` (needs restart).
- **`StopConformance`** — `a confirmed stop: STOPPING, then STOPPED with stopConfirmed true and result STOPPED`; `stop on an idle chat is accepted and changes nothing`; `an unconfirmed stop: STOP_UNCONFIRMED, stage STOPPING, stopConfirmed false, no STEER offered, the queue does not start`; `CheckStop that is now confirmed ends it STOPPED`; `ForceStop ends it with result UNCERTAIN`; `CheckStop and ForceStop with no unconfirmed stop are CONFLICT`; `StopAll stops every running chat and holds every queue`.
- **`PickLimitConformance`** — `a pick for the same engine applies to the next message`; `a pick for another engine on a running chat waits (pendingPick, waitsForIdle) and applies when the run ends and the queue is empty`; `a limit stop shows LIMIT_REACHED and its options; SwitchAfterLimit to a target that was not offered is INVALID`; `ContinueAtReset shows WAITING_FOR_RESET, CancelLimitWait goes back`; `DismissLimit clears it`.

- [ ] **Step 1: The module.** `build.gradle.kts` in the shape of `store-testkit/build.gradle.kts`: `api(project(":node-testkit"))`, `api(project(":core"))`, `api("junit:junit:4.13.2")`, `api("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")`. Add the settings line. `gradlew.bat :node-conformance:compileKotlin --no-daemon`; expected: BUILD SUCCESSFUL.
- [ ] **Step 2: Failing tests for the fake engine** (`FakeAgentEngineTest`): `a scripted reply arrives as TurnStarted, deltas, MessageCompleted, TurnFinished, in that order, with one thread and turn id`; `with no script a turn replies ok`; `an approval step waits until answerApproval and then goes on`; `a question step waits until answerTool`; `interrupt ends the turn when it confirms and leaves it open when it does not`; `endProcess ends every open turn of that thread with a Failure marked uncertain`; `a steer during a turn is recorded and refused when canSteer is false`; `signedIn false gives account().signedIn false and an AccountChanged`; `openSession returns the given thread id or a new one, and records the call`. **Run; FAIL. Implement. PASS.**
- [ ] **Step 3: The harness for `ScriptedNode` and the six suites.** `ScriptedNodeHarness` maps `script` to `autoReply`, `stopConfirms` to the fake's own switch, `quiet()` to the scheduler's idle; `restart()` is false. Write the suites test by test against it. Where a test written from the spec fails on the fake, read the spec again: correct the test if it misread, else correct the fake and add the case to the fake's own tests.
- [ ] **Step 4: Run `gradlew.bat :node-conformance:test :node-testkit:test --no-daemon`; expected: PASS; only restart tests skipped. Run it three times.**
- [ ] **Step 5: Commit** — `feat(node-conformance): a fake engine and the suite every node passes`.

---

## Part C: `:node`

Every task of this part reads, before it starts: the facts file sections named in its "Read first" line, and the fake's handling of the same intents in `DefaultHandling.kt` and `RunHandling.kt`. The fake's refusal codes are the node's refusal codes unless a task says otherwise.

### Task 6: The module, `NodePlatform`, the mapping, file references, settings, the permission seal

**Read first:** facts §7, §9, §4.12, §4.13.

**Files:**
- Modify: `settings.gradle.kts` (only if task 5 has not added the line)
- Modify: `node-conformance/.../FakeAgentEngine.kt` and its test (only if task 5 left the `ChatContext` record out)
- Create: `node/build.gradle.kts`
- Create: `node/src/main/kotlin/dev/androidagent/node/local/NodePlatform.kt`, `Mapping.kt`, `FileRefs.kt`, `NodeSettingsFile.kt`, `PermissionSeal.kt`
- Test: `node/src/test/kotlin/dev/androidagent/node/local/MappingTest.kt`, `FileRefsTest.kt`, `NodeSettingsFileTest.kt`, `PermissionSealTest.kt`, `FakeSecretBox.kt`

**Interfaces:**
- Produces:

```kotlin
/** Everything that differs between a phone and a computer. The node reads nothing else from its surroundings. */
class NodePlatform(
    val info: NodeInfo,
    /** Mike's own folder for the node's files: settings.json, permission.key, limit-recovery.json, the usage books. */
    val dataRoot: File,
    val sessions: SessionStore,
    val meta: ChatMetaStore,
    val engines: Map<EngineKind, NodeEngine>,
    val secrets: SecretBox,
    val memory: UserMemoryStore,
    val codexAccounts: CodexAccountVault? = null,
    /** Tools of the platform, beside the node's own (chat tools, memory, helpers, panels). */
    val tools: List<DeviceToolGateway> = emptyList(),
    val overlay: ControlOverlay = NoOverlay,
    val sendGrants: SendGrantStore = InMemorySendGrantStore(),
    val savedPanels: SavedPanelVault = InMemorySavedPanelVault(),
    val notifier: NodeNotifier = NodeNotifier.None,
    val updater: NodeUpdater = NodeUpdater.None,
    /** Called beside the node's own in-process timer, so a platform can wake its process. */
    val wake: (id: String, atMillis: Long?) -> Unit = { _, _ -> },
    val defaults: NodeSettings = NodeSettings(),
    val clock: () -> Long = System::currentTimeMillis,
    val context: CoroutineContext = Dispatchers.Default,
)

class NodeEngine(
    val engine: AgentEngine,
    val runtime: StateFlow<RuntimeStatus>,
    /** Download or find what the engine needs. Long; the node runs it in its own scope. */
    val prepare: suspend () -> Unit,
    /** Remove what the platform keeps for a deleted chat. */
    val forgetChat: suspend (chatId: String) -> Unit = {},
)

interface NodeNotifier { fun needsYou(chatId: String, title: String, status: ChatStatus); object None : NodeNotifier }
interface NodeUpdater {
    val state: StateFlow<AppUpdate>
    suspend fun check(); suspend fun download(); suspend fun install()
    object None : NodeUpdater            // state stays AppUpdate(); the three intents answer UNSUPPORTED
}

/** A chat's two roots, and the only way a FileRef becomes a File. */
class FileRefs(private val sessions: SessionStore, private val folderOf: (chatId: String) -> String?) {
    fun resolve(ref: FileRef): File?                       // null: refuse
    fun refOf(chatId: String, file: File): FileRef?        // null: the file is in neither root
    /** [path] as shown in an approval card: relative to a root of the chat, or null when it is outside both. */
    fun shown(chatId: String, path: String): String?
}

class PermissionSeal(private val keyFile: File, private val secrets: SecretBox) {
    /** The key file was there and could not be opened. A new key was made; every saved level reads ASK. */
    val keyWasLost: Boolean
    fun sign(chatId: String, level: PermissionLevel): String
    fun read(chatId: String, signed: String?): PermissionLevel
}

class NodeSettingsFile(private val file: File, private val defaults: NodeSettings, private val clock: () -> Long) {
    val state: StateFlow<SavedSettings>
    /** The file could not be read; it was moved aside and the defaults are in use. */
    val wasReset: Boolean
    suspend fun update(change: (SavedSettings) -> SavedSettings): SavedSettings
}
@Serializable data class SavedSettings(nodeName, defaultEngine, engineDefaults, longContext,
    defaultPermission: String? /* signed */, consentVersion: Int?, consentAt: Long?,
    memoryNightlyOff: Boolean, recentFolders: List<RecentFolderEntry>)
```

`Mapping.kt` holds every conversion between `:core` types and contract types, as `internal` functions, and nothing else does one. Use the table of facts §9 line by line.

`FileRefs.resolve`, for every system the same: split on `/` and `\`; refuse an empty path segment, `.`, `..`, a segment with a control character or one of `< > : " | ? *`, a segment ending in a dot or a space, a Windows device name (`CON`, `PRN`, `AUX`, `NUL`, `COM1`–`COM9`, `LPT1`–`LPT9`, with or without an extension, any letter case), a path that starts with a separator, a drive (`C:`) or `\\`. Then the canonical file must be inside the canonical root (compared without letter case on Windows), which also stops links and short names. `PROJECT` with a chat that has no folder is refused.

- [ ] **Step 1: The module.** `node/build.gradle.kts` in the shape of `store-jvm/build.gradle.kts`: `api(project(":node-contract"))`, `api(project(":core"))`, `api(project(":remote"))`, `implementation(project(":ui-logic"))`, serialization plugin and json; `testImplementation(project(":node-conformance"))`, `testImplementation(project(":store-jvm"))`. `gradlew.bat :node:compileKotlin --no-daemon`; expected: BUILD SUCCESSFUL.
- [ ] **Step 2: Failing tests:**
  - `MappingTest` · `seconds become milliseconds` for `UsageLimit.resetsAt`, `ResetCredit.grantedAt/expiresAt`, `LimitReached.resetsAt`; `milliseconds stay` for `LimitStop` and `SavedAccount`. · `an unknown outcome is UNCERTAIN`. · `the run stage`: STARTING; THINKING; a tool name → TOOL; `controlling` → CONTROLLING; STOPPING; an error phase → ERROR; idle → IDLE. · `every EngineKind has its Engine and back; Engine.UNKNOWN has none`. · `a role or state string the contract does not know maps to its UNKNOWN value, never throws`. · `AccountStatus` signed in, signed out, waiting with a URL and a code → the matching `SignIn`. · `AgentModel`, `AgentSkill`, `AgentCommand` (aliases dropped, `builtIn`), `SessionAgentTask`, `LimitStop`, `LimitPlan`, `PendingPick`, `QueuedTurn` (with `held`) → their views, field by field.
  - `FileRefsTest` (roots under `File(tmp, "פרויקט עם רווח")`) · `a file in the chat root and one in the project root resolve`; `refOf then resolve gives the same file`. · each refused form above is its own case and gives null, among them `"a/../../x"`, `"C:\\x"`, `"C:x"`, `"\\\\server\\share\\x"`, `"/etc/passwd"`, `"con"`, `"NUL.txt"`, `"a./b"`, `"a /b"`, `"a:b"`. · `a link that points outside the root is refused` (create a symbolic link; `assumeTrue` it could be created). · `a ref of another chat does not resolve in this chat's roots`. · `PROJECT on a chat with no folder is refused`. · `shown` gives a relative path for a file in either root and null for `C:\Windows\x`.
  - `PermissionSealTest` (with `FakeSecretBox`) · `what was signed reads back`; `a value signed for chat a reads ASK for chat b`; `FULL written by hand over a signed ASK reads ASK`; `null, "" and garbage read ASK`; `a second instance on the same key file reads the first one's values`; `a key file that cannot be opened: keyWasLost, old values read ASK, new ones work`; `the comparison is MessageDigest.isEqual` (assert by code review in the test's KDoc; no timing test).
  - `NodeSettingsFileTest` · `the first read gives the platform's defaults`; `an update is on disk and a new instance reads it`; `a broken file is moved aside as settings.json.bad-<time>, wasReset is true, defaults are in use`; `a key this build does not know survives an update` (same technique as `ChatMetaPayload`); `no temporary file is left after an update`.
- [ ] **Step 3: Run; FAIL. Implement. `gradlew.bat :node:test --no-daemon`; expected: PASS.**
- [ ] **Step 4: Commit** — `feat(node): the platform seam, type mapping, file references, settings and the permission seal`.

---

### Task 7: What a UI sees: run view, composer, status, summary, approval card

**Read first:** facts §2, §4.1, §4.15, §4.16, §4.21; `NodeInvariants.kt` whole; the composer helpers and `withStatus`/`ownStatus` in `RunHandling.kt`.

**Files:**
- Create: `node/src/main/kotlin/dev/androidagent/node/local/ChatFacts.kt`, `ComposerRules.kt`, `StatusRules.kt`, `RunViews.kt`, `ApprovalCards.kt`, `ChatListProjector.kt`
- Test: `ComposerRulesTest.kt`, `StatusRulesTest.kt`, `RunViewsTest.kt`, `ApprovalCardsTest.kt`, `ChatListProjectorTest.kt`

**Interfaces:**
- Produces (all `internal`, all pure but the projector):

```kotlin
/** Everything the rules read about one chat, taken at one instant. */
data class ChatFacts(val session: ChatSession, val meta: ChatMeta, val run: RunState?, val outcome: RunState?,
    val queued: List<QueuedTurn>, val hold: QueueHold?, val limit: LimitStop?, val helpers: List<SessionAgentTask>,
    val engineReady: Boolean, val engineCanSteer: Boolean, val engineCanPlan: Boolean, val engineCanCompact: Boolean,
    val staged: Int, val compactingSince: Long?, val loading: Boolean, val folderMissing: Boolean,
    val hasMessages: Boolean, val cards: Cards, val statusSince: Long)

fun composerOf(facts: ChatFacts): ComposerState
fun statusOf(facts: ChatFacts, helperNeeds: ChatStatus?): ShownStatus      // status, fromHelper
fun runViewOf(facts: ChatFacts, limitFailure: String?): RunView
fun summaryOf(facts: ChatFacts, shown: ShownStatus, title: TitleView): ChatSummary
fun approvalCard(event: EngineEvent.Approval, kind: EngineKind, chatId: String, refs: FileRefs, waitingSince: Long): ApprovalCard

/** `NodeState.chats`, rebuilt only for the chats whose facts changed. */
class ChatListProjector(scope: CoroutineScope, facts: Flow<Map<String, ChatFacts>>) { val chats: StateFlow<List<ChatSummary>> }
```

Rules:
- **Composer.** Blocked, in this order: `LOADING`, `COMPACTING`, `FOLDER_MISSING`, `NO_ENGINE_READY`. Not live: `choices = {SEND}`, `delivery = SEND`. STARTING: `{QUEUE}`, forced `RUN_STARTING`. Running: `{STEER, QUEUE}`, default STEER; forced to QUEUE by `ATTACHMENTS` (staged > 0) or `ENGINE_CANNOT_STEER`. STOPPING, confirmed or not: `{QUEUE}`, forced `STOPPING`. `answersRequest` when an approval or a question waits and nothing is staged. `canStop` while live and not STOPPING. `canCompact` when not live, a thread exists, the engine can. `canPlan` from the engine. `canRunEngineCommands` when not live. `canChangeFolder` while the chat has no message. A queue hold blocks nothing: an idle held chat still offers SEND (ruling 9).
- **Status** is the fake's `ownStatus`, then `withStatus`: the first in `ChatStatus` order among the own status, the cards, a held non-empty queue, and a helper's card. `queueHeld` is reported only while the run is not live, so a stopping chat shows STOPPING and its items read `held = false` until the run ends — as the fake does.
- **Run view.** `startedAt` from `RunState.startedAt`; `result` from the run's outcome, or from `meta.lastResult` when no run has been seen since start-up; `stopConfirmed` only while STOPPING or after a stop; `failure` is one sentence.
- **Approval card.** `kind`: command, file change, network, tool, other, from the engine's method or tool name (read both engines' approval events and `ApprovalSummary` in `:ui-logic`; reuse it for `title` and `summary`). `workingFolder` and `files` pass through `FileRefs.shown`: a path outside both roots is left out, and `summary` then ends with "and N paths outside this chat's folders". `choices` is `ALLOW, DENY`; `ALLOW_FOR_CHAT` is never offered. `command` is the engine's text, unchanged.

- [ ] **Step 1: Failing tests:**
  - `ComposerRulesTest` · one test per line of the composer rules above, asserting the exact `choices`, `delivery`, `forced`, `blocked` and flags. · `every combination is consistent`: for all combinations of {idle, STARTING, THINKING, TOOL, STOPPING confirmed, STOPPING unconfirmed} × {staged 0, 2} × {can steer, cannot} × {card: none, approval, question} × {held, not} × {engine ready, not} × {compacting, not}, build the `ChatState` and assert the testkit's per-chat checker returns no violation. (If that checker is not public, task 5 made it public.)
  - `StatusRulesTest` · each `ownStatus` branch; · for each pair of statuses that can apply together, the earlier in `ChatStatus` wins (table test over the enum order); · `a helper's approval shows on its parent with fromHelper, and the parent's own approval wins a tie`; · `a held queue shows QUEUE_HELD only when the queue is not empty and the run is not live`; · `a failed run shows FAILED at stage ERROR and IDLE after`; · `needsYou and inProgress` agree with the contract's own functions for every status.
  - `RunViewsTest` · `the result after a restart comes from the saved one`; `an unconfirmed stop has stage STOPPING and stopConfirmed false`; `a limit stop carries its failure sentence`; `startedAt is the run's`.
  - `ApprovalCardsTest` · a Codex command approval → COMMAND, the command, the working folder relative to the project root; · a Codex patch approval with three files, one outside → two files and the "1 path outside" sentence; · a Claude `Bash`, `Edit`, `WebFetch`, other tool → COMMAND, FILE_CHANGE, NETWORK, TOOL; · an unknown method → OTHER with a title that is not empty; · `no absolute path appears in files or workingFolder` for any of them; · `waitingSince` is the given time.
  - `ChatListProjectorTest` · `200 changes that touch only streamed text emit nothing new`; · `a change in one chat leaves every other summary the same instance (===)`; · `the order is latest activity first, and a pinned chat's order does not depend on it`; · `a removed chat leaves the list`.
- [ ] **Step 2: Run; FAIL. Implement. `gradlew.bat :node:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(node): the rules a UI reads: composer, status, run view, approval card`.

---

### Task 8: The node's skeleton: wiring, the engine router, the intent gate, requests

**Read first:** facts §3.3 to §3.5, §4.18, §5, §6.1, §6.2, §10; `AgentGraph` in `:app` for how the phone builds `AgentRuns`, the coordinator and the queue (read only).

**Files:**
- Create: `node/src/main/kotlin/dev/androidagent/node/local/LocalMikeNode.kt`, `NodeCore.kt`, `NodeEngineRouter.kt`, `IntentGate.kt`, `Requests.kt`, `Dispatch.kt`, `ChatStates.kt`
- Create, as stubs that answer `Refused(UNSUPPORTED, "Not built yet.")` for each of their intents: `ChatIntents.kt` (intents 1–10, 15, 31 of facts §1), `SubmitIntents.kt` (11–14, 17), `RunIntents.kt` (16, 18–28), `PickLimitIntents.kt` (29, 30, 32–37), `EngineIntents.kt` (38–53), `OtherIntents.kt` (54–65), and `NodeQueries.kt` (answers `Outcome`; the others say "Not built yet.")
- Test: `IntentGateTest.kt`, `RequestsTest.kt`, `NodeEngineRouterTest.kt`, `LocalMikeNodeStartTest.kt`, `LocalNodeHarness.kt`

**Interfaces:**
- Produces:

```kotlin
class LocalMikeNode(platform: NodePlatform) : LocalNode, AutoCloseable {
    // MikeNode: info, state, chat(chatId), requests, perform(intent), ask(query); LocalNode: localFile(ref)
    /** An intent from a UI that is not on this computer. */
    suspend fun perform(intent: Intent, origin: Origin): IntentResult
    /** For tests: no intent is in the gate and every projection has caught up. */
    internal suspend fun settled()
    override fun close()                      // ends the scope; engines are closed, the store is not (the platform owns it)
}
sealed interface Origin { data object Local : Origin; data class Remote(val uiId: String) : Origin }

/** Everything the handlers share. Built once, in LocalMikeNode. */
internal class NodeCore(val platform: NodePlatform, val scope: CoroutineScope) {
    val settings: NodeSettingsFile; val seal: PermissionSeal; val refs: FileRefs
    val router: NodeEngineRouter; val runs: AgentRuns; val queue: SessionRunQueue; val titles: ChatTitleManager
    val requests: Requests
    /** Filled by task 13; until then no account can be switched. */
    var switchCodexAccount: suspend (accountId: String) -> Boolean
    fun permissionOf(chatId: String): PermissionLevel          // the chat or any ancestor FULL
    suspend fun editMeta(chatId: String, change: (ChatMeta) -> ChatMeta)
}

internal class NodeEngineRouter(private val engines: Map<EngineKind, AgentEngine>) : AgentEngine {
    fun engineOf(kind: EngineKind): AgentEngine?         // catalogs and sign-in ask the engine itself
}

internal class IntentGate(scope: CoroutineScope, clock: () -> Long, private val handle: suspend (Intent, Origin) -> IntentResult) {
    suspend fun perform(intent: Intent, origin: Origin): IntentResult
    fun outcome(intentId: String): IntentResult?
    suspend fun idle()
}

internal class Requests(clock: () -> Long) {
    val flow: Flow<UiRequest>                 // what is pending, then what comes
    fun send(request: UiRequest)
    fun acknowledge(requestId: String): Boolean
}
```

Rules:
- **Wiring.** `AgentRuns` whose coordinators are built with `keepUnconfirmedStop = true`, `fullAccess = { core.permissionOf(it) == FULL }`, `onSteered`, the platform's overlay, send grants and clock, and one `CompositeDeviceToolGateway` of `ChatToolGateway`, `UserMemoryToolGateway(platform.memory)` and `platform.tools` (task 15 adds helpers and panels). `SessionRunQueue(…, holdPerChat = true)`. Every parameter of the coordinator that is a phone feature this release leaves out (device lease for the screen, voice, automations, computers) gets the value that turns it off; list each in the report.
- **Router.** `openSession(chat, …)` goes to `engines[chat.kind]` and remembers thread → kind; a thread not remembered is found through `EngineSwitch.engineOf` over the sessions. Every event's request id is given the prefix `<kind>|` and the answer strips it. `events` is the merge of all engines. `connect(kind, …)` and `account(kind, …)` go to that engine. A kind with no engine fails with `"<Engine> is not available on this computer."`.
- **Gate.** One coroutine in the node's scope takes intents from an unlimited channel, so one UI's intents take effect in call order. Before a handler: an intent with an unknown enum value → `INVALID` (the fake's `bad()` list); an unrecognised intent → `IntentResult.Unrecognized`; `LOCAL_ONLY` from `Origin.Remote` → `Refused(LOCAL_ONLY)`; a folder from a remote UI that `folderAllowedFrom` forbids → `Refused(NOT_ALLOWED)`. A handler that throws gives `Refused(FAILED, <one sentence>)`, never an exception to the caller, and the node goes on. Memory as ruling 19.
- **Requests.** A request has an id and stays pending until `AcknowledgeRequest`; a new collector first gets what is pending, oldest first. At most 50 are pending; the oldest is dropped.
- **State.** `state` is `NodePhase.STARTING` until the first projection is built, then `READY`. `chat(chatId)` is a flow that is built when collected and shared; a chat that does not exist gives the contract's empty `ChatState` for that id, as the fake does.
- **Start-up.** A chat whose `meta.liveRun` is set gets `lastResult = SavedResult(UNKNOWN, liveRun.startedAt, liveRun.runId, "Mike closed while this ran.")` and `liveRun = null`. `seal.keyWasLost` and `settings.wasReset` each send one `UiRequest.Notice`.
- **`LocalNodeHarness`** (test sources): a `NodeHarness` over `LocalMikeNode` with `JvmSessionStore(File(tmp, "צומת node"))`, a `FakeAgentEngine` for CODEX and one for CLAUDE, `FakeSecretBox`, the test scheduler as `context` and `clock`. `script(chatId, run)` gives the script to the engine of the chat for its next turn; `stopConfirms` sets both engines' `confirmsInterrupt`; `quiet()` is the scheduler's idle plus `node.settled()`; `restart()` closes node and store and opens both again on the same folders.

- [ ] **Step 1: Failing tests:**
  - `IntentGateTest` · `100 intents sent one after another take effect in that order`. · `a caller cancelled while it waits: the intent still ran once, and outcome(id) has its result`. · `the same id twice runs once and both answers are equal`. · `1,001 young results are all kept`; `of 1,500 results where the first 500 are older than ten minutes, those 500 are gone and 1,000 stay`; `never more than 20,000`. · `a LOCAL_ONLY intent from a remote origin is refused LOCAL_ONLY and its handler never ran`. · `an intent with an UNKNOWN engine is INVALID`. · `a handler that throws answers FAILED and the next intent runs`. · `an unrecognised intent answers Unrecognized`.
  - `RequestsTest` · `a pending request reaches a collector that starts later`; `an acknowledged one does not`; `acknowledging an unknown id is false`; `the 51st pending request drops the oldest`.
  - `NodeEngineRouterTest` (two `FakeAgentEngine`s) · `a thread opened for a Claude chat is started, steered, interrupted and ended on Claude only`; `a Codex chat in a folder named like any other still goes to Codex` (the misrouting case of facts §10.1); `two chats in one folder on two engines each reach their own`; `an approval of each engine with the same raw request id is answered on the engine that asked`; `events of both arrive`; `a kind with no engine fails with its sentence`; `close closes both`.
  - `LocalMikeNodeStartTest` (with the harness) · `the node becomes READY and lists the store's chats, latest activity first`; `info is the platform's`; `a chat that was running when Mike closed reads STOPPED with result UNCERTAIN and is not live`; `each intent not built yet answers UNSUPPORTED` (one per stub file); `Outcome of an unknown id is null`; `after close, perform answers Refused(FAILED)` and nothing hangs; `a lost key sends one Notice`.
- [ ] **Step 2: Run; FAIL. Implement. `gradlew.bat :node:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(node): LocalMikeNode skeleton, engine router, intent gate and requests`.

---

### Task 9: Chat intents

**Read first:** facts §1 rows 1–10, 15, 31; §4.10, §4.11, §4.12, §4.13, §4.17, §4.20.

**Files:**
- Modify: `node/src/main/kotlin/dev/androidagent/node/local/ChatIntents.kt` (and new files beside it; no other handler file, not `Dispatch.kt`)
- Test: `ChatIntentsTest.kt`, `PermissionIntentsTest.kt`, `LocalChatListConformanceTest.kt` (`: ChatListConformance`)

**Rules:**
- `CreateChat(engine?, folder?)`: the node chooses the chat's id (a random UUID) and calls `sessions.createSession(engine ?: default, chatId)`, so the id has the same plain form on every store and the permission is signed for it before the chat can run; an engine the platform lacks → `UNSUPPORTED`. A folder must be absolute, exist, be a directory, not lie inside the store's root and not contain it → else `INVALID` with a sentence that says which. From a remote UI a folder that is not in `recentFolders` → `NOT_ALLOWED`. Permission: the signed default from a local UI; `ASK` from a remote one. The folder joins `recentFolders` (latest 10). Answers `Accepted(intentId, chatId)`.
- `CloseBlankChat`: removes the chat only when it is blank (no message, no thread, no parked thread, no parent, nothing queued); otherwise accepted with no effect. At start-up the node removes every blank chat older than the start.
- `SetChatFolder`: only while `composer.canChangeFolder`; after the first message `CONFLICT`. Same folder checks. `null` clears it.
- `RenameChat` through `ChatTitleManager.rename`; a blank title → `INVALID`.
- `DeleteChat`: `BUSY` when the chat or any chat of its family runs (`AgentRuns.family`), or it has a helper that has not ended. Then: cancel its queued turns, forget its limit stop, `NodeEngine.forgetChat`, delete.
- `PinChat`, `MovePin(beforeChatId?)`: `ChatMeta.pinned`/`pinOrder`; orders are unique among pinned chats; moving renumbers in steps large enough that one write is the usual case.
- `MarkSeen`, `MarkUnread`: ruling 22.
- `SaveDraft`: saved through `SessionStore.saveComposerDraft` after 150 ms of quiet, and at once on `close()`. `Draft.version` starts at the node's start time and grows by one each time the node itself changes the text.
- `SetPlanMode`: `ChatMeta.planMode`; `UNSUPPORTED` when the chat's engine cannot plan.
- `SetPermission` (`LOCAL_ONLY`): `ChatMeta.permission = seal.sign(chatId, level)`. It applies to the next turn (ruling 15).
- `ChatFolder.missing` is true when the folder no longer exists; the composer is then blocked with `FOLDER_MISSING`.

- [ ] **Step 1: Failing tests:**
  - `ChatIntentsTest` · `a folder inside the store's root, a folder that contains it, a file, a missing folder and a relative path are each INVALID`; · `a folder with spaces and Hebrew letters is taken, and the chat's workspace is that folder while its private folder is not`; · `from a remote UI a folder in recentFolders is taken and any other is NOT_ALLOWED`; · `the new chat's id is a plain id (letters, digits, dashes) and two creates give two ids`; · `the folder cannot change after the first message`; · `deleting a chat whose helper runs is BUSY`; · `deleting forgets the platform's files for it` (the `forgetChat` of its engine was called with the id); · `a blank chat left from the last run is gone after start-up, a chat with one message is not`; · `MovePin before a chat and to the end, ten times in a row, keeps orders unique`; · `a draft is on disk after 150 ms and survives a restart`; · `plan mode on an engine that cannot plan is UNSUPPORTED`; · `recent folders keep the latest ten, newest first, no doubles`; · `a chat whose folder was deleted shows missing and FOLDER_MISSING`.
  - `PermissionIntentsTest` · `SetPermission FULL makes the next turn open with fullAccess true` (the fake engine's `opened` record); · `a chat created locally takes the default level; one created by a remote origin is ASK though the default is FULL`; · `SetPermission from a remote origin is LOCAL_ONLY`; · `a permission value copied by hand from chat a's meta to chat b reads ASK in ChatState and at the engine`; · `a helper of a FULL chat opens with fullAccess true`.
  - `LocalChatListConformanceTest`: the suite passes.
- [ ] **Step 2: Run; FAIL. Implement. `gradlew.bat :node:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(node): chat intents, folders, pins, seen and signed permission`.

---

### Task 10: Submit, delivery, staged files

**Read first:** facts §1 rows 11–14, 17 and "Built-in commands"; §4.1 to §4.4, §4.9; the fake's `submit`.

**Files:**
- Modify: `node/src/main/kotlin/dev/androidagent/node/local/SubmitIntents.kt` (and new files beside it)
- Test: `SubmitIntentsTest.kt`, `StagedFilesTest.kt`, `LocalSubmitConformanceTest.kt` (`: SubmitConformance`)

**Rules:**
- **Order of checks, as in the fake:** the skill exists for this chat (`INVALID`) → `composer.canSubmit` (`NOT_READY`) → consent accepted (`NOT_ALLOWED`, "Accept the terms first.") → a waiting request and nothing staged: the text answers it (`AgentRuns.answerApprovalByReply(text, sessionId = chat)`, `answerQuestionByReply`) → a command (ruling 26) → the delivery is `AUTO` or one of `composer.choices` (`INVALID`) → act.
- **Captured at submit:** engine, model, effort, plan mode and skill of that moment go into the `QueuedTurn`; a later pick does not change a waiting turn. Plan mode with no model the engine can plan with → `NOT_READY` with a sentence.
- **SEND** → `queue.submit(turn)`; **QUEUE** → the queue's enqueue; **STEER** → `runs.steer`, and the message is marked through `onSteered`. A steer is never passed on in a state where ruling 10 forces QUEUE.
- **Files.** Staged images go as `imagePaths`; other staged files are named in the prompt by absolute path, as the phone's `prepareTurn` does, and the user's own text is kept as `displayPrompt`. After an accepted submit the staged list and the draft are empty; after a refused one both are as they were.
- `StageFiles(paths)` (`LOCAL_ONLY`): each file is copied to `privateFolder/attachments/<uuid>-<name>`; larger than 50 MB → `INVALID`; missing → `NOT_FOUND`; the copy pass computes `sha256`. `StageChatFile(ref)`: the ref must be this chat's and resolve; nothing is copied. `UnstageFile`: removes it and deletes a copy the node made. The staged list lives in memory; copies left by a closed node are removed at start-up.
- `PostStatusNote`: appends a note: engine, model, effort, permission, folder, plan mode, turns waiting, context use. No word about a phone.

- [ ] **Step 1: Failing tests:**
  - `SubmitIntentsTest` · `the turn the engine gets carries the prompt, model, effort, plan mode and skill of the moment of submit` (queue a turn, change the pick, let it start; the fake engine's `turns` record has the old values); · `a refused submit leaves draft and staged files`; · `typed "yes" on a waiting approval answers it and starts no turn`; `typed text with a file staged does not answer the request, it is queued`; · `a steer during STARTING is queued, with forced RUN_STARTING, and the engine got no steer`; `the same during STOPPING`; `the same on an engine that cannot steer`; · `a steered message is marked steered in ChatState, and still after a restart`; · `/plan toggles plan mode and sends no turn`; `/rename new name renames`; `/rename alone is INVALID`; `/status posts one note`; `/limits is accepted and nothing changes`; `an engine command goes to the engine as text`; `"/nothing here" is plain text`; · `plan mode with no model is NOT_READY`; · `no consent: NOT_ALLOWED`.
  - `StagedFilesTest` · `a staged file is copied under the private folder, never under the project folder`; `its FileRef has the size and sha256 of the source`; `51 MB is INVALID and nothing is left on disk`; `a missing path is NOT_FOUND`; `StageFiles from a remote origin is LOCAL_ONLY`; `a ref of another chat is INVALID`; `unstaging deletes the copy; unstaging a chat file deletes nothing`; `a text file reaches the engine as a path in the prompt and an image as an image`; `copies left from a closed node are gone after start-up`.
  - `LocalSubmitConformanceTest`: the suite passes.
- [ ] **Step 2: Run; FAIL. Implement. `gradlew.bat :node:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(node): submit, delivery, commands and staged files`.

---

### Task 11: Stops, the queue, cards, compaction

**Read first:** facts §1 rows 16, 18–28; §4.6 to §4.8, §4.19; the fake's stops, cards and compact.

**Files:**
- Modify: `node/src/main/kotlin/dev/androidagent/node/local/RunIntents.kt` (and new files beside it)
- Test: `StopIntentsTest.kt`, `QueueIntentsTest.kt`, `CardIntentsTest.kt`, `CompactTest.kt`, `RunBookkeepingTest.kt`, `LocalStopConformanceTest.kt`, `LocalQueueConformanceTest.kt`, `LocalCardConformanceTest.kt`

**Rules:**
- `StopChat`: no live run → accepted, no effect. Else `queue.hold(chat, STOPPED)` first, then `runs.stop(chat)`. When the run has ended, `queue.releaseIfEmpty(chat)`: a chat with no waiting turn is not left held. The answer does not wait for the engine.
- `CheckStop`, `ForceStop`: no unconfirmed stop → `CONFLICT`. `ForceStop` on a Codex chat: every other running Codex chat ends too (ruling 8); each gets the failure sentence "Stopped because another chat's stuck run was ended."
- `StopAll`: `queue.holdAll(STOPPED)`, then hold and stop every running chat as `StopChat` does.
- `CancelQueued`, `EditQueued`, `SendQueuedNow`, `ResumeQueue`: unknown item → `NOT_FOUND`; blank edit text → `INVALID`; `SentNow.CANNOT_NOW` → `CONFLICT`. `ResumeQueue` on a chat that is not held is accepted with no effect.
- `AnswerApproval`: no such card → `NOT_FOUND`; a choice not on the card → `INVALID`; then `runs.approve(id, allow)`. `AnswerQuestion`: `runs.answerQuestion(id, answer)`, null skips. A card's `waitingSince` is the time the node first saw it.
- `Compact`: live → `BUSY`; no thread yet → `NOT_READY`; else `compactingSince = now`, the composer is blocked with `COMPACTING`, the node opens the session and calls `engine.compact(threadId)` in its own scope, appends a note with the result or the failure, and clears the mark. A second `Compact` while one runs is accepted with no effect.
- **Run bookkeeping.** At a run's start: `meta.liveRun`. At its end: `meta.lastResult`, `liveRun = null`, `statusSince`, and `platform.notifier.needsYou` when the new status needs the user and no UI has marked the chat seen since. At a steer: `meta.steered` (latest 200).

- [ ] **Step 1: Failing tests:**
  - `StopIntentsTest` · `stop with two waiting turns: they do not start after the run ends, hold reason STOPPED`; · `a turn queued while the chat is stopping is held too`; · `stop with nothing waiting leaves no hold`; · `an unconfirmed stop: the next queued turn of that chat does not start, another chat's does`; · `CheckStop after the engine finished the turn by itself: STOPPED, confirmed`; · `ForceStop on a Claude chat ends only that chat's process`; `ForceStop on a Codex chat ends the other running Codex chat as UNCERTAIN with the sentence, and a Claude chat goes on`; · `StopAll stops three running chats and holds a fourth that only has waiting turns`; · `StopChat answers before the engine confirms`.
  - `QueueIntentsTest` · `edit, cancel, send-now and resume each with an unknown item or chat give NOT_FOUND`; · `send-now on a held idle chat starts that turn and frees the others`; · `send-now of a turn with a file during a run is CONFLICT and the turn stays`; · `NodeState.queue lists the turns of all chats in start order with held as the chat's hold`.
  - `CardIntentsTest` · `ALLOW reaches the engine that asked, with its own request id`; `DENY reaches it as a refusal`; · `in a FULL chat an approval is allowed by itself and no card shows`; · `waitingSince does not change while the card waits`; · `an answer after the run was stopped is NOT_FOUND`.
  - `CompactTest` · `compact on a chat with no thread is NOT_READY`; `during compact the composer is blocked and Submit is NOT_READY`; `after it a note says what happened and compactingSince is null`; `a failing compact appends the failure and unblocks`; `a second Compact changes nothing`.
  - `RunBookkeepingTest` · `a finished run's result is in ChatMeta and reads the same after a restart`; `liveRun is set while it runs and null after`; `the notifier is called once for a waiting approval and not again for the same card`; `the 201st steer drops the oldest mark`.
  - The three conformance suites pass.
- [ ] **Step 2: Run; FAIL. Implement. `gradlew.bat :node:test --no-daemon`; expected: PASS. Run it three times.**
- [ ] **Step 3: Commit** — `feat(node): stops with check and force, queue intents, cards and compaction`.

---

### Task 12: Model picks and usage limits

**Read first:** facts §1 rows 29, 30, 32–37; §3.9, §4.5, §4.14; `VM.projectLimits` and `AppLimitRecoveryHost` in `:app` (read only).

**Files:**
- Modify: `node/src/main/kotlin/dev/androidagent/node/local/PickLimitIntents.kt`; create `NodeLimitHost.kt`, `LimitOptions.kt`
- Test: `PickIntentsTest.kt`, `NodeLimitHostTest.kt`, `LimitOptionsTest.kt`, `LocalPickLimitConformanceTest.kt`

**Rules:**
- Picks: ruling 28. A model the engine's catalog does not have → `INVALID`; an effort the model does not offer → `INVALID`; an engine the platform lacks → `UNSUPPORTED`. Changing to an engine that cannot plan turns the chat's plan mode off. A pending pick is applied through `queue.ifIdle`, checked whenever a run ends or the queue changes, and at start-up.
- `NodeLimitHost : LimitRecoveryHost`: `current` = the active Codex account of the vault, or Claude; `canRun` = that engine is ready (for a Codex account: it is in the vault); `readings` from the usage books of task 13 (until then: none); `switchTo` = `core.switchCodexAccount` for an account, a pick for an engine; `continueChat` = one `QueuedTurn` with the recovery's continue prompt, `agentContext = true`; `note` = a note message; `wakeAt` = a timer in the node's scope and `platform.wake`; `label` as the phone's.
- `UsageLimitRecovery(scope, LimitBook(File(dataRoot, "limit-recovery.json")), host, clock)` watching `runs.outcomes`; `dispatchDue` at start-up.
- Options (`LimitOptionView`) are built in `LimitOptions.kt` by the rules of `VM.projectLimits`. `SwitchAfterLimit` with a target not among them → `INVALID`.

- [ ] **Step 1: Failing tests:**
  - `PickIntentsTest` · `a same-engine pick changes the next turn and not a waiting one`; · `a pick for the other engine on an idle chat with an empty queue applies at once and the next turn opens on that engine`; · `the same on a running chat waits, is in ChatMeta, survives a restart, and applies when the run ends and the queue is empty`; · `a second waiting pick replaces the first`; · `a pick never changes NodeSettings.defaultEngine`; · `an unknown model, an effort the model lacks, and Antigravity are refused with INVALID, INVALID, UNSUPPORTED`; · `moving to an engine that cannot plan turns plan mode off`.
  - `NodeLimitHostTest` · `a turn that ends with a limit gives a limit stop with resetsAt in milliseconds`; · `ContinueAtReset arms a timer and platform.wake; at that time one continue turn is queued`; · `after a restart a due wait continues, a future one is armed again`; · `CancelLimitWait disarms both`; · `switchTo an account calls the account switch and, when it fails, the recovery tries no turn`; · `a chat deleted while it waits is forgotten`.
  - `LimitOptionsTest` · `the current target is marked current`; `an account that is itself limited shows freeAt`; `an engine that is not ready is not offered`; `with one account and one engine the only option is waiting`.
  - `LocalPickLimitConformanceTest`: the suite passes.
- [ ] **Step 2: Run; FAIL. Implement. `gradlew.bat :node:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(node): model picks that wait for a free chat, and usage-limit recovery`.

---

### Task 13: Engines, sign-in, Codex accounts, usage, catalogs, node settings

**Read first:** facts §1 rows 38–53; §3.12, §3.15, §6.3, §10.2; desktop design §3a; `PhoneAccountTokens.kt`; `CodexEngine.ensureExternalAuth`; `AgentGraph.switchCodexAccount` in `:app` (read only).

**Files:**
- Modify: `node/src/main/kotlin/dev/androidagent/node/local/EngineIntents.kt`; create `CodexPair.kt`, `EngineStates.kt`, `NodeInstructions.kt`
- Test: `CodexPairTest.kt`, `EngineIntentsTest.kt`, `CodexAccountIntentsTest.kt`, `NodeSettingsIntentsTest.kt`

**Interfaces:**
- Produces:

```kotlin
/** The two Codex engines of a computer as one. Public: plan 2E builds it. */
class CodexPair(
    private val account: AgentEngine,
    private val chat: AgentEngine,
    /** Mike's current token: `PhoneAccountTokens(accountEngine, File(codexHome, "auth.json"))::current`. */
    private val signIn: suspend (refresh: Boolean, previousAccountId: String?) -> ExternalChatgptTokens,
    /** `chatEngine::ensureExternalAuth`. */
    private val supply: suspend (ExternalChatgptTokens, refresh: suspend (String?) -> ExternalChatgptTokens) -> Unit,
) : AgentEngine {
    /** After an account switch or a sign-out: the chat server must be given a token again before its next use. */
    suspend fun accountChanged()
}

/** What Mike tells an engine about where it runs. No word about a phone. */
object NodeInstructions { fun codex(nodeName: String): String; fun claude(nodeName: String): String }
```

Rules:
- **`CodexPair`.** To the account engine: `login`, `logout`, `completeLogin`, `account`, `refreshUsage`, and its `AccountChanged` events. To the chat engine: everything about threads, turns, catalogs, answers, `setLongContext`, `endProcess`, and all its events but `AccountChanged`, which is dropped. `connect`: connect the account engine; when it is signed in, `supply(signIn(false, null)) { previous -> signIn(true, previous) }` and connect the chat engine; when it is not, the chat engine is not touched and `openSession` fails with "Sign in to ChatGPT in Mike first." `accountChanged()` closes the chat engine. `close` closes both. The chat engine is never called for `login`, `logout` or `completeLogin`.
- **Engine state.** `EngineState` per engine of the platform: `runtime` from `NodeEngine.runtime`, `signIn` from `account(kind, …)` and `AccountChanged`, `models` from the catalog cache, `usage` and `usageReadAt` from the books `AccountUsageBook(File(dataRoot, "codex-usage.json"))` and `LastUsageStore(File(dataRoot, "claude-usage.json"))`, `busy` while a sign-in, a sign-out or a switch runs. The catalog is read at start, when sign-in changes, and on `RefreshModels`.
- `PrepareEngine`, `StartSignIn`, `CompleteSignIn`, `CancelSignIn`, `SignOut`, the three account intents and `RefreshAccount` are `LOCAL_ONLY`. Each long one answers `Accepted` when it has started and is `BUSY` while the same engine is busy. `CancelSignIn` ends the node's wait and puts `signIn` back to signed out. `SignOut` of Codex is `BUSY` while a Codex chat runs.
- **Codex accounts** need `platform.codexAccounts`; with none → `UNSUPPORTED`. `AddCodexAccount` = `captureActive`. `SwitchCodexAccount`: `BUSY` while a Codex chat runs; else mark `switching`, `vault.activate(id)`, then tell the Codex engine: `accountChanged()` when it is a `CodexPair`, `close()` when it is any other engine (the phone's single server); refresh account and usage; clear the mark. `RemoveCodexAccount` of the active account → `CONFLICT`. The node sets `core.switchCodexAccount` to this switch.
- **Settings:** `SetDefaultEngine` (an engine the platform lacks → `UNSUPPORTED`), `SetEngineDefault`, `SetLongContext` (saved, then `setLongContext` on every engine), `SetDefaultPermission` (`LOCAL_ONLY`, signed with chat id `"default"`), `RenameNode` (`LOCAL_ONLY`, 1 to 40 characters after trim, else `INVALID`).

- [ ] **Step 1: Failing tests:**
  - `CodexPairTest` (two `FakeAgentEngine`s, a recording `signIn` and `supply`) · `login, logout and completeLogin reach the account engine and never the chat engine` (the chat fake's `logins` and `logouts` stay 0 through a full sign-in, a turn, a switch and a sign-out); · `connect while signed in supplies the token, then connects the chat engine, in that order`; · `connect while signed out does not touch the chat engine, and openSession fails with the sentence`; · `the refresh the chat engine is given asks signIn(true, previousAccountId)`; · `after accountChanged the next connect supplies the new account's token`; · `a turn's events come from the chat engine; an AccountChanged of the chat engine is dropped, one of the account engine arrives`; · `usage is asked of the account engine`; · `close closes both`.
  - `EngineIntentsTest` · `PrepareEngine runs the platform's prepare once, a second one meanwhile is BUSY, and the runtime view follows the platform's flow`; · `StartSignIn shows the URL and code locally; CompleteSignIn passes the code; CancelSignIn returns to signed out`; · `each of the LOCAL_ONLY intents from a remote origin is refused`; · `SignOut of Codex while a Codex chat runs is BUSY`; · `a chat on a signed-out engine has composer block NO_ENGINE_READY and Submit is NOT_READY`; · `RefreshModels fills the models, with efforts and the default effort`; · `usage reads are in milliseconds and usageReadAt is the clock's`.
  - `CodexAccountIntentsTest` (a `CodexAccountVault` on temporary folders with made-up `auth.json` files; never the user's) · `add, switch, remove change CodexAccounts as expected`; `switch while a Codex chat runs is BUSY`; `removing the active account is CONFLICT`; `during a switch switching is true and Codex is busy`; `after a switch the chat engine was given the new token before the next turn`; `with no vault the three intents are UNSUPPORTED`.
  - `NodeSettingsIntentsTest` · `each setting is in NodeState.settings and on disk after a restart`; `SetLongContext reaches every engine`; `the default permission is signed: a value edited in settings.json reads ASK`; `a node name of 41 characters or only spaces is INVALID`; `NodeInstructions` texts do not contain "phone".
- [ ] **Step 2: Run; FAIL. Implement. `gradlew.bat :node:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(node): engines, sign-in, Codex accounts and settings; one engine over the two Codex servers`.

---

### Task 14: Files, search, memory, consent, update

**Read first:** facts §1 rows 54–65 and "Queries"; §3.11; `UserMemoryConsolidationKeeper` in `:app` and `UserMemoryConsolidator` in `:core` (read only).

**Files:**
- Modify: `node/src/main/kotlin/dev/androidagent/node/local/OtherIntents.kt`, `NodeQueries.kt`; create `ChatSearch.kt`, `MemoryReview.kt`
- Test: `FilesQueryTest.kt`, `ChatSearchTest.kt`, `MemoryIntentsTest.kt`, `ConsentAndUpdateTest.kt`

**Rules:**
- `Files(chatId, root, folder)`: lists one folder of one root; at most 500 entries, `truncated` when there are more; names starting with a dot are left out; folders first, then by name without letter case; `change` is null (ruling 24). `PROJECT` on a chat with no folder → empty with no error. `localFile(ref)` is `FileRefs.resolve` and must name an existing file.
- `SearchChats(text, limit)`: ruling 25. Blank text → empty. A hit in a title has no `messageId`; a hit in a message has the id and a snippet of at most 160 characters around the match. `limit` is clamped to 1..100.
- `MemoryProfile`: the profile text and the backups, mapped.
- Memory intents call `UserMemoryStore`. `SetMemoryNightlyHour`: ruling 27. `MemorySummary.busy` while a review runs; `nextRunAt` is the next nightly time or null.
- **The review** (`MemoryReview`): first read the phone's keeper. What it does that needs no Android (pick the chats, build the digest with `UserMemoryConsolidator`, run one turn, write the result through `UserMemoryStore`) is written once here, run by an in-process timer at the nightly hour and by `RunMemoryReviewNow`. If the keeper's run needs something `:core` does not have, stop this part, make `RunMemoryReviewNow` answer `UNSUPPORTED` and `nextRunAt` null, and report exactly what is missing.
- `AcceptConsent(textVersion)`, `WithdrawConsent` (`LOCAL_ONLY`): saved in the settings file with the time. Withdrawing stops nothing that runs; new submits are refused (task 10).
- `CheckForUpdate`, `DownloadUpdate`, `InstallUpdate` go to `platform.updater`; `NodeState.update` follows its state.

- [ ] **Step 1: Failing tests:**
  - `FilesQueryTest` · `the chat root lists the private folder, the project root the project folder`; `501 files give 500 and truncated`; `.git is not listed`; `a folder argument that leaves the root gives Refused/empty as FileRefs decides, never a listing outside`; `localFile of a listed entry is that file; of a made-up ref is null`; `names with spaces and Hebrew letters round-trip`.
  - `ChatSearchTest` · `a title match comes before a message match`; `the match ignores letter case`; `the snippet is at most 160 characters and holds the match`; `limit 3 gives 3`; `blank text gives nothing`; `a deleted chat is never a hit`.
  - `MemoryIntentsTest` · each intent changes `NodeState.memory` and the store; `nightly hour null turns the review off and keeps the store's hour; a number turns it on`; `restore of an unknown backup is NOT_FOUND`; `MemoryProfile lists backups newest first`; and, if the review was built: `RunMemoryReviewNow runs one turn on the default engine, busy is true meanwhile, and a second one is BUSY`.
  - `ConsentAndUpdateTest` · `accepting saves the version and time; withdrawing clears them; both are LOCAL_ONLY`; `with no updater the three intents are UNSUPPORTED and update stays idle`; `with a fake updater the state follows it`.
- [ ] **Step 2: Run; FAIL. Implement. `gradlew.bat :node:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(node): files and search queries, memory, consent and update`.

---

### Task 15: Helper chats and panels

**Read first:** facts §3.10, §3.14; `AgentGraph` in `:app` for how `SessionAgents`, `SessionAgentDelivery`, the helpers' tool gateway and `PanelHost` are built (read only); `SessionAgentSetup` in `:app` for the checks a child needs.

**Files:**
- Create: `node/src/main/kotlin/dev/androidagent/node/local/Helpers.kt`, `Panels.kt`; modify `NodeCore.kt` only to add these two to the tool gateway and to `AgentRuns`'s `onStopSession`
- Test: `HelpersTest.kt`, `PanelsTest.kt`

**Rules:**
- `SessionAgents(sessions, scope, runner = { RunsSessionAgentRunner(runs) }, prepareChild, options, openChat = { requests.send(UiRequest.OpenChat(it)) }, now = clock)` with the phone's tool gateway for it, and `SessionAgentDelivery` as the phone wires it.
- `prepareChild`: a task that names a computer or a project of another computer fails with "This computer has no other computers linked."; the engine must be one of the platform's; the model must be in that engine's catalog and offer the effort (the sentences of `SessionAgentSetup`). The child gets its parent's folder in `ChatMeta.folder`. Its permission is its family's (ruling 16).
- `options`: the platform's engines with their models and efforts; no computers.
- `ChatState.helpers` lists a chat's helpers (`HelperView`). A helper that waits for the user shows its need on the parent's summary with `fromHelper` (task 7's rule). Stopping a chat stops its helpers (`onStopSession` → `agents.stop(origin)`), and forgets its limit stop.
- **Panels.** `PanelHost` with `platform.savedPanels`, `screenOn = { true }`, the node's scope and clock; `show_ui` joins the tool gateway. `RunView.panel` is a `PanelCard`: title, the blocks as plain text, the buttons. `AnswerPanel` → `runs.answerPanel(panelId, buttonId, values)`; no such panel → `NOT_FOUND`.

- [ ] **Step 1: Failing tests:**
  - `HelpersTest` (scripts: the parent's turn calls the helpers tool; the fake engine plays the child's turn) · `a helper chat is created with the parent as parent, runs in the parent's folder, and its result reaches the parent`; · `a helper of a FULL chat opens with fullAccess true, of an ASK chat false`; · `a helper waiting for an approval shows NEEDS_APPROVAL on the parent with fromHelper, and answering it on the helper clears both`; · `a task for another computer fails with the sentence and creates no chat`; · `a model the engine lacks fails with the phone's sentence`; · `stopping the parent stops the helper`; · `after a restart an unfinished helper reads unknown and the parent is not stuck`; · `nodeViolations is empty with three helpers in different states`.
  - `PanelsTest` · `show_ui gives NEEDS_PANEL and a card with the title, text and buttons`; `AnswerPanel with a button reaches the tool as its result and clears the card`; `an answer to a panel that is gone is NOT_FOUND`; `after a restart the chat has no panel and is not live`.
- [ ] **Step 2: Run; FAIL. Implement. `gradlew.bat :node:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(node): helper chats and panels`.

---

### Task 16: The whole node

**Files:**
- Test: `node/src/test/kotlin/dev/androidagent/node/local/DesktopShapeTest.kt`, `InvariantWalkTest.kt`, `RestartTest.kt`, `ManyChatsTest.kt`, `NoPlatformLeakTest.kt`
- Modify: only what these tests show to be wrong

**What is tested:**
- `DesktopShapeTest`: a platform shaped like the desktop's: Codex is a `CodexPair` over two fake engines, Claude is a fake engine, a `CodexAccountVault` on temporary folders. · `sign in, create a chat in a project folder, send, approve, get a reply, switch the model to Claude, send again`: every step's state has no violation, the Codex chat server never saw a login or logout, the Claude turn opened on Claude with the folder as its workspace. · `an ASK chat and a FULL chat in the same folder open with their own levels on both engines`. · `every intent of the contract answers something other than "Not built yet."` (walk the sealed hierarchy by reflection or a hand list checked against `Intent`'s subclasses count: 66).
- `InvariantWalkTest`: 500 steps of a walk with a fixed seed over five chats: each step is a random intent from a list of forty that are valid or invalid for the moment, or lets time pass; scripts have approvals, questions, failures, limit stops and unconfirmed stops. After every step: `quiet()`, then `nodeViolations(node, chats)` is empty and no `perform` threw. A failing seed and step are printed.
- `RestartTest`: a node with a running chat, a held queue, a pending pick, a waiting limit, a pinned chat, an unread chat, a draft, a FULL chat and a helper is closed and opened: each reads as the rulings say (UNCERTAIN result, `RESTARTED` hold, the pick, the wait armed, the pin order, unread, the draft with a new version, FULL, the helper unknown).
- `ManyChatsTest`: 300 chats, one of them streams a reply of 200 pieces: `NodeState` is emitted at most 6 times during the reply; 299 summaries are the same instances before and after; `perform(MarkSeen)` for another chat answers while the reply streams.
- `NoPlatformLeakTest`: no source file of `:node` main imports `android.`, `androidx.`, `java.awt.`, `dev.androidagent.runtime.desktop.` or `dev.androidagent.store.`; none calls `System.getenv` or `System.getProperty("user.home")`.

- [ ] **Step 1: Write the five tests. Run; fix what fails in the node (not in the tests, unless a test misread a ruling).**
- [ ] **Step 2: The gate.** `gradlew.bat :node:test :node-conformance:test :node-testkit:test :node-contract:test :core:test :engine-codex:test :engine-claude:test :remote:test :ui-logic:test :store-jvm:test :app:testDevDebugUnitTest :workspace:testDebugUnitTest :core:animalsnifferMain :engine-codex:animalsnifferMain :engine-claude:animalsnifferMain :remote:animalsnifferMain :app:assembleDevDebug :app:lintDevDebug --no-daemon` and `git diff --check`; expected: all pass. Run `:node:test` three times in a row.
- [ ] **Step 3: Commit** — `test(node): the whole node on a desktop-shaped platform, an invariant walk, restart and scale`.

---

## What plan 2E passes to `NodePlatform`

Exactly this, and nothing in `:node` changes for it:

```kotlin
val paths = DesktopPaths.forUser()
val store = JvmSessionStore(paths.node)                                   // sessions and meta
val accountHost = DesktopCodexHost(paths, installer, codexHome = paths.codexHome, inherited)
val chatHost    = DesktopCodexHost(paths, installer, codexHome = null,            inherited)
val accountEngine = CodexEngine(accountHost, EngineProfile(developerInstructions = ""))
val chatEngine = CodexEngine(chatHost, EngineProfile(
    developerInstructions = NodeInstructions.codex(nodeName),
    sandbox = "workspace-write", approvalPolicy = "on-request",           // what a thread gets before its chat is known
    permissionPerChat = true,
    dynamicInstructions = { memory.promptBlock() }))
val codex = CodexPair(accountEngine, chatEngine,
    PhoneAccountTokens(accountEngine, File(paths.codexHome, "auth.json"))::current,
    chatEngine::ensureExternalAuth)
val claudeHost = DesktopClaudeHost(paths, locator, inherited)
val claude = ClaudeCodeEngine(claudeHost, toolServers = <a factory that fails: the computer path uses stdio>,
    maxLiveChats = 4, computer = DesktopClaudeComputer(claudeHost, NodeInstructions.claude(nodeName)))

NodePlatform(
    info = NodeInfo(id = <saved once under paths.node>, kind = desktop, appVersion, contractVersion, capabilities = setOf(PROJECT_FOLDERS)),
    dataRoot = paths.node,
    sessions = store, meta = store,
    engines = mapOf(
        CODEX  to NodeEngine(codex,  chatHost.status,   prepare = { chatHost.prepare() }),
        CLAUDE to NodeEngine(claude, claudeHost.status, prepare = { claudeHost.prepare() }, forgetChat = claudeHost::forgetChat)),
    secrets = SecretBoxes.forThisComputer(),
    memory = UserMemoryStore(File(paths.node, "memory")),
    codexAccounts = CodexAccountVault(paths.codexHome, paths.codexAccounts),
    // tools, overlay, sendGrants, savedPanels, notifier, updater, wake, defaults, clock, context: the defaults
)
```

`DesktopClaudeComputer` is 2E's to write (about thirty lines in the app module, which depends on both `:engine-claude` and `:runtime-desktop`): `permissionMode(full)` = `bypassPermissions` or `acceptEdits`; `askUser(full)` = `!full`; `notReady` = the host's status message; `startChat` = `claudeHost.startChat`. 2E also owns: closing the store after the node, the notifier (Windows toasts), the updater, and calling `node.close()` before the process ends.

## For the report (the architect adds these at merge)

- `AGENTS.md` module list: `:node` (the one implementation of `MikeNode` on `:core`, with `NodePlatform` for what a platform supplies) and `:node-conformance` (a scripted fake `AgentEngine` and the suites every node passes).
- CI: `:node:test :node-conformance:test` on the Gradle line.
- `docs/ARCHITECTURE.md`: the rulings above; the list of `:core` and engine additions with their defaults; the coordinator parameters the node turns off.
- `PROGRESS.md`: the commands run with their test counts; that no real engine ran; the gaps below.
- Every change to `:node-testkit` (the fake corrected, a checker made public), with the spec line that decided it.

## Left for later plans

- **2D (UI):** the "Force stop" dialog names the other running Codex chats (ruling 8); `/limits`, `/new`, `/model` are the UI's; a chat's permission change says "from the next message".
- **2E (app):** the `NodePlatform` above; `DesktopClaudeComputer`; the first real turn per engine, and with it the three checks no fake can make: the Codex chat server accepts Mike's token (`chatgptAuthTokens`), `workspace-write` works for a Codex chat on Windows, and an `ASK` Codex chat with a project folder can read a staged file in the private folder; the sweep of chat folders with no row; the node's log files under `paths.logs`.
- **Stage 3 (phone on the node):** `LocalSessionStore` implements `ChatMetaStore`, `privateFolder` and `createSession(engine, id)`; the phone's pins, plan mode, permission and settings move into `ChatMeta` and the settings file; `NodePlatform` for Android (alarm behind `wake`, notifier, device tools, overlay); Animal Sniffer on `:node`; the two phone bugs of ruling 6 go away with `AgentViewModel`.
- **Later:** `FileEntry.change` from structured engine events; `ALLOW_FOR_CHAT`; a search index; saved panels on disk; the store's parked items not taken here (the race of `workspace`/`privateFolder` with `close()`, a fast path for cached `messages(id)`).

## Open points, ruled by the architect on 2026-12-08

All six stand as written below: 1 is checked by plan 2E's first real turn; 2 is accepted for the first release (a Codex process per chat is a later change, and the UI names the other chats before a force stop); 3 stays stricter than the phone; 4 keeps its way out; 5 takes the fallback the moment a test is flaky twice; 6 stays `NOT_ALLOWED`.

1. **`workspace-write` on Windows.** Ruling 15 takes the values `:remote` sends to a computer. Nothing in this plan can prove the Codex sandbox behaves on this user's Windows; only 2E's real turn can.
2. **`ForceStop` ends every Codex chat** (ruling 8). It follows from one app-server for all Codex chats. A product decision the user may want to see.
3. **`SwitchCodexAccount` is `BUSY` while a Codex chat runs** (task 13). `AgentGraph.switchCodexAccount` was not read line by line for what the phone does to a running chat; if the phone switches under a running chat, the node is stricter.
4. **The memory review** (task 14) rests on a keeper that was not read; the task has a stated way out.
5. **Tests under virtual time with a real SQLite store** (`LocalNodeHarness.quiet()`): the store writes on its own threads. `settled()` must wait for them; if that proves flaky, the harness takes an in-memory `SessionStore` + `ChatMetaStore` for the suites and keeps `JvmSessionStore` for `RestartTest` only.
6. **Consent** blocks `Submit` with `NOT_ALLOWED`; the contract has no composer block for it.
