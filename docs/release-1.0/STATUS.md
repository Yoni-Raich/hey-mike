# Status of the 1.0.0 run

Update this file at every step. A session that remembers nothing must be able
to continue from here. Rules and stages: [PLAN.md](PLAN.md). Work list:
[BACKLOG.md](BACKLOG.md).

## Now

- **Since rc.1:** the work goes on in `build/1.0-with-send-motion` (checkout `D:/mike-1.0-wt/phone`, local commits only), on top of `release/1.0.0`, which can be moved forward to it. Yoni's own Mike (`dev.androidagent.app.dev`) runs 1360 (`1.0.0-rc.6`) and is used for the live cases, with his approval. He looked at the subagents row and the question card there and approved both. Newest facts: the top of `PROGRESS.md`; open cases: [E2E_RESULTS.md](E2E_RESULTS.md).
- **Next:** going back to an earlier message, asked for by Yoni. Edit and run again is proven on 1359 with Claude on the PC. 1360 (`1.0.0-rc.6`) adds it to the desktop and tells paired devices about removed messages. Still to prove: Continue in a new chat, a restart before the next turn, and Codex. After that: one more round of PAR-02, AUTO-09 with a rule that ends its work, UI-06, UI-09, then the cases that need Yoni.
- **State of rc.1:** finished on Saturday 26 December 2026 as 1.0.0-rc.1. What remains is blocked, partly run, or (ENV-02) not verified: each needs a sign-in, a permission, a device or a decision of Yoni. Read [REPORT.md](REPORT.md) first.
- **Stage:** 0 to 7 are done. After the packages were built only the debug test script changed (`qa:call`), which no release package holds.
- **Test app on the phone:** package `dev.androidagent.app.v1`, versionCode 1354, the release build from `D:/mike-1.0-run/output/`. The scripted cases need the debug build from the same folder. The tool cases (`qa:call`, `toolcases.py` in the helper folder) need `D:/mike-1.0-run/apk/qa-call-1354.apk`, the same app code with the newer test script. The next free versionCode is 1355.
- **Helpers outside the repository:** `D:/mike-1.0-run/bin/` `states.py` (scripted states), `cases.py` (chat, steer and Stop cases, read from the test database), `tour.py` (taps and pictures), `shot.sh` (one picture, refused when another app or a notification banner is in front), `ship.sh` (build and install), `stops.py` and `recover.py` (Stop and recovery, several rounds), `ab.sh` (measure one build), `dbtrace.py` (main-thread database use), `desk.py` (a desktop with test data to pair with the phone), `ask.py` (questions and notification answers), `canary.py` (looks for a made-up key in the log and files of the test app), `gate.sh` (the full gate in parts), `final.sh` (all phone measurements), `soak.py` (the two hours), `webrest.py` (a page nobody uses).
- **Phone installs:** only with `python D:/mike-1.0-run/bin/install.py <apk>`. The guard hook refuses anything else.
- **Agents and worktrees opened by the run:** none.
- **Phone:** Yoni's own Nothing A059 is connected, authorised and approved for this plan. Its serial is in `D:\mike-1.0-run\PHONE.txt`. The children's Redmi stays off limits. Work profile (user 11) and Private space (user 10) are not touched.

## Stage results

| Stage | State | Result and evidence |
| --- | --- | --- |
| 0 Baseline | done | Full baseline 772 s, 5,398 test results, 2 failures, both fixed. Numbers in [PERFORMANCE.md](PERFORMANCE.md), all 67 P0 cases have a status in [E2E_RESULTS.md](E2E_RESULTS.md) (3 PASS, 22 PART, 2 FAIL, 35 BLOCKED, 5 not verified), pictures in [BEFORE_PICTURES.md](BEFORE_PICTURES.md). |
| 1 Research | done | BACKLOG.md: themes, 13 ideas, feature table, 24 silent failures, component table, 7 child failures, one ordered list. The failures are read from the code. Each gets a failing test when it is fixed. |
| 2 Stability, errors, performance | done | Items 1 to 10 of the ordered list, a test for each. On the phone with the scripted engine: Stop and queue 3 of 3, recovery from offline, sign-in, limit, dead engine, failure and killed process 5 of 5 each. Opening a long chat about 43% shorter, running task from 115% to 34% of a core, cold start 18% shorter (goal 25%, not reached). Numbers in [PERFORMANCE.md](PERFORMANCE.md). |
| 3 Design | done | One table of colours, corners and text sizes. Code in its own frame, a list on one side, "Stopped." for an empty run, state or time on each chat row, settings from 17 rows to 9. Looked at on the phone: chat, settings, chat list and first start in English, Hebrew and 200% text; the desktop in rendered pictures. The app, core and desktop tests of the changed parts pass, and `:app:lintDevDebug`. Speed against stage 2: a streamed reply drops fewer frames, a long chat opens about 10 ms slower ([PERFORMANCE.md](PERFORMANCE.md)). |
| 4 Subagents | done | A child is on record before anything is made for it, keeps its result through a crash, and is never run twice (a crash at four points, five times each). A child on a Windows computer that outlived the connection or the app gets its real outcome and result (five rounds, scripted). At most 6 children of one chat and 12 in all work at once, the rest wait and say why. One place shows and controls all of them, on the phone and in the desktop, with the same groups and words: open, answer, stop, result, files, start again. Pictures with 1, 5 and 20 children on the desktop, 3 and 20 on the phone. No real computer and no real engine. |
| 5 Desktop parity | done | The parity branch is merged and the words of the chat, the steps, the errors and the limit are shared with the phone; the table is below, six pairs of pictures under `artifacts/release-1.0/after/pairs/`. DESK-01, 02 and 03 PASS (packaged self-check exits 0). DESK-07: a quit with a working chat asks first, stops it, and the next start says "Stopped by you"; the window comes back at its size. DESK-08: `BidiTest` and `SelectionTest`, not dragged by hand. DESK-09: a Hebrew data folder works, a folder name outside the code page of Windows does not (BACKLOG). Tab goes round the whole window at 560, 900 and 1280. Start to window did not change, starts with the data on a second drive went from over 14 s to about 1.6 s ([PERFORMANCE.md](PERFORMANCE.md)). No real engine, no paired phone, no MSI install. |
| 6 Full sync | done, not wired | All four parts of the plan are in `:core` with tests on the desktop and phone stores: signed member list, frames with limits, a guard that keeps shared chats off the old link, and the change log with its merge. The eight examples of the design pass, and random edits give one state in every order of delivery (60 seeds once, 4 in the suite). On this computer a change takes under 1 ms to save, and the whole state of 5,100 messages about 0.2 s. No app calls it and no table is made before the first use. What is missing is listed in [BACKLOG.md](BACKLOG.md). |
| 7 Freeze and report | done | Version 1.0.0-rc.1, not 1.0.0: P0 cases that need a sign-in, accessibility or another person are BLOCKED. Gate on 1354 passed, P0 cases repeated, two-hour soak passed (37 of 37 groups), release builds compared with the code before the run, packages in `D:\mike-1.0-run\output\`. See [REPORT.md](REPORT.md) |

## Chat parity, phone and desktop

Read from the code of both apps on 25 December 2026. The last column names the
desktop test. Phone screens are in `app/.../app/ui/`, the desktop in
`desktop/.../desktop/`.

| Feature | Phone | Desktop | Desktop evidence |
| --- | --- | --- | --- |
| Reply text: lists, code, tables, Hebrew and English | yes | yes | `markdown/` tests, one direction rule in `:text-rules` |
| Steps of a run: words, icons, groups, failed step | yes | yes, the same words from `ActivitySteps` and `ChatWords` | `RowsTest`, `ActivityGroupTest` |
| Run line with its time | yes, time added in this stage | yes | `ActivityGroupTest`, `ChatWordsTest` |
| Steer or queue while a run goes | yes | yes | `SteerQueueRulesTest` |
| Held queue: resume, clear | yes | yes | `QueueTest` |
| Queued message: edit, send now | no, only cancel | yes | `QueueRulesTest` |
| Approval: once, for the chat, deny | yes | yes | `ApprovalTest` |
| Question: options, own answer, skip | yes | yes, plus number keys | `QuestionTest` |
| Panel of the agent | yes | yes | `PanelTest` |
| Failed run: what failed, what stays, what to do | yes | yes, the same words from `Problems` | `RowsTest`, `MessageListTest` |
| Edit and send again | yes | yes, added in this stage (was a Retry that sent at once) | `MessageListTest` |
| Unclear end of a run | yes | yes, the same words | `RowsTest` |
| Usage limit: wait, switch, cancel | yes | yes | `LimitTest` |
| Usage limit: go on now, plan for the next one | yes | yes, added in this stage | `LimitPlanTest` |
| Files and pictures: add, paste, remove | yes | yes, plus drop | `StagedTest` |
| Look at a picture of the chat | yes, with zoom | yes, fitted to the window, added in this stage | `AttachmentsTest` |
| Commands and skills menu | yes | yes | `SlashMenuTest` |
| Model, effort, permission, plan mode | yes | yes | `ModelMenuTest`, `PermissionTest` |
| Context meter and Compact | yes | yes | `DetailsTabTest`, `HeaderTest` |
| Subagents: list, open, answer, stop, start again | yes | yes, the same groups and words | `SubagentsTabTest` |
| Copy, select text | yes | yes, plus Markdown and quote | `MessageListTest`, `SelectionTest` |
| Find in one chat | no | yes | `FindTest` |
| Search in all chats | titles only | titles and messages | `PaletteTest` |
| Chat list: pin, rename, delete, projects, unread | yes | yes | `RowMenuTest`, `SectionsTest` |
| Start in a folder or project | yes | yes | `NewChatTest` |
| Files of a chat | yes | yes | `FilesTabTest` |
| Accounts, usage, sign-in | yes | yes | `EnginesPageTest`, `UsagePopoverTest` |
| Problems list and report | yes | yes | `AdvancedPageTest` |
| Sync health per device | yes | yes | `DevicesPageConnectedTest` |
| Draft kept | yes | yes | `DraftSyncTest` |
| Interactive cards in a reply | yes | no | none, after 1.0 |
| Video in a reply | yes | no, it opens the folder | none, after 1.0 |
| Voice | yes | no | after 1.0 |
| Phone control, accessibility, overlay, rules, connected apps | yes | not useful | they act on the phone itself |
| Several chats side by side | not useful | yes | `ShellLayoutTest` |

### Found by driving the real desktop window

Each of these was seen in a picture of the window, fixed, and has a test:

- After a click on Stop no control had the focus, so every shortcut was dead.
- A chat with no title from the agent showed a grey bar for ever. It now shows the
  start of the request, as on the phone.
- A question's options were read out as a number only.
- An approval card said the command, folder and reason twice.
- The list showed Markdown marks in a preview.
- The hover bar covered the first line of a short message of the user.
- A Stop the engine did not confirm still showed "Stopped." above the card
  "Stop not confirmed".
- Tab never left the message box and its buttons (a side effect of the first fix
  here). It now goes round the whole window at every size, also in Settings.
- Three Tab stops had no name and nothing to see. They are no stops any more, and a
  message says who wrote it.

## Checks before the run, 25 December 2026

| Check | Result |
| --- | --- |
| `:core:test` | PASS, 60 s |
| `:app:assembleDevDebug` | First try FAILED after 188 s: the musl licence download timed out. Second try PASS, 348 s, with the run's own Gradle home. Task 0.1 removes the download. |
| Phone | Nothing A059 on ADB, authorised. Nothing was installed or changed. |

## Decisions for Yoni

"Revert" names the commit to start from. Each one was tried alone on the final code:
`9c40d858`, `a4fa00e4`, `b19b7e07` and `f617bb7d` go back without a conflict. The
other twelve stop with conflicts in one to seven files, because later commits
changed the same places. No reverted code was built or tested.

| Date | Decision taken | Why | How to undo |
| --- | --- | --- | --- |
| 25 Dec | Test package is `dev.androidagent.app.v1` with its own empty data | It must stay apart from the installed Mike | Change the suffix in task 0.3 |
| 25 Dec | Cases that need accessibility, an engine sign-in or a paired computer are BLOCKED | Only a person can do these by hand in "Mike 1.0 Test". With them, 28 more cases could run | Turn on accessibility for the test app and sign it in, then say so in the session |
| 25 Dec | Notifications are off for the test app only | The prompt covered the app, and it must play no sound | Android settings, Mike 1.0 Test, Notifications |
| 25 Dec | Opening the assistant no longer pauses the queue. Stop holds only its own chat and children; Resume frees them | Yoni could not see why other chats waited | Revert `380dcad4` |
| 25 Dec | The error words, the redactor and the problem log live in `:text-rules`; `:core` and `:remote` depend on it | `:desktop` sees no `:core` | Move the package |
| 25 Dec | A crash is recorded, and the app still ends as before | Going on after an unknown error can damage data | Revert `f17c11de` |
| 25 Dec | A failed run writes one error row and no sentence of the assistant. "Edit and send again" only fills the composer | A made-up assistant sentence reads like a result; sending twice can act twice | Revert `2eece3ac` |
| 25 Dec | Usage limits are not listed as problems, and the diagnostics file leaves out all text Mike did not write itself | A limit is normal; library text can quote a chat | Revert `3c49bf73` |
| 25 Dec | A child message that was certainly not sent can be sent again with the same ID; one with an unknown result is never repeated | It could act twice | Revert `6353a6db` |
| 25 Dec | A run goes on when a line cannot be saved and ends as a storage problem. A message that cannot be saved is not sent | The user must see that the chat is not complete | Revert `e051d5d7` |
| 25 Dec | Small orbs and the running dot move at 30 and 15 frames a second | They used most of a core | The rate in `AgentOrb` |
| 25 Dec | A computer refuses a sync page with a negative length, which older versions treat as a dropped link | Older versions keep working as before | Revert `7abbd14f` |
| 25 Dec | An "always allow" that cannot be signed holds until Mike closes | The answer given now should still count | Revert `e0b90f13` |
| 25 Dec | Back closes the open drawer | It left the app | Revert `278249a9` |
| 25 Dec | Settings go from 17 rows to 9. The Workspace and Model pages go; files and preferences stay | See DESIGN.md | Each removal is its own commit |
| 25 Dec | File kinds lose their own colours, the icon tells the kind | One accent colour | Tokens |
| 25 Dec | A list that mixes Hebrew and English stands on the side of most of its items, a tie goes right | One edge is easier to read than bullets on both sides | `listReadsRtl` |
| 25 Dec | A run stopped before it wrote anything says "Stopped." | An empty turn looks like a loss | Revert `9e83f4c3` |
| 25 Dec | Settings is a full page and no longer a sheet | It showed a strip of the chat's buttons | Revert `2ced4481` |
| 25 Dec | English pages stay left to right on a phone set to Hebrew; only what a person or a model wrote follows its own language | The app's text is English only | The layout direction in the theme |
| 25 Dec | The main button in onboarding is white | One main button per page, the same as in the chat | Revert `b19b7e07` |
| 25 Dec | A computer keeps an engine working for up to 2 hours without a phone while a turn is open. Before it was 5 minutes | A child should finish when the phone loses the link. A turn nobody watches can also cost more | Revert `f617bb7d` |
| 25 Dec | While a lost Codex child may still work on a computer, no new Codex starts there. Cancelling it ends every earlier Codex chat on that computer | Starting Codex ends the earlier one. This way work is not cut without the user asking | Revert `0b614408` |
| 25 Dec | Mike asks how a lost child ended, and does not take it over while it works. On Linux the outcome stays unknown | Enough to keep the result, without a second controller of one turn | Listed under "After 1.0" in BACKLOG.md |
| 25 Dec | Limits: 6 children of one chat, 12 in all. Tasks of the computers tool do not count, and a child that waits for the user holds no place | A phone with 20 engines at once is slow, and an unanswered question should not block others | The two numbers in `SessionAgents` |
| 25 Dec | "Start again" makes a new child with the same task and leaves the old one | The old one stays as evidence; it asks once, because the work may act twice | Revert `9c40d858` and `a4fa00e4` |
| 25 Dec | The desktop says "subagent" and no longer "helper". The list moves from Details to its own tab, Ctrl+Shift+4, and a pane shows at most three | The phone already says subagent. With 20 of them the old cards filled the pane | Revert the desktop commit of task 4.4 |
| 26 Dec | Windows stays awake while a chat works. There is no setting. A chat that waits for a person or for a usage reset does not keep it awake | A long run should not end in sleep; the phone already does this | Revert the commit "keep the computer awake while Mike works" |
| 26 Dec | A web page Mike opened stops drawing after a minute without a step and off the screen | An animated page kept two cores busy and the phone hot, for days. Music or a video in such a page may pause too, that was not tried | Revert "a hidden page nobody uses stops drawing" |
| 26 Dec | Going back from 1.0 to 0.19 is not supported once a computer is paired. 0.19 closes at start when it reads the time of the last sync that 1.0 saves | Android refuses an older version over a newer one anyway. Seen with a 0.19 build in the test app | Press Unpair in 1.0 first; with no pairing the 0.19 build started |
| 26 Dec | The version stays 1.0.0-rc.1. Before a pull request to `main`, set plain `1.0.0` and a higher versionCode | `tools/workflow.py preflight --base main` accepts only a plain version | `version.properties` |
| 26 Dec | The test app's notification channels are silent for good. Notifications were on for some minutes at 03:17 and are off again | The phone was on vibrate at night. An app can lower its channels, not raise them | Android settings, Mike 1.0 Test, Notifications |

## Findings while working

- Baseline failure 1, `NoticesTest`: three shipped libraries (Authlete CBOR, Gson, Bouncy Castle) were not named in the notices. Added.
- Baseline failure 2, `DesktopNodeTest`, line 238: the test sent a message before the chat could take one. The window offers Send only when `composer.canSubmit` is true, so the test now waits for that too. That this was the cause is a reading of the code: the refusal text was not captured.
- `:desktop:test` took over 8 of the 13 minutes in one process.

- `:adb` tests failed on Java 17 because Kadb is Java 21 bytecode, and CI never runs them. Fixed by running them on Java 21.
- `tools/e2e_validation/runner.py` and `measure_ui.py` read the screen with a tool the plan bans and default to Yoni's Dev package. Do not run them on the phone as they are.

Found with the phone paired to a desktop, night of 26 December. All fixed, each
with a test that failed first where a test can show it:

- A second start of the phone app's window lay over the first one.
- A phone whose clock is behind could not pair.
- Delete and the plan of the limit did nothing in a desktop menu.
- Both apps said that deleting a chat keeps its files. It deletes them.
- The phone keyboard stayed up over the open chat list.
- After Unpair on Windows no key worked in Settings until a click.
- A new chat started from Settings on the desktop opened behind it.
- Text typed under a question went into the queue on an engine that cannot steer.
- The usage card promised a reset time that had passed.

Found in the freeze, each fixed:

- A message that could not be sent was lost: the field was already empty.
- An error stood above the first message, so nobody saw it in a long chat.
- "Stop not confirmed" was wiped by the next update from the computer. This was
  the cause of the failure of `disconnectDuringStop…` (`8d4acb39`).
- The O key for an own answer also typed an "o" on the desktop.
- A web page left open in its hidden window kept drawing for ever.
- The test app ended twice: its debug command did not catch "The queue is full".
  The shipped callers do.

`python tools/workflow.py audit` lists the branches and then stops at a worktree
that is not from this run (`C:\Users\SHIRA\.codex\worktrees\chat-fps-20261219`).
It was left as it is.

## Not verified

- `DesktopNodeTest` passed once after its fix, not under load.
- What is not verified on the phone is listed per case in E2E_RESULTS.md.
- Every case with a real engine: the test app is not signed in.
- Phone and computer over Wi-Fi, VPN or SSH, and reading the pairing code with
  the camera. The two were linked over the USB cable only.
- A native crash and a real hang were not forced.
- The line for skills that could not be loaded, and the Back test in
  `androidTest`, were not run on a phone.
- Stage 3: the voice page needs a sign-in, so its new text was not seen on the
  phone. The Accounts page was not pictured, it can show an account's address.
  The engine part of About was not pictured.
- Stage 3: one full test run had one failure,
  `NodeLinkTransportTest.controlFramesOvertakeQueuedDataFrames`. The test was
  wrong about timing and now reads the order off the wire (`2a19954a`). The
  full run was repeated in stage 7 on 1353 and 1354 and passed.
- Stage 4: a real paired computer and a real account (REMOTE-03 to 06,
  AGENT-01). On the phone, "Answer in its chat" and "Files" of the overview
  were not tapped. The new Compose tests in `androidTest` only compile.
  `CodexRelayEngineIntegrationTest` is skipped, the pinned Codex is not
  installed here.
