# Mike 1.0: design

Decided on 25 December 2026, before any screen changed. It continues
[Mike Desktop's design](../design/mike-desktop/DESIGN.md): the desktop document
stays the rule for the desktop, this one adds the phone and the one table of
names both apps share.

## What Mike looks like

- Black chat ground, warm dark list, white primary button.
- Teal is done and links. Blue is working. Amber needs the person. Coral failed.
  A state never speaks by colour alone: it has a word or a shape too.
- The orb is Mike. It shows the state of the chat and is the only animated figure.
- The pill composer, with voice or send at its end.
- The serif title "Chats" in the drawer stays: it is the one decorative type.
- No knobs, meters, faders or rack panels. No gradients behind text, no glass.

## What was wrong (from the "before" pictures)

| # | Seen | Rule that fixes it |
| --- | --- | --- |
| 1 | 21 corner sizes, 24 text sizes, about 105 colours written in place | Tokens below; a test refuses new ones |
| 2 | A settings page says its title twice, then puts cards inside a card | A page starts with one sentence of body text. One level of cards |
| 3 | 17 settings rows, six of them permissions | 9 rows (see Settings) |
| 4 | Notes at 12 sp in grey carry the important words | What a person must read is `body` in `text2`. `caption` is for times and counts |
| 5 | Two grey patches beside the open drawer | The chat steps back on the drawer's ground |
| 6 | Inline code in a list has a grey block at the wrong edge, a code block has square corners and no Copy | Own code block: rounded, language, Copy, scrolls sideways |
| 7 | A list that mixes Hebrew and English goes to the right as a whole | Each item takes its own direction. The list keeps one side: that of most of its items, and the right side on a tie |
| 8 | Chat rows show a title only | Title and, at the end, the time or the state |
| 9 | "Saved panels" has another header than every page | One page header |
| 10 | "Skills", "Choose model" and "Ask" are 36 dp high | 48 dp touch height, the look stays small |
| 11 | Every settings page shows a cut strip of the chat's buttons at the bottom and a drag handle inside the status bar | Settings is a full page: its ground reaches both edges of the screen, no handle |
| 12 | "1 held in other chats, Resume queue" stands in every chat, a new one too | Only in the chat that holds a message, and as a state in the chat list |
| 13 | "exited code=137" is a main line on a failure | Numbers and process names only under Details |
| 14 | An older failure says "the service" | It names the engine that ran the turn |

## Tokens

One table of names. `ThemeTokensTest` in `:app` reads all of it. The test in
`:desktop` compares only the dark colours: the desktop keeps its own type sizes,
its radii 6 and 20 and its light theme. Values are for the dark theme, the only
one on the phone.

### Colour

| Name | Value | Use |
| --- | --- | --- |
| canvas | 000000 | Chat ground, settings ground |
| chrome | 0F0F0E | Computer rail |
| sidebar | 141413 | Drawer |
| surface | 202020 | Cards, sheets, dock |
| field | 202020 | Composer, inputs |
| raised | 2B2B2B | Menus, dialogs, a card on a sheet |
| sunken | 161616 | Code, output |
| bubble | 252525 | The person's message |
| hover | 1F1E1C | Tiles in the drawer |
| selected | 252422 | The open chat in the list |
| line | 2A2A2A | Dividers |
| line-raised | 3D3D3D | Dividers on menus and sheets |
| line-strong | 5C5C5C | Field border, chips |
| line-focus | 9A9A9A | Border of the field in use |
| text | F2F2F2 | Main text |
| text-2 | AAAAAA | Second text |
| text-3 | 969696 | Times, hints: the darkest colour for words |
| text-faint | 6C6A64 | Decoration only |
| accent | 83D9CA | Links, chosen |
| on-accent | 003731 | On accent |
| warm | E8C9A0 | List actions |
| primary | F4F4F4 | Main button |
| on-primary | 111111 | On main button |
| working | 69A7FF | Running |
| done | 83D9CA | Done |
| needs | F6B86A | Needs you, held |
| failed | FFB4AB | Failed |
| full | F2B34C | Full access |
| working-bg | 14233A | Behind working |
| needs-bg | 2E2416 | Behind needs you |
| failed-bg | 2B1D1B | Behind failed |
| done-bg | 163A34 | Behind done |

Only the phone: `voice` 2F80ED, the round voice button. It differs from
`working` so that a button never looks like a state.

Groups that had colours of their own:

| Group | Now |
| --- | --- |
| Usage and limits | done, needs, failed. The widget takes the same values |
| Kinds of file | One colour, text-2. The icon tells the kind |
| Browser panel | surface, working for Mike, warm for the person, failed for "not secure" |
| Markdown | surface, line-raised, raised for inline code, sunken for a block |

Not tokens, and allowed to hold their own colours: the orb and the voice
sphere, code colours, and the colours a saved panel, card or chart brings with
it. The test names these files one by one.

### Corners

| Name | Size | Use |
| --- | --- | --- |
| small | 8 | Inner chips, thumbnails, small buttons |
| medium | 12 | Rows, menu items, code blocks |
| large | 16 | Cards, dock, banners |
| bubble | 20 | Messages |
| sheet | 28 | Composer, sheets, dialogs |
| full | round | Pills, dots, round buttons |

### Type on the phone

| Name | Size / line | Weight | Use |
| --- | --- | --- | --- |
| display | 28 / 36 | 600 | Empty chat, voice |
| titleLg | 20 / 28 | 600 | Page title |
| title | 16 / 24 | 600 | Card title, chat title |
| message | 17 / 27 | 400 | Messages |
| bodyLg | 16 / 24 | 400 | Row titles, fields |
| body | 14 / 21 | 400 | Everything a person must read |
| label | 14 / 20 | 600 | Buttons |
| labelSm | 12 / 16 | 500 | Chips, tags |
| caption | 12 / 16 | 400 | Times, counts, notes |

Every style takes its direction from its own words. Sizes are in sp, and every
screen must hold at 200%.

### Space and size on the phone

Space: 4, 8, 12, 16, 20, 24, 32. Page edge 16. Between cards 12. Inside a card
16. Touch target at least 48 by 48. Icons 20 in rows, 24 in bars.

## Components and their states

| Component | States |
| --- | --- |
| Row | normal, pressed, chosen, disabled, with a state word |
| Button | main, second, quiet, danger; each normal, pressed, disabled, busy |
| Card | normal, needs you, failed |
| Code block | short, wide (scrolls), copied |
| Composer | empty, text, running (Steer or Queue), held, voice, no engine |
| Failure | newest (card with actions), older (one line that opens) |
| Child | starting, working, needs you, done, failed, stopped, unknown |

### The foot of a chat on the phone

- The field always shows whole. Whatever stands above it (a question, an approval, a
  panel) takes only the room that is left, and scrolls inside. `ChatDockTest` measures
  this with the keyboard up and with large text.
- A question and an approval share one frame, `NeedsYouCard`: a dot and a label in
  `needs`, the words, then the choices. The label, Skip, Deny and Allow never scroll away.
  Words that go on below fade out at the edge, so nobody allows what they did not see.
  While the keyboard is up, the chips under the field and the subagents row make room.
- Subagents at work are the top line of the field itself, as in Codex (a panel above the
  field) and Claude Code (below it). One is shown by name, more by count. A tap opens the
  overview, with Stop. The line is gone when nothing is left to do.
- In the chat, a subagent is one quiet line where it was started. The overview of all of
  them, ended ones too, is also in the status sheet of the top bar. The drawer has none.

### Going back in a chat

- Holding a message opens its menu. "Edit and run again" is there for the user's own
  messages, "Continue in a new chat" for every message.
- While a message is edited, a line on top of the field says that sending replaces it and
  everything after it, with a cancel. What will go is dimmed in the chat. The edited
  message stays in view when the keyboard opens.
- What stood in the field before comes back on cancel. The files of the old message are
  chips that can be taken off.
- On the desktop both are icons in the bar beside a message, a pencil and a branch. The
  rest is the same, and Esc leaves the edit.
- When it cannot be done now, a short line says why. Nothing is removed before the run
  has begun.

## Motion

Kept as it is: 180 to 340 ms, the app's one easing. Loops only while something
works, at 30 frames a second or less, and only on screen. With animations off
in Android nothing moves and nothing is lost.

## Settings, by what a person wants to do

| Group | Row | Holds what was |
| --- | --- | --- |
| Mike | Accounts and usage | Accounts, Usage |
| Mike | Memory | Memory |
| Mike | Standing rules | Standing rules, the name the skill uses too |
| Mike | Saved panels | Saved panels |
| What Mike may do | Permissions | Screen, progress, commands, rules access, microphone, installs, power button |
| What Mike may do | Privacy and approvals | Ask before sending, Privacy and consent |
| What Mike may do | Connections | Account connections, Connected apps, Jev |
| The app | About and updates | Local runtime, App updates |
| The app | Problems | Problems |

Two pages go. Workspace held one button that opens Files, which is in the
drawer. Model held one menu that is in the composer. A choice there already
holds for new chats, and the menu now says so. The files and the saved choice
stay as they are.

A permission or a connection is one step below its page, and Back goes up one
step. "Mike needs your help" opens the missing thing itself.

## How a screen is checked

Normal, Hebrew, long text, 200% text, empty, loading and error, each as a
picture that was opened and looked at. Pairs of before and after are kept in
`artifacts/release-1.0/`.
