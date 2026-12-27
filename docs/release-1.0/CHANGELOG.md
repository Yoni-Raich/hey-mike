# Mike 1.0.0: what changed

## Since rc.1 (builds 1355 to 1357)

Found by running rc.1 on Yoni's own phone with real engines. What is proven on the
phone and what only by tests is in [E2E_RESULTS.md](E2E_RESULTS.md).

- **Stop also ends the commands** that Codex started in the stopped turn. Before,
  Mike said "Stopped" while the command went on. Commands of earlier turns stay.
- **Chats work beside each other.** Copying files and asking for the computers no
  longer wait for the chat that has the screen. A chat that does need it is told
  after five minutes that the phone is busy.
- **Automations:** Claude can create a rule. A rule can hand values to its workflow,
  and the list says how the last run ended and which limit held it back.
- **Reading the screen:** the app comes before the keyboard, search fields count as
  text fields, and the answer describes the screen after an action, not the one
  before it. A step can wait for its target.
- A child chat reports to its parent once, not piece by piece.
- Mike says that the phone is locked, that a folder is missing, or that the ADB
  connection dropped, where it gave another reason or none.
- A sent message rises into the chat at the tap. Long chats draw with less work.

# 1.0.0-rc.1

Compared with `0.19.0-dev.1301`, the code this run started from on 25 December
2026. What was checked, and how, is in [REPORT.md](REPORT.md). Everything ran
with a scripted engine and test data, not with a real Codex or Claude account.

## Phone and desktop

### Easier to understand

- A failed run says what failed, what was kept and what to do next, in the same
  words on both. The technical text is under Details.
- Settings has a **Problems** list with what went wrong lately. Its report
  leaves out all text Mike did not write itself.
- Each linked device shows how its chat sync is doing, and why it stopped.
- A reply that was cut off says **Interrupted**. A run stopped before it wrote
  anything says **Stopped.**
- The chat list shows the state of a chat, or the time of its last message.
- Code stands in its own frame with Copy. A list that mixes Hebrew and English
  keeps to one side.
- Deleting a chat now says that its files are deleted too. They always were.

### Subagents

- One place shows all subagents, of this chat or of all chats: needs you,
  working, waiting, ended. Open one, answer it, stop it, see its result and
  files, or start the same work again.
- A subagent and its result survive a crash or a restart of Mike. It is never
  run twice.
- A subagent on a Windows computer goes on when the phone loses the connection.
  Mike then asks the computer how it ended. While it still works, Mike follows
  it. On a Linux computer the end stays unknown.
- At most 6 subagents of one chat and 12 in all work at the same time. The rest
  wait and say why.

### Chat sync and pairing

- A phone whose clock is behind can pair.
- After one device unpairs, the other one says what to do.
- When several links close at the same moment, all of them really close.

## Phone

- **Stop holds only its own chat.** Before, a Stop in one chat held the waiting
  messages of every chat, and nothing said so. Opening the assistant no longer
  holds them either.
- **Damaged files.** A file that cannot be read is kept, and Mike says so.
  Before, the next save wrote an empty list over saved accounts, workflows,
  places, panels or device permissions.
- A message that cannot be sent stays in the field. Before, the text was lost.
- An error is visible in a long chat. Before, it stood above the first message,
  out of sight.
- You can leave a chat that waits for an answer. Before, Mike jumped back to it.
- Text typed under a question always answers the question.
- Rules, places, alarms, "Sync now", sign-ins and limits that fail to start or
  to save now say so.
- A full disk ends a run with its reason.
- Back closes the open chat list. Before, it left the app.
- Settings has 9 rows, before 17, on a full page. All permissions are on one
  page, all connections on another.
- One table of colours, corners and text sizes for all pages.
- A web page that Mike opened and nobody uses stops drawing after one minute.
  Before, a page with an animation kept a processor core busy until Mike closed.
- Coming back to Mike takes less than half the time, and Mike uses about 45% less
  memory. A running task uses much less of the processor (measured on a debug
  build). A cold start of a release build is not clearly faster. Numbers are in
  [PERFORMANCE.md](PERFORMANCE.md).

## Desktop

- Plan what happens at the next usage limit, or go on at once.
- Look at a picture of a chat inside Mike.
- **Edit and send again** fills the message box. The old Retry sent at once.
- A new chat gets its name from its first request.
- Windows stays awake while a chat works.
- Keyboard: Tab goes round the whole window, Page Up, Page Down and the arrows
  scroll the messages, and the shortcuts work after a click on Stop. The O key
  for an own answer no longer types an "o".
- Screen readers hear the options of a question, and each approval fact once.
- **Stopped** is not shown while the engine has not confirmed the stop.
- Starts with the data on a slow second drive went from over 14 seconds to
  about 1.6. The first start there is still slow.

## Removed

No stored data was deleted with these. Each one is its own commit. To bring one
back, start with `git revert <commit>` and settle the conflicts by hand: tried on
the final code, all three stop with one, because later commits changed the same
files (`AgentSettings.kt`; for the desktop three files of texts and tests).

| Removed | Why | Where it is now | Commit |
| --- | --- | --- | --- |
| Settings, Workspace | One button that opened Files | Files, in the chat list | `9415d137` |
| Settings, Model | A second place for the same choice | The model menu in the message field | `49cc60ab` |
| Desktop, "helper" cards in Details | Twenty of them filled the pane | The Subagents tab, Ctrl+Shift+4 | `355a7e0e` |

The other settings rows moved together, none of their controls was removed
(`2ced4481`).

## For developers

- A separate test package, `dev.androidagent.app.v1`, with scripted engines. It
  runs beside an installed Mike and shares nothing with it.
- `tools/e2e_validation/`: `perf_phone.py` and `perf_desktop.ps1` measure,
  `two_devices.py` compares the chat store of a phone and a desktop.
- `:desktop:test` runs in up to four processes.
- Full sync of a chat library, in `:core` only. No app uses it and it makes no
  table. What is missing is in [BACKLOG.md](BACKLOG.md).
