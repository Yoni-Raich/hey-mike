# Mike Desktop and Mike nodes — design

Date: 2026-12-07. Status: approved by the user in chat on 2026-12-07; the repository owner agreed to stage 3. Base: `dev` at `983c8439`. Branch: `feat/mike-desktop`.

This is an umbrella design. It fixes the model, the terms and the order of
work. Each stage below gets its own plan and its own pull requests.

## Intent

Today Mike is a phone app. A computer is a place the phone drives over SSH.
The user spends much of the day at a computer and wants Mike there as a
first-class app, equal to the phone:

- manage every chat from the desktop;
- open chats that run on the computer, with no phone involved;
- drive the phone from the desktop;
- move between phone and computer and have the conversation follow.

Two use cases came from the user, and both must work:

1. **Code project on the computer.** The chat runs on the computer. From the
   phone the user only watches, asks and steers. The computer is on.
2. **General conversation.** The user starts on the computer and continues on
   the phone while the computer is off. When the computer is back, the same
   chat can act on the computer again.

## Terms

| Term | Meaning |
|---|---|
| Node | One installed Mike: the phone app or the desktop app. Later also a server without a screen. |
| Chat | The durable conversation: its messages and metadata. Copied to every paired node. |
| Home | The node where a chat's next turn runs. A chat has exactly one home at a time. |
| Thread | An engine's own conversation state for one chat on one node. A chat may have several; the ones not in use are parked. |
| Move | Changing a chat's home. |
| Takeover | A move made while the old home cannot be reached. |
| Link | The authenticated, encrypted connection between two paired nodes. |

## Goals

1. Desktop Mike works alone: sign in, open chats that run on this computer in
   a folder, and use every chat feature that is not tied to a phone.
2. Every node shows one chat list: its own chats and the chats of every paired
   node, each marked with its home.
3. Any chat can be driven from any node while its home is reachable: watch it
   live, send, steer, queue, stop, answer approvals and questions.
4. A chat can move home. When its home is off, the user can continue it on the
   node in hand.
5. A chat on the desktop can use the phone's tools while the phone is linked.
   A chat on the phone can start work on the desktop while it is linked.
6. No third-party cloud. Nodes talk to each other directly over the home
   network or a VPN such as Tailscale.

## Non-goals for the first release

- Voice on the desktop.
- Running standing rules (`:automations`) on the desktop. Their triggers are
  phone events.
- The internal browser (`:web` is an Android WebView).
- Tools that control the desktop screen.
- Antigravity as an engine of the desktop node. Its engine is built around
  SSH today; chats on Antigravity keep running from the phone.
- macOS and Linux installers. Nothing in the shared code may be Windows-only.
- Replacing SSH computers. They keep working as they do today.
- A web UI, sharing between users, or a server node. The design leaves room
  for a server node; it is not built now.

## Anti-goals

These would make the work a failure even if it runs:

- **A second API that drifts.** The phone UI and the desktop UI must consume
  the same contract. A separate "remote API" beside `AgentViewModel` is not
  acceptable as the end state.
- **Two nodes running turns of one chat at the same time** while they can
  reach each other.
- **A claimed outcome that was not confirmed.** A lost link makes a stop or a
  task outcome unknown, as a lost SSH connection does today.
- **Replaying a user message or a tool call** after a reconnect.
- **Secrets leaving their node.** Tokens, passwords, `CODEX_HOME` and Claude's
  sign-in files are never copied between nodes.
- **A regression on the phone.** With no desktop paired, the phone behaves
  exactly as it does today.

## Constraints found in the code

- `:core` and `:connect-protocol` are plain Kotlin/JVM. `AgentCoordinator`,
  `AgentRuns`, `SessionRunQueue`, `EngineSwitch`, `ChatHandoff`, panels and
  live cards already live in `:core`.
- `:engine-codex`, `:engine-claude` and `:mcp-loopback` are Android library
  modules with no `android.*` import. `:remote` has one Android file,
  `KeystoreSecretBox`. Two fully qualified `android.util.Log` calls remain
  (`CodexEngine.kt:69`, `RemoteHub.kt:1021`), and `remote/consumer-rules.pro`
  holds the JSch keep rules; stage 1 replaces the calls and moves the rules to
  `:app`.
- Delta transfer is a dev-only feature: `prod` builds set
  `DELTA_TRANSFER=false`, and the applier is a JNI library built with the NDK.
- Full access is per chat and signed on the phone, so an agent cannot raise
  it. `RemoteAccess` (Ask or Full) is only the Codex sandbox on a computer.
- `AgentService` is `START_NOT_STICKY`, stops when the task is swiped away,
  and is started when the app is opened. Nothing starts it at boot.
- `EngineKind.ANTIGRAVITY` exists and its engine is built around SSH.
- `SessionStore` is an interface in `:core`. Its only implementation,
  `LocalSessionStore` in `:workspace`, uses Android SQLite (schema version 9).
- The screen state `AgentUiState` is built in `AgentViewModel` (`:app`, 2,428
  lines) and refers to types from `:remote`, `:web` and `:runtime`.
  `AgentGraph` in `AgentApplication.kt` wires every service by hand.
- `CodexEngine` only needs a `Process` speaking the app-server protocol.
  `RuntimeHost` and `ClaudeProcessHost` are the interfaces a platform
  implements to start the engines.
- A chat already survives an engine change: `EngineSwitch` parks the old
  thread, and `AgentEngine.seedHistory` gives the new thread what it missed as
  real turns (Codex `thread/inject_items`, Claude transcript records), within a
  24,000-character budget, with a text block as the fallback.
- The phone already offers its tools to a thread that runs elsewhere, and the
  `computers` tool (`status`, `browse`, `new_project`, `open_chat`,
  `start_task`, `task_status`, `cancel_task`, `add`) is present in every chat.
  `ComputerTasks` keeps durable receipts keyed by a stable `requestId`.
- The Codex app-server version is pinned across phone and computers and
  checked by sha256 (`WindowsHost`, `LinuxHost`).
- Claude compliance rules from `2026-09-30-claude-subscription-design.md`
  apply on the desktop too: run the official unmodified `claude`, never bundle
  it, sign in inside `claude`, never read or copy its sign-in files.
- Build: Kotlin 2.1.0, AGP 8.7.3, Gradle 8.9, Java 17. Compose Multiplatform
  1.8.0 needs at least Kotlin 2.1.0, so a desktop module fits without a
  Kotlin upgrade. A later Compose Multiplatform release may need one.
- Existing rules stay: the UI observes app events and never raw engine JSON;
  Stop revokes new tool calls first and then interrupts; all phone device
  operations go through `:device-tools`.
- The user writes Hebrew. The desktop UI must lay out right to left correctly.

## Approaches

**A. One brain on the phone, the desktop as a remote screen.** The phone keeps
every chat and runs everything. The desktop only shows and sends. Smallest
change. Rejected by the user: the desktop is useless when the phone is off or
unreachable, and chats cannot be opened on the computer without the phone.

**B. Equal nodes, chats copied everywhere, one home per chat.** Chosen. Each
node is a full Mike. Messages are copied to every paired node. A chat runs in
one place at a time and can move. It extends a rule the app already has: a
chat is its messages, and an engine thread can be replaced.

**C. Full multi-writer sync, including engine state.** Every node could run
the same thread. Rejected: an engine thread lives in files and processes on
one machine, so two nodes cannot both continue it. Approach B gives the same
feeling to the user without pretending otherwise.

**For the desktop app itself:**

- **Compose Multiplatform desktop, in this repository.** Chosen. It is Kotlin
  on the JVM, so the desktop runs the same `:core`, engines and coordinator as
  the phone, with no second copy of the contracts.
- **A web UI served by the phone.** No install and no version gap, but it
  needs a second UI in another language, and it cannot run chats on the
  computer. It only fits approach A.
- **Electron or Tauri.** A good UI toolkit, but every contract and the whole
  node would be written a second time.
- **A fork of T3 Code** (MIT, TypeScript, Electron). It is a finished desktop
  app for Codex and Claude, suggested by the user as a possible base. Not used
  as a base: its server is a different brain with a different session model,
  so Mike's node, sync, panels, memory and phone tools would all be written a
  second time in TypeScript, and a fork of a fast-moving project must be kept
  up. It is used as a reference for desktop behaviour: layout, keyboard use,
  how it starts and supervises the engines on Windows.

Compose also lets the desktop reuse the phone's own screens. The phone UI is
Jetpack Compose with Material 3, and Compose Multiplatform has the same APIs,
so chat rows, panels, live cards and menus can be ported instead of designed
and written again. The two apps then look and behave as one product.

## The design

### 1. A node that runs without Android

A new JVM module (working name `:node`) holds what `AgentGraph` wires today,
without Android: sessions, engines, routing, runs, the run queue, chat titles,
user memory, accounts, usage, knowledge, workflows, panels and computer tasks.

What differs per platform goes behind interfaces that the phone app and the
desktop app each implement:

| Service | Phone | Desktop |
|---|---|---|
| Session store | Android SQLite (today's) | SQLite on the JVM, same tables |
| Secret box | Android Keystore (today's) | The operating system's credential store |
| Codex runtime (`RuntimeHost`) | Staged binaries (today's) | The pinned official package, downloaded and sha256-checked |
| Claude host (`ClaudeProcessHost`) | musl loader (today's) | The official `claude` for that OS |
| Device tools | `:device-tools` | None of its own; the phone's, over the link |
| Notifications, overlay | Android | Tray and OS notifications; no overlay |

`:engine-codex`, `:engine-claude`, `:mcp-loopback` and `:remote` become JVM
modules. `KeystoreSecretBox` moves behind the secret-box interface.

### 2. One contract for every UI

A second JVM module (working name `:node-contract`) defines what a UI may see
and do. It is serializable from the start, because a remote node uses it too.

- **State.** The chat list; for each chat its messages, run state, tool and
  status cards, queued turns and pending interaction (approval, question,
  panel); usage; account labels; models; skills; computers and nodes by label
  and status. Never a secret.
- **Intents.** Create a chat (home, engine, folder), send (text, attachments,
  model, effort, plan, steer or queue), stop one chat or all, answer an
  approval or a question, act on a panel, rename, delete, pin, choose a model
  or engine, move, cancel or resume queued turns, compact.
- **Each intent carries an id made by the caller.** The node answers accepted
  or refused with a reason. A transport never sends an intent a second time
  once it may have arrived; the caller asks what happened to that id instead.
  This is the `requestId` rule of `ComputerTasks`, applied to every intent.

`AgentUiState` splits in two: node state (above) and view state that belongs
to one screen (the open chat, open sheets, scroll, text being typed).
`AgentViewModel` becomes an adapter from the contract to the phone screen.

### 3. Chats, homes and threads

- `ChatSession` gains its home node. A chat with no home recorded lives on the
  node that holds it, so existing chats need no migration.
- Parked threads are kept per node and engine, where they are per engine today.
- Only the home writes into a chat. A message typed on another node is sent to
  the home as an intent, and the home appends it. So every chat has one writer.
- A chat bound to a computer over SSH (`RemoteBinding`) stays as it is: its
  home is the phone.
- **One PC that is both a saved SSH computer and a desktop node.** Its
  existing SSH chats stay with the phone and keep working. They appear once in
  the list, as phone chats that work on that computer. The desktop node does
  not resume a native thread that a synced chat is bound to; Codex's own
  writer lock and Mike's existing "offer a copy" rule cover the time before
  the nodes are linked. Letting the desktop node adopt such a chat, keeping
  its native thread, belongs to stage 6.

### 3a. Codex sign-in on the desktop

Mike never changes the user's own Codex CLI login in `~/.codex`. The desktop
node signs in inside a private home and keeps its accounts in its own
`CodexAccountVault`. The app-server that runs chats uses the computer's own
`~/.codex` configuration and receives an externally managed access token from
that vault, as a computer receives one from the phone today
(`PhoneAccountTokens`). Spike 0a proves this. If it cannot work, the fallback
is the computer's existing CLI login with no account vault on the desktop.

### 4. Sync

- Each node keeps an append-only change log per chat: message added, message
  finished, title changed, home changed, chat deleted. Each entry has the
  writing node's id and that node's own counter.
- Paired nodes exchange "everything after this counter" whenever they are
  linked. Nothing is lost by an interrupted exchange, and receiving an entry
  twice changes nothing.
- Streaming text is not logged. It travels as live events while a node is
  watching; the finished message is what gets logged.
- "What a thread has seen" becomes a counter per writing node. Today it is one
  timestamp (`ParkedThread.seenUntil`), which stops being correct once two
  nodes can write messages close in time.
- Attachments and chat-folder files are fetched on demand by content hash, as
  whole files. Delta transfer is not required; it may be added where both
  nodes have it.
- The user-memory profile is copied between nodes; the last write wins and the
  existing backups keep the previous version. Knowledge, workflows, standing
  rules and saved panels stay on the phone in the first release.

### 5. The link

- **Pairing.** One node shows a QR code or a short code; the other reads it.
  Each stores the other's public key and name in its secret box. Unpairing
  removes both.
- **Transport.** TCP with TLS 1.3, each side pinning the other's key from
  pairing. Both platforms have this built in. Both nodes listen and both dial;
  the first connection wins. Addresses come from the last one that worked,
  local discovery, and a saved VPN address, as a saved computer has today.
- **Reachability.** The desktop app starts with the user's login and stays in
  the tray, so it reconnects by itself after the computer is switched on. The
  phone is reachable only while the user has Mike running on it. Mike never
  starts by itself on the phone for the link: no start at boot and no sticky
  service. When the phone is not reachable, the desktop says so and asks the
  user to open Mike on the phone.
- **Versions.** The protocol is versioned, with capabilities announced at
  connect, as `:connect-protocol` does. A node that meets a newer major
  version says which side must update. Phone and desktop are built from the
  same commit and the same `version.properties`.
- **What travels:** sync entries, live events of a watched chat, intents, tool
  calls for the other node's gateway, and file blocks.
- **Trust.** A paired node is the same user, but its input is parsed as
  untrusted. Tool calls from it pass the same gateway, permissions,
  `DeviceLease` and approvals as local ones.
- **Who decides about the phone.** The phone does. Each paired node has an
  access level set on the phone, Ask by default. A desktop chat with full
  access never auto-allows an action on the phone; under Ask, each phone
  action that the phone would ask about is asked. The card can be answered on
  any node, because it is the same user, and the phone records the answer. A
  chat's own full-access level is changed only on its home node.
- **Stop** from any node goes to the home. If the link is down, the UI says
  the stop could not be confirmed.

### 6. Tools across nodes

The tool list of a chat does not change when a node comes or goes. A tool
whose node is unreachable answers that it is not reachable.

- **Desktop chat, phone linked.** The phone's device tools are offered, as
  they are today to a thread on an SSH computer.
- **Phone chat, desktop linked.** The desktop appears in the `computers` tool
  as a computer. `browse`, `new_project`, `open_chat`, `start_task`,
  `task_status` and `cancel_task` go over the link. `start_task` creates a
  child chat whose home is the desktop and keeps its receipt in
  `ComputerTasks`.

This covers the second use case: the user continues on the phone while the
computer is off, the computer starts, the link returns by itself, and the next
`computers` call in that chat succeeds. Nothing is reloaded.

### 7. Moving a chat

- **Move, both nodes linked.** The old home finishes or stops its turn and
  parks its thread. The new home opens or resumes its own thread and seeds
  what that thread has not seen through `seedHistory`.
- **Takeover, old home unreachable.** The user confirms once per chat. The new
  node becomes home with a higher home number.
- **If both wrote while apart.** When the nodes meet again, every message is
  kept, ordered by time. The node with the higher home number stays home. The
  chat shows a divider that says it continued on the other node while they
  were apart. No message is dropped or merged into another.
- **A chat bound to a project folder** stays where the folder is by default.
  The phone drives it remotely. Moving it is offered with a clear statement
  that the project's files do not come along.
- **Memory across a move.** The safe behaviour is the existing one: recent
  turns within a budget. The budget becomes a setting per engine. Carrying the
  engine's full native history between machines is decided by a spike (below).

### 8. The desktop app

- Compose Multiplatform desktop, Windows first.
- Layout: chat list on one side with filters (all, this computer, phone,
  projects, pinned); the chat in the middle; an optional side area for the
  chat's files and activity. Two or more chats can be open side by side, which
  suits chats that run in parallel.
- Composer with attachments by drag and drop, model and engine menu, steer or
  queue, plan mode, stop.
- Approval and question cards, with OS notifications for them and for
  finished runs.
- Sign-in: Codex through the engine's own login (link and code); Claude through
  the computer's own `claude`, under the compliance rules above.
- Its own Compose UI on the shared contract. Sharing composables with the
  phone is a separate later project, because it would touch every UI file of a
  fast-moving app.
- Panels (`show_ui`): the state lives in `:core`; the desktop needs its own
  renderer. Until it has one, a panel shows its text fallback.

## Stages

Each stage leaves the phone app working and is useful by itself.

0. **Spikes, thrown away afterwards.** Each runs just before the stage that
   needs it.
   a. Before stage 1: the engine modules built as JVM modules, and
      `CodexEngine` and `ClaudeCodeEngine` driven from a plain JVM `main` on
      Windows, including the sign-in rule of section 3a.
   b. Before stage 6: native history across machines. Copy a Claude
      transcript and a Codex thread to another machine and resume there. The
      answer sets how much memory a move can keep.
   c. Before stage 4: a pinned-key TLS link between an Android app and a JVM
      process.
1. **Modules to the JVM.** The engines, `:mcp-loopback` and `:remote` build as
   JVM modules. No behaviour change. Gate: the full test gate and a phone run.
2. **Desktop Mike alone.** `:node`, `:node-contract`, the JVM session store,
   desktop runtime hosts, sign-in, the desktop UI, a Windows installer. New
   code only; `:app` is not changed.
3. **The phone on the same node and contract.** `AgentGraph` and
   `AgentViewModel` move onto `:node` and `:node-contract`. This is the
   largest and riskiest step and is done in small pull requests.
4. **Link, sync and remote driving.** Pairing, transport, the change log, one
   chat list everywhere, live view and intents.
5. **Tools across nodes.** Phone tools in desktop chats; the desktop as a
   computer for phone chats.
6. **Move and takeover.** With the memory behaviour the spike supports.
7. **Later, each its own design:** phone screen mirror and phone settings from
   the desktop; rules, panels and knowledge managed from the desktop; a server
   node that replaces the SSH setup; macOS and Linux installers; shared UI.

Stage 2 comes before stage 3 on purpose. The node and contract are first built
as new code, shaped by what `AgentUiState` needs today, and proven in a real
app. Only then is the phone's centre moved onto them.

## How the work is run

The user appointed Claude as architect on 2026-12-07. Developers are Claude
Opus 5.5 agents, one per task, each in its own checkout. Every stage ends with
a gate before the next one starts:

1. Code review by agents who did not write the code, against this document
   and the stage plan.
2. The Gradle test gate of `AGENTS.md`, plus the desktop module's tests.
3. QA on the running app by agents who use it as a user would and report what
   they saw, with screenshots.
4. Fixes, then the checks again.

So that QA agents can see and operate the desktop app, every screen is
reachable in Compose UI tests, every control has a stable test tag, and a
Gradle task renders each screen state to an image in both themes and both
text directions.

## Left to the builder

- Module names and boundaries beyond the responsibilities above.
- The SQLite library on the JVM and the credential store per OS.
- The wire encoding of the link and of the change log.
- The exact Compose Multiplatform version, at least 1.8.0.
- The local discovery method.
- The desktop UI's visual design, within the layout above.

## Decisions made by Claude, for the user to check

1. The first release targets Windows. It works for every user, not only for
   developers: an installer, a first-run flow that explains sign-in and
   pairing, and a check for a newer release on GitHub as the phone app does.
   The installer is not code-signed, because there is no signing certificate;
   the release notes say what Windows shows for an unsigned installer.
2. The desktop signs in to Codex by itself and keeps its own account vault. It
   does not borrow the phone's token, and it never changes the user's own
   Codex CLI login (section 3a).
3. Desktop chats use the computer's own Codex configuration, MCP servers and
   skills, as computer chats do today.
4. The phone decides about its own actions: access per paired node, Ask by
   default, and a desktop chat's full access does not reach the phone.
5. Takeover asks once per chat. It is never silent.
6. Existing SSH chats on a PC that also runs a desktop node stay with the
   phone; adoption comes in stage 6.
7. The user-memory profile is copied between nodes with last write wins.
8. Files sync as whole files by hash; delta transfer is optional.
9. TLS with pinned keys, not a custom encrypted protocol.
10. Antigravity is not an engine of the desktop node in the first release.
11. The desktop UI is not shared with the phone UI in this project.
12. The desktop is built before the phone is moved onto the shared node.

## Answers from the user, 2026-12-07

1. **Phone reachability.** The phone is reachable only while the user has
   started Mike on it. Mike must not start by itself in the background. The
   desktop is mainly for work on the computer; driving the phone from it is
   occasional.
2. **Audience.** Mike has a handful of users today, but the desktop must work
   properly for everyone. The extent is the architect's call (decision 1).
3. **Repository owner.** Yoni agreed to stage 3 in this repository.
