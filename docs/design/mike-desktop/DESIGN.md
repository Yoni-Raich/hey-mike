# Mike Desktop — product design

Date: 2026-12-07. Status: accepted by the architect on 2026-12-07 with the rulings in section 14; shown to the user for comments.
Scope: the Windows desktop app of stage 2 (see the [current plan](../../PLAN.md)),
with room kept for stages 4–6 (phone link, one chat list, move).
Mockups: [`mockups/index.html`](mockups/index.html).

This document is written so that a developer can build the UI without asking.
Sizes are in dp (Compose `Dp`; 1 dp = 1 px at 100 % Windows scale). Text sizes
are in sp. Where the phone already has a rule, the desktop keeps it and the
phone file is named.

---

## 1. Principles

1. **What needs you comes first.** Many chats run at once. The first thing
   the eye meets in the list, the tray and the taskbar is what is waiting for
   the user: an approval, a question, a failure. Everything else waits its turn.
2. **Say only what is true.** Stop never claims to undo. A run whose end Mike
   could not confirm says "not confirmed", not "stopped". A "Starting" state
   comes from a real engine signal, never a timer. Nothing is sent again by
   itself after a reconnect.
3. **One Mike.** A phone user knows it at once: the same black chat ground,
   warm list, teal and blue status, the orb, the pill composer with its
   Steer / Queue switch, the same words. Desktop changes what the width and
   the keyboard allow, nothing more.
4. **The keyboard reaches everything.** Every action has a key or a palette
   entry. Focus always lands somewhere useful, and never jumps away from a
   field the user is typing in.
5. **Words keep their own direction.** Each paragraph reads in the direction
   of its own text. Code, paths and commands are always left to right, even
   inside Hebrew.
6. **Place is quiet until it matters.** Where a chat lives (this computer, the
   phone) is shown, but only loudly when it changes what the user can do.

---

## 2. Information architecture

```
Window
├── Chat list (start edge)            — every chat, grouped by need
│   ├── Header: orb · "Mike" · New chat · Search (palette)
│   ├── Filters: All · Projects ▾ · Pinned   (later: This computer · Phone)
│   ├── Sections: Needs you · Working · Pinned · Today · Yesterday · Earlier
│   └── Footer: account and usage · Settings · update pill
├── Chat panes (centre, 1 to 3 side by side)
│   ├── Pane header: title · place line · run pill · Stop · side-area toggle · ⋯
│   ├── Messages (readable column, max 760)
│   ├── Dock: approval / question / panel / limit / queue
│   └── Composer: attachments · field · Steer|Queue · Stop · Send · chips
├── Side area (end edge, optional) — tabs: Activity · Files · Details · Subagents
└── Overlays: command palette · model menu · slash menu · dialogs · toasts
Outside the window: tray icon and menu · Windows notifications · taskbar badge
```

A **chat** is the unit. Projects (folders) are a property of a chat, not a
container: a chat may have a folder or none ("general chat"). Places (nodes)
are a property too: in the first release every chat lives on this computer.

---

## 3. Window and layout

### 3.1 Title bar

The native Windows title bar is kept (decorated window). Its colour is set to
the `chrome` token with `DwmSetWindowAttribute` (`DWMWA_USE_IMMERSIVE_DARK_MODE`
and, on Windows 11, `DWMWA_CAPTION_COLOR`) through JNA, so it matches the theme.
Caption buttons, Snap Layouts on the maximise button, drag, double-click and
the system menu all behave as Windows users expect. The title bar follows the
Windows display language: on Hebrew Windows its buttons are on the left.

Window title: `Mike` when nothing waits; `Mike — 2 need you` when something
does, so Alt+Tab and the taskbar preview carry it.

Minimum window: 560 × 520. Default first size: 1280 × 800, centred; then the
last size, position and maximised state are restored per monitor.

### 3.2 Regions and sizes

| Region | Default | Min | Max | Notes |
|---|---|---|---|---|
| Chat list | 288 | 240 | 400 | Resizable splitter (8 hit area, 1 line). Double-click resets. Ctrl+B hides. |
| Chat pane | rest | 480 | — | Message column max 760, centred, side padding 32 (16 below 600 wide). |
| Side area | 360 | 300 | 560 | Resizable. Ctrl+J toggles. Remembered per window. |
| Splitter between panes | 1 line, 8 hit | | | Drag to resize; double-click equalises. |

### 3.3 Widths

| Width class | Window width | Layout |
|---|---|---|
| **Wide** | ≥ 1280 | List docked · panes · side area docked. Up to `floor(free / 480)` panes, max 3. |
| **Medium** | 900–1279 | List docked · one pane (two if each gets 480 with the list hidden). The side area opens as an overlay sheet from the end edge (360, shadow, Esc closes). |
| **Narrow** | < 900 | One pane, full width. The list is an overlay drawer from the start edge (320, scrim). The pane header gets a list button with a "needs you" count badge. Side area as a full-height overlay. |

When the window shrinks, things give way in this order: side area becomes an
overlay → extra panes fold into tabs of the focused pane's header (shown as
"+1" chip; nothing is closed) → the list becomes a drawer. Growing restores the
same arrangement. Nothing the user opened is lost by resizing.

### 3.4 Side by side

- Ctrl+\ (or "Open in new pane" on a row, or Ctrl+Enter / middle-click on a
  row) opens a chat in a new pane to the end of the focused one.
- Each pane is a full chat: own header, messages, dock and composer.
- The focused pane has a 2 dp `accent` line on top of its header and a solid
  title; other panes' titles are `text-2`. Only the focused pane receives
  typing; clicking anywhere in a pane focuses it.
- A chat can be open in only one pane; opening it again focuses that pane.
- Ctrl+W closes the focused pane (never the chat, never a run). With one pane
  left, Ctrl+W does nothing.
- The pane layout is restored at next start.

---

## 4. Screens

### 4.1 Chat list

**Header (52).** Orb (20, tinted by the most urgent state of all chats: amber
if anything needs you, teal working, grey idle) · "Mike" · spacer · New chat
icon button (Ctrl+N) · list menu (⋯: Group by project, Show subagents, Mark all
read). Below it a search field-shaped button "Search chats and actions · Ctrl K"
(36 high) that opens the palette.

**Filters (28 chips).** All · Projects ▾ (menu of folders, with counts) · Pinned.
Later, when a phone is paired: This computer · Phone. Then Projects shrinks to a folder icon
chip and Pinned moves into the list menu, so the row fits 288. A filter never hides the
"Needs you" section: it stays above the filtered list with a note "2 more need
you in other filters" if some fall outside.

**Grouping — chosen: by need, then by time.**

| Section | Who is in it | Order |
|---|---|---|
| **Needs you** | Approval waiting, question waiting, panel waiting, failed and not yet seen, usage limit stopped it, stop not confirmed, queue held by Stop | Oldest request first (it has waited longest) |
| **Working** | Starting, thinking, running a step, stopping, waiting for a limit reset with "continue automatically" on | Most recently started first |
| **Pinned** | Pinned chats that are in neither group above | User order (drag) |
| **Today / Yesterday / This week / Earlier** | Everything else | Last activity, newest first (phone `ChatDayGroups`) |

Each chat appears exactly once; the first matching section wins. A pinned chat
that needs you shows in "Needs you" with its pin mark. Sections with no chats
are not drawn. "Group by project" (list menu) replaces the time sections with
one section per folder, plus "General chats"; Needs you and Working stay on top.

Why by need: the user's question with many parallel chats is "what is waiting
for me", and only a need-first list answers it without scanning. Project
grouping answers "where is my chat about X", which search and the Projects
filter answer better. Place grouping (this computer / phone) answers a
question the user rarely has; it is a badge and a filter instead.

**Row (56, radius 12, inset 8).**

```
[glyph 16]  Title, one line, ellipsis ......................  3:12 / 14:05
            Second line: status or last reply   [folder chip] [place]
```

- Title: 14/20 Medium; bold (SemiBold) when unread. One line, end ellipsis;
  the full title is the tooltip. Direction by content.
- Trailing: elapsed time while working (`3:12`), else time of last activity
  (`14:05`, `Yesterday`, `3 Dec`).
- Second line: 12/16. Colour by state (table below). For idle chats, the first
  line of the last reply in `text-3`.
- Folder chip: folder name only (`hey-mike`), `text-3`, folder icon 12, max 120
  with ellipsis. Absent for general chats.
- Place: absent for chats on this computer. Later: a 12 phone icon for chats
  whose home is the phone; grey hollow ring when that node is not reachable.
- Subagents: a parent row shows "· 2 subagents" in its second line; the
  list menu option "Show subagents" nests them under the parent (indent 20). A
  subagent's need rolls up to the parent ("A subagent wants to run …").
- Hover: `hover` fill; shows pin and ⋯ buttons at the trailing edge in place
  of the time. Selected (open in a pane): `selected` fill. Open in another pane:
  a 2 dp `text-3` bar at the start edge.
- Drag a file onto a row: attaches it to that chat's composer and opens it.
- Context menu (right-click, Shift+F10, Menu key): Open · Open in new pane ·
  Rename (F2) · Pin (P) · Mark unread (U) · Open folder in Explorer · Copy chat
  ID · Delete (Del).

**Status glyphs and lines.** Colour is never the only signal: each state has
its own shape and words.

| State | Glyph (16) | Second line (example) | Colour |
|---|---|---|---|
| Approval waiting | amber filled circle with white `!`, soft pulse 2 s | `Wants to run git tag v0.9.0` | needs |
| Question waiting | amber filled circle with `?` | `Asks: Which module should own the cache?` | needs |
| Panel waiting | amber filled circle with `▤` | `Waiting for your answer` | needs |
| Usage limit | amber clock | `Codex limit reached · resets 14:20`; once passed `Codex limit reset at 14:20` | needs |
| Stop not confirmed | amber hollow circle with `?` | `Stop not confirmed` | needs |
| Queue held by Stop | amber pause bars | `2 messages held · Resume` | needs |
| Failed (unseen) | red triangle with `!` | `Failed: Gradle sync failed` | failed |
| Starting | blue arc, static | `Starting…` | working |
| Thinking / running | blue arc, spinning 1.2 s/turn | `Running ./gradlew :core:test` | working |
| Stopping | amber arc, spinning | `Stopping…` | needs |
| Waiting for reset (auto) | blue clock | `Continues at 14:20` | working |
| Done, unread | teal dot 8 | `Done · 12 min` | done |
| Stopped by you | grey square 8 | `Stopped` | text-3 |
| Failed (seen) | none | `Failed` in failed colour, then preview | failed |
| Idle | none | last reply preview | text-3 |

**Movement.** Rows move between sections with a 240 ms slide. A row under the
pointer or with keyboard focus never moves while it is hovered or focused; it
moves when the pointer leaves or focus moves on. A new "needs you" entry
never steals focus.

**Empty list.** Orb (64, idle) · "No chats yet" · "Start a chat, or open a
folder to work on a project." · buttons New chat (primary) and Open folder.

**Search** is the palette (4.7). The list itself has no inline filter field,
so there is one place to search.

**Footer (48).** Account and usage: engine mark, account label, a 16 ring of
the tightest window ("5 h · 62 % left"); click opens the usage popover (usage
windows, reset times, refresh, switch account; phone `ChatTopBar` status sheet,
`AccountSwitcher.kt`). Settings gear (Ctrl+,). When an update is ready, a pill
"Update ready" in `accent` appears above the footer.

### 4.2 Chat pane

**Header (56).**

```
[title 16/24 SemiBold, one line]                [run pill] [Stop] [▯ side] [⋯]
[place line 12/16: 📁 C:\…\hey-mike · Codex · GPT-5.5 High]
```

- Title: double-click or F2 renames in place (Enter saves, Esc cancels).
- Place line: folder (middle ellipsis on the path, full path in tooltip; click
  opens the Files tab), engine, model and effort of the next message. For a
  general chat: `General chat · Claude · Opus 5.5`. Later: `On your phone ·
  Pixel 9` when the home is the phone.
- Run pill (only while the chat runs): mini orb 14 + `Working · 3:12`, or
  `Starting…`, `Stopping…`, `Waiting for approval`. Click opens the Activity tab.
- Stop: outlined button with a square icon and the word `Stop`, visible while
  the chat runs. Tooltip: "Stop this chat (Ctrl+.). Steps that already ran are
  not undone." While stopping: disabled, `Stopping…`.
- ⋯ menu: Rename · Pin · Open in new pane · Open folder in Explorer · Open
  terminal here · Copy chat ID · Compact · Usage limit plan… · Delete.

**Messages.** A centred column, max 760, 24 between turns, 12 within.

- User message: bubble `bubble` fill, radius 20, padding 12/16, aligned to the
  end edge of the column, max 80 % width (phone `MessageBubble`).
- Assistant reply: no bubble, full column width, body-lg 15/24, Markdown with
  tables, code blocks (`sunken` fill, radius 12, mono 13/20, a header row with
  the language and a Copy button), inline code (`sunken`, radius 6, mono).
- Activity group (phone `RemoteActivity.kt`): one row per run of steps.
  Header: `Ran 4 commands, changed 2 files · 1 failed` with the failed part in
  `failed`. While live it shows the newest 4 steps; finished it is collapsed.
  Each step is one line with a 16 icon (thought, terminal, file, tool, web) and
  the phone's words (`Ran ./gradlew …`, `Changed SessionRunQueue.kt`,
  `Failed: …`, `Running …` with a spinner). Clicking a step opens it in the
  Activity tab of the side area (full command, exit code, output, diff).
- Thinking: shown as a step `Thought` / `Thinking…`; its summary is the step's
  detail, never inline in the reply.
- Note (phone `CommandNote`): a centred 12/16 `text-3` line between two rules,
  for engine switches, compaction, stops.
- Failed turn: an error block under the last reply: `failed-bg` fill, radius
  12, title `This turn failed`, the reason in plain words, the raw error behind
  "Details", buttons `Edit and send again` (the last message goes back into the
  composer, after any draft; nothing is sent, because a step of the failed run
  may already have happened) and `Copy details`.
- Run line (bottom of the column while running): mini orb 24 + what happens
  now (`Running ./gradlew :core:test --rerun-tasks`) + elapsed. This is the
  phone's `RunStatusLine`.
- Jump to latest: a round 36 button at the bottom end of the column when the
  user scrolled up; shows a count of new items. End also jumps.
- Message hover actions (top end of the message; beside a short bubble of the
  user, never over its words): Copy · Copy as Markdown ·
  Quote in reply. Text is selectable across messages.

**Dock** (between messages and composer, same width as the composer, radius
16): holds in this order, top to bottom, whatever applies: approval card,
question card, panel card, limit card, held-queue banner, "Up next" queue.
See section 5.

**Composer.**

```
┌──────────────────────────────────────────────────────────────┐
│ [file chip] [file chip]                                      │
│ Message, or type / for skills and commands                   │
│                                                              │
│ (running:) [⚡ Steer | ≡ Queue · 2]  Joins the running turn   │
│ [+]                                        [■ Stop] [ ⚡ ]   │
└──────────────────────────────────────────────────────────────┘
 [GPT-5.5 · High ▾] [Ask ▾] [Plan] [Context 38 %] [/ Skills]
```

- Field: `field` fill, 1 dp `line-strong` border (focus: `line-focus`), radius
  20, padding 12/16, min height 56, grows to 40 % of the pane, then scrolls.
  Body-lg 15/24, direction per line (5.10).
- Placeholder: idle `Message, or type / for skills and commands`; running
  `Add an instruction…`.
- Primary round button (36): Send (arrow up) when idle; Steer (bolt) or Queue
  (list-plus) while running, following the segment. Fill `primary`, ink
  `on-primary`; disabled `DisabledFill`. Tooltip names the key.
- Stop (36, outlined, square icon) sits before the primary button while the
  chat runs.
- `+` opens: Attach files… (Ctrl+U) · Paste from clipboard. Drag and drop
  anywhere on the pane attaches (drop zone outline on the pane, "Drop to attach
  to this chat").
- Chips row below the field (28, 8 apart): model and effort, permission
  (`Ask` or `Full access` in `full` amber), Plan (only when on, teal outline),
  usage-limit chip when relevant, context fill (`38 %`, opens the context menu
  with Compact), `/ Skills`.

**Empty chat (new).** Place picker, section 4.4.

### 4.3 Side area

Tabs (36, underline style): **Activity · Files · Details · Subagents**.
Ctrl+Shift+1/2/3/4.

- **Activity**: the run's steps as a list (same words as the group), newest at
  the bottom, followed live. The selected step expands below: full command
  (mono, LTR), working folder, exit code chip (`exit 0` teal / `exit 1`
  failed), duration, output (mono 12/18, last 2,000 lines, "Open full log"),
  for file changes a unified diff (added `done-bg`, removed `failed-bg`, line
  numbers). Copy buttons on command and output.
- **Files**: the chat's folder as a tree (project folder for project chats,
  the chat's own folder for general chats). Files changed in this chat have an
  `M` / `A` / `D` mark in `working`/`done`/`failed`. Double-click opens with the
  default app; context menu: Open · Reveal in Explorer · Copy path · Attach to
  message. A filter field at the top. Phone: `WorkspaceFiles.kt`.
- **Details**: home (`This computer · DESKTOP-7Q3K`), folder, engine and its
  thread id, model, permission, created, tokens and context gauge (phone
  `CompactAndContext.kt`), chat ID (copy).
- **Subagents** (added for 1.0): every subagent of this chat, or of all chats,
  in the order Needs you, Working, Waiting, Ended (the last 20). A row has the
  title, the state as a word and a shape, the engine, the current step or
  question, the time and Stop. A click opens who started it, the task, the
  model, the result, its files, its chat, and "Start again", which asks once
  and makes a new subagent. The pane shows the three that matter most and
  "Show all". Phone: `SubagentsSheet.kt`, with the same words.

### 4.4 New chat and the place picker

Ctrl+N opens a new blank chat in the focused pane (a blank chat is reused and
discarded by the phone's rule H). The empty pane shows, centred in the column:

```
Where should Mike work?
You can change this until you send the first message.

( ) General chat             No folder. Ask, plan, write.
( ) hey-mike                 C:\Users\me\…\hey-mike          · 2 h ago
( ) t3code-src               C:\…\scratchpad\t3code-src         · Yesterday
( ) Choose a folder…         Ctrl+O
         Engine: [Codex ▾]   Model: [GPT-5.5 · High ▾]
```

- Radio list (keyboard: ↑/↓, the composer stays focused and typing goes on;
  Alt+↑/↓ moves the pick while in the composer). Default: the folder of the
  chat that was focused when Ctrl+N was pressed, else General chat.
- Recent folders: last 5 used, with last-used time.
- "Choose a folder…" opens the native folder dialog. Dropping a folder onto the
  window does the same.
- Ctrl+Shift+N skips the picker: a new chat in the current chat's folder.
- The pick is locked by the first send; the header then shows the place line.
- Later (phone paired): an extra row `On your phone · Ask, plan or act on your
  phone`.

### 4.5 First run

A single centred card (560 wide) on the `canvas`, inside the normal window.
Steps, each one request and one primary button (phone principle):

1. **Welcome.** Orb 120 (teal, slow). "Mike on your computer." "Chats that
   run Codex or Claude on this PC, in your project folders, with your own
   subscriptions." Primary `Get started`. Footer: `Language: System ▾`.
2. **Consent.** Three statements, each with a checkbox, all required:
   - Mike runs commands and changes files in the folders you give it. That is
     a real risk.
   - Mike can make mistakes. Steps it already took may not be undone, even
     when you press Stop.
   - What you send goes to OpenAI (Codex) or Anthropic (Claude), under their
     terms. Hey Mike has no servers of its own.
   Primary `I agree`. Link `Read the full text`.
3. **Engines.** Two cards; one ready engine is enough to continue.
   - Codex: status (`Preparing runtime · 38 of 61 MB`, never blocks sign-in),
     `Sign in` → shows the device code large (mono 28, copy button) and an
     `Open sign-in page` button (nothing opens by itself) → waiting spinner →
     `Signed in` with the account label. Never touches `~/.codex`.
   - Claude: detects `claude` (real `.exe`, not a shim). Not found: "Claude
     Code is not installed on this computer." `Open install page` · `Check
     again`. Found and signed out: "Sign in inside Claude Code." `Open a
     terminal to sign in` (opens Windows Terminal running `claude`, the user
     types `/login`) and Mike polls `claude auth status`. Mike never reads its
     files.
   Primary `Continue` enabled when one engine is ready.
4. **First place.** "Where do you want to start?" Open a project folder · Start
   a general chat. Checkbox `Keep Mike in the tray when I close the window`
   (on). Checkbox `Start Mike when I sign in to Windows` (off in the first
   release; offered again when a phone is paired).

### 4.6 Settings

A window-sized page (not a dialog) replacing the panes, with a back button
and Esc. Left nav (220), content max 720.

- **General**: Language (System · English · עברית); Theme (System · Dark ·
  Light); Message text size (14 · 15 · 16 · 17); Close button (Keep running in
  the tray · Quit); Start with Windows; Notifications (Needs you · Finished ·
  Failed; each on/off; "Only when Mike is not in front").
- **Chats**: While a chat works, Enter… (Steers the running turn · Queues the
  next turn); Send with (Enter · Ctrl+Enter); Show work (All steps · Summary ·
  Answers only); Default permission for new chats (Ask · Full access).
- **Engines and accounts**: Default engine. Codex card: accounts in Mike's
  own vault (label, plan, usage windows, Switch, Remove, Add account), runtime
  version and check (`0.166.0 · sha256 verified`), Re-download. Claude card:
  path of `claude`, version, signed in or not, Open terminal to sign in, Check
  again. Per-engine default model and effort.
- **Memory**: profile, auto-learn, nightly review, backups (phone
  `MemorySettings.kt`).
- **Usage**: windows per account, history.
- **Keyboard**: the full map, searchable; each row rebindable; Reset.
- **Devices**: "This computer" card with its node name (editable, used later
  by the phone) and its id. In the first release nothing else. In stage 4 this
  page holds Pair a phone, paired nodes, their access level and Unpair.
- **Privacy**: where data goes, what was agreed and when, withdraw.
- **Advanced**: logs folder, diagnostics bundle, reset onboarding.
- **About and updates**: version, check now, release notes, licences
  (`THIRD_PARTY_NOTICES`).

### 4.7 Command palette

Ctrl+K. 640 wide, top at 12 % of the window, `raised`, radius 16. Input 48.
Results grouped: **Needs you · Chats · Folders · Actions**. Chats match title
and message text (a matched snippet under the title, match in bold). `>` limits
to actions. Each action shows its key on the trailing edge. ↑/↓, Enter opens
in the focused pane, Ctrl+Enter in a new pane, Esc closes and returns focus.

### 4.8 Dialogs and toasts

- Dialogs: 440 wide, `raised`, radius 16, title-lg, body, buttons at the
  trailing edge, destructive button in `failed` text with outline. Enter =
  primary, Esc = cancel. Focus starts on the safest button for destructive
  dialogs (Cancel), on the primary otherwise.
- In-app toasts (bottom centre of the pane, 5 s, with Undo where possible):
  "Chat deleted · Undo", "Copied".

---

## 5. Interaction rules

### 5.1 Sending

- Enter sends; Shift+Enter is a new line (setting can swap to Ctrl+Enter).
- The turn is captured at the key press: engine, model, effort, plan, skill,
  attachments (phone rule A5).
- Refusals keep the text: on any refusal the draft is restored only if the
  user has not typed something new (phone rule A9), and the reason shows under
  the field in `failed` 12/16 for 6 s.
- Drafts are saved per chat (debounced 150 ms) and survive restart.
- A typed reply while an approval or question waits answers it (phone rule
  A2); the dock card says so: "Or type your answer below".

### 5.2 Steer or queue

While the chat runs, the composer shows a segmented switch under the text,
**always visible while running** (on the phone it shows only with a draft;
desktop has room to show the choice before typing):

```
[ ⚡ Steer | ≡ Queue · 2 ]   Joins the running turn · Enter
```

- **Steer** sends the text into the running turn. **Queue** runs it as the
  next turn, after the running one and any queued before it.
- Default: Steer (as on the phone), or Queue if the setting says so. The
  choice resets to the default when the run ends.
- The primary button changes icon and label with the switch (bolt / list-plus,
  tooltip "Steer · Enter" or "Queue · Enter"). The note at the switch's end
  says what will happen in words: `Joins the running turn` or `Runs after this
  turn`.
- Enter does what the switch shows. **Ctrl+Enter does the other one, once**,
  and the note says so while Ctrl is held ("Ctrl+Enter: Queue instead").
- Forced Queue (Steer shown disabled with the reason in its tooltip and in the
  note): files attached (`Files go in a turn of their own`), the run is still
  Starting, or the engine cannot steer.
- While stopping, Steer is disabled; Queue stays available.
- A steered message appears in the chat at once as a user bubble with a small
  `Steered` tag in `working`. A queued one appears in "Up next", not in the
  chat, until it starts.

### 5.3 Queue

"Up next" sits in the dock right above the composer:

```
Up next · 2                                           Resume ▸ (only when held)
 1  Also add a test for resume() after stop()    GPT-5.5 · High     ✎  ↑  ✕
 2  Then update PROGRESS.md with the evidence    GPT-5.5 · High · 1 file  ✎ ↑ ✕
```

- Each row: position, the text (2 lines, ellipsis), what it will run with
  (phone `queuedTurnDetail`), and actions: **Edit** (✎), **Send now** (↑:
  steers it into the running turn; disabled where Steer is), **Remove** (✕,
  with Undo toast).
- Edit turns the row into an inline field with Save (Enter) and Cancel (Esc);
  the turn keeps its place and its model.
- Keyboard: Alt+↑ in an empty composer edits the last queued message;
  Ctrl+Enter in an empty composer sends the oldest queued message now.
- Stop holds the queue. The held banner (amber, `needs-bg`): "Stop held 2
  messages. Resume runs them in order." `Resume` · `Clear`. The chat is in
  "Needs you" until the user decides.
- The queue lives in the node, so it survives closing the window and restarts.

### 5.4 Stop

- Reachable from: the pane header button, the composer Stop button, Ctrl+.,
  Esc twice within 1.5 s in a running pane when no menu is open and the
  composer is empty (the first Esc shows "Press Esc again to stop" in the run
  line), the row context menu, the tray menu (Stop all…), the palette.
- Stop all (Ctrl+Shift+. or tray): dialog "Stop 3 working chats? Steps that
  already ran are not undone." `Stop all` · `Cancel`.
- After a confirmed stop, a note in the chat: "Stopped by you. 3 commands ran
  and 1 file changed before the stop; they are not undone."
- Not confirmed (engine did not answer, process lost): the run pill and the
  row say `Stop not confirmed`; a card: "Mike sent Stop but could not confirm
  it. The agent may finish its current step." `Check again` · `Force end`
  (kills the engine process tree; then "Ended. The outcome of the last step is
  unknown.").
- Stop never says "cancelled", "undone" or "reverted".

### 5.5 Approvals

The card sits at the top of the dock, amber 1 dp border, `surface` fill:

```
⚠ Mike wants to run a command                                  Release v0.9.0
┌ git tag -a v0.9.0 -m "Mike 0.9.0" && git push origin v0.9.0 ┐  (mono, LTR)
In C:\Users\me\…\hey-mike
Reason: tag the release you approved in the checklist
[Deny  N]   [Allow for this chat  S]   [Allow  Y]          Or type your answer below
```

- Kinds: command, file change (shows the file list and opens the diff in the
  side area), network or tool call, phone action (later, decided on the
  phone), each with its own title.
- Long payloads fold after 12 lines with `Show all` (phone: 600 chars).
- "Allow for this chat" appears only when the engine offers a session-wide
  approval. Engine option labels pass through unchanged.
- Keys when the card has focus: Y allow, N deny, S allow for this chat, Tab
  moves between buttons, Esc returns to the composer without answering.
- **Focus never jumps** to a card while the user is typing. When a card
  arrives in the focused pane and the composer is empty and has focus, the
  card gets focus. Ctrl+Shift+A from anywhere jumps to the oldest waiting
  card across all chats (opening its chat in the focused pane if needed).
- Several waiting at once in one chat: one card with "1 of 3".
- Screen readers: arrival is announced assertively ("Approval needed in
  Release v0.9.0: run git tag …").

### 5.6 Questions

- Question card in the dock: the question (title 16), options as a numbered
  list (keys 1–9 choose; single-choice sends at once, multi-choice toggles and
  Enter sends), "Other answer" field (O focuses it), `Skip` (K). Several
  questions: "1 of 3" with Back.
- Typing in the composer and sending answers the question (phone rule).
- Direction per question and per option from their own text.

### 5.7 Model, effort and engine

The model chip opens a two-column menu (Ctrl+M), anchored above the chip:

- Start column (200): engines. Codex (account label, usage ring), Claude
  (`claude` version) or Claude "Not installed — set up". The current one has a
  check.
- End column (300): models of the selected engine with a one-line note each;
  under them Effort as a segmented row (Low · Medium · High · Extra High, only
  those the model supports), Long context switch, Plan mode switch (Ctrl+Shift+P).
- While the chat runs, the header of the end column says "For your next
  message — the running turn keeps its model" (phone `ModelMenu.kt`).
- Picking another engine: if the chat is idle, the chat switches and a note
  says "Switched to Claude". If it runs, the menu says "Switches after the
  running turn and the queued messages", and the chip shows `→ Claude`.
- Keyboard: ←/→ between columns, ↑/↓ within, Enter picks, Esc closes.
- Permission chip opens a separate menu: `Ask first` / `Full access` with the
  phone's notes. No shortcut on purpose.

### 5.8 Attachments

- Drag and drop onto a pane, a list row, or the composer; Ctrl+U; paste
  images and files; pasted text over 32 KB becomes a `.txt` attachment.
- Cap 50 MB per file (phone). Chips show icon, name (middle ellipsis), size,
  ✕. Images show a 32 thumbnail. In a sent message a click on one shows the
  picture over the window with `Show in folder` and `Close`; Mike draws it
  itself and never hands the file to another program.
- Files force Queue while running (5.2).

### 5.9 Search

Ctrl+K palette (4.7) searches everything. Ctrl+F finds within the open chat
(bar at the top of the pane: field, `2 of 9`, ↑/↓, Esc), F3 / Shift+F3 next and
previous.

### 5.10 Right to left

- **Interface language** decides the layout: Hebrew mirrors the whole window
  (`LayoutDirection.Rtl`): list on the right, side area on the left, chevrons
  and back arrows mirrored, panes ordered right to left. The Windows title bar
  follows Windows, not Mike.
- **Text** decides its own direction, per paragraph, with the phone's rule: a
  line that holds any Hebrew or Arabic letter is right to left (`withRtlLines`,
  `RtlLines`, `TextDirection.Content`). User bubbles stay on the end side of
  the *layout* (right in English, left in Hebrew); their text aligns by its
  own direction.
- **Code stays left to right.** Code blocks are always LTR and left-aligned,
  even in a Hebrew reply and a Hebrew interface. Inline code, paths, commands,
  file names, model names and keys are wrapped as isolated LTR runs (LRI…PDI)
  so `./gradlew :core:test` never breaks apart or flips its punctuation.
- **One-line labels align with the layout, paragraphs with their text.** Row titles, the
  pane title, tab and chip labels, step lines: their characters are ordered by their own
  direction (`TextDirection.Content`), but they align to the layout's start
  (`TextAlign.Left` in an LTR layout, `TextAlign.Right` in RTL), so a list scans down one
  edge. Messages, the composer and card bodies are paragraphs: they align by their own
  direction.
- **Shorten commands before layout, never rely on the ellipsis.** In a right-to-left label a
  long LTR command is cut from its visual end, which is the command's start. Step labels use
  the phone's `shortCommand` and middle-shorten paths (`git log -5 --oneline -- …/SessionRunQueue.kt`)
  so the command's head always shows; the full text is in the tooltip and the Activity tab.
- Hebrew next to a number keeps them together (`bindNumbersToLabels`).
- Icons that mean direction mirror (back, forward, chevrons, "send to the
  side", queue list-plus); icons that do not (Stop square, bolt, send up
  arrow, clock, check) stay.
- Shortcuts are physical keys: Ctrl+K is the same key on the Hebrew layout
  (Windows gives the same virtual key). The key map shows Latin letters.
- Mockup: `03-hebrew-rtl.html`.

---

## 6. Keyboard map

`Ctrl` is Ctrl on Windows and Cmd on macOS later.

### Global

| Keys | Action |
|---|---|
| Ctrl+K | Command palette: chats, folders, actions |
| Ctrl+N | New chat (place picker) |
| Ctrl+Shift+N | New chat in the current chat's folder |
| Ctrl+O | New chat in a folder (folder dialog) |
| Ctrl+Shift+A | Go to the oldest waiting approval or question |
| Ctrl+PageDown / Ctrl+PageUp | Next / previous chat in list order |
| Ctrl+Tab / Ctrl+Shift+Tab | Recent chats switcher in the focused pane (hold Ctrl, Tab to step) |
| Ctrl+1 … Ctrl+9 | Open the 1st…9th chat of the list |
| Ctrl+B | Show or hide the chat list |
| Ctrl+J | Show or hide the side area |
| Ctrl+Shift+1 / 2 / 3 / 4 | Side area: Activity / Files / Details / Subagents |
| Ctrl+\ | Open a chat in a new pane (palette picks which) |
| Ctrl+W | Close the focused pane |
| F6 / Shift+F6 | Move focus: list → pane 1 → pane 2 … → side area |
| Ctrl+Shift+. | Stop all working chats (confirms) |
| Ctrl+, | Settings |
| F1 or Ctrl+/ | Keyboard map |
| Ctrl+= / Ctrl+- / Ctrl+0 | Zoom in / out / reset |
| Ctrl+Q | Quit (confirms when chats work) |
| Alt+F4 | Close the window (keeps running in the tray, per setting) |

### Focused chat pane

| Keys | Action |
|---|---|
| Ctrl+L | Focus the composer |
| Enter | Send; while running: Steer or Queue as the switch shows |
| Ctrl+Enter | While running: the other one, once. Empty composer: send the oldest queued message now |
| Shift+Enter | New line |
| Alt+↑ (empty composer) | Edit the last queued message |
| ↑ (empty composer) | Recall your last message into the composer |
| Ctrl+. | Stop this chat |
| Esc, Esc | Stop this chat (empty composer, no menu open) |
| Ctrl+M | Model, effort and engine menu |
| Ctrl+Shift+P | Plan mode on or off |
| Ctrl+U | Attach files |
| / (start of the field) | Skills and commands menu |
| Ctrl+F, F3, Shift+F3 | Find in chat |
| F2 | Rename chat |
| Ctrl+Shift+C | Copy the last reply |
| Ctrl+Home / End | Top / latest (when focus is in the messages) |
| Page Up / Page Down, ↑ / ↓ | Scroll (when focus is in the messages) |
| Ctrl+E | Expand or collapse the activity group under focus |

### Cards (when focused)

| Keys | Action |
|---|---|
| Y / N / S | Approval: Allow / Deny / Allow for this chat |
| 1 … 9 | Question: pick an option |
| O | Question: focus "Other answer" |
| K | Question: Skip |
| Tab / Shift+Tab | Between buttons |
| Esc | Back to the composer, nothing answered |

### Chat list (when focused)

| Keys | Action |
|---|---|
| ↑ / ↓, Home / End | Move |
| Enter / Ctrl+Enter | Open / open in a new pane |
| F2 | Rename |
| P | Pin or unpin |
| U | Mark unread |
| Del | Delete (confirms; refused while it works) |
| Shift+F10, Menu | Context menu |
| → / ← | Expand / collapse subagents (mirrored in RTL) |

All keys are listed and rebindable in Settings → Keyboard. Single-letter keys
work only where no text field has focus.

**Focus rules.**
1. Start: composer of the focused pane.
2. Opening a chat (list, palette, Ctrl+1…9): its composer.
3. Closing a menu, palette or dialog: back where it came from.
4. Closing a pane: the pane that took its space.
5. A card arriving never takes focus from a field with text or from another
   region; it takes it only from an empty focused composer of the same pane.
6. After answering a card: the next card of the same chat, else the composer.
7. After deleting a chat: the next row in the list.
8. Tab goes round the whole window: the list, then each pane's header,
   messages, cards, message box and chips, then the side area, then the list
   again. Every stop is a control with a visible focus.
9. A control that goes away with the focus (Stop, when the run ends) gives it
   to the composer.

---

## 7. Notifications, tray and taskbar

**Windows notifications** (toasts; need the installer's Start-menu shortcut and
AppUserModelID; built with WinRT toast XML through JNA or a small native helper,
because Compose's `TrayState.sendNotification` has no buttons):

| Event | Title / body | Buttons |
|---|---|---|
| Approval | "Release v0.9.0 wants to run a command" / the command in one line | `Allow` + `Deny` when the whole command fits in the toast; otherwise `Open` + `Deny` |
| Question | "Mike asks in <chat>" / the question | `Open` |
| Failed | "<chat> failed" / the reason | `Open` |
| Finished | "<chat> is done" / first line of the reply | `Open` |
| Usage limit | "Codex limit reached" / resets at | `Open` |

Rules: one toast per request; none when the window is in front and that chat
is visible in a pane; events within 5 s of each other in one chat merge;
Windows "Do not disturb" is respected, and the tray and list still show the
state. Clicking a toast brings the window up with that chat in the focused
pane and the card focused. Toasts are grouped per chat in Action Center and
removed when answered elsewhere.

**Tray.** Always present while Mike runs. Icon: the Mike mark in mono; a blue
dot when something works; an amber dot with the count when something needs
you (amber wins). Tooltip: "Mike — 2 need you · 3 working". Left click: show
or hide the window. Menu:

```
Open Mike
──────────
Needs you
  Release v0.9.0 — wants to run git tag…
  Module question — asks which module…
Working · 3
──────────
Stop all…
Pause notifications for 1 hour
Settings
Quit Mike
```

**Taskbar.** Overlay badge on the taskbar button (`ITaskbarList3.SetOverlayIcon`)
with the needs-you count; the button flashes once (`FlashWindowEx`) when a new
need arrives while the window is not in front.

**Close and quit.** Closing the window keeps Mike in the tray (first time: a
toast "Mike is still running in the tray"). Quit (tray, Ctrl+Q): if chats work,
"Quit Mike? 2 chats are working. Quitting stops them; steps that already ran
stay done." `Quit` · `Cancel`.

---

## 8. States not on the happy path

| State | Where | What the user sees |
|---|---|---|
| First run | Whole window | Section 4.5 |
| Signed out (engine) | Composer of chats on that engine; footer | Composer replaced by a card: "Codex is signed out on this computer." `Sign in` · `Use Claude for this chat`. Footer account shows `Signed out` in `needs`. |
| Engine not installed | Model menu, first run, Settings | "Claude Code is not installed on this computer." `Open install page` · `Check again` |
| Runtime preparing | Footer thin bar; composer note | "Preparing Codex · 38 of 61 MB". Sending waits with "Sends when Codex is ready". |
| Runtime check failed | Card in pane | "The Codex package did not pass its checksum. Mike did not run it." `Download again` |
| Empty list | List | 4.1 |
| No chat open | Pane | Orb 64 idle, "Pick a chat or start a new one", New chat, Open folder, and the Needs-you list if any |
| Long title | Row, header, palette, toast | One line with end ellipsis; full text in tooltip; paths use middle ellipsis |
| Failed turn | Chat; list (Needs you until seen) | 4.2 error block, Edit and send again |
| Engine process crashed | Chat; list | "Codex stopped unexpectedly during this turn. Its outcome is unknown — check the files before you continue." `Restart Codex` · `Copy details`. Never retries by itself. |
| Offline | Thin bar under the title bar (`needs-bg`) | "You are offline. Nothing is sent until you are back, and nothing is sent by itself then." Send disabled with that tooltip. |
| Usage limit | Limit card in dock; chip; list | "Codex 5-hour limit reached. Resets at 14:20." Options (phone `LimitRecoveryUi`): `Continue at 14:20 automatically` · `Switch account` · `Use Claude for this chat`, then `Try again now` and `Set up for next time` (`Edit plan` when there is one): where the chat moves at its next limit, in order, and whether it waits. |
| Update available | Pill in list footer | "Update 0.10.0 ready" → dialog "Restart to update? 1 chat is working." `Restart when chats finish` · `Restart now` (stops them, says so) · `Later` |
| Stop not confirmed | 5.4 | |
| Delete refused | Toast | "This chat is working. Stop it first." |
| Folder missing | Pane header and composer | "The folder C:\…\old-project is gone. Mike cannot work in this chat." `Choose a new folder` |
| Phone not reachable (later) | 9 | |

---

## 9. Nodes (stages 4–6), designed now

The first release draws none of this, but every slot exists so nothing moves
later.

- **Row:** a 12 phone icon after the folder chip for chats whose home is the
  phone; a grey hollow ring as glyph when that node is not reachable, second
  line `Phone not reachable`.
- **Filters:** `This computer` and `Phone` chips appear when a phone is paired.
- **Header place line:** `On your phone · Pixel 9`.
- **Phone not reachable** (a phone chat is open): a banner in the dock
  (`surface`, grey ring icon): "Your phone is not reachable. Open Mike on the
  phone to continue this chat here." `Try again` · `Continue on this
  computer…`. The composer stays usable for drafting; Send is disabled with
  "Waits for your phone". Nothing is queued to send by itself.
- **Move here** (phone reachable, chat idle; ⋯ → Move to this computer):
  dialog "Move 'Plan the trip to Eilat' to this computer? The phone keeps the
  chat and stops running it. This computer continues with the recent
  conversation (up to 24,000 characters). Files in the chat's folder come
  when you open them." `Move here` · `Cancel`. A project chat adds: "The
  project folder stays on the phone."
- **Continue here while away** (takeover): dialog "Continue this chat on this
  computer while the phone is away? If you also continue it on the phone,
  both parts are kept, in time order." `Continue here` · `Cancel`. Asked once
  per chat.
- **After apart:** a divider in the chat: "Continued on this computer while
  the phone was away · 14:05".
- **Stop of a remote run, link lost:** "Stop sent to your phone, not
  confirmed."
- **Phone tools in a desktop chat:** the phone's folded row "Worked on your
  phone · 6" (phone `ChatRows.actionsLabel`); phone approvals show "Decided on
  your phone" when answered there.
- **Settings → Devices** lists paired nodes with status and access level.
- Mockup: `13-nodes-later.html`.

---

## 10. Visual system

### 10.1 Colour tokens

Dark is lifted from the phone (`AndroidAgentScreen.kt`,
`ChatLibraryDrawer.kt`, `ChatComposer.kt`, `ChatTopBar.kt`, `AgentOrb.kt`);
light is new and keeps the same warm list and the same hues, darkened for
contrast. Contrast (WCAG 2 ratio, computed) is against `canvas` unless the cell names another ground.
Two dark values were lifted from the phone for contrast: `text-3` `#8F8F8F` → `#969696` (it is
used on `raised` menus), and light `line-strong` is dark enough to bound a field (3:1).

| Token | Dark | Light | Use | Contrast (dark / light) |
|---|---|---|---|---|
| `canvas` | `#000000` | `#FFFFFF` | Chat pane ground | — |
| `sidebar` | `#141413` | `#F5F4F0` | Chat list ground | — |
| `chrome` | `#0F0F0E` | `#EBE9E3` | Title bar, side area, settings nav | — |
| `surface` | `#202020` | `#F4F4F3` | Cards, dock | — |
| `field` | `#202020` | `#FFFFFF` | Composer, inputs | — |
| `raised` | `#2B2B2B` | `#FFFFFF` | Menus, palette, dialogs | — |
| `sunken` | `#161616` | `#F3F3F2` | Code blocks, output | — |
| `bubble` | `#252525` | `#EFEFEE` | User message | — |
| `hover` | `#1F1E1C` | `#EBE9E3` | Row hover | — |
| `selected` | `#252422` | `#E3E0D8` | Selected row | — |
| `line` | `#2A2A2A` | `#E2E1DD` | Dividers | — |
| `line-strong` | `#5C5C5C` | `#94938F` | Field border, chips | 3.1 / 3.1 against canvas |
| `line-focus` | `#9A9A9A` | `#6B6B6B` | Focused field border | 5.8 / 5.3 on field |
| `line-raised` | `#3D3D3D` | `#E2E1DD` | Dividers and borders on raised surfaces | — |
| `text` | `#F2F2F2` | `#141414` | Main text | 18.8 / 18.4 |
| `text-2` | `#AAAAAA` | `#4F4F4F` | Secondary text | 9.0 / 8.2 |
| `text-3` | `#969696` | `#616161` | Hints, times, previews | 6.2 on sidebar, 4.8 on raised / 5.6 on sidebar and surface, 4.7 on selected |
| `text-faint` | `#6C6A64` | `#9A9891` | Decoration only, never sole carrier | — |
| `accent` | `#83D9CA` | `#0F7A6C` | Brand teal: links, focus line of pane, Plan, Done | 12.7 / 5.2 (4.7 on sidebar) |
| `on-accent` | `#003731` | `#FFFFFF` | Text on accent | |
| `warm` | `#E8C9A0` | `#8A5A1F` | List actions (New project, Update pill text) | 11.7 / 5.4 on sidebar |
| `primary` | `#F4F4F4` | `#141414` | Send/Steer fill, primary button | |
| `on-primary` | `#111111` | `#FFFFFF` | | 17.2 / 18.4 |
| `working` | `#69A7FF` | `#1F64D6` | Working glyph and text | 8.6 / 5.5 (4.7 on working-bg) |
| `done` | `#83D9CA` | `#0F7A6C` | Done dot, exit 0 | 12.7 / 5.2 |
| `needs` | `#F6B86A` | `#995700` | Needs you, stopping, held | 12.0 (8.7 on needs-bg) / 5.6 (5.0 on needs-bg) |
| `failed` | `#FFB4AB` | `#B3261E` | Failure | 12.4 (9.6 on failed-bg) / 6.5 (5.6 on failed-bg) |
| `full` | `#F2B34C` | `#8A5A00` | Full access chip | 8.8 on field / 5.9 |
| `working-bg` | `#14233A` | `#E7EFFC` | Steered tag, M marks | |
| `needs-bg` | `#2E2416` | `#FBF0DC` | Held banner, offline bar | |
| `failed-bg` | `#2B1D1B` | `#FCE9E7` | Error block, removed lines | |
| `done-bg` | `#163A34` | `#E1F3EF` | Added lines | |
| `focus` | `#F2F2F2` | `#141414` | 2 dp focus ring with 2 dp gap | 18.8 / 18.4 |
| `scrim` | `#000000` 60 % | `#000000` 32 % | Behind drawer and dialogs | |

Rules: status colours are always paired with a shape and words; `text-3` is
the lightest colour allowed for text that carries meaning; `text-faint` never
carries meaning alone. In Compose, map to a `MikeColors` class provided by a
`CompositionLocal`, and set Material 3's `ColorScheme` from it (`background`
= canvas, `surface` = surface, `primary` = primary, `secondary` = accent,
`error` = failed, `outlineVariant` = line, `surfaceContainerHigh` = raised) so
stock Material components inherit it.

Theme follows Windows (`AppsUseLightTheme` in the registry, watched for
changes) unless set in Settings. Windows contrast themes: when on, Mike uses a
high-contrast token set mapped to the system colours (open item 13.2).

### 10.2 Type

**Fonts, bundled:** **Heebo** (variable, 100–900) for the interface and
messages; **JetBrains Mono** for code. Both SIL Open Font License 1.1, free to
bundle and redistribute.

Why Heebo: it is one family that covers Hebrew and Latin, designed together,
so a mixed line has one rhythm and one x-height. Its Latin is Roboto, the
phone's Android system face, so the desktop reads like the phone. Bundling
gives the same look on Windows now and on macOS and Linux later (spec:
nothing Windows-only). Rejected: Segoe UI (Windows only, and Segoe UI Variable
lacks Hebrew so Hebrew would fall back to a different design); Noto Sans plus
Noto Sans Hebrew (two families with different metrics; larger); Rubik (too
rounded for long reading). Fallback for scripts Heebo lacks: the system
fonts through Skia's fallback.

Why JetBrains Mono: clear 0/O and 1/l/I, good at 12–13, ligatures off.
Hebrew inside code (strings, comments) falls back to Heebo through Skia.

| Style | Size / line | Weight | Use |
|---|---|---|---|
| display | 28 / 36 | 600 | First run headline |
| title-lg | 20 / 28 | 600 | Dialog titles, settings page titles |
| title | 16 / 24 | 600 | Pane title, card titles |
| body-lg | 15 / 24 | 400 | Messages, composer (setting 14–17) |
| body | 14 / 20 | 400 | UI text, list titles (500) |
| label | 13 / 18 | 500 | Buttons, chips, tabs |
| caption | 12 / 16 | 400 | Row second line, times, notes |
| overline | 11 / 16 | 600, +0.04 em, uppercase in Latin | Section headers (`NEEDS YOU`); Hebrew is not uppercased |
| code | 13 / 20 | 400 mono | Code blocks, inline code |
| code-sm | 12 / 18 | 400 mono | Output, diffs |

Every style uses `TextDirection.Content` (phone `agentTypography`). Windows
text scale (Settings → Accessibility → Text size, registry `TextScaleFactor`)
is applied as `fontScale`.

### 10.3 Spacing, radii, elevation

- Spacing scale: 2, 4, 8, 12, 16, 20, 24, 32, 40, 56. Rows inset 8 from list
  edges; list content padding 12; pane column padding 32.
- Radii (from the phone's most used): 6 inline code and small chips inner;
  8 buttons and inputs; 12 rows, menus items, code blocks; 16 cards, dock,
  dialogs, palette; 20 bubbles and composer; full for dots, round buttons and
  chips.
- Elevation: dark uses tone (canvas → surface → raised) plus a 1 dp `line`
  border on raised layers and a shadow `0 12 32 #000 55 %` for menus and
  dialogs; light uses shadows `0 1 2 #000 8 %, 0 8 24 #000 12 %`. Only menus,
  palette, dialogs, overlay sheets and toasts float.

### 10.4 Motion

| What | Duration | Easing |
|---|---|---|
| Hover, press | 120 ms | standard |
| Segment switch, chip, colour (phone 180–200) | 180 ms | standard |
| Menus, palette in / out | 160 / 120 ms | decelerate / accelerate |
| Side area, drawer, overlay sheet | 240 ms | emphasized |
| Row moving between sections | 240 ms | emphasized |
| Working arc | 1.2 s per turn, linear | |
| Needs-you pulse | 2 s, 3 times, then still | |
| Orb | as `AgentOrb.kt`, settles after 1.5 s idle | |

Windows "Animation effects" off (`SPI_GETCLIENTAREAANIMATION`) or the app
setting: all transitions become instant, the arc becomes a static arc with
the elapsed time, the pulse is off, the orb holds still.

### 10.5 Icons

Material Symbols Outlined (Apache 2.0), weight 400, the phone's set
(`Icons.Outlined.*`, `Icons.AutoMirrored.*`). 20 in buttons and headers, 16 in
rows and steps, 12 in chips. Directional icons use the AutoMirrored variants.
The app icon and tray icon are the existing Mike mark (`ic_agent*.xml`),
exported to `.ico` at 16, 20, 24, 32, 48, 256 with a mono tray version for
light and dark taskbars.

---

## 11. Components

Each desktop component and the phone file it corresponds to. "Port" = the
phone composable can be moved with small changes; "New" = no phone twin.

| Desktop component | Phone counterpart | Notes |
|---|---|---|
| `MikeTheme`, `MikeColors`, `MikeType` | `AndroidAgentTheme`, `agentTypography` | New tokens; phone colours become the dark set |
| `AppWindow` (title bar colour, tray, taskbar) | `MainActivity` | New |
| `ChatList`, `ChatListSection` | `ChatLibraryDrawer.kt` (`Caps`, `ProjectHeader`, `PinnedTabs`) | Grouping by need is new |
| `ChatRow` | `LibraryChatRow`, drawer row in `AndroidAgentScreen.kt` | Port + second line |
| `StatusGlyph` | `StatusDot`, `AgentOrb` colours, `ChildAgents` status colours | New shapes |
| `Orb` | `AgentOrb.kt` | Port |
| `PaneHeader`, `RunPill` | `ChatTopBar.kt` | Rewrite for desktop |
| `MessageList`, `UserBubble`, `Reply` | `MessageBubble`, `ChatRows.kt` | Port |
| `Markdown` | `RichMessage.kt` (Markwon) | Rewrite in Compose |
| `ActivityGroup`, `ActivityStep` | `RemoteActivity.kt` | Port; steps link to side area |
| `RunLine` | `RunStatusLine` | Port |
| `Note` | `CommandNote` | Port |
| `ErrorBlock` | error banner + retry | Port |
| `Composer`, `MessageField` | `AgentComposer`, `MessageField` | Port; desktop keys |
| `DeliverySwitch` | `DeliveryChoice`, `DeliveryOption` | Port; always shown while running |
| `QueueStack`, `QueueRow` | `QueuedTurns`, `QueuedTurnRow` | Port + Edit, Send now |
| `HeldQueueBanner` | paused queue in `QueuedTurns` | Port |
| `ModelChip`, `PermissionChip`, `PlanChip`, `ContextChip`, `LimitChip`, `SkillsChip` | same names in `ChatComposer.kt` | Port |
| `ModelMenu` | `ModelMenu.kt` | Two columns |
| `SlashMenu` | `SlashMenu`, `SkillsSheet` | Popup instead of sheet |
| `ApprovalCard` | approval card in `AndroidAgentScreen.kt`, `ApprovalSummary.kt` | Port + keys |
| `QuestionCard` | `QuestionCard.kt` | Port + keys |
| `PanelCard` | `AgentPanelCard.kt` | Text fallback first (spec) |
| `LiveCard` | `LiveCardView.kt` | Port |
| `LimitCard`, `LimitPlanDialog` | `LimitRecoveryUi.kt` | Port |
| `ContextGauge` | `CompactAndContext.kt` | Port |
| `HelperCard`, `ParentBanner` | `ChildAgents.kt` | Port |
| `InlineMedia` | `InlineMedia.kt` (Coil 2, VideoView) | Rewrite (Coil 3 is multiplatform) |
| `MessageActions` | `MessageActions.kt` | Hover toolbar |
| `SideArea`, `ActivityTab`, `FilesTab`, `DetailsTab` | `WorkspaceFiles.kt`; rest new | |
| `PlacePicker` | `NewChatPlace.kt` | Port; folders on this PC |
| `UsagePopover`, `AccountSwitcher` | `ChatTopBar` status sheet, `UsageMeter.kt`, `AccountSwitcher.kt` | Port |
| `CommandPalette`, `FindBar`, `KeyMap` | — | New |
| `SettingsPage` and sections | `AgentSettings.kt`, `MemorySettings.kt`, `ClaudeSetup.kt`, `AccountConnectionsSettings.kt` | Rewrite layout, port rows |
| `FirstRun` | `OnboardingFlow.kt` | Rewrite (different steps) |
| `Toast`, `Dialog` | snackbars, `AlertDialog` | |
| `NodeBadge`, `UnreachableBanner`, `MoveDialog`, `ApartDivider` (later) | `TransferBanner.kt` for file blocks | New |

Buttons: a filled primary button's hover blends 8 % of `on-primary` into its
fill, pressed 16 %; the round primary button the same.

Every interactive element has a stable test tag (`chatRow:<id>`,
`composer:<paneIndex>`, `approval:allow`, …) for the QA rule in the spec.

---

## 12. Accessibility

- Contrast: all text pairs meet WCAG AA (table 10.1); non-text indicators
  reach 3:1 against their ground.
- Never colour alone: every status has a shape and words; diffs have `+`/`−`.
- Every control has a name and role in Compose semantics; glyphs have state
  names ("Needs approval"). Rows read as "Release v0.9.0, needs approval,
  wants to run git tag v0.9.0, hey-mike".
- Live regions: run status changes polite (at most one every 5 s per chat);
  approvals and questions assertive.
- Targets: 32 × 32 minimum for pointer, 24 for dense inline icons with 8
  spacing.
- Focus is always visible (2 dp `focus` ring, 2 dp gap) and follows section 6.
- Text scale and zoom up to 200 % without loss: the narrow layout takes over.
- Reduced motion: 10.4.
- Screen readers: Compose Desktop exposes semantics on Windows through the
  Java Access Bridge, which NVDA and JAWS read and Narrator does not. The
  installer enables the Access Bridge for Mike's runtime. This is a platform
  limit to state in the release notes.

---

## 13. Decisions someone might question, and what is open

### 13.1 Decisions

1. **List grouped by need, not by project or by place.** With parallel chats
   the user's first question is "what is waiting for me". Projects are a
   filter and a chip; places are a badge and, later, a filter. "Group by
   project" exists as a view option for users who think in projects.
2. **Each chat appears once; need wins over pin.** A pinned chat that needs
   you moves to "Needs you" with its pin. Two copies of one chat in the list
   confuse keyboard navigation and counts.
3. **Native Windows title bar**, tinted through DWM, instead of a custom
   drawn one. It keeps Snap Layouts, the system menu and correct behaviour on
   every DPI for free; the cost is 32 dp of height. A custom title bar needs
   JetBrains Runtime plus Jewel's `DecoratedWindow`, which is a heavier bet.
4. **Steer is the default and the switch is always visible while running.**
   Matches the phone. Ctrl+Enter gives the other one once, so neither is ever
   more than one key away. A setting flips the default.
5. **Esc Esc stops.** Agent CLIs taught users that Esc interrupts. A single Esc
   is too easy to press while closing a menu, so it takes two, and the first
   one says so.
6. **Allow from a notification only when the whole request is visible in
   it.** Fast, but never approving something the user could not read.
7. **Heebo and JetBrains Mono, bundled.** One look on every OS; Hebrew and
   Latin from one design; Roboto Latin matches the phone. Costs about 0.5 MB.
8. **Pure black chat ground in dark**, as on the phone, with the warm list.
   It is the most recognisable part of the phone's look.
9. **Light theme exists and follows Windows by default.** The phone has none;
   a desktop app without one fails on bright rooms and on users' settings.
10. **Settings is a page, not a dialog.** There is much in it, and a page can
    be resized, searched and linked from the palette.
11. **"Start with Windows" is off in the first release.** Without a phone link
    it only costs memory; the pairing flow in stage 4 offers it with the
    reason (the phone can reach the computer).
12. **Panes, not tabs, for parallel chats.** Tabs hide what runs; panes show
    it. Panes fold into header chips only when the window is too narrow.
13. **Activity detail goes to the side area**, so a long command output never
    pushes the conversation away; the chat keeps one line per step.
14. **No permission shortcut.** Turning on full access must be a deliberate
    mouse or palette action.

### 13.2 Open, for the architect

1. **Queue edit and reorder** need contract intents that do not exist
   (`editQueued(turnId, text)`, `moveQueued`). The design shows Edit and Send
   now; reorder is left out.
2. **Held queue per chat.** The phone's Stop pauses the global queue (rule E).
   The design assumes a stop holds only that chat's queue, which is what a
   user with parallel chats expects. Needs a core change or a decision to keep
   the global pause (then the banner says "Stop held 4 messages in 3 chats").
3. **Allow for this chat** depends on the engine offering a session approval
   for commands (Codex app-server does; check Claude stream-json).
4. **Toasts with buttons** need native WinRT toast code; Compose's tray
   notification has none. Without it, toasts open the chat only.
5. **Taskbar overlay badge and flash** need JNA calls; nice to have.
6. **Screen reader support** is limited to NVDA and JAWS (Java Access Bridge).
7. **Windows contrast themes:** the token set for them is not designed here.
8. **Archive / snooze** of chats is not in the phone and not in this design.
   With many chats it may be wanted later.
9. **`@file` mentions** in the composer for project chats are not designed;
   the Files tab's "Attach to message" covers the need for now.
10. **Panels (`show_ui`)** use the text fallback until a renderer exists
    (spec); the card frame is designed, the controls are the phone's.
11. **Hebrew interface strings** need a translation pass by a native speaker;
    the mockup's Hebrew is a draft.
12. **Mockups use system fonts.** Heebo and JetBrains Mono are not embedded
    in the HTML files (no external requests); they render with Segoe UI and
    Cascadia Mono / Consolas. Metrics are close but not identical.
13. **Mockup prices read "ILS 900"** because the fallback font in the mockups
    draws no ₪ sign. Heebo has it; the app writes ₪.
14. **Sample names are placeholders.** Paths use `C:\Users\me\…`, the account
    label is `personal`, the node `DESKTOP-7Q3K`.

---

## 14. Architect's rulings on the open points (2026-12-07)

1. **Queue edit and send now** become contract intents (`EditQueued`,
   `SendQueuedNow`). Reorder stays out.
2. **A stop holds only that chat's queue.** `SessionRunQueue` in `:core` gains
   a hold per chat beside today's pause of everything. The phone keeps calling
   the pause of everything until it moves onto the shared node. "Stop all"
   holds every chat's queue.
3. **"Allow for this chat"** is shown only when the engine offers it. An
   approval in the contract carries the choices the engine offered.
4. **Notifications have no buttons in the first release.** A notification
   opens the window on the card that needs the answer. Native toast buttons are
   a later improvement.
5. **Taskbar badge and flash** come after the stage gate, if time allows.
6. **Screen readers and Windows contrast themes:** the limits stated in 13.2
   are accepted for the first release and go into the release notes.
7. **Archive, snooze and `@file` mentions** are out of the first release.
8. **Panels** use the text fallback in the first milestones. The phone's
   renderer is ported before the first release.
9. **The first release ships an English and a Hebrew interface.** The Hebrew
   strings are reviewed by the user before release. Text that the node writes
   into chats stays English, as on the phone.
10. **Heebo and JetBrains Mono are bundled.** Their licences are added to the
    repository's third-party notices.
