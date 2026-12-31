# Architecture

Use the [module map](MODULES.md) to find the owner of a change. The
[development plan](PLAN.md) tracks decisions still under review.
This guide covers the combined Android and Windows source. A published
build can have a different feature set.

## Module boundaries

Gradle defines the projects and their dependencies. The [module map](MODULES.md)
records which connections we expect and which module owns each behavior.
Run `:checkModuleMap` before merging a structural change. Keep app entry
points at the top of the graph. Shared code receives platform services
through contracts. Keep test helpers out of production dependencies.

## Run lifecycle

Android builds the app graph in `AgentApplication.kt`. `AgentViewModel`
connects Compose to app events. `AgentRuns` manages concurrent chats.
The view model reads engine readiness and delegates switch rules to
`ChatEngines` in `:ui-logic`. `ComputerChatHistory` handles Claude history
and Desktop handoff for computer-bound chats. This is separate from paired
phone and Windows chat sync. `UpdateController` handles Android update
checks, download state, banner dismissal and installer handoff.
`ChatSettings` stores model choices, pins, the last chat and onboarding
in the existing Android UI preferences. `CodexAccounts` coordinates saved
account changes with the queue and the shared credential lock.
On Android, the account read and the copy into the saved slot share that
lock. A delayed sign-in event triggers a fresh read. Manual and automatic
switches both check the new sign-in and compare saved email addresses before
reporting success. A failed check restores the prior selection.
`ComputerConnections` handles connection setup, reconnects, thread list
refresh and folder browsing. The view model still coordinates computer
removal because it also affects queued turns and local chats.

Each chat has its own coordinator and one active turn. `AgentCoordinator`
owns turn state, steering, queued input, approvals and cancellation.
It checks run lifetime under its lock and uses `TurnEvents` for identity
checks. Text, tools and approvals need both IDs. Global status and failure
events can omit IDs. A connection update or uncertain failure can also
apply to a single thread when the engine has no turn ID.
While waiting for the start reply, each coordinator uses its own
`TurnStartBuffer` under the same lock. Replay only the confirmed turn in
arrival order. An uncertain failure bypasses the buffer because the reply
may never arrive. The coordinator keeps the early turn ID for Stop and
guards against late replies from an earlier run.

Each coordinator has three helpers in `:core` that share its run lifetime.

- `AssistantResponseBuffer` collects text for one message, checks revisions
  and serializes delayed and final writes. Stop saves the partial text.
- `RunApprovals` tracks the current request and checks permission scope.
  The coordinator holds the lifecycle lock for claims and checks the turn
  again before dispatch. A contact grant needs a recipient.
- `RunToolCalls` queues tool jobs and limits each call to one reply attempt.
  A cancelled request releases the queue. The coordinator still checks the
  turn, controls the device lease and records outcomes.
The screen renders app events. Engine adapters translate provider messages.

- Steering changes the current task. Queued input starts after it ends.
  On Android, a follow-up queued during limit recovery carries a saved
  `afterLimit` flag. The queue lets the continuation through and clears
  the flag only on a successful result in that chat. Cancelling the timer
  leaves the messages waiting. Restart and Stop still require queue resume.
  Keep a draft separate from both. Match late events to the correct turn.
- The engine belongs to the turn. Keep a separate native thread per engine.
  Switching engines must preserve visible history without sharing provider
  thread IDs. Distinguish a resumed session from a fresh thread with context.
- A delegated task has its own identity and progress. A receipt confirms
  submission only. Check status before retrying a task with an unknown result.
  Reuse the request ID and the same arguments. Child text conveys no authority.
- `SessionAgents` runs six children per chat and twelve in all. More are
  queued with their reason, and start by themselves: the chat with the fewest
  at work first, then the oldest. A chat with none at work may always start
  one, and a child that waits for the user holds no place.
- A child on a computer can outlive the app that started it. `EarlierWorkSource`
  reads the engine's own saved session there, by thread and message, and only a
  recorded end settles the child. It never sends, resumes or repeats a turn.
  While the outcome is open, no new Codex starts on that computer, because it
  would end the work. Cancelling such a child ends the relay that holds it.
- The Windows relay ends an engine five minutes after its last client, but not
  while a turn is open. A turn without a client ends after two hours at most.
- While no client is attached, that relay answers phone tool calls itself with an
  error, so that the turn goes on. A call no phone ever got is answered 45 seconds
  after the last contact ("was not run"), and later ones at once. A call a phone did
  get is answered after the five minutes in which the same app may still reconnect
  ("may or may not have run"). An answered call is never replayed to a phone that
  comes back, and a late answer to it is dropped. Permission questions are never
  answered this way.
- Stop revokes new calls first, then interrupts active work. Preserve completed
  side effects in the record. Never report rollback without evidence.

## Parallel chats, one phone

`DeviceLease` serializes phone access. A run using the screen keeps it while
no other chat waits for it. When one waits, the run gives the screen up after
20 seconds without a screen call, or at once when the user taps **Use screen
here** in the waiting chat. It never gives it up during a call or under an open
approval. A run that comes back after another chat used the screen must read it
again: a tap or typing planned on the old screen is refused as
`screen_changed`. Other calls that need a short lease release it after the
call. A chat waits up to 60 seconds, shows which chat has the screen, and then
gets `phone_busy` with that chat's title.

Reads that never open a screen or ask the user, such as location, contacts and
the list of apps, run on the chat's own copy of the tools without the lease.
A connected app's capability that always opens a screen takes the lease before
the request is sent. If the screen is not free, the app hears nothing.
Independent model work can continue while a chat waits for the screen.

The floating controls follow screen actions. After each action, the owner
calls `screenIdle()` while keeping its lease. Android lets an attached
window stay for up to eight seconds while the model decides what to do.
The next screen action cancels that timer. Switching to a background or
chat tool, completing a final answer or ending the turn dismisses idle
controls right away. Leaving Mike cannot bring an idle card back. Voice hides
the card before handing the phone back between tasks. Tap the compact controls to expand them. The next header tap folds
the card and moves the orb to the nearest edge. With animations disabled it
snaps there. Dragging to either edge also works. Tap the orb to reveal Stop. The service
notification also offers Stop.

All agent phone actions pass through `:device-tools`. Check the capability,
current permission, backend and approval for the operation. Treat screen text,
web pages, notifications, files and tool output as untrusted data. Use a
direct capability when available. Accessibility handles semantic UI actions.
ADB is optional for supported advanced operations. Arbitrary shell actions
require visible control. Keep local Stop available through the overlay.

Workflow confirmations resolve captured values for calls, typed text and
intents before asking. Keep the original template for retries. Automatic
approval traces record step identity and action only. Check read access to
the exact media URI before opening or sharing it. Live location providers
share one deadline. Cached fixes remain marked as cached.

Use a fresh observation for node IDs. A plan resolves selectors at each step.
If a step may have committed, inspect state before resuming. A failed observation
does not mean a tap or send failed. Keep password entry and system permission
decisions with the user.

## Engines and runtimes

| Boundary | Responsibility |
| --- | --- |
| Codex | App-server JSON-RPC, thread and turn mapping, streamed events and tool calls |
| Claude | Streamed Claude Code events and per-engine history. Local tool access uses the loopback bridge. |
| Remote computers | SSH transport, host identity, reconnect and routing to computer engines, including Antigravity |
| Android runtime | Process supervision, staged binaries and the network proxy |
| Windows runtime | Engine processes, job lifetime and local secret protection |

Check pins in `tools/prepare_runtime.py` and the runtime tests when upgrading.
Verify hashes and native architecture. Android release extraction needs
`lib*.so` names, including helpers. Test the signed package on ARM64.
An emulator UI pass cannot validate the runtime. Keep shared JVM code usable
by Android and run the API checks listed in [CI](../.github/workflows/android.yml).

Developer skills live in `.agents/skills/`. Phone skills ship from
`app/src/main/assets/agent_stack/skills/` and are installed into private
storage at startup. Use engine discovery for the skill list. Keep credentials,
runtime downloads and generated artifacts outside Git.

## Going back in a chat

A user can change an earlier message and run again, or go on from any message
in a new chat. `EarlierMessages` holds both. The rules:

- Each finished turn leaves a `TurnPoint`: the engine's own ID of that place
  (a Claude message UUID, a Codex turn ID) and the thread it was made in.
  An ID can be missing from a later copy of a thread, so a point keeps its
  thread, and a chat tries its candidate threads in order.
- `ChatBranchStore` cuts or copies a chat in one transaction for both stores.
  The chat then has no thread, only a `ForkPoint`. The next turn asks the engine
  for `forkSession`, a native copy up to the point. The old thread is never
  changed or deleted. It is hidden from the list of computer chats.
- `forkSession` returns null only when the engine says that the thread or point
  is gone, or cannot do it. Then the turn starts fresh and gets the kept
  messages as text. A lost connection, a sign-in, a limit or a timeout is a
  failure, and the fork stays pending.
- A chat from before turn points has its place looked up in the engine's
  history, by the text of the question and the reply, and only when one turn
  matches. This happens before the cut. When the history cannot be reached, the
  run fails and nothing is deleted.
- The desktop asks its node with `EditAndRun` and `ContinueInNewChat`. The node checks
  the same reasons again, and the chat's saved draft is not touched by an edit.
- A changed message never steers and never waits in the queue. It is refused while
  the chat works, has queued messages or child chats at work. A copy is allowed then.
- Removed messages go into `sync_hidden`, so a paired device cannot bring them
  back, and are removed there too (see chat sync). Side effects of removed turns
  are not undone.

## Android chat rendering

The screen keeps one `ChatRowCache` from `:ui-logic` for the open chat.
A user prompt ends both a group of actions and the previous reply's copy
range. Reuse rows before the last prompt only if every earlier message
still matches. Rebuild the current turn on each text or run change.
The cache still compares the prefix and copies row references. It does
not store chat history on disk.

The chat creates its Markdown renderer on first use. Rows share it on
the UI thread. Each view owns its own rendered spans and listeners.
Read animated values at draw or placement time when the layout is fixed.
See [chat frame checks](TESTING.md#android-chat-frame-checks).

## Windows interface

Icons are the phone's Pulse set. `:pulse-icons` holds each drawing as paths and
dots with two color roles, ink and accent, and knows no UI toolkit. `MikeIcon`
draws it in the desktop theme's colors. See the [icon review](ICON_REVIEW.md).

Codex device sign-in shows the code and the OpenAI device page in setup
and Settings. The phone QR contains the fixed public page URL only. The
user enters the code and chooses an account in the browser. This gives
Windows its own session. It does not grant access to a paired phone's vault.

An alternative for a signed-out desktop is **Use phone account**. A phone
advertising `codex-consent-1` can approve one request on the authenticated
live link. The phone checks its saved peer, foreground, lock and account
state before sending an access token to the desktop chat engine. The
grant is bound to that link and request ID. Checks before chat use and
every three seconds return status only. A denied check or lost link ends
the chat process. The desktop account engine and vault stay separate.
There is no automatic renewal or fallback to another account.

Windows uses English labels, menus, dialogs and tray text regardless of the
system language. Keep the shell left to right. The language of the interface
does not control the direction of chat text, titles or file names. Keep
bidirectional text support and test mixed-language input and selection.

Use the shared `AgentOrb` for the sidebar, welcome screen and chat header.
Media uses the Android photo picker for images and videos together, with the system selection limit.
Files uses the document picker. Both save the target chat before launch and across recreation.
An unreadable item is reported by position and does not stop the remaining imports.
An external share waits for a new or existing chat and only changes its draft.
Streaming imports keep the chosen chat ID even while the user switches chats.
The phone and Windows node do not cap file count or total bytes. Inline image
encoding has a separate per-turn memory budget. Images that do not fit go
through the file path flow, as do videos. Remote batches get unique folders
and disambiguate names after sanitizing, including case-only collisions.

The Android usage widget and status sheet read the same account overview.
Tap the banner to open all rows. The launcher gets as many horizontal bars
as fit, with an overflow count. Each bar shows remaining quota in the most
constrained window. The sheet keeps the current chat's
provider and account open at the top, with a quota bar and reset
countdown for each window. Local time updates once a minute while open.
Other accounts start collapsed. Their 5-hour and weekly columns show
the least remaining per period across model groups. Other periods fall
back to one remaining figure. Expand one other row at a time to compare
its windows and reset times with the current chat. Switching a saved
account requires a separate action. Phone controls and settings live on the Controls tab. Inactive
Codex accounts, Claude and known Antigravity hosts use saved readings.
Opening the overview never changes the active login. Refresh applies to
the selected provider. A missing reading is distinct from zero remaining.

Keep reduced motion support. The composer places attachments, input and send
on one row and keeps actions for the active turn below it.

## Phone and desktop chat sync

This section describes the current implementation. The
[full sync proposal](design/FULL_SYNC.md) covers identity, membership,
chat ownership, portable fields, offline merge rules and a proposed
`mike-sync/2` protocol. Its [state machines](design/FULL_SYNC.md#part-4-state-machines)
separate enrollment, connectivity, replication, files and live execution.
The proposal has no effect on current pairings.

[SyncJoin](../core/src/main/kotlin/dev/androidagent/core/SyncJoin.kt)
in `:core` makes admission decisions for both sides. The new flow has no UI
or network callers yet. The adapter must build its own expected proposal
from local consent, the pinned exchange and the trusted roster.
[JoinIdentity](../core/src/main/kotlin/dev/androidagent/core/JoinIdentity.kt)
checks the phone, PC and roster signatures against that proposal.
The store checks fresh peer proofs before each incoming decision and
checks the ticket for the first prepare.
The store must commit the next journal and requested write together
against the expected journal, ownership epoch and roster. Release replies
only after that commit. Resume with a fresh local epoch before accepting
callbacks. A status reply belongs to exactly one outstanding query.
Active permits a fresh handshake. It grants no live access.

[SyncJoinStore](../core/src/main/kotlin/dev/androidagent/core/SyncJoinStore.kt)
owns the shared journal rules. Both session stores expose `joins` and create
two additive tables in the existing database. The invitation and bound join
IDs stay unique even after closure. The phone serializes reservations with
a local roster version starting at one. The journal holds the signed proposal,
public keys, receiver challenge, phase, worker epoch, revision, last decision
and pending notice flag. Windows keeps only a hash of the unused ticket.
Keep private keys, tickets, credentials and the full roster outside it.
An accepted decision updates both tables in one transaction when needed.
The adapter must use the worker's original entry for `apply`. A null result
requires dropping the event. Call `recover` once on process
takeover before dispatching new work. Recheck the returned entry and rights
before sending. Keep pending removal notices until a verified receipt.

The parts below are finished and tested on both stores, and no app calls
them. They share the `sync` database port of the session stores and make
their tables on first use.

- [SyncCbor](../core/src/main/kotlin/dev/androidagent/core/SyncCbor.kt): the
  one encoding of everything that is signed, hashed or sent, with limits.
- [SyncRoster](../core/src/main/kotlin/dev/androidagent/core/SyncRoster.kt) and
  `SyncRosterStore`: the member list as a chain that the phone signs.
- [SyncFrames](../core/src/main/kotlin/dev/androidagent/core/SyncFrames.kt):
  the frames after both sides are ready, their order and their flow limits.
- [SyncLegacyLinks](../core/src/main/kotlin/dev/androidagent/core/SyncLegacyLinks.kt):
  keeps a shared chat off the old links.
- [SyncChange](../core/src/main/kotlin/dev/androidagent/core/SyncChange.kt),
  [SyncLedger](../core/src/main/kotlin/dev/androidagent/core/SyncLedger.kt) and
  [SyncView](../core/src/main/kotlin/dev/androidagent/core/SyncView.kt): one
  signed edit, the log of all edits, and the state both devices show.

A change must name everything it depends on as a parent: the record it is
about, the versions it replaces and, for a message, the claim of its home. A
change that leaves one out is refused, so the verdict is the same on every
device. The adapter that wires these parts has to respect the following:

- The join journal counts roster versions on its own. Add the signed roster
  after the join is active and compare both versions on recovery.
- Isolate a chat in the transaction that first shares it, and leave isolated
  chats out of the pins and projects an old link sends.
- After a new roster call `SyncLedger.review`. A key change of a member and
  the repair after two contents under one ID are not written yet.
- `write` signs inside the database transaction. Measure that with a key in
  Android Keystore.

Android stores sessions in `:workspace`. Windows uses `:store-jvm`.
Both implement shared storage contracts. Windows UI talks to `MikeNode`
through `:node-contract`. The app wires the real node, runtime and store.
Keep process control and credentials out of the UI.

1. Windows Settings → Devices creates a single-use QR invitation. The phone
   pins the certificate key and pairs over TLS 1.3. Android protects pairing
   data with Keystore. Windows uses DPAPI. One phone can pair with several
   desktops. Each desktop accepts one paired phone.
2. The phone initiates transfers. A saved SSH computer can provide a tunnel
   through its pinned host. The desktop protocol and pairing still apply.
   Changing the route leaves project bindings, permissions, files and engine
   threads on their original device.
3. Exchange completed text and titles using durable cursors. Merge retries
   without duplicate rows. Preserve local deletions. A legacy TaskDesk
   assistant ID may use a manager-brief key with 24 lowercase hex digits.
   Windows stores it and omits it in replies to older phones. Advance the
   cursor even when the entire reply page was filtered.
4. Editing completed text advances a per-message revision and puts the same
   ID back in the outgoing page queue. Keep the original chat, role, time and
   local attachments. Accept a higher revision. For competing edits at the
   same positive revision, both stores keep the greater text in SQLite binary
   order. Revision zero represents unversioned data and cannot replace text.
5. Both ends signal edit support with TLS ALPN `mike-chat-edits/1`. With a
   legacy peer, omit the new field and keep the existing sync protocol.
   When a saved pairing first gains support, replay both histories once to
   recover versioned edits acknowledged by an older peer. This cannot infer
   which of two conflicting pre-upgrade copies was edited last.
6. Each paired desktop can opt into a view of the phone library through
   **Projects and pinned chats** in Android Computers. The phone sends a
   snapshot on connection and on change with ALPN `mike-chat-library/1`.
   This includes edit support. Older peers keep their existing wire format.
   A missing snapshot keeps the previous view. An empty one clears it.
   Windows keeps the view with the sealed pairing and joins by chat ID.
   Project names and opaque group IDs are display hints only. Local folders
   and pins stay independent.
   ALPN `mike-chat-projects/1` also supports removals and sends project pins
   and a flag for groups on the linked computer. Older peers get only the
   fields they know. **Include this computer’s library** is a separate opt-in
   for a specific computer and SSH host key. Android uses the phone drawer's
   grouping rules. Saved empty projects and titles of Codex and Claude
   conversations on that computer can then appear before import. The list
   carries display names, engine, times, pin flags and opaque keys. It sends
   no working directory field, native thread ID or message body. Titles can
   contain previews. A cold sync keeps the last native list for the same
   source until the phone has a list. A fresh empty list clears it.
   Windows can ask once for a listed item by key. The request expires in
   one minute if the phone does not poll in the foreground. Android checks
   the link, current list and key before offering import. The user confirms
   on the phone. Imported messages then follow normal chat sync. The view
   grants no folder access. Desktop pins do not change the phone's pins.
7. A message removed by going back in a chat stays in `sync_messages`, moved to
   the end, and is in `sync_hidden`. A page names it in `removed`, with ALPN
   `mike-chat-removals/1`, which includes the two above. The receiver deletes
   it with the steps shown for its turn, keeps what was said there since, and
   its engine goes on from before the cut. It passes the removal on once. A
   deleted chat stays a local matter and is never sent. A pairing that first
   gains this replays both histories once, as for edits. A removal that arrives
   while that chat works does not stop the run, so that run may still know the
   removed words.
8. Foreground sync and Android background jobs share a transfer lock.
   A per-desktop switch controls background work, including catch-up on exit.
   Android controls job timing. Revalidate pairing during transfer.
   If a sync reply ends early, try once on a fresh connection from the
   last saved cursors. A second early close still counts as a failure.
   Pairing, sign-in and explicit refusals get no extra attempt.
   Removing a link invalidates its work. Already transferred copies can remain.

## Connected devices (live control)

[CONNECTED_NODES](design/CONNECTED_NODES.md) is the plan. Live control sits
beside chat sync and never changes it. A device that never set it up makes
no peer call. The shared contracts are in `:core` (`ConnectedNodes`,
`NodeProtocol`). Transport and enforcement are in `:remote`.

1. **Setup.** Live control starts from an existing chat-sync pairing. The
   phone sends a one-shot `mike-node-enroll/1` request on the same pinned
   TLS listener. The sync key proves the pairing but never opens a live
   session. Each device generates its own inbound credential. The phone
   sends its credential with what its person chose to share. Windows asks
   its person and, only after acceptance, generates the phone's credential.
   It also stores its grants and allowed project folders. Declining, a
   timeout or a wrong key stores nothing on either device. Each desktop has
   one phone, as for chat sync.
2. **Link.** `mike-node/1` runs on the same listener. The phone dials out
   only while Mike is in front, directly or through its pinned SSH forward.
   It retries with bounded backoff and jitter and checks the stable device
   ID of the answering peer. The phone never listens, and Windows never
   falls back to SSH execution.
3. **Access.** Every request is checked on the device that performs it,
   and again after approval. The checks cover the target ID, live switch,
   confirmation, grant and project folder. Removing a grant, turning live
   control off or unpairing closes streams and stops affected remote work.
   Unpairing on either side also drops the chat-sync pairing on that side.
4. **Ordering.** Requests, Stop and approvals are handled concurrently.
   File and preview frames go through one bounded ordered lane per link,
   so chunks are never committed out of order. When that lane is full the
   reader waits, which can delay later frames, Stop included, behind a
   stalled preview. Untested, and acceptable only while previews stay
   small; revisit when preview is wired.
5. **Files and preview.** Transfers are capped, checked with SHA-256 and
   committed only inside an allowed scope. They need explicit consent to
   overwrite. Preview tunnels connect only to `127.0.0.1` on the host for
   a port bound to an approved run. The viewer listens only on loopback.
   Both answer only the link that opened them and have per-peer limits.
6. **Desktop runs on Android.** While Mike is in front, `PcLiveRuns` asks
   for status every three seconds. The list of active chats requires both
   Device status and Live chats. The open chat uses a separate watch with
   Live chats. Windows sends a snapshot and then changes up to five times
   a second. The phone draws the extra messages only until chat sync
   brings their stored copies. If several peers have the same chat, the
   phone follows the peer reporting an active run. Late pushes from the
   previous session are ignored. Closing the chat or losing Live chats
   permission ends its watch even if the connection stays up.
   Start runs allows sending text, queueing and Stop in allowed projects.
   Replies and Stop name the run on screen. A late request for a previous
   run is refused. Approvals need their own grant. A disconnect removes
   the live view. On reconnect the phone checks unconfirmed requests
   without sending them again. Files and preview remain separate.

## Other feature boundaries

- **Jev.** Settings owns the TypeSafe key and opt-in. Both are sealed with
  Android Keystore in a no-backup file. Expose the tool, browser operations
  and skill only when enabled. Check access again on each call. A loop
  belongs to one activation and stops when that activation changes.

- **Browser.** Keep each page tied to its chat. Enforce URL policy and
  local-network approval across navigation. Hidden pages must remain invisible
  through rotation. Verify a visible page before returning control to the user.
- **Voice.** Keep audio, interruption and routing in `:voice`. Check headset,
  speaker, microphone permission and app lifecycle on hardware. What a voice
  knows is given with its opening (`VoiceStart`), inside the service's limits
  (`VoiceBrief`); an engine that cannot take it is told with messages. While a
  call starts, only the start reports what went wrong. A lost connection gets a
  short grace; a temporary loss of the sound holds the call. Times to the first
  sound are in the log under `MikeVoice`, without anything that was said.
- **Voice in a chat that is not on Codex.** The chat keeps its engine, model and thread.
  The voice gets a thread of its own (`openVoiceFront`: no tools, no writes, nothing of the
  chat), which only listens. What it passes on arrives once as `VoiceEvent.Delegated` and
  `VoiceWork` starts or steers an ordinary run of the chat. So approvals, the screen lease,
  Stop and history are the same as for typed text. Two things can end: hanging up ends the
  call and leaves the work, and Stop on the work leaves the call. A spoken yes or no
  answers a gate only from the user's own transcript, never from the voice's wording.
  Claude's voice calls and Antigravity's live voice are not used: neither has a documented
  way in for another app (Claude: its own apps; Antigravity: its app and interactive
  terminal, not print mode). Checked 2026-12-27.
- **Voice messages.** A voice message is a user message with a recording, not a call. What is
  held and what a finger's move means is in `:ui-logic` (`HoldGesture`, `VoiceRecorder`);
  Android only records and plays. `VoiceMessages` in `:core` owns a note from the end of the
  recording until its text is sent: it belongs to the chat it was recorded in, is kept on disk
  so a restart does not lose it, and goes out once, or into the queue like typed text.
  A model that listens gets the recording itself: `CodexEngine` looks in the model list of
  that chat's Codex for `audio` in `inputModalities`, so a later model needs no change here.
  Codex drops sound for any other model without a word, so the choice is made again when the
  thread is open, and a model that does not listen gets the words in the same message. A chat
  on a computer sends the sound inside the message, up to 10 MB; a longer one is written down.
  Every other model, and Claude and Antigravity, get text.
  The text comes from one Codex turn with a `localAudio` input
  (`VoiceNoteTranscriber`): no saved thread, a Codex home of its own that holds a sign-in only
  while the turn runs, and nothing to act with, because what is said is often a command
  (`NOTHING_TO_ACT_WITH`: no shell, web, apps or subagents; read-only). A reply that is not
  marked as a transcript is refused. It needs a model whose `inputModalities` list `audio`;
  Mike asks for no other service and never sends the recording to Claude or Antigravity.
  A recording that is still running is lost if Android ends the app.
  The motion (`VoiceRecordingUi`) follows a 60 fps screen recording of WhatsApp that the user
  sent. Its distances are in `HoldGesture`: the slide to the lock starts at 24 dp and ends at 120.
- **Gemini Live as the voice.** `GeminiLiveVoice` in `:voice` is a second
  `RealtimeVoiceEngine` over Google's documented WebSocket (`gemini-4-live`, v1beta: the
  model with a free tier and history at the opening). It only listens, speaks and passes work
  on with one function, so every chat, also one on Codex, works as in the entry above. It
  uses only the user's own key: Settings owns it, sealed with Android Keystore in a no-backup
  file (`GeminiVoiceStore`), sent in a header, never in a URL or a log. It is off until the
  user adds a key, and Mike never falls back to it alone. The service closes connections
  regularly; the session resumes on a new one. Sound over a WebSocket comes faster than it
  plays: all of it is kept, and an interruption drops what was not heard yet.
- **Rules and panels.** Match events locally. Pass only needed fields to a
  model. Keep user approvals for actions. Test triggers separately from the
  actions they run. Recheck actual state after a live panel action.
- **Connected apps.** Use the protocol, SDK and host boundary. Validate
  enabled capabilities and grants. Preserve request IDs on retries.
- **Memory and privacy.** Treat shared memory as user context. Keep secrets
  out of it. Session folders organize files within the app's access.
  Review [data exposure](PERMISSIONS_AND_PRIVACY.md) when adding a tool.

## Looking up earlier decisions

The pre-consolidation tree is `dd59ebb2`. Run
`git show dd59ebb2:docs/ARCHITECTURE.md` for the full decision log or
`git show dd59ebb2:docs/STATE_MACHINES.md` for the earlier state review.
Check the matching revision before applying an old decision.
