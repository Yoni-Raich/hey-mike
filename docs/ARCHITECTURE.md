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
  Keep a draft separate from both. Match late events to the correct turn.
- The engine belongs to the turn. Keep a separate native thread per engine.
  Switching engines must preserve visible history without sharing provider
  thread IDs. Distinguish a resumed session from a fresh thread with context.
- A delegated task has its own identity and progress. A receipt confirms
  submission only. Check status before retrying a task with an unknown result.
  Reuse the request ID and the same arguments. Child text conveys no authority.
- Stop revokes new calls first, then interrupts active work. Preserve completed
  side effects in the record. Never report rollback without evidence.

## Parallel chats, one phone

`DeviceLease` serializes phone access. A run using the screen keeps it until
the run ends. Other calls that need a short lease release it after the call.
Independent model work can continue while a chat waits for the screen.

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

Windows uses English labels, menus, dialogs and tray text regardless of the
system language. Keep the shell left to right. The language of the interface
does not control the direction of chat text, titles or file names. Keep
bidirectional text support and test mixed-language input and selection.

Use the shared `AgentOrb` for the sidebar, welcome screen and chat header.
Keep reduced motion support. The composer places attachments, input and send
on one row and keeps actions for the active turn below it.

## Phone and desktop chat sync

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
6. Foreground sync and Android background jobs share a transfer lock.
   A per-desktop switch controls background work, including catch-up on exit.
   Android controls job timing. Revalidate pairing during transfer.
   Removing a link invalidates its work. Already transferred copies can remain.

## Other feature boundaries

- **Jev.** Settings owns the TypeSafe key and opt-in. Both are sealed with
  Android Keystore in a no-backup file. Expose the tool, browser operations
  and skill only when enabled. Check access again on each call. A loop
  belongs to one activation and stops when that activation changes.

- **Browser.** Keep each page tied to its chat. Enforce URL policy and
  local-network approval across navigation. Hidden pages must remain invisible
  through rotation. Verify a visible page before returning control to the user.
- **Voice.** Keep audio, interruption and routing in `:voice`. Check headset,
  speaker, microphone permission and app lifecycle on hardware.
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
