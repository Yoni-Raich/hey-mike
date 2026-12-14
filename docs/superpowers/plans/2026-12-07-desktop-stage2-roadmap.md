# Mike Desktop, stage 2: roadmap

This is the original standalone Windows roadmap. For implemented work see the
[stage 2 review](../../MIKE_DESKTOP_HANDOFF.md). Continue cross-device work
from the [current plan](../../PLAN.md), including Android sync and recovery.

Date: 2026-12-07. Written by the architect. Stage 2 of
`docs/superpowers/specs/2026-12-07-mike-desktop-design.md`: desktop Mike alone,
on Windows, with no phone involved.

This file is not an implementation plan. It splits stage 2 into five plans,
says what each one owns, in which order they run, and records the rulings that
more than one plan depends on. Each plan is written just before it starts, so
it can name what the plans before it really produced.

## Specs that bind every plan

- `docs/superpowers/specs/2026-12-07-mike-desktop-design.md` (model, terms, non-goals)
- `docs/superpowers/specs/2026-12-07-mike-node-contract-design.md` (the contract and its rules)
- `docs/design/mike-desktop/DESIGN.md` and `docs/design/mike-desktop/mockups/` (the product)
- `docs/superpowers/research/2026-12-07-phone-ui-inventory.md` (what the phone does today)
- `docs/superpowers/research/2026-12-07-t3code-brief.md` (how T3 Code runs engines on Windows)
- `docs/superpowers/spikes/2026-12-07-spike-0a-jvm-engines.md` (what was proven on this machine)

## The five plans

| Plan | Modules | Needs | Gives |
|---|---|---|---|
| 2A Contract | `:node-contract`, `:node-testkit` | nothing | `MikeNode`, its types, a scripted fake node |
| 2B Platform | `:store-jvm` (needs nothing), `:runtime-desktop` (needs stage 1) | see left | The JVM session store, the secret box, Codex and Claude hosts for Windows |
| 2C Node | `:node`, small additions to `:core` | 2A | `MikeNode` implemented on `:core`, with the conformance tests |
| 2D Desktop UI | `:desktop` | 2A | Every screen of the design, driven by the scripted fake node; images of every screen state |
| 2E Product | `:desktop` | 2B, 2C, 2D | The real app: wiring, sign-in, first run, tray, notifications, installer, update check |

Order: 2A and 2B start together. When 2A has passed its review, 2C and 2D start
together. 2E starts when 2B, 2C and 2D have passed. Each plan runs in its own
checkout and branch (`feat/mike-desktop-2a` and so on) and merges into
`feat/mike-desktop` when its gate passes.

2A and `:store-jvm` depend only on `:core`, which is a JVM module already, so
they start while stage 1 is still running.

## Gate of every plan

1. A review of every task by an agent that did not write it.
2. A review of the whole plan's diff by a second agent, on the most capable model.
3. Gradle: `:core:test` and the tests of every module the plan touched, plus
   `:app:assembleDevDebug :app:lintDevDebug`, so the phone still builds.
4. From 2D on: QA agents read the rendered screen images and, from 2E on,
   operate the running app. Findings are fixed and checked again.

The gate of the whole stage adds the full gate of `AGENTS.md`.

## Rulings that cross plans

1. **`:app` behaviour does not change in stage 2.** A class in `:app` that the
   node needs and that has no Android import may be moved to a JVM module with
   its tests, by the rules of stage 1 task 3 (move, fix imports, nothing else).
   Copying such a class is not allowed.
2. **New per-chat data goes in a new store, not in `ChatSession`.** `:core`
   gains `ChatMetaStore`: one `@Serializable` `ChatMeta` per chat (pinned, pin
   order, plan mode, folder, pending pick, seen-until, permission level with
   its signature). `:store-jvm` keeps it in a table `chat_meta(session TEXT
   PRIMARY KEY REFERENCES sessions(id) ON DELETE CASCADE, payload TEXT NOT
   NULL)` of the same database. The phone's tables stay at version 9 until
   stage 3, which adds the same table.
3. **A chat's folders.** Every chat has a private folder owned by the store
   (attachments, files Mike makes for a general chat). A project chat also has
   its project folder, which is where its engine works. Nothing Mike stores for
   itself is written into a project folder. `SessionStore.workspace(id)`
   answers the folder the engine works in: the project folder when the chat has
   one, the private folder otherwise.
4. **Where the desktop keeps its data.** `%LOCALAPPDATA%\HeyMike\` on Windows:
   `node\mike.db` (the store), `node\chats\<id>\` (private chat folders),
   `codex-home\` (Mike's own Codex sign-in, section 3a of the design),
   `runtime\codex\<version>\` (the pinned Codex package), `logs\`. Every path
   is derived from one root that tests replace with a temporary folder. The
   root is never under `%TEMP%`.
5. **Permission level on the desktop.** Ask or Full access per chat, as on the
   phone. It is stored with a signature made with a key from the secret box,
   so an agent that can write the database still cannot raise it. For Codex it
   sets the sandbox and approval policy of the chat; for Claude it sets the
   permission mode. The exact engine values are decided in plan 2C from what
   `:remote` passes for computer chats today.
6. **UI preferences are not node state.** Theme, language, text size, the
   keyboard map, tray and notification choices, and the default of Steer or
   Queue live in the desktop app's own settings file. Node settings are what
   another UI of the same node must agree on: default engine, model and effort
   per engine, long context, the default permission of new chats, the node's
   name.
7. **Text.** Text the node writes into a chat or into a refusal is English.
   Every label the desktop draws is a string resource with an English and a
   Hebrew value. A status in node state is an enum plus data (a command, a
   question, a time); the UI makes the sentence.
8. **Engines the desktop node runs:** Codex and Claude. Not Antigravity. No SSH
   computers, no voice, no standing rules, no internal browser, no knowledge
   or workflow tools in the first release (design, non-goals). The node offers
   the tools that need no phone: `ask_user`, `show_ui`, user memory, subagents.
9. **Real engine turns cost the user's subscription.** Automated tests never
   start a real engine. A manual check with a real engine is at most three
   short turns per engine per plan, and is written down in `PROGRESS.md`.
10. **Sign-in files.** No agent reads, copies, moves or changes anything under
    the user's `~/.codex` or Claude's configuration folder, and no agent signs
    in or out of anything. Sign-in code is tested against fakes; the real flow
    is checked by the user.

## What each plan must settle

**2A Contract.** The exact types. A fake node that a UI can be built on and
that a test can script. Stripping of sign-in material from state that leaves
the node.

**2B Platform.** The SQLite library. Parity of `:store-jvm` with the phone's
store, proven by one set of tests run against both. The secret box on Windows
(DPAPI). The Codex host: the pinned package in a folder per version, sha256
checked, the real executable started with no console window, the process tree
ended as a tree. The Claude host: finding the official `claude.exe`, never a
`.cmd` shim; `ClaudeProcessHost.homeDirectory` split into Claude's own home
and Mike's working folder; arguments modelled on `computerChatArgs`. The two
app-servers of design section 3a, with the token kept in memory only.

**2C Node.** `NodePlatform`. The rules of the contract design ("Rules that move
from the UI into the node") implemented once and tested against a fake engine:
delivery, capture at submit, draft restore, model and engine change during a
run, stop with a hold per chat (`SessionRunQueue` gains it), queued turns
edited and sent now, blank chats, built-in commands, plan mode per chat, the
chat status of the list. The conformance tests live where the phone's node can
run them in stage 3.

**2D Desktop UI.** Compose Multiplatform set-up in this repository without
disturbing the Android build. Tokens, fonts, strings in two languages, both
themes, both directions. Every screen and state of `DESIGN.md` built from fake
node state. A Gradle task that renders each screen state to an image. Stable
test tags and UI tests of the interaction rules of `DESIGN.md` section 5. A
Markdown renderer with the phone's right-to-left rules.

**2E Product.** `main`: one instance, the tray, start and shutdown that never
leave an engine process behind. The first-run flow against real engines.
Notifications. The installer and the update check. `THIRD_PARTY_NOTICES` for
the fonts and libraries. QA on the installed app.

## What plans 2A and 2B-1 left for the next plans — 2026-12-08

**For 2C Node.**
- A mapping layer from `:core`'s types to the contract's (one file, tested):
  enums, models, usage, limits, questions, accounts. `RunOutcome.UNKNOWN`
  maps to `RunResult.UNCERTAIN`. Usage reset times are seconds in `:core`.
- `SessionStore.privateFolder(id)` (default `workspace(id)`), and the two
  writers that put Mike's own files into `workspace(id)` move to it
  (`AgentCoordinator`: `images/`, `trace-artifacts/`). Decide there what a
  sandboxed engine may read.
- Additions to `:core`: a hold per chat with its reason; edit and send-now
  for a queued turn; a bounded memory of intent results; the pending pick and
  seen-until in `ChatMeta`; the saved last result of a run; chat search; how
  a chat changed a file. "Allow for this chat" is not offered until an engine
  really supports it.
- Run every intent in the node's own scope, so a caller that goes away does
  not cancel it. Keep list instances stable and keep summaries off the
  streaming path.
- The resolver of a `FileRef` on Windows: canonical path, containment, names
  that Windows folds (`...`, a trailing dot or space), no drive or UNC escape.
- `ApprovalCard.workingFolder` and `files` hold only chat-relative paths or
  paths inside a folder the user chose.
- Conformance: call `nodeViolations` on values read at one instant, once the
  node is quiet.
- The store's parked items: a race of `workspace`/`privateFolder` with
  `close()`; a fast path for a cached `messages(id)`; a sweep for chat
  folders with no row; a project folder that contains the store's root;
  `update` erasing fields a newer build wrote.

**For 2D Desktop UI.**
- Build on `SampleNodes` and `ScriptedNode` (`live(scope)` for a sample
  mode). Never read state right after `perform`; wait for the state.
- Cancel a pending `SaveDraft` before a `Submit`. Compare `Draft.version` for
  inequality only.
- An injectable clock for every "x minutes ago".
- Activity steps and panels arrive as text; draw them as text.
- `:ui-logic` exports all of `:remote` for four data types and takes `:core`
  types; use it only where the desktop needs that logic.
- Known in the fake: a `play` cancelled while its stop waits leaves the chat
  `STOPPING` until `settle`; a helper's need on its parent is recomputed only
  when the parent changes.

**For the link stage (4).** One wrapper applies `forRemote`, `allowedFrom` and
`folderAllowedFrom`; an intent that cannot be read is `Refused(UNSUPPORTED)`;
a clock offset between the two sides; windows of a long chat's messages; a
scope for `Query`; a check that no node path travels (`RemoteViewTest`'s walk
covers `NodeState` only today).

**For stage 3 (the phone's node).** `:node-contract` will ship in the APK
then: give it the Animal Sniffer check of the other JVM modules.

## Open checks carried from the spike

- Sign-in option A (two app-servers) has not run end to end: plan 2B builds it
  against fakes, plan 2E has the user check it once.
- The pinned Codex version has not been run against the user's `~/.codex`:
  plan 2E, one turn.
- No phone was attached during stage 1: the phone check of stage 1 is still
  owed and is asked of the user at the stage 1 gate.

## Plans written 2026-12-08, and how they run

- `2026-12-08-desktop-stage2b2-runtime-desktop.md` (2B-2): four tasks, one checkout.
- `2026-12-08-desktop-stage2c-node.md` (2C): sixteen tasks. Tasks 1 and 5 may run
  beside the chain 2→3→4; after task 8 four lines run side by side.
- `2026-12-08-desktop-stage2d-desktop-ui.md` (2D): phase A in order, phase B's
  thirteen screen groups side by side, phase C in order on the merged result.

The three plans run at the same time, each in its own checkout branched from
`feat/mike-desktop`. Each adds a last line to `settings.gradle.kts`; the merge
keeps all of them. 2B-2 and 2C both add files to `:core` and `:engine-claude`,
never the same file. 2C and 2D both add to `:node-testkit`: 2D adds sample
data in new files and in `SampleNodes`, 2C corrects the fake's handling.

## Contract additions the desktop design still wants

Found while planning 2D; none is made in stage 2A to 2D. They are ruled, as one
contract round, before plan 2E starts: structured activity steps (kind,
command, exit code, output, diff, files changed, failed), which also give the
counts of the stopped note; undo of a deleted chat and of a removed queued
message; several approval or question cards at once, a multi-choice question
and a recommended option; a connectivity field; an intent that restarts an
engine; `RetryTurn`; byte counts of a download; usage per Codex account;
`MarkAllSeen`; `SettingsPage` values for chats, usage, keyboard and privacy;
live cards as part of a message. Until then the UI draws only what the
contract carries and lists the rest under "Left for later plans" of plan 2D.
