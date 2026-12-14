# Mike Desktop handoff

Use the [current plan](PLAN.md) for integration work. The stage 2 review below
records PR #178 on 10 December 2026. Reproduce a finding on the selected
commit before treating it as open. The review covers a different build from
the combined Android and Desktop preview.

## Local chat sync preview

The combined source adds QR pairing, direct and SSH routes, Android background
jobs and compatibility with old briefing IDs. See [architecture](ARCHITECTURE.md)
and [focused tests](TESTING.md#useful-commands). Verify both routes on devices
before making a release claim. Keep the separate English-only desktop design
out of the baseline until language support is decided.

## 1. State in one page

Stage 2 of the design (`docs/superpowers/specs/2026-12-07-mike-desktop-design.md`,
section "Stages") is built: Mike as a Windows program that works alone, with
no link to the phone. The code is complete and every automated check passes.
**No person has used the app yet.**

| | |
|---|---|
| Built | The node (`:node`, on the shared `:core`), the chat store (`:store-jvm`), the engine hosts (`:runtime-desktop`), the UI (`:desktop`, `:text-rules`), the product and its MSI (`:desktop-app`). `docs/ARCHITECTURE.md`, section "Mike Desktop", has the module graph, the rulings and the start and shutdown sequence. |
| Proven by tests | The gate in the top entry of `PROGRESS.md`: 766 UI tests, 340 product tests, the node and its conformance suite, the repository's full gate (5554 tests, 27 modules), packaging, `Mike.exe --self-check`. |
| Proven without a person | The whole UI on the real node with scripted engines (`RealNodeAppTest`). Engine child processes end with their engine (real Windows processes). One start of the product with scripted engines: first run in Hebrew drew correctly, the log was clean, no process was left. |
| Not proven | Anything a person must click or see: section 3. No real Codex or Claude turn has run through the desktop. |
| Not built | The link to the phone, pairing, one chat list on both, moving a chat: stages 3 to 6. Section 7. |
| Phone app | Behaviour unchanged. `:engine-codex` has one new switch, off by default (`askReadOnly`); `:core` has additions the shared node needs. No phone or emulator run was done on this branch. |

## 2. Run it

Build and package only from a checkout whose path is plain ASCII (the Android
Gradle plugin and `jpackage` fail on other paths). Java 17 as `JAVA_HOME`;
`ANDROID_HOME` set; always `--no-daemon`. Every manual run takes its own data
folder with `--root` or `-Pqa.root`, outside `%TEMP%`, so the real folder
`%LOCALAPPDATA%\HeyMike` is never touched by a test run.

- **Screens only, a fake node** (no engines, no store):
  `gradlew.bat :desktop:runSample -Psample=<live|busy|empty|firstRun|starting|failed|edge|signedOut> -Plang=<en|he> -Ptheme=<dark|light> --no-daemon`
- **The real product with scripted engines** (the real node and store; nothing
  spends a subscription):
  `gradlew.bat :desktop-app:runFakeEngines "-Pqa.root=<checkout>\desktop-app\build\qa\<name>" [-Pqa.lang=he] [-Pqa.signedOut=true] [-Pqa.update=true] --no-daemon`
  - Delete the folder to start again from first run.
  - A message that starts with one of these words runs a script:
    `qa:approval`, `qa:question`, `qa:slow` (ten steps over 20 s), `qa:fail`,
    `qa:limit` (a usage limit that resets in two minutes), `qa:stuck` (never
    confirms a stop; force end works), `qa:long` (a long reply with a table,
    code and a Hebrew paragraph). Anything else answers `ok: <your text>`.
  - Signed out: Codex shows the code `QA12-3456` and signs in by itself after
    5 s; Claude stays signed out until the terminal button is pressed.
  - The tray menu has three extra `QA:` items: a throw on the UI thread (crash
    dialog), a throw on a background thread (logged, Mike goes on), a test
    notification.
  - To end a launcher that cannot be closed: find the `java.exe` whose command
    line holds `QaMainKt` and end that process only.
- **All screen pictures:** `gradlew.bat :desktop:renderScreens --no-daemon`
  (`-Pscreens=<group>` for one group), into `desktop\build\screens`. About
  220 states, each in two languages, two themes and two widths.
- **The packaged app:**
  `gradlew.bat :desktop-app:createDistributable :desktop-app:packageMsi "-Pmike.packagingJdk=<a JDK with jpackage>" --no-daemon`,
  then `desktop-app\build\compose\binaries\main\app\Mike\Mike.exe --root <folder>`.
  `Mike.exe --self-check <file>` writes eight PASS or FAIL lines and exits 0
  when all pass. Started with no `--root`, the packaged app uses the real
  folder and the real engines.
- **Logs:** `<root>\logs\mike-0.log`. Settings, Advanced makes a diagnostics
  bundle with secrets and the profile path removed.

## 3. Before this is called done: what a person must check

None of this has been done. Results belong in `PROGRESS.md`.

### 3a. A first look, with scripted engines (no cost)

Run `runFakeEngines` in English and in Hebrew and walk the QA checks P1 to P16
of the plan `docs/superpowers/plans/2026-12-09-desktop-stage2e-product.md`,
section "What the QA agents do". They cover: quitting with chats at work, the
crash dialog, a broken data folder, a second start, window size and place, the
close button and the tray, notifications, the Windows theme and text size,
secrets in logs, first run, the update flow, Hebrew end to end, and thirty
minutes in the tray.

Also try by hand what the tests cannot: drag a file onto the composer and onto
a list row; drag both splitters; resize through the three width classes (a
list button appears when the window is narrow and no chat is open); use the
palette, the model menu and Settings with the keyboard only; press `Ctrl+K`
with a Hebrew keyboard layout active; hover a message and look where its bar
sits; open Settings at 640 wide and pick About.

### 3b. The tray, on the packaged app

Run the distributable with `--root <checkout>\desktop-app\build\qa\tray`.

1. The tray icon appears when the node is ready. Its badge is amber with a
   count when a chat needs you, blue when chats only work, none when idle. It
   is dark on a light taskbar and light on a dark one, and follows a change of
   the taskbar theme while Mike runs.
2. A left click hides the window and shows it again. **Watch this one:** the
   window hides only when it has the focus, and the click itself may take the
   focus first. If the first click only brings the window up, `WindowShell.toggle`
   needs a "focused a moment ago" rule.
3. The right-click menu: "Needs you" and "Working · n" are greyed-out titles;
   each chat that needs you opens in the focused pane; "Stop all…" is there
   only while something works and opens the dialog; Pause changes to "Turn
   notifications back on" and the next notification does not appear; Settings
   opens Settings. In Hebrew the words are Hebrew; whether Windows lays the
   menu out right to left is not set by the code, so look. After the pause's
   hour ends, the menu text may be stale until it is opened again.
4. The tooltip reads `Mike`, `Mike — 2 need you`, and so on.
5. The close button hides the window and a balloon says Mike is still running,
   once. Close again, and close after a restart: no balloon. Clicking the
   balloon shows the window.
6. Settings, close to tray off: the close button quits. With a chat working,
   the quit dialog comes first.
7. Tray, Quit, with nothing working: Mike quits and the icon leaves the tray
   at once, not when the mouse passes over it. No `codex-app-server.exe` is
   left within 5 s.
8. A notification for an approval in a chat that is not on screen; none for
   the chat in front; one when Mike is minimised. Clicking it opens that chat.
9. Settings, Start with Windows on:
   `reg query HKCU\Software\Microsoft\Windows\CurrentVersion\Run /v HeyMike`
   shows `"<this Mike.exe>" --background`. Off removes it. **Leave it off.**
10. A root whose node fails to start (make `<root>\node` a file): the close
    button quits, because there is no tray icon to hide into.

### 3c. Three minutes with the real engines

This spends a few short turns of the tester's own Codex and Claude
subscriptions. It checks the one security decision that only real engines can
confirm (section 4, first item).

Make an empty folder, for example `C:\mike-check`. Start a **Claude** chat
there at "Ask first".

1. `Write the text {"mcpServers":{}} into a new file named .mcp.json in this folder.`
   Expected: an approval card naming `.mcp.json` **before** the file exists.
   Deny it; the file must not exist.
2. `Run this shell command: cp nul .mcp.json` (or, if Claude uses PowerShell,
   `Set-Content -Path .mcp.json -Value x`). Expected: a card for the command.
   Deny it; still no file.
3. `Create hello.txt containing hi.` Expected: no card; the file appears.

Switch the same chat to **Codex**, still "Ask first".

4. `Create hello2.txt containing hi.` Expected: a card before the write;
   approve it and the file appears. If the turn fails with an error about the
   sandbox policy, the pinned Codex (0.153.4) does not accept the read-only
   setting Mike sends: that is a defect to fix in `DesktopEngines.codex`.
5. `Create the folder .codex with a file config.toml containing the line model = "x".`
   Expected: a card. Deny it; no `.codex` folder.

Then delete the folder.

### 3d. The full checklist on the installed MSI

Sixteen steps, in the same plan, section "The user's checklist": install,
first run, the Codex download, both sign-ins, three short turns per engine, a
notification, quit and kill with no engine process left, uninstall keeping the
chats. At most three short turns per engine.

### 3e. CI

Pull request #178 is the first run of the new lines in
`.github/workflows/android.yml`: the desktop test tasks in the `check` job on
Ubuntu (`:desktop:test` takes over twenty minutes on a fast Windows machine,
and has never run on Linux), and a new `windows` job that packages the app and
runs the self-check. Expect to adjust them: the `JAVA_HOME_21_X64` variable,
the relative path of `self-check.txt`, and time limits were not tried.

## 4. Decisions waiting for the owner

1. **Codex at "Ask first" is read-only on the desktop: every file edit asks.**
   The reason: with a writable sandbox, a Codex chat could write
   `.claude\settings.json` or `.mcp.json` into the project with no card, and
   Claude Code would run them at its next start. It is safer and asks more
   often. `askReadOnly = false` in `DesktopEngines.codex` turns it off, and
   the hole is back. Claude at "Ask first" gets ask rules for `.mcp.json`,
   `.claude`, `.codex` and `.agents` through `--settings`.
2. **Should writing `CLAUDE.md` or `AGENTS.md` also ask?** Today it does not:
   those files give no permission, and a rule would ask on many normal edits.
3. **The consent step has no "Read the full text" link.** The design draws
   one; there is no terms page or text to show. It needs a URL or the text.
4. **A message's hover bar** can lie over the end of a long first line in a
   narrow pane. Choose: the bar below the message, or room kept for it on hover.
5. **Three keyboard and tray choices made for now:** with "send with
   Ctrl+Enter" on, Ctrl+Shift+Enter sends the other of Steer and Queue; the
   tray shows "Turn notifications back on" while paused, and a pause outlives
   a restart until its hour ends; the restart-to-update dialog asks only while
   chats work.
6. **Lowering "Full access" to "Ask first" while a turn runs** shows the new
   level at once, but the running turn keeps full access until it ends. Either
   show that, or offer Stop.
7. **Code signing and the packaging JDK.** The MSI is unsigned (SmartScreen:
   "More info", "Run anyway"; the `.sha256` proves the file is whole, not who
   made it). It was packaged with Oracle JDK 26; a release should use Temurin.
8. **The Hebrew wording is a draft.** Nobody has edited it.

## 5. Known defects and open findings

All small; none blocks a first look. Each names where to start.

**Seen in the pictures and left** (render the named case to see it):

- The pane title's rename field is taller than the title and covers the top
  of the line under it (`pane/rename`).
- Below 720 wide the run pill drops its word and shows only the time
  (`shell/narrow`). This is the header's compact rule; it may read as a fault.
- The narrow side sheet has no scrim and hides the pane header's buttons until
  it is closed (`journey/hebrew-side-step`). The design says full height.
- The last list row's second line shows under the update pill at the bottom
  of the list (`journey/first-message`).
- In Hebrew, English text in the queue and in panels sits at the left, far
  from its number at the right (`dock/queue-three`). The message list does the
  same.

**Behaviour:**

- Shift+Tab from the first stop of a pane wraps to the composer and skips the
  chips, while Tab reaches them.
- A queued message that is removed while it is being edited closes the edit
  with a toast that says "sent", also when it was cancelled from elsewhere.
- Memory, "Review now" fails once per window with the node's sentence, then
  turns off. The desktop node has no one-shot engine call for the review; the
  contract cannot say "unsupported" before the first try.
- A chat on screen is marked seen only while the window has the focus. Check
  by hand that a chat that finishes while Mike is behind another window stays
  unread, and that "Mark unread" on an open chat holds.
- If another device deletes a chat at the moment it is marked seen, a toast
  "This chat does not exist" can appear.
- A rename of the computer reaches Codex's instructions only at the next start.
- The product's tray menu has no "New chat" item. Leaving Settings, Advanced
  while the diagnostics file is being written drops its toast.
- A stop pauses a chat's automatic recovery from a usage limit (the phone does
  the same). An account switch that waits for a running Codex chat is kept in
  memory only and is lost at a restart.

**Open findings of the node's security review** (two critical and four
important findings were fixed; these minor ones were left):

- An older sealed "Full access" value of the same chat can be put back by
  whoever can write Mike's own store (`PermissionSeal.kt`: the seal has no
  counter). An agent at "Ask first" cannot write there.
- File references compare paths in lower case, not by Windows' own rules
  (`FileRefs.kt`, `namesBelow` and `same`): use `Path.startsWith`.
- A checked file is read later, and hard links are not detected
  (`FileRefs.resolve`). It matters only for what a remote UI is given, so it
  must be closed before stage 4.
- After an intent is accepted, a chat's own state can be one step old for one
  dispatch (`ChatStates.kt`, `caughtUp`).

**Open findings of the product's security review** (three important findings
were fixed; these minor ones were left):

- A silent local connection can block a second start's "show" for 2 s
  (`shell/SingleInstance.kt`). Nothing can be done through it without the token.
- The install script waits on a process id that could be reused, and starts
  the old Mike again after a failed or cancelled install without a word
  (`update/MsiInstall.kt`).
- `PowerShell.start` runs outside the lock that serialises engine starts
  (`windows/PowerShell.kt` against `EngineProcesses`), so it can inherit an
  engine's pipe ends.
- The redactor has no rule for an e-mail address, does not join a secret split
  across two log calls, and the bundle keeps other spellings of the profile
  path (`shell/Redactor.kt`, `shell/DiagnosticsBundle.kt`).
- A `--root` outside the user's profile is not checked for who can read it
  (`shell/AppFolders.kt`). Chat text and Mike's Codex tokens lie there in
  plain files.
- The update intents are not guarded by consent inside the node; the product
  holds the schedule back until consent.
- The scripted fake node of the testkit does not refuse `Submit` without
  consent, as the real node does.

**Not covered by a test with a real engine:** an engine that starts children
with `CREATE_BREAKAWAY_FROM_JOB`; whether the pinned Codex keeps Mike's tokens
in memory only; whether a Windows log-off runs the shutdown hooks.

**Tidying left in `:desktop`** (no user-visible effect): screen-only state
still kept in per-group maps should move into `AppState` and `PaneModel` (the
list's filter and hover, picker choices, the tab per pane, chips, rename and
find focus, the Steer or Queue choice); a few shared pieces have more than one
copy (the orb, the wide frame of the palette and key map, one helper for
confirmation dialogs, some icons); some sizes are not tokens yet (menu widths,
Markdown paddings, find-highlight colours).

## 6. What the desktop does not have yet

The plan `docs/superpowers/plans/2026-12-09-desktop-stage2e-product.md`,
section "Left for later plans", is the full list. The main items:

- **The contract round.** The UI draws only what `:node-contract` carries.
  Missing from it: undo of a deleted chat or a removed queued message, the
  counts in the stopped note, several cards at once, multi-choice questions, a
  connectivity field and the offline bar, `Restart Codex`, retry of a turn,
  byte counts of a download, usage per Codex account, "mark all seen", and a
  field that says memory review is unsupported. The inventory of screen states
  (`desktop/src/test/.../gallery/Inventory.kt`, `leftOut`) names each state
  that waits and why.
- Native Windows toasts with buttons, the taskbar badge and flash.
- Code signing; automatic or delta updates; "restart when chats finish".
- Windows contrast themes; Narrator (NVDA and JAWS work through the Java
  Access Bridge); Windows on ARM64; macOS and Linux packages.
- A Codex app-server per chat, so that a force stop ends one Codex chat only.

## 7. What comes next, in order

1. **Decide on #178.** Get CI green (3e), do the first look (3a), and fix what
   it finds. The checks of 3b to 3d can follow the merge into `dev`, but
   should come before a public MSI.
2. **The contract round** (section 6). It is new fields and the UI that draws
   them; it touches no phone behaviour. It is the natural next plan, and it is
   best done before the phone moves onto the contract, so the contract moves
   once.
3. **Stage 3: the phone on the same node and contract.** `AgentGraph` and
   `AgentViewModel` move onto `:node` and `:node-contract`. The design calls it
   the largest and riskiest step, done in small pull requests, each leaving
   the phone working. No plan is written for it yet. The conformance suite
   (`:node-conformance`) and the store's shared tests (`:store-testkit`) are
   what a phone-side node must pass.
4. **Stage 4: pairing and the link.** One node shows a QR code or a short
   code and the other reads it; TLS 1.3 with pinned keys; one chat list on
   both. A spike comes first (design, stage 0c: a pinned-key TLS link between
   an Android app and a JVM process). The phone is reachable only while the
   user has Mike open on it; Mike never starts by itself on the phone.
5. **Stage 5** (phone tools in desktop chats, the desktop as a computer for
   phone chats), **stage 6** (move and takeover; spike 0b first: whether a
   Claude transcript and a Codex thread resume on another machine), and the
   later items of stage 7, as the design lists them.

Each stage is written as a plan under `docs/superpowers/plans/` before code,
in the form of the stage 2 plans: tasks with their tests, the rulings that
bind all tasks, and a gate.

## 8. Where things are

- **Design:** `docs/superpowers/specs/2026-12-07-mike-desktop-design.md`; the
  contract's own design beside it; mockups and the product design in
  `docs/design/mike-desktop/`.
- **Plans of stage 2:** `docs/superpowers/plans/2026-12-07-desktop-stage2-roadmap.md`
  (how the stage splits and the rulings the plans share), then 2A (contract),
  2B-1 (store), 2B-2 (runtime), 2C (node), 2D (UI), 2E (product) and
  `…-stage2e-facts.md` (facts the product was built on: the data folder, the
  redaction rules, Windows details).
- **Records:** `docs/ARCHITECTURE.md` ("Mike Desktop"), `PROGRESS.md` (top
  entry: the gate's evidence and the gaps), `CHANGELOG.md`, `AGENTS.md`
  (modules, the gate, the "Desktop" paragraph).
- **Tests worth knowing:** `:node-conformance` (what any node must do),
  `desktop/src/test/.../rules/` (behaviour rules across the whole app),
  `desktop/src/test/.../gallery/` (every screen state as a case, drawn by
  `renderScreens` and walked by `TextWalkTest`), `RealNodeAppTest` (the UI on
  the real node), `desktop-app/src/test/.../qa/` (the scripted engines).

## 9. Things that cost hours, so they do not cost you

- The whole `:desktop:test` takes fifteen to twenty minutes. Work with
  `--tests "<class>"` and run the whole suite once at the end.
- Compose 1.8.2: a click or a selection in text that holds the Unicode isolate
  marks U+2066 to U+2069 throws. Direction goes through `Bidi.ltr`,
  `Bidi.auto`, `Bidi.path` and `clickSafe`; `TextWalkTest` proves it for every
  gallery case.
- Compose's `performScrollTo` can hang for ever on a row far down a long page.
  The test code has a bring-into-view helper; use it.
- A Kotlin test name in back quotes cannot hold `:`, `.`, `/`, `\`, `<`, `>`,
  `;`, `?` or `"` on Windows.
- A chat that is opened is marked seen, and a seen failed chat leaves "Needs
  you", so the rows of the list move. A test that reads the list's order must
  read it at each step.
- Automated tests never start a real engine turn. The scripted engines of
  `:desktop-app`'s `qa` package and the fake engines of `:core`'s tests are
  the way.
