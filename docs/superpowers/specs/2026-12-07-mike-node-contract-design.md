# The Mike node and its UI contract — design

Date: 2026-12-07. Status: architect's design for stages 1 to 3 of
`2026-12-07-mike-desktop-design.md`. Written from an inventory of the phone
UI at `feat/mike-desktop` (109 state fields, 105 view-model functions).

## Why this document exists

The umbrella design says both apps consume one contract. This document says
what that contract is, what moves into the node, and how the code is laid out,
so that stage plans can be written from it.

## What the inventory found

1. **The phone UI is built around one open chat.** Messages, run state, model,
   usage, attachments and permission level describe the chat held in a private
   `current` value of `AgentViewModel`. Almost no call takes a chat id.
2. **Some node state is not in the UI state.** A pending engine change lives
   only in view-model memory. Model picks per engine, the default engine and
   pins live in the phone's UI preferences.
3. **Rules live in composables.** The composer decides steer or queue, which
   button shows, and runs the built-in `/` commands. Choosing another chat
   deletes the previous one if it was blank.
4. **Calls have no id and no answer.** A refusal becomes one global error
   string. Thirteen calls skip the view model and reach the coordinator from
   `MainActivity`.
5. **Types cannot travel.** State and calls carry `android.net.Uri`,
   `java.io.File`, raw `JsonObject`, and types of `:remote`, `:runtime`, `:web`
   and `:a11y`. Local file paths sit inside messages and queued turns.

## The contract

One interface, held by a UI whether the node is in the same process or on
another machine:

```kotlin
interface MikeNode {
    val info: NodeInfo                       // id, name, kind, version, capabilities
    val state: StateFlow<NodeState>          // everything that is not one chat's content
    fun chat(chatId: String): Flow<ChatState> // one chat, while someone watches it
    val requests: Flow<UiRequest>            // the node asks a UI to do something
    suspend fun perform(intent: Intent): IntentResult
    suspend fun ask(query: Query): QueryResult // reads with no side effect
}
```

### State

**`NodeState`** is small and always current:

- the chat list: per chat its id, title, home, engine, place (folder), parent,
  pin, last activity, and a **status for the list**: idle, working, waiting
  for approval, waiting for an answer, finished unseen, failed, stopped,
  outcome unknown. The list is how the user sees what needs them, so the node
  computes this once for every UI;
- the run queue: queued turns of every chat, and whether the queue is paused;
- engines: for each engine whether it is installed, its version, the sign-in
  status as a label, its models, its commands;
- accounts by label, and usage per account;
- settings: default engine, model and effort per engine, long context, memory
  settings;
- paired nodes and their reachability (empty until stage 4);
- the app's own update status.

**`ChatState`** is one chat in full:

- its messages;
- its run: `RunState`, the pending approval, question or panel, child agents;
- its composer state, computed by the node: whether a message would be sent,
  steered or queued, which of those the user may choose, and why a choice is
  forced; whether Stop, Compact and engine commands are allowed now;
- its model, effort and engine, and a pending pick for the next message;
- plan mode, permission level, context and token usage, a usage limit reached;
- files staged for the next message.

Everything in both is `@Serializable` and free of platform types. A file is a
`FileRef` (chat, relative path, name, size, type, content hash), never a path.
A local UI turns a `FileRef` into a local path through a local-only helper; a
remote UI fetches it by hash.

**View state stays in each UI**: which chats are open and in which pane, open
menus and sheets, scroll position, text being typed (the node stores drafts,
but typing is local), banners.

### Intents

- Every intent names its chat. There is no "current chat" in the node.
- Every intent carries an id made by the caller. `perform` answers
  `Accepted` (with a value when there is one, such as a new chat's id) or
  `Refused` with a reason code and a sentence for the user. A refusal is an
  answer to that call, not a global error.
- An intent that may have reached the node is never sent again. The caller
  asks for the result of that id.
- Each intent is marked **any UI** or **local only**. Sign-in, sign-out,
  account changes, and anything that carries a password or a pasted code are
  local only: a remote UI is refused. This keeps secrets on their node.

The first desktop release needs these groups: chats (create with a folder,
rename, delete, pin, draft); sending (submit with a delivery choice, stage and
remove files, plan mode, compact); run control (stop a chat, stop all, cancel
a queued turn, resume the queue); approvals, questions and panels; model,
effort, engine, long context, permission level; usage-limit actions; accounts
and engine sign-in; chat-folder files; memory settings; the app's update. The product design in
`docs/design/mike-desktop/DESIGN.md` is the list of what the UI must be able to do.

### Rules that move from the UI into the node

These are today's rules, unchanged, stated once so no UI re-implements them:

- **Delivery.** The node decides what a submitted message is: a new turn, a
  steer into the running turn, or a queued turn. It forces a queue when files
  are attached, when the run is still starting, or when the engine cannot
  steer. A typed message is first offered to a pending approval or question.
- **Capture at submit.** Engine, model, effort, plan mode and skill are
  captured when the message is submitted, not when its turn starts.
- **Draft restore.** A refused submit returns the text to the draft only if
  the user has not typed something new.
- **Model and engine change during a run.** A same-engine pick applies to the
  next message. A pick for another engine waits until the chat is free and has
  nothing queued. The waiting pick is node state and is saved.
- **Stop.** Stopping a chat first holds that chat's queued turns, so the next
  one is not released at the user unannounced. Stop revokes new tool calls,
  then interrupts. What could not be confirmed is reported, never assumed.
  "Stop all" holds every chat's queue. Today the phone pauses the whole queue
  on any stop; `SessionRunQueue` gains a hold per chat beside it.
- **Queued turns** can be edited, sent now, or removed while they wait.
- **Blank chats.** Only the home node deletes a blank chat, when its own UI
  leaves it or at start. Opening a chat from another UI never deletes anything.
- **Built-in commands.** The node lists them with the engine's commands and
  the skills. `/compact`, `/plan`, `/rename`, `/status` and `/limits` are
  intents; `/new` and `/model` are things the UI does.

Plan mode becomes a saved setting of each chat. It is one unsaved global flag
today, which cannot work with two chats open.

### The node asks the UI

`requests` carries what the agent or the node wants shown: open this chat,
put this text in the composer, show the add-computer form. A request has an
id and is acknowledged by the UI that handled it. It goes to the UI the user
last acted in; a UI on the same machine wins a tie.

### Text

The node writes English notes into chats and English reasons into refusals, as
the phone does today. The desktop's own labels live in string resources from
the first commit, in English, so a Hebrew interface is a translation and not a
rewrite. Layout direction for right to left is tested from the first screen.

## Code layout

| Module | Kind | Holds |
|---|---|---|
| `:core` | JVM, exists | Contracts, coordinator, runs, queue, engine switch, panels |
| `:engine-codex`, `:engine-claude`, `:mcp-loopback`, `:remote` | JVM after stage 1 | As today |
| `:ui-logic` | JVM, new in stage 1 | Pure presentation logic moved out of `:app` with its tests: chat row folding, right-to-left helpers, approval summary, composer commands, model groups, chat list filters, notices |
| `:node-contract` | JVM, new | The interface and types above |
| `:node` | JVM, new | The implementation: what `AgentGraph` wires and the node rules of `AgentViewModel`, behind `NodePlatform` |
| `:store-jvm` | JVM, new | `SessionStore` on SQLite for the JVM, same tables as the phone's version 9 |
| `:runtime-desktop` | JVM, new | Codex and Claude hosts for Windows, later macOS and Linux |
| `:desktop` | Compose desktop app, new | Theme, components, screens, tray, notifications, updater, installer |

`NodePlatform` is what differs per platform: the session store, the secret
box, the two runtime hosts, the device tool gateway (none on the desktop), a
settings store, a clock, and where files live.

### Conformance tests

The rules above are written as tests against `MikeNode`, with a fake engine.
They run in `:node`. In stage 3 the phone's node must pass the same tests,
which is how the two apps are kept from drifting.

### Desktop runtime rules

From the study of T3 Code, which has solved these on Windows:

- Start the real executable, never a `.cmd` shim. Find it through `PATH` and
  the known install layouts.
- Codex: install the pinned package in a folder per version with a pointer to
  the active one. A running chat holds its version, so an update never removes
  a binary in use. The user's own Codex install is never changed.
- Start every child without a console window, and end a chat's process tree
  as a tree.
- Each engine process serves one node. A hung process must not stall other
  chats; where the engine allows it, a chat gets its own process.
- Sign-in runs the engine's own login. Mike never reads or copies a
  credential file.

### Testability rules for the desktop UI

- Every control and every row has a stable test tag.
- Every screen can be built from a `NodeState` and `ChatState` given by a
  fake node, so each state in the design can be shown without an engine.
- A Gradle task renders every screen state to an image: dark and light, left
  to right and right to left, at wide and narrow widths. QA agents read these
  images.
- A scripted fake node plays a whole run (thinking, commands, an approval, a
  question, a failure), so interaction can be tested without spending the
  user's subscription.

## Decisions made by Claude

1. The contract uses `:core` types where they are platform-free and adds
   `@Serializable` to them. Wire formats for the link are a stage 4 matter.
2. Plan mode is saved per chat.
3. A stop holds the queue of its own chat only. This follows the product
   design (`docs/design/mike-desktop/DESIGN.md`, section 14) and needs an
   addition to `SessionRunQueue`; the phone's behaviour does not change until
   stage 3.
4. Pure presentation logic moves to `:ui-logic` in stage 1. The phone imports
   it from there, with no behaviour change.
5. The node's rules are first written in `:node` for the desktop. In stage 3
   the phone's view model calls them and its own copies are deleted.
