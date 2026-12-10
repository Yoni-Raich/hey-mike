# Mike Desktop 2E: The Product Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** ruled by the architect, 2026-12-09. Rulings 6 and 21 are the architect's changes to the draft; the eleven open questions of the draft are settled as the rulings below say.

**Goal:** The real Windows desktop app. `main` builds the real node (`LocalMikeNode` on a Windows `NodePlatform` made of `:runtime-desktop`, `:store-jvm` and the two engines), shows `MikeApp` in a real window, and behaves as a finished Windows program: one instance, a tray, notifications, close to the tray, a clean start and shutdown, a log with nothing secret, an error screen instead of a silent exit, first run and sign-in on the real engines, an installer, and an update check.

**Architecture:** A new JVM module `:desktop-app` holds everything that is the product and not a screen: `main`, the Windows `NodePlatform`, the Windows look, tray and notifications, one instance, logs, the update check, and the packaging. `:desktop` stays the UI on `MikeNode` alone; this plan adds to it only one seam (`AppControl`) and the screens plan 2D left to 2E (the Claude terminal button, Settings → Advanced). Every operating-system call sits behind a small interface with a fake, so all logic is tested on the JVM; what only a real window, tray or notification shows is a named QA check.

**Tech Stack:** Kotlin 2.1.0 on JVM 17, Compose Multiplatform 1.8.2 (`org.jetbrains.compose`, already declared `apply false` at the root by plan 2D), kotlinx-coroutines 1.9.0 (`core`, `swing`, `test`), kotlinx-serialization-json 1.7.3, JNA and jna-platform 5.19.1 (as `:runtime-desktop`), `java.net.http.HttpClient`, `java.util.logging`, JUnit 4.13.2, `com.sun.net.httpserver.HttpServer` in tests. Packaging: jpackage through the Compose Gradle plugin, an MSI per user. No new library.

**Spec:** `docs/superpowers/specs/2026-12-07-mike-desktop-design.md` (sections 3a, 8, "Decisions" 1 and 2), `docs/design/mike-desktop/DESIGN.md` (§3.1, §4.5, §4.6, §7, §8, §10.1, §10.5, §12, §14), `docs/superpowers/plans/2026-12-07-desktop-stage2-roadmap.md` (rulings 4, 6, 9, 10; "2E Product"; "Open checks carried from the spike"), the three plans this one builds on (`2026-12-08-desktop-stage2b2-runtime-desktop.md`, `…-stage2c-node.md`, `…-stage2d-desktop-ui.md`), and `docs/superpowers/specs/2026-09-30-claude-subscription-design.md` (compliance rules 1 to 5). Facts with file and line, copied interfaces, Windows keys and values, the Compose packaging settings and what was checked: **`docs/superpowers/plans/2026-12-09-desktop-stage2e-facts.md`** ("facts §n" below).

## Rulings this plan is built on

These settle what the specs and the three plans left open. The architect's own rulings for this plan (no contract round; no phone link; never start with Windows unless the user turns it on; Claude compliance as written; tasks one sitting each; tests in modules, real window behaviour as QA) are not repeated. If one of these turns out to be impossible, stop and report.

**Shape**

1. **A new module `:desktop-app`, package `dev.androidagent.desktopapp`.** It depends on `:desktop`, `:node`, `:runtime-desktop`, `:store-jvm` and JNA. `:desktop` main code keeps depending on `:node-contract` and `:text-rules` only. — Plan 2D ruling 2 kept the screens free of the node so the real node goes in "with no change to a screen"; putting `main` and the Windows code into `:desktop` would undo that and pull JNA and SQLite into every UI test. — One more module in CI and in `AGENTS.md`.
2. **No sample mode in the shipped app.** QA's fake data runs from test source sets: `:desktop:runSample` (fake node, plan 2D) and `:desktop-app:runFakeEngines` (the real product on the real node, with scripted engines; task E13). — JUnit and the fakes never ship. — QA starts Gradle tasks, not the installed program, for fake data.
3. **`--root <folder>` is a launch option of the shipped app.** Every manual run and every QA run uses its own root under the checkout's `desktop-app\build\qa\`; none uses `%LOCALAPPDATA%\HeyMike`. One instance is per root, so a QA run never meets the user's own Mike. — The user's chats and sign-ins must stay out of reach of QA. — A user could start a second Mike on another folder; harmless.

**Start and shutdown**

4. **One shutdown sequence for every way out** (Quit, the close button when it quits, an update, Windows signing out, a crash of the UI thread): steps run once, in reverse order of start, each guarded, the whole within 5 s; after that the process halts. Windows Job Objects (plan 2B-2 ruling 5) are the last guard: when the JVM dies in any way, every engine tree dies with it. An uncaught exception on the UI thread or in a window is fatal (log, shutdown, a crash dialog, exit 1); one on any other thread is logged and Mike goes on. — A half-dead UI with live engines in the tray is the worst outcome. — A background bug no longer kills the app, so it must be found in the log.
5. **The installed program is called `Mike`; the data root keeps its name `HeyMike`.** MSI per user (no administrator), no folder chooser, a Start-menu entry and a desktop shortcut, upgrade UUID `f23c675a-6a79-45e6-baa7-f56e6c6502b0`, package version `MAJOR.MINOR.<versionCode>` from `version.properties` (MSI allows 255.255.65535 and compares only those three numbers, so each build upgrades the last). The program refuses to start on a root that is, holds or is inside its own install folder. Uninstalling never removes the root. Not code-signed. — A per-user MSI installs under `%LOCALAPPDATA%\<package name>`; the name `HeyMike` would put the program inside the data root. — The About page shows `versionName`; Windows' "Apps" list shows `0.17.1232`.
6. **The Codex runtime is fetched as soon as consent is accepted and it is missing.** Once the node is `READY` and `consent.accepted` is true (at once on a later start, right after the consent step on the first), the app performs `PrepareEngine(CODEX)` once if Codex's runtime is `MISSING`, and `PrepareEngine(CLAUDE)` once. A runtime in `ERROR` is never fetched again by itself; the user presses `Download again`. — Design §4.5: preparing "never blocks sign-in"; the Engines step follows the consent step, so the download is under way when the user reaches it. Nothing is fetched before the user agreed to anything (ruling 21). — The first Engines step shows a download in progress for a short while.
7. **A crashed app-server is not restarted by itself.** The running turn ends as the node and the host already report it; the next turn starts the app-server again through `connect()`. — Design §8: "Never retries by itself." — The contract's `Restart Codex` intent is the contract round's.

**Node wiring**

8. **The node wiring is the snippet of plan 2C** (facts §2), with three corrections: `ClaudeCodeEngine` also gets `userMemory = memory::promptBlock` (the phone passes it; without it a Claude chat on the desktop forgets the user's profile); the default node name is the computer's name (`COMPUTERNAME`, at most 40 characters, else `This computer`); `DesktopClaudeComputer` reads the node name each time it is asked, so a rename reaches Claude's next chat process. Codex's developer instructions are fixed when the engine is built and take a new name at the next start. `NodeNotifier` stays `None` (ruling 11).
9. **Claude Code signs in in a terminal, inside `claude`.** `Open a terminal to sign in` opens a console window running the user's own `claude.exe auth login` in their profile folder, started through PowerShell's `Start-Process` from an encoded command, with the environment `DesktopEnvironment.claude` gives (facts §5). The UI then performs `RefreshAccount(CLAUDE)` every 5 s for at most 10 minutes, until Claude reads signed in or the card is gone. The engine's in-app relay of a pasted code is not offered. — Design §4.5; the user sees Claude's own screens only. — A user who closes the terminal presses `Check again`.
10. **Codex signs in inside Mike's own home only.** The account host has `codexHome = <root>\codex-home`, the chat host `codexHome = null` (the user's own Codex config), the vault works on Mike's two folders (plan 2C ruling 17). Task E6 tests that each host gets the right home; no code of this plan names `~/.codex` or `~/.claude`.

**Windows behaviour**

11. **Notifications come from the UI's rules, shown as tray balloons.** One `AttentionDriver` feeds plan 2D's `NotificationPlanner` (it knows which chats are visible and whether Mike is in front) into a `Notifier` built on AWT `TrayIcon.displayMessage`. A click on a balloon opens the chat of the last balloon shown in the last 10 minutes. — DESIGN §14.4: no buttons in the first release; WinRT toasts need COM code, an AppUserModelID and a shortcut Mike does not control. — Windows shows them as toasts with no grouping per chat; a balloon cannot be taken back when the chat is answered elsewhere.
12. **The tray is AWT's, not the `Tray` composable.** A single left click shows or hides the window (the composable only offers a double click on Windows, facts §6); a right click opens a native menu with the design's items (DESIGN §7). The icon is the Mike mark drawn at run time, white on a dark taskbar and `#141414` on a light one, with a blue dot while something works and an amber dot with the count when something needs the user (amber wins). — Native menus do not right-align Hebrew text; the order of items is still right.
13. **Close and quit.** The close button hides the window to the tray when `UiPrefs.closeToTray` is on and a tray exists, and the first time says so once with the balloon `Mike is still running in the tray` (plan 2D's text and "shown once" preference); otherwise it quits. Quit with chats working opens plan 2D's quit dialog; with none it quits at once.
14. **Start with Windows works from Settings, is off by default, and is not offered in first run.** On: the value `HeyMike` under `HKCU\…\Run` with `"<Mike.exe>" --background`; off: that value is removed. Mike reconciles the value with `UiPrefs.startWithWindows` at every start and every change, and only when it runs from an installed launcher. `--background` starts Mike in the tray with no window. — DESIGN §13.1.11; the user's ruling: never on by itself.
15. **One instance per root.** A lock file decides; the first instance listens on `127.0.0.1` on a free port with a random token written beside the lock; a second start gives the first the right to come to the front (`AllowSetForegroundWindow`), sends `show <token>`, and exits. `--background` in a second start sends nothing. — Nothing else crosses: no file, no chat, no argument.
16. **The window.** Native title bar, tinted through DWM with `chrome` and `text` (DESIGN §3.1; nothing on Windows 10 builds that refuse it). Minimum 560 × 520. First size 1280 × 800 centred on the primary screen; after that the last place, size and maximised state, when its top strip still lies on a screen; otherwise the last size centred on the primary screen. Windows text scale goes in as `fontScale` (plan 2D task A2's note); Windows "Animation effects" off is reduced motion.
17. **Updates: checked by Mike, downloaded and installed by the user's click.** A check 30 s after start and every 24 h, and on `Check for updates`. A release is offered only when it carries `hey-mike-desktop-<version>.msi` and its `.sha256`; the download goes over https from GitHub hosts only, and a file that does not match is deleted. `Restart to update` runs a hidden PowerShell script that waits for Mike to exit, runs `msiexec /i … /passive /norestart` and starts the new Mike, then Mike quits by ruling 4. — DESIGN §8 and the phone's endpoint (facts §11). — No delta updates; an unsigned MSI may make SmartScreen ask once.
18. **The log.** `java.util.logging` to `<root>\logs\mike-<n>.log`, 2 MB × 5 files, UTF-8; every record passes the redaction of facts §10; `System.out` and `System.err` go to it too. Code of this plan logs no chat text, no prompt, no file content, no token and no environment. A diagnostics bundle (Settings → Advanced) is the logs redacted again with the profile path replaced by `~`, plus an `about.txt`; nothing else.
19. **When the node cannot start, the window says so.** A failure before the window (no folder, a root in a bad place) is a native message box and exit code 2. A failure while building the node is a stand-in node whose state is `NodePhase.FAILED` with a one-sentence `problem`, drawn by plan 2D's phase screen; the details go to the log only.
20. **Text.** Every label this plan draws is in English and Hebrew: `ProductStrings` in `:desktop-app` (task E1 writes all of them), and members of the owning group's strings in `:desktop` (task E9). Hebrew follows plan 2D's glossary and its ruling 15 (action nouns, no gendered address) and is a draft until the user reads it.

21. **No network request of Mike's own before consent.** Until `consent.accepted` is true the app fetches nothing and checks nothing: no runtime download, no update check, no engine prepare. The update check's first run is 30 s after start *or* after consent, whichever is later. — A first-run screen that asks for agreement means nothing if the program already went to the network. — None.

## Global Constraints

The dispatch sends this section with every task.

- **The phone app behaves exactly as before.** This plan edits no file of `:app`, `:core`, the engines, `:remote`, `:runtime`, `:runtime-desktop`, `:store-jvm`, `:node`, `:node-contract`, `:node-testkit` or `:node-conformance`. If a task finds it needs such a change, it stops and reports. `:desktop` is edited only by tasks E9 and E10, as their Files lists say.
- `:desktop-app` is a JVM module, package `dev.androidagent.desktopapp`, with sub-packages `shell`, `windows`, `tray`, `node`, `update` (and `qa` in tests). Nothing in `:desktop` imports it.
- **No test or manual run of this plan starts a real engine turn, signs in or out of anything, or reads, writes, lists or copies anything under `%USERPROFILE%\.codex`, `%USERPROFILE%\.claude` or `%LOCALAPPDATA%\HeyMike`.** Real engine turns are the user's checklist only, at most three short turns per engine.
- No test changes the registry outside a scratch key `HKCU\Software\HeyMike-test-<random>` that the test deletes in `finally`. No test opens a real window, tray icon, notification, terminal or browser; tests run with `java.awt.headless=true`. A step that says "manual check" opens one real window, on a `--root` under `desktop-app\build\qa\`, and the report says what was seen.
- Tests that need Windows start with `assumeTrue(isWindows)`; every other test passes on Linux too (CI runs `:desktop-app:test` on Ubuntu).
- No test waits on wall time. Use virtual time (`runTest`, injected clocks and schedulers); a test that must wait for a real process polls with a deadline of at most 10 s.
- Paths with spaces and Hebrew letters work everywhere; tests that touch files use such a name. Never build a command as one string: an argument list, or a PowerShell `-EncodedCommand`.
- Text a user may read is short English (node and log text) or a string of `ProductStrings` / a `:desktop` strings group in English and Hebrew; never a stack trace, a token or an environment dump.
- Every source file starts with the repository's licence header (copy it from `core/src/main/kotlin/dev/androidagent/core/Contracts.kt`).
- Build only in an ASCII-path checkout, never in the main checkout. `JAVA_HOME=C:\Program Files\Android\Android Studio\jbr`, `gradlew.bat`, `--no-daemon`, every build in the foreground. Packaging tasks add `-Pmike.packagingJdk=<a JDK with jpackage>` (facts §8; until the architect rules on it, `C:\Program Files\Java\jdk-26`).
- Do not edit `.github/workflows/android.yml`, `AGENTS.md`, `docs/ARCHITECTURE.md`, `PROGRESS.md` or `CHANGELOG.md` (task E14 does, last). Put what belongs there in your report.
- `settings.gradle.kts`: task E1 adds the last line `include(":desktop-app")`; no other task touches the file.
- Commits: conventional messages, no `git commit -s`, files staged by path, ending with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and `Signed-off-by: Claude Opus 5.5 <noreply@anthropic.com>`. No push, no pull request.

## Review Focus

1. Mike is quit with a chat working, killed in Task Manager, or its UI thread throws: within 5 s no engine process and none of its children is left. (E2, E11, E12, E13; QA P1, P2.)
2. Nothing secret reaches a log or a diagnostics bundle: tokens, codes, keys, `ExternalChatgptTokens`, environment dumps. (E2; QA P10.)
3. Codex sign-in stays in Mike's own home; Claude sign-in happens only inside `claude`; no code path names the user's `.codex` or `.claude` folders. (E4, E6.)
4. A second start brings the one window to the front and passes nothing else; a QA root and the real root never meet. (E3, E11; QA P4.)
5. An update is offered only with a checksum, fetched only from GitHub over https, installed only on the user's click. (E7.)
6. A node that cannot start shows why, in a window, and leaves no process behind. (E11; QA P3.)

## How the work is split

**Step 0, by the architect, before any task:** create `feat/mike-desktop-2e` from `feat/mike-desktop` and merge into it the current tips of `feat/mike-desktop-2c` (`abf32131`) and `feat/mike-desktop-2d` (`7b53e85e`); `settings.gradle.kts` keeps every last line. Merge each of the two again into `feat/mike-desktop-2e` whenever it advances. Each task runs in its own checkout, branched from the tip of `feat/mike-desktop-2e` at its dispatch, and is merged back by the architect. `feat/mike-desktop-2e` merges into `feat/mike-desktop` after 2C and 2D have passed their gates and this plan's gate has passed.

```
start now:      E1 ──┬── E2 logs, crash, shutdown
(today's code)       ├── E3 one instance, window place
                     ├── E4 Windows seams ── E7 update
                     ├── E5 tray, notifier
                     └── E6 node platform, part 1
needs plan 2C:  E8 node platform, part 2                (E6, 2C finished)
needs plan 2D:  E9 what 2E adds to :desktop             (2D finished)
needs both:     E10 the UI on the real node             (2C and 2D finished)
                E11 the shell ── E12 tray, close, notify, quit ── E13 the fake-engine launcher
last:           E14 records                              (after QA and its fixes)
```

| Task | What | After | Starts |
|---|---|---|---|
| E1 | `:desktop-app`, packaging, version, icon, notices, strings, self-check | step 0 | now |
| E2 | Logs with nothing secret, diagnostics bundle, crash and shutdown sequence | E1 | now |
| E3 | One instance; the window's place | E1 | now |
| E4 | Windows seams: registry, look, title bar, start with Windows, PowerShell, Claude terminal sign-in | E1 | now |
| E5 | Tray icon, AWT tray, the Windows notifier | E1 | now |
| E6 | The desktop `NodePlatform`, part 1 | E1 | now |
| E7 | Update check, download, install | E1, E4 | now |
| E8 | The desktop node, part 2: `CodexPair`, instructions, sweep, the node started | E6; 2C task 16 | after 2C |
| E9 | What 2E adds to `:desktop`: `AppControl`, Claude terminal button, Advanced, system look | 2D task C4 | after 2D |
| E10 | `MikeApp` on the real node, tested | 2C task 16, 2D task C4 | after 2C and 2D |
| E11 | The shell: `main`, window, start, failed node, shutdown | E2–E9 | after both |
| E12 | Tray, close to tray, notifications, quit, start with Windows | E11 | after both |
| E13 | The fake-engine launcher for QA | E12 | after both |
| E14 | CI, `AGENTS.md`, `ARCHITECTURE.md`, `PROGRESS.md`, release notes | QA round and its fixes | last |

E2 to E7 may run at the same time: each creates files in its own sub-package and edits no shared file. E8, E9 and E10 may run at the same time. E1 owns `desktop-app/build.gradle.kts` until E13 adds one task to it.

**The gate** (run at the end of E7, after E13, and after the QA fixes):

```
gradlew.bat :desktop-app:test :desktop:test :node:test :node-conformance:test :runtime-desktop:test :store-jvm:test :core:test :text-rules:test :app:assembleDevDebug :app:lintDevDebug --no-daemon
gradlew.bat :desktop-app:createDistributable :desktop-app:packageMsi -Pmike.packagingJdk=<jdk> --no-daemon
desktop-app\build\compose\binaries\main\app\Mike\Mike.exe --self-check <checkout>\desktop-app\build\qa\self-check.txt   (exit code 0, every line PASS)
git diff --check feat/mike-desktop...HEAD
```

The gate of the whole stage adds the full gate of `AGENTS.md`.

---

## Phase 1: start now

### Task E1: The module, packaging, version, icon, notices, strings and a self-check

**Files:**
- Modify: `settings.gradle.kts` (last line `include(":desktop-app")`)
- Create: `desktop-app/build.gradle.kts`
- Create (main, under `desktop-app/src/main/kotlin/dev/androidagent/desktopapp/`): `Main.kt`, `LaunchArgs.kt`, `AppVersion.kt`, `SelfCheck.kt`, `MikeMark.kt`, `ProductStrings.kt`, `shell/ProductApp.kt` (a stub that task E11 replaces)
- Create: `desktop-app/icons/mike.ico`, `desktop-app/src/main/resources/icons/mike-32.png`, `mike-48.png`, `mike-256.png` (all generated by step 4 and committed), `desktop-app/app-resources/common/THIRD_PARTY_NOTICES.txt`, `third_party/licenses/apache-2.0.txt`, `third_party/licenses/skia-BSD-3-Clause.txt`, `third_party/licenses/jsch-BSD.txt` (texts fetched from the projects' own repositories; source URL and date in the first line of each)
- Test (under `desktop-app/src/test/kotlin/dev/androidagent/desktopapp/`): `AppVersionTest.kt`, `LaunchArgsTest.kt`, `IconFileTest.kt`, `NoticesTest.kt`, `ProductStringsTest.kt`, `tools/IconExport.kt` (a `main`, not a test)

**Interfaces:**
- Consumes: `:desktop` (`Language`, `Bidi`, the Heebo font resource), `:runtime-desktop` (`DpapiSecretBox`, `EngineProcesses.isWindows`), `:store-jvm` (`JvmSessionStore`); facts §6, §8, §12.
- Produces:

```kotlin
/** The version the build wrote into `/mike-app.properties`. */
data class AppVersion(val name: String, val code: Int, val packageVersion: String) {
    companion object {
        fun current(): AppVersion
        /** "<MAJOR>.<MINOR>.<code>" from the first two numbers of [name]; IllegalArgumentException when MAJOR or MINOR > 255, code > 65535, or [name] does not start with two dotted numbers. */
        fun packageVersionOf(name: String, code: Int): String
    }
}

/** `--background`, `--root <absolute folder>`, `--self-check <file>`; anything else is ignored. */
data class LaunchArgs(val background: Boolean = false, val root: File? = null, val selfCheck: File? = null) {
    companion object { fun parse(args: Array<String>): LaunchArgs }   // a relative --root or a missing value: IllegalArgumentException
}

/** Checks the packaged runtime has what Mike needs; writes "PASS <name>" or "FAIL <name>: <reason>" per line to [out]. Touches nothing outside [out]'s folder. */
object SelfCheck { fun run(out: File): Boolean }

/** The Mike mark: the paths of `app/src/main/res/drawable/ic_agent.xml`, viewport 160, translate (-20, -13). */
object MikeMark { const val VIEWPORT: Float = 160f; val PATHS: List<MarkPath> }
data class MarkPath(val data: String, val evenOdd: Boolean)

interface ProductStrings { /* the members below */ companion object { fun of(language: Language): ProductStrings } }

fun main(args: Array<String>)                     // --self-check → exit(if (SelfCheck.run(file)) 0 else 1); else ProductApp.run(LaunchArgs.parse(args))
object ProductApp { fun run(args: LaunchArgs) }   // stub: one Compose window "Mike <version>"; E11 replaces the body
```

`ProductStrings` members, English / Hebrew (exact; `n` and `reason` are parameters; `reason` is wrapped with `Bidi.ltr`):

| Member | English | Hebrew |
|---|---|---|
| `trayOpen` | Open Mike | פתיחת Mike |
| `trayNeedsYou` | Needs you | צריך אותך |
| `trayWorking(n)` | Working · n | עובד · n |
| `trayStopAll` | Stop all… | עצירת הכול… |
| `trayPause` | Pause notifications for 1 hour | השהיית ההתראות לשעה |
| `trayResume` | Turn notifications back on | חידוש ההתראות |
| `traySettings` | Settings | הגדרות |
| `trayQuit` | Quit Mike | יציאה מ-Mike |
| `crashTitle` | Mike stopped | Mike נעצר |
| `crashBody` | Mike stopped because of an error. Chats that were working were stopped; steps that already ran stay as they are. The details are in the log. | Mike נעצר בגלל שגיאה. צ'אטים שעבדו נעצרו; צעדים שכבר רצו נשארים כפי שהם. הפרטים ביומן. |
| `openLogFolder` | Open log folder | פתיחת תיקיית היומן |
| `close` | Close | סגירה |
| `cannotStartTitle` | Mike could not start | Mike לא הצליח להתחיל |
| `rootProblem(reason)` | Mike could not use its folder. reason | Mike לא הצליח להשתמש בתיקייה שלו. reason |
| `noAnswer` | Mike is already running, but it did not answer. Try again in a moment. | Mike כבר פועל, אבל לא ענה. כדאי לנסות שוב בעוד רגע. |

The build file, decided values (facts §6, §8):

- Plugins `kotlin("jvm")`, `kotlin("plugin.compose")`, `kotlin("plugin.serialization")`, `id("org.jetbrains.compose")`; JVM 17 as `:desktop`.
- `implementation`: `:desktop`, `:node`, `:runtime-desktop`, `:store-jvm`, `compose.desktop.currentOs`, `compose.material3`, kotlinx-coroutines-swing 1.9.0, kotlinx-serialization-json 1.7.3, `net.java.dev.jna:jna:5.19.1`, `jna-platform:5.19.1`. `testImplementation`: `:node-conformance`, `:node-testkit`, `compose.desktop.uiTestJUnit4`, JUnit 4.13.2, kotlinx-coroutines-test 1.9.0. The test opt-in and `tasks.test { systemProperty("java.awt.headless", "true"); maxHeapSize = "2g" }` as `:desktop`.
- A task writes `build/generated/app-version/mike-app.properties` (`versionName`, `versionCode`, `packageVersion`) from the root `version.properties`, added to the main resources; the build computes `packageVersion` by the rule of `AppVersion.packageVersionOf` and fails with that rule's message when it does not hold.
- `compose.desktop.application`: `mainClass = "dev.androidagent.desktopapp.MainKt"`; `javaHome` = property `mike.packagingJdk` when given, else the running JDK; `jvmArgs` `-Dfile.encoding=UTF-8`, `-Dstdout.encoding=UTF-8`, `-Djavax.accessibility.assistive_technologies=com.sun.java.accessibility.AccessBridge`, `-Djavax.accessibility.screen_magnifier_present=true`; `nativeDistributions { targetFormats(TargetFormat.Msi); packageName = "Mike"; packageVersion = <computed>; description = "Mike, an AI agent on your computer"; vendor = "Hey Mike"; copyright = "© 2025-2026 Yoni Raich. AGPL-3.0-only."; licenseFile = rootProject LICENSE; appResourcesRootDir = desktop-app/app-resources; modules(<step 8>); windows { iconFile = icons/mike.ico; upgradeUuid = "f23c675a-6a79-45e6-baa7-f56e6c6502b0"; perUserInstall = true; dirChooser = false; shortcut = true; menu = true } }`. No ProGuard: only the non-release tasks are used.
- `exportIcons` (`JavaExec`, test runtime classpath, main `dev.androidagent.desktopapp.tools.IconExportKt`): writes the `.ico` and the three PNGs into the source tree.
- `listShippedLibraries`: writes `build/shipped-libraries.txt`, one `group:name:version` per line of `runtimeClasspath`; `test` depends on it and gets its path as the system property `mike.shippedLibraries`.
- `releaseMsi`: after `packageMsi`, copies the MSI to `<rootProject>/artifacts/hey-mike-desktop-<versionName>.msi` and writes `….msi.sha256` (`<64 lower-case hex>  <file name>\n`). The update check reads exactly these names (facts §11).

The icon: the head of `MikeMark` in `#F2F2F2`, 70 % of the width, centred on a rounded square of `#141413` (corner radius 22 % of the size); sizes 16, 20, 24, 32, 40, 48, 64, 256, each a PNG entry of the `.ico`. Rendered with Compose's path parser and Skia (`ImageComposeScene` or `CanvasDrawScope` into an `ImageBitmap`), so the export is the same on every machine.

`SelfCheck` checks, each with a name: `version` (writes `AppVersion` and the property `jpackage.app-path`), `jna` (a `kernel32` call returns the process id), `dpapi` (Windows only; `DpapiSecretBox` round trip), `sqlite` (`JvmSessionStore` on `<out folder>\self-check-store`, one chat created, closed, folder deleted), `skia` (a 64 × 64 Compose scene with Heebo text renders more than two colours), `http` (`HttpClient.newHttpClient()` builds; no request), `tls` (`SSLContext.getDefault()` supports `TLSv1.3`), `accessibility` (Windows only; `com.sun.java.accessibility.AccessBridge` loads).

- [ ] **Step 1: The module.** Add the settings line, the build file without the `compose.desktop` block, `Main.kt` and the stub. Run `gradlew.bat :desktop-app:compileKotlin --no-daemon`; expected: BUILD SUCCESSFUL.
- [ ] **Step 2: Failing tests, then the version.** `AppVersionTest`: `the build's packageVersion follows the rule for the current version` (`current().packageVersion == packageVersionOf(current().name, current().code)` and `current().name` equals `versionName` of the root `version.properties`); `0.17.0-dev.codex171-1232 with 1232 gives 0.17.1232`; `256.0.0, 0.256.0, code 65536 and "dev" are refused`. Implement. PASS.
- [ ] **Step 3: Failing tests, then `LaunchArgs`.** `LaunchArgsTest`: `no arguments`; `--background`; `--root with an absolute Hebrew path with spaces`; `a relative --root is refused`; `--root with no value is refused`; `--self-check file`; `unknown arguments and a file path Windows passes are ignored`. Implement. PASS.
- [ ] **Step 4: The icon.** Write `MikeMark` (copy the two path strings and the translate from `ic_agent.xml`) and `IconExport`; run `gradlew.bat :desktop-app:exportIcons --no-daemon`; open `mike-256.png` and `mike-32.png` with your file reader and check the head is centred and clear. Failing then passing `IconFileTest`: `the ico holds 16, 20, 24, 32, 40, 48, 64 and 256, each a PNG with alpha`; `its corners are transparent and its centre is the ground colour`; `a second export gives the same bytes`.
- [ ] **Step 5: Strings.** `ProductStrings` with `En` and `He` objects, texts of the table above. `ProductStringsTest`: `no member is blank in either language` (functions called with 0, 1, 2, 11 and `"x"`); `Hebrew differs from English except Mike`; `no text holds a forbidden word` (cancelled, reverted, undone, בוטל, שוחזר, הוחזר); `a reason is isolated left to right`.
- [ ] **Step 6: Notices.** Run `gradlew.bat :desktop-app:listShippedLibraries --no-daemon`; read the list. Write `THIRD_PARTY_NOTICES.txt`: one block per component of facts §12 that the list holds (name, version, licence, copyright line, which licence text applies), the full Apache 2.0, BSD and OFL texts appended once each; add the new files under `third_party/licenses/`. Failing then passing `NoticesTest`: `every shipped library's group is named in the notices` (a map of group prefixes to notice blocks in the test; an unmapped group fails with its name); `Heebo, JetBrains Mono and the Java runtime are named`; `Codex and Claude Code are named as not bundled`.
- [ ] **Step 7: Self-check.** Implement `SelfCheck`. Run `gradlew.bat :desktop-app:test --no-daemon`; expected: PASS. Run it through Gradle once (`gradlew.bat :desktop-app:run --args="--self-check <checkout>\desktop-app\build\qa\self-check.txt" --no-daemon`); expected: every line PASS.
- [ ] **Step 8: Packaging.** Add the `compose.desktop` block. Run `gradlew.bat :desktop-app:suggestRuntimeModules -Pmike.packagingJdk=<jdk> --no-daemon`; put its list into `modules(…)`, plus `jdk.accessibility`, `java.net.http`, `java.sql` if missing. Run `gradlew.bat :desktop-app:createDistributable -Pmike.packagingJdk=<jdk> --no-daemon`, then `desktop-app\build\compose\binaries\main\app\Mike\Mike.exe --self-check <checkout>\desktop-app\build\qa\self-check-packaged.txt`; expected: exit code 0, every line PASS, and `jpackage.app-path` names `Mike.exe`. A failing line means a missing module: add it and repeat. Run `gradlew.bat :desktop-app:packageMsi -Pmike.packagingJdk=<jdk> --no-daemon` and `:desktop-app:releaseMsi`; expected: an MSI and its `.sha256` under `artifacts/`. If WiX does not come by itself, or jpackage refuses the version, stop and report the exact error. Do not install the MSI (QA P5 does).
- [ ] **Step 9: Manual check.** `gradlew.bat :desktop-app:runDistributable -Pmike.packagingJdk=<jdk> --no-daemon`: the stub window opens with the Mike icon in the title bar and the taskbar; close it. Say so in the report.
- [ ] **Step 10: Report and commit.** In the report: the JDK used, the module list, the distributable's and the MSI's size, how WiX was found, the folder the MSI says it installs into (from the MSI tables or its install dialog text, without installing), and the self-check output. Run `gradlew.bat :desktop-app:test :desktop:test --no-daemon`; expected: PASS. Commit — `build(desktop-app): the product module, its packaging, icon and notices`.

---

### Task E2: Logs with nothing secret, the diagnostics bundle, crash and shutdown

**Files:**
- Create (main, `…/desktopapp/shell/`): `Redactor.kt`, `MikeLog.kt`, `DiagnosticsBundle.kt`, `Lifecycle.kt`, `CrashDialog.kt`
- Test (`…/desktopapp/shell/`): `RedactorTest.kt`, `MikeLogTest.kt`, `DiagnosticsBundleTest.kt`, `LifecycleTest.kt`

**Interfaces:**
- Consumes: `ProductStrings` (E1); facts §9, §10.
- Produces:

```kotlin
object Redactor {
    /** [text] with every pattern of facts §10 replaced; never throws; idempotent. */
    fun redact(text: String): String
    /** [text] with [userHome] (any letter case, either slash) replaced by "~", then redacted. */
    fun redactForSharing(text: String, userHome: String): String
}

object MikeLog {
    /** Sends java.util.logging to <logs>/mike-%g.log (2_000_000 bytes x 5, UTF-8, appending) through [Redactor]; System.out and System.err become loggers "stdout"/"stderr". Idempotent; a second call with another folder moves the log there. */
    fun install(logs: File, level: Level = Level.INFO)
    fun logger(name: String): Logger
    fun flush()
    /** For tests: undo install, restore System.out and System.err. */
    fun uninstall()
}

class DiagnosticsBundle(
    private val logs: File, private val out: File, private val userHome: String,
    private val about: () -> List<String>, private val clock: () -> Long, private val zone: ZoneId,
) {
    /** <out>/mike-diagnostics-<yyyyMMdd-HHmmss>.zip holding logs/<each mike-*.log> through redactForSharing, and about.txt. Nothing else. */
    fun write(): File
}

class Lifecycle(
    private val capMillis: Long = 5_000,
    private val exit: (Int) -> Unit = { kotlin.system.exitProcess(it) },
    private val halt: (Int) -> Unit = { Runtime.getRuntime().halt(it) },
    private val crashNotice: (Throwable) -> Unit = {},
    private val isUiThread: (Thread) -> Boolean = { it.name.startsWith("AWT-EventQueue") || it.name == "main" },
) {
    val stopping: Boolean
    /** Steps run in the reverse order they were added. */
    fun onStop(name: String, step: () -> Unit)
    /** Runs the steps once (a second caller waits for the first run), then exit(code); halt(code) when the steps take more than capMillis together. */
    fun stop(exitCode: Int)
    /** Log the error with its stack, run the steps, crashNotice(error), exit(1). A second fatal while one runs is only logged. */
    fun fatal(error: Throwable)
    /** Default uncaught handler: fatal on a UI thread, a SEVERE log line elsewhere. A shutdown hook that runs the steps within capMillis and never calls exit. */
    fun install()
}

object CrashDialog { fun show(strings: ProductStrings, logs: File, openFolder: (File) -> Unit) }   // JOptionPane: crashTitle, crashBody, buttons openLogFolder and close
```

Rules: the formatter writes `<ISO instant> <LEVEL> <logger>: <message>` and, for a throwable, its class, its message and its stack, all through `Redactor.redact`. A `%` in the log folder's path is escaped for `FileHandler`. Each step of `Lifecycle` runs in `try`/`catch`; a step that throws is logged and the next runs. The steps run on one dedicated thread; `stop` waits for it at most `capMillis`. A log record is never lost because the redactor threw: the record is written as `<unredactable record>`.

- [ ] **Step 1: Failing tests.**
  - `RedactorTest`: one test per row of facts §10 with the example and two near misses that must stay (`a sentence with the word token in it`, a sha256 of 64 hex characters); `ExternalChatgptTokens(accessToken=eyJ…, accountId=acc_1)` keeps `accountId` and loses the token; `a JSON body with "code":"ABCD-1234"`; `Hebrew text around a token keeps its letters`; `redact of redacted text is the same`; `the profile path in either slash and any case becomes ~`; `a 1 MB line with no secret returns in under a second` (no catastrophic backtracking; measure with `System.nanoTime`, this one test only).
  - `MikeLogTest` (a temporary folder named `יומן עם רווח`): `a record reaches mike-0.log in UTF-8 with Hebrew intact`; `a token logged through a logger is not in the file`; `an exception's message is redacted and its stack is there`; `System.err.println of a key is redacted in the file`; `2 MB is rolled to mike-1.log and at most five files exist`; `install twice keeps one handler`.
  - `DiagnosticsBundleTest`: `the zip holds logs/mike-0.log, logs/mike-1.log and about.txt, nothing else`; `no entry holds a token or the profile path`; `the file name carries the local time`; `a missing logs folder gives a zip with about.txt only`.
  - `LifecycleTest` (recording `exit`, `halt`, `crashNotice`; a latch per step): `steps run in reverse order, once, then exit(0)`; `a step that throws does not stop the others`; `a stop from two threads runs the steps once`; `steps that hang past the cap end with halt(0), not exit`; `fatal logs, runs the steps, shows the notice and exits 1`; `a second fatal during the first only logs`; `an exception on a non-UI thread is logged and nothing stops` (call the installed handler with a made-up thread).
- [ ] **Step 2: Run `gradlew.bat :desktop-app:test --tests "*shell*" --no-daemon`; expected: FAIL. Implement. Run `gradlew.bat :desktop-app:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(desktop-app): a redacted log, a diagnostics bundle, and one shutdown for every way out`.

---

### Task E3: One instance, and the window's place

**Files:**
- Create (main): `…/desktopapp/shell/SingleInstance.kt`, `…/desktopapp/shell/WindowPlace.kt`
- Test: `…/desktopapp/shell/SingleInstanceTest.kt`, `WindowPlaceTest.kt`, `HoldInstance.kt` (a `main` for the child JVM)

**Interfaces:**
- Consumes: nothing of this repository but `MikeLog.logger` (E2; if E2 is not merged yet, use `java.util.logging.Logger.getLogger` directly — the same thing).
- Produces:

```kotlin
class SingleInstance(
    private val folder: File,                                   // AppFolders.desktop
    private val allowForeground: (pid: Long) -> Unit = {},      // E11 passes user32!AllowSetForegroundWindow
) : AutoCloseable {
    /** Takes <folder>\instance.lock; true when this process is the first. Then listens on 127.0.0.1 and calls [onShow] (on its own thread) for each valid "show" request. */
    fun claim(onShow: () -> Unit): Boolean
    /** For a second process: asks the first to show its window. True when it answered "ok" within [timeoutMillis]. */
    fun askToShow(timeoutMillis: Long = 5_000): Boolean
    override fun close()                                       // stops listening, deletes instance.json, frees the lock; twice is harmless
}

data class Placement(val x: Int, val y: Int, val width: Int, val height: Int, val maximized: Boolean)
data class ScreenArea(val x: Int, val y: Int, val width: Int, val height: Int)   // a screen's usable bounds, logical pixels
object WindowPlace {
    const val DEFAULT_WIDTH = 1280; const val DEFAULT_HEIGHT = 800; const val MIN_WIDTH = 560; const val MIN_HEIGHT = 520
    /** Ruling 16, as an algorithm below. */
    fun restore(saved: Placement?, screens: List<ScreenArea>, primary: ScreenArea): Placement
}
class WindowPlaceStore(private val file: File) { fun load(): Placement?; fun save(placement: Placement) }   // JSON; a broken file reads null; save through a temporary file and a move
```

`SingleInstance.claim`, in order: create `folder`; open `instance.lock` and `tryLock()` (an `OverlappingFileLockException` counts as held); held → `false`. Else bind a `ServerSocket` to `127.0.0.1:0`, make a token of 32 random bytes in lower-case hex, write `instance.json` = `{"pid":<pid>,"port":<port>,"token":"<hex>"}` through a temporary file and a move, start a daemon thread that accepts connections: read one line of at most 200 bytes within 2 s; exactly `show <token>` → write `ok\n`, call `onShow`; anything else → close. `askToShow`: until the deadline, every 100 ms: read and parse `instance.json`, `allowForeground(pid)`, connect with a 1 s timeout, send `show <token>\n`, read `ok`.

`WindowPlace.restore`: with no `saved`: width and height are the defaults capped by the primary screen's, centred on it, not maximised. With `saved`: width and height are clamped to at least the minimum and at most the largest screen's; if the strip `x .. x+width, y .. y+32` overlaps some screen by at least 64 × 32, the saved position stays; otherwise the window is centred on the primary screen. `maximized` is kept.

- [ ] **Step 1: Failing tests.**
  - `SingleInstanceTest` (folder `מופע עם רווח` in a temporary folder; the child is `java -cp <test classpath> dev.androidagent.desktopapp.shell.HoldInstanceKt <folder>`, which claims, prints `held`, prints `shown` on each show, and waits): `a second process sees the first and asks it to show` (claim false here, askToShow true, the child printed `shown`); `the right to come to the front is given to the first process's pid`; `a wrong token is ignored and the next right one still works`; `a first process killed hard leaves the lock free` (`destroyForcibly`; `claim` true within 2 s); `a stale instance.json with a dead port gives false within the timeout`; `close removes instance.json and frees the lock`; `two objects in one JVM: the second claim is false`.
  - `WindowPlaceTest`: `nothing saved: 1280 x 800 centred on the primary screen`; `nothing saved on a 1024 x 700 screen: capped to it`; `a saved place on the second screen stays`; `a saved place on a screen that is gone is centred on the primary screen with its size`; `a window whose title strip is above every screen is moved`; `a size below the minimum is raised to it`; `maximised is kept`; `negative coordinates of a screen left of the primary work`. `WindowPlaceStoreTest` (in the same file): `save then load`; `a broken file reads null`; `no temporary file is left`.
- [ ] **Step 2: Run; expected: FAIL. Implement. Run `gradlew.bat :desktop-app:test --no-daemon` three times in a row; expected: PASS each time.**
- [ ] **Step 3: Commit** — `feat(desktop-app): one instance per folder, and where the window goes`.

---

### Task E4: Windows seams: registry, look, title bar, start with Windows, PowerShell, Claude terminal sign-in

**Files:**
- Create (main, `…/desktopapp/windows/`): `WinApi.kt` (the private JNA declarations and their small wrappers), `UserRegistry.kt`, `WindowsSystemLook.kt`, `TitleBar.kt`, `StartWithWindows.kt`, `PowerShell.kt`, `ClaudeTerminalSignIn.kt`
- Test (`…/desktopapp/windows/`): `MemoryRegistry.kt`, `UserRegistryTest.kt`, `WindowsSystemLookTest.kt`, `TitleBarTest.kt`, `StartWithWindowsTest.kt`, `PowerShellTest.kt`, `ClaudeTerminalSignInTest.kt`

**Interfaces:**
- Consumes: `SystemLook`, `Language` of `:desktop`; `ClaudeLocator`, `DesktopEnvironment.claude`, `EngineProcesses.isWindows` of `:runtime-desktop`; facts §4, §5, §7.
- Produces:

```kotlin
object WinApi {
    fun clientAreaAnimation(): Boolean            // SPI_GETCLIENTAREAANIMATION; true off Windows
    fun userDefaultUiLanguage(): Int              // GetUserDefaultUILanguage; 0x0409 off Windows
    fun allowSetForegroundWindow(pid: Long): Boolean
    fun systemDirectory(): File                   // GetSystemDirectoryW
    fun setWindowAttribute(window: java.awt.Window, attribute: Int, value: Int): Boolean   // DwmSetWindowAttribute; false on failure or off Windows
}

/** HKEY_CURRENT_USER only. */
interface UserRegistry {
    fun readInt(key: String, name: String): Int?
    fun readString(key: String, name: String): String?
    fun writeString(key: String, name: String, value: String)
    fun delete(key: String, name: String)          // nothing when it is missing
}
class WindowsUserRegistry : UserRegistry             // jna-platform Advapi32Util

class WindowsSystemLook(
    private val registry: UserRegistry,
    scope: CoroutineScope,
    private val animationsOn: () -> Boolean = WinApi::clientAreaAnimation,
    private val uiLanguageId: () -> Int = WinApi::userDefaultUiLanguage,
    private val pollMillis: Long = 2_000,
) : SystemLook {
    /** The taskbar is light (SystemUsesLightTheme = 1): the tray icon is drawn dark. */
    val lightTaskbar: StateFlow<Boolean>
    fun close()
}

object TitleBar {
    /** 0xRRGGBB to COLORREF 0x00BBGGRR. */
    fun colorRef(rgb: Int): Int
    /** Dark mode (attribute 20) and, on Windows 11, caption (35) and text (36) colours from DESIGN §10.1. False when Windows refused; never throws. */
    fun apply(window: java.awt.Window, dark: Boolean): Boolean
}

class StartWithWindows(private val registry: UserRegistry, private val launcher: () -> File?) {
    fun isOn(): Boolean                // the value exists and names this launcher (letter case ignored)
    /** False when there is no launcher (not installed) or the write failed. Never touches another value. */
    fun set(on: Boolean): Boolean
    companion object {
        const val KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
        const val VALUE = "HeyMike"
        fun command(exe: File): String   // "\"<absolute exe>\" --background"
    }
}

object PowerShell {
    val executable: File                                   // <system directory>\WindowsPowerShell\v1.0\powershell.exe
    fun quote(text: String): String                        // '…' with each ' doubled
    fun encode(script: String): String                     // Base64 of UTF-16LE
    fun command(script: String): List<String>             // [executable, -NoProfile, -NonInteractive, -WindowStyle, Hidden, -EncodedCommand, encode(script)]
    /** Starts it detached from Mike's streams (stdin closed, output discarded), with exactly [environment]; not through EngineProcesses, so what it starts is not in an engine's job. */
    fun start(script: String, environment: Map<String, String>): Process
}

class ClaudeTerminalSignIn(
    private val locator: ClaudeLocator,
    private val inherited: () -> Map<String, String> = System::getenv,
    private val launch: (script: String, environment: Map<String, String>) -> Unit = { s, e -> PowerShell.start(s, e) },
) {
    /** Opens a console window running the user's claude.exe "auth login" in their profile folder. False when Claude Code is not found or the launch failed. */
    fun open(): Boolean
    internal fun script(exe: File, folder: File): String   // Start-Process -FilePath <q exe> -ArgumentList 'auth','login' -WorkingDirectory <q folder>
}
```

Rules: `WindowsSystemLook` reads facts §7's values at construction and then every `pollMillis` on `scope`: `dark` = `AppsUseLightTheme` is 0; `textScale` = `TextScaleFactor` / 100, clamped to 1.0 .. 2.25, 1.0 when missing; `reducedMotion` = `!animationsOn()`; `language` = Hebrew when `uiLanguageId() and 0x3FF == 0x0D`, else English (read once). A read that throws keeps the last value. `ClaudeTerminalSignIn` takes `locator.locate()?.executable` (a real `.exe`, plan 2B-2 ruling 7), the folder `USERPROFILE` of `inherited()` (else `user.home`), the environment `DesktopEnvironment.claude(inherited(), emptyMap())`, and never names a `.cmd`, `.ps1` or `node`.

- [ ] **Step 1: Failing tests.**
  - `UserRegistryTest` (Windows only; key `Software\HeyMike-test-<uuid>`, deleted with all values in `finally`): `a string written reads back, Hebrew included`; `an int value reads back` (written with `Advapi32Util.registrySetIntValue` in the test); `delete removes it and a second delete is harmless`; `a missing key reads null`.
  - `WindowsSystemLookTest` (`MemoryRegistry`, `runTest`): `AppsUseLightTheme 0 is dark, 1 is light, missing is light`; `SystemUsesLightTheme 1 is a light taskbar, missing is dark`; `TextScaleFactor 150 is 1.5, 300 is 2.25, missing is 1`; `animations off is reduced motion`; `0x040D is Hebrew, 0x0409 and 0x0419 are English`; `a theme change in the registry reaches dark within one poll`; `a read that throws keeps the last value`.
  - `TitleBarTest`: `colorRef of 0x0F0F0E is 0x000E0F0F and of 0xEBE9E3 is 0x00E3E9EB`.
  - `StartWithWindowsTest` (`MemoryRegistry`): `on writes exactly the quoted launcher and --background`; `isOn is true for our value and false for a value naming another exe`; `off removes our value and no other`; `no launcher: set gives false and writes nothing`; `a launcher path with Hebrew and spaces is quoted once`.
  - `PowerShellTest`: `encode decodes back to the script with Hebrew`; `quote doubles single quotes`; `the command has the flags in order and no script text in clear`; `the executable is under the system directory` (Windows only); `a real script writes a file with a Hebrew name` (Windows only: the script `Set-Content -LiteralPath <q path> -Value 'שלום'` into a temporary folder; the file holds `שלום`; deadline 10 s).
  - `ClaudeTerminalSignInTest` (a `ClaudeLocator` over a temporary folder holding an empty `claude.exe`, `windows = true`, a fake version; a recording `launch`): `the script starts the real claude.exe with auth and login in the profile folder`; `the environment has no ANTHROPIC_API_KEY and has NO_COLOR, from DesktopEnvironment.claude`; `a path with a quote and Hebrew letters is quoted right` (decode and compare); `nothing found: false and no launch`; `a folder holding only claude.cmd: false`; `a launch that throws gives false`.
- [ ] **Step 2: Run; expected: FAIL. Implement. Run `gradlew.bat :desktop-app:test --no-daemon`; expected: PASS, no Windows-only test skipped on this machine.**
- [ ] **Step 3: Manual check.** From a scratch `main` in the test sources (not committed), call `ClaudeTerminalSignIn().open()` once: a console window opens running `claude auth login`. **Close it without signing in** (roadmap ruling 10). Say so in the report; if Claude Code is not installed here, say that instead.
- [ ] **Step 4: Commit** — `feat(desktop-app): the Windows look, title bar, start with Windows, and a terminal for Claude's sign-in`.

---

### Task E5: The tray icon, the AWT tray, and the Windows notifier

**Files:**
- Create (main, `…/desktopapp/tray/`): `TrayIcons.kt`, `TrayPort.kt` (the interface, `TrayEntry`, and `AwtTray`), `TrayClicks.kt`, `TrayNotifier.kt`
- Test (`…/desktopapp/tray/`): `TrayIconsTest.kt`, `TrayClicksTest.kt`, `TrayNotifierTest.kt`, `FakeTrayPort.kt`

**Interfaces:**
- Consumes: `MikeMark` (E1); `Notifier`, `Notification` of `:desktop`.
- Produces:

```kotlin
sealed interface TrayBadge { data object None : TrayBadge; data object Working : TrayBadge; data class NeedsYou(val count: Int) : TrayBadge }
object TrayIcons {
    /** The mark in white (dark taskbar) or #141414 (light taskbar) on transparent; the badge as a dot at the bottom end corner: blue #69A7FF / #1F64D6 for Working, amber #F6B86A / #995700 with the count (9+ above 9) for NeedsYou. */
    fun render(sizePx: Int, lightTaskbar: Boolean, badge: TrayBadge): java.awt.image.BufferedImage
}

data class TrayEntry(val text: String, val enabled: Boolean = true, val separatorBefore: Boolean = false, val action: () -> Unit = {})
interface TrayPort {
    val supported: Boolean
    /** The first call adds the icon; later calls replace image, tooltip and menu. */
    fun show(image: java.awt.image.BufferedImage, tooltip: String, entries: List<TrayEntry>)
    fun message(title: String, body: String)
    fun remove()
    var onClick: () -> Unit             // one left click, after TrayClicks
    var onMessageClick: () -> Unit      // AWT's action event (a balloon click, or a double click on the icon)
    /** The icon size Windows wants now, in device pixels. */
    fun iconSizePx(): Int
}
class AwtTray(private val clicks: TrayClicks = TrayClicks()) : TrayPort    // SystemTray and TrayIcon; every AWT call on the event thread; a native PopupMenu

class TrayClicks(private val delayMillis: Long = 250, private val schedule: (Long, () -> Unit) -> AutoCloseable = …) {
    /** A first click schedules [single] after delayMillis; a second click inside the delay cancels it. */
    fun click(single: () -> Unit)
}

class TrayNotifier(private val port: TrayPort, private val clock: () -> Long, private val open: (chatId: String?) -> Unit) : Notifier {
    /** Nothing is shown until then (the tray's "Pause notifications for 1 hour"). */
    var pausedUntil: Long?
    override fun show(note: Notification)      // nothing when paused or !port.supported; else port.message and remember (chatId, time)
    override fun clear(chatId: String)         // forget the click target when it is that chat; Windows cannot take a balloon back
    /** Wired to port.onMessageClick: open(the last chat shown less than 10 minutes ago, else null). */
    fun messageClicked()
}
```

`AwtTray` uses `TrayIcon.setImageAutoSize(true)` with the image rendered at `iconSizePx()`: `SystemTray.getTrayIconSize()` times the default screen's scale. Left button `mouseClicked` goes to `clicks.click { onClick() }`; right button opens the menu (AWT does it for a `PopupMenu`). `message` uses `TrayIcon.MessageType.NONE`.

- [ ] **Step 1: Failing tests.**
  - `TrayIconsTest`: `each of 16, 20, 24, 32 and 48 gives that size`; `corners are transparent`; `a dark-taskbar icon has white pixels and no dark ones; a light-taskbar icon the reverse`; `Working has blue pixels in the bottom end quarter and None has none`; `NeedsYou has amber pixels there`; `NeedsYou(12) and NeedsYou(9) differ, NeedsYou(12) and NeedsYou(30) are equal` (both draw `9+`); `two renders are equal`.
  - `TrayClicksTest` (a manual scheduler): `one click runs single after the delay`; `two clicks inside the delay run nothing`; `two clicks further apart run it twice`.
  - `TrayNotifierTest` (`FakeTrayPort`): `show passes title and body to the port`; `while paused nothing is shown, after the pause it is`; `an unsupported tray shows nothing and never throws`; `a click opens the chat of the last notification`; `a click 11 minutes later opens no chat`; `clear of that chat makes a click open no chat; clear of another chat changes nothing`; `a notification about the app (chatId null) opens no chat`.
- [ ] **Step 2: Run; expected: FAIL. Implement. Run `gradlew.bat :desktop-app:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Manual check** (a scratch `main` in test sources, not committed, run with headless off): `AwtTray` shows the icon in the tray with a two-entry menu; a left click prints once; `message` shows a Windows notification; clicking it prints. Remove the icon. Report what the notification showed as its sender and whether the click arrived (facts §6, last line).
- [ ] **Step 4: Commit** — `feat(desktop-app): the tray icon, the tray, and notifications as tray messages`.

---

### Task E6: The desktop `NodePlatform`, part 1

**Files:**
- Create (main, `…/desktopapp/node/`): `NodeIdentity.kt`, `DesktopClaudeComputer.kt`, `DesktopHosts.kt`, `DesktopEngines.kt`, `DesktopNodeFactory.kt`, `NoToolServers.kt`
- Test (`…/desktopapp/node/`): `NodeIdentityTest.kt`, `DesktopClaudeComputerTest.kt`, `DesktopHostsTest.kt`, `DesktopEnginesTest.kt`, `DesktopNodeFactoryTest.kt`, `FakeHosts.kt`, `FakeSecretBox.kt`

**Interfaces:**
- Consumes: facts §1, §2, §3, §5; `AppVersion` (E1). Read `CodexEngine`'s constructor, `EngineProfile`, `ClaudeCodeEngine`'s whole parameter list and `PhoneAccountTokens` before writing a line.
- Produces:

```kotlin
object NodeIdentity { fun of(nodeFolder: File): String }      // <nodeFolder>\node-id: a UUID; made when missing or not a UUID

class DesktopClaudeComputer(
    private val instructionsNow: () -> String,
    private val status: () -> RuntimeStatus,
    private val start: suspend (chatId: String, cwd: String, files: Map<String, String>, env: Map<String, String>, args: (Map<String, String>) -> List<String>) -> Process,
) : ClaudeComputer
// instructions = instructionsNow() on each read; permissionMode = "acceptEdits"; askUser = true;
// permissionMode(full) = if (full) "bypassPermissions" else "acceptEdits"; askUser(full) = !full;
// notReady = status().message, or "Claude Code is not ready on this computer." when blank; startChat = start(…)

class DesktopHosts(
    val paths: DesktopPaths,
    val codexAccount: RuntimeHost,
    val codexChat: RuntimeHost,
    val claude: ClaudeProcessHost,
    val claudeStartChat: suspend (String, String, Map<String, String>, Map<String, String>, (Map<String, String>) -> List<String>) -> Process,
    val claudeForget: (chatId: String) -> Unit,
) {
    /** codexAccount.stop(), codexChat.stop(), claude.stopAll(), each guarded; never throws. */
    suspend fun stopAll()
    companion object {
        /** One CodexPackageInstaller(paths.codexRuntime) shared by DesktopCodexHost(codexHome = paths.codexHome) and DesktopCodexHost(codexHome = null); DesktopClaudeHost(paths, ClaudeLocator(inherited), inherited). */
        fun forWindows(paths: DesktopPaths, inherited: () -> Map<String, String> = System::getenv): DesktopHosts
    }
}

/** What plan 2C's task 13 provides; task E8 passes the real ones. */
class NodeParts(
    val codexPair: (account: AgentEngine, chat: AgentEngine,
                    signIn: suspend (Boolean, String?) -> ExternalChatgptTokens,
                    supply: suspend (ExternalChatgptTokens, suspend (String?) -> ExternalChatgptTokens) -> Unit) -> AgentEngine,
    val codexInstructions: (nodeName: String) -> String,
    val claudeInstructions: (nodeName: String) -> String,
)

object DesktopEngines {
    /** The account engine (on codexAccount, EngineProfile(developerInstructions = "")) and the chat engine (on codexChat, plan 2C's chat profile with codexInstructions(nodeName) and memory::promptBlock), joined by parts.codexPair with PhoneAccountTokens(account, <codexHome>\auth.json)::current and chat::ensureExternalAuth. */
    fun codex(hosts: DesktopHosts, parts: NodeParts, memory: UserMemoryStore, nodeName: String,
              newEngine: (RuntimeHost, EngineProfile) -> CodexEngine = { h, p -> CodexEngine(h, p) }): AgentEngine
    /** ClaudeCodeEngine(hosts.claude, NoToolServers, maxLiveChats = 4, computer = DesktopClaudeComputer(…), userMemory = memory::promptBlock). */
    fun claude(hosts: DesktopHosts, parts: NodeParts, memory: UserMemoryStore, nodeName: () -> String,
               newEngine: (ClaudeProcessHost, ClaudeComputer, () -> String?) -> AgentEngine = …): AgentEngine
}

class DesktopNodeFactory(
    private val codex: (DesktopHosts, UserMemoryStore, nodeName: String) -> AgentEngine,
    private val claude: (DesktopHosts, UserMemoryStore, nodeName: () -> String) -> AgentEngine,
) {
    fun build(hosts: DesktopHosts, version: AppVersion, secrets: SecretBox, updater: NodeUpdater,
              computerName: String, nodeName: () -> String, clock: () -> Long = System::currentTimeMillis): DesktopPlatform
}
class DesktopPlatform(val platform: NodePlatform, val store: JvmSessionStore, val hosts: DesktopHosts) : AutoCloseable {
    override fun close()       // closes the store only; E8's DesktopNode closes the node and the hosts first
}
object NoToolServers : McpToolServerFactory  // throws IllegalStateException("The desktop's Claude Code takes Mike's tools over stdio.")
```

`build`: `NodePlatform(info = NodeInfo(NodeIdentity.of(paths.node), NodeKind.DESKTOP, version.name, CONTRACT_VERSION, setOf(NodeCapability.PROJECT_FOLDERS)), dataRoot = paths.node, sessions = store, meta = store, engines = mapOf(CODEX to NodeEngine(codex(…), hosts.codexChat.status, prepare = { hosts.codexChat.prepare() }), CLAUDE to NodeEngine(claude(…), hosts.claude.status, prepare = { hosts.claude.prepare() }, forgetChat = { withContext(Dispatchers.IO) { hosts.claudeForget(it) } })), secrets, memory = UserMemoryStore(File(paths.node, "memory")), codexAccounts = CodexAccountVault(paths.codexHome, paths.codexAccounts), updater, defaults = NodeSettings(nodeName = <ruling 8>), clock)`; `store = JvmSessionStore(paths.node)`. The Codex engine is built with the node name at build time (`computerName` rule), as ruling 8 says.

- [ ] **Step 1: Failing tests.** (`FakeHosts`: `RuntimeHost` and `ClaudeProcessHost` fakes with a `MutableStateFlow` status and counters for `prepare`, `stop`, `stopAll`; no process. Roots are temporary folders named `שורש mike`.)
  - `NodeIdentityTest`: `a new id is a UUID and is saved`; `the second call gives the same id`; `a file that is not a UUID is replaced`.
  - `DesktopClaudeComputerTest`: `ASK is acceptEdits and asks, FULL is bypassPermissions and does not`; `instructions are read on each access`; `notReady is the host's message, or the fallback when blank`; `startChat passes every argument through`.
  - `DesktopHostsTest`: `the account host gets Mike's codex-home and the chat host none` (through an `internal` overload of `forWindows` that takes the three host constructors and records their arguments); `both Codex hosts share one installer on paths.codexRuntime`; `stopAll stops both Codex hosts and every Claude process, and a host that throws does not stop the others`.
  - `DesktopEnginesTest` (recording `newEngine`; real `CodexEngine` over fake hosts, which starts nothing until used): `the account engine runs on the account host with empty instructions`; `the chat engine runs on the chat host with workspace-write, on-request, permissionPerChat and the codex instructions`; `the chat profile's dynamic instructions are the memory block`; `codexPair gets the account and the chat engine`; `the Claude engine gets the host, a DesktopClaudeComputer with the claude instructions of the current name, and the memory block`.
  - `DesktopNodeFactoryTest`: `info is DESKTOP with the app version, the contract version, PROJECT_FOLDERS and a stable id`; `dataRoot is paths.node and the store is opened there`; `the engines are exactly CODEX and CLAUDE, with the hosts' status flows`; `prepare of CODEX prepares the chat host once and the account host not at all`; `forgetChat of CLAUDE forgets on the host`; `the vault is on codex-home and codex-accounts`; `the default node name is the computer name cut to 40, This computer when blank`; `the platform's updater is the one given`; `close closes the store, and a second build on the same root then succeeds`.
- [ ] **Step 2: Run; expected: FAIL. Implement. Run `gradlew.bat :desktop-app:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(desktop-app): the desktop platform for the node: hosts, engines, identity`.

---

### Task E7: The update check, download and install

**Files:**
- Create (main, `…/desktopapp/update/`): `GitHubReleases.kt`, `DesktopUpdater.kt`, `UpdateSchedule.kt`, `MsiInstall.kt`
- Test (`…/desktopapp/update/`): `GitHubReleasesTest.kt`, `DesktopUpdaterTest.kt`, `UpdateScheduleTest.kt`, `MsiInstallTest.kt`, `ReleaseServer.kt` (a local `HttpServer` fixture)

**Interfaces:**
- Consumes: `NodeUpdater`, `AppUpdate`, `UpdatePhase` (facts §1); `AppVersion` (E1); `PowerShell` (E4); facts §11.
- Produces:

```kotlin
data class ReleaseInfo(val version: String, val notesUrl: String?, val msiName: String, val msiUrl: String, val msiSize: Long, val checksumUrl: String)
object GitHubReleases {
    const val LATEST = "https://api.github.com/repos/Yoni-Raich/hey-mike/releases/latest"
    /** Null when the JSON has no tag, or no hey-mike-desktop-<version>.msi with its .sha256 for the tag's version. */
    fun parse(json: String): ReleaseInfo?
    fun isNewer(candidate: String, current: String): Boolean
    fun isTrusted(uri: java.net.URI): Boolean      // https, and a GitHub host of facts §11
}

class DesktopUpdater internal constructor(
    private val current: AppVersion, private val folder: File, private val scope: CoroutineScope,
    private val install: (msi: File) -> Unit, private val latestUrl: String, private val trusted: (java.net.URI) -> Boolean,
    private val http: java.net.http.HttpClient,
) : NodeUpdater {
    constructor(current: AppVersion, folder: File /* <root>\updates */, scope: CoroutineScope, install: (File) -> Unit)
}

class UpdateSchedule(private val updater: NodeUpdater, private val scope: CoroutineScope,
                     private val firstDelayMillis: Long = 30_000, private val everyMillis: Long = 86_400_000) {
    fun start(); fun stop()
}

object MsiInstall {
    /** Waits for process [pid] to end, runs msiexec /i <msi> /passive /norestart and waits for it, then starts [relaunch] when not null. */
    fun script(msi: File, pid: Long, relaunch: File?): String
}
```

State machine of `DesktopUpdater` (`state` starts `AppUpdate()`):

| From | Call | To |
|---|---|---|
| any but `DOWNLOADING` | `check()` | `CHECKING`, then `AVAILABLE(version, notesUrl)` when `isNewer`, `IDLE` when not, `FAILED("Could not check for updates.")` on any error. Older `hey-mike-desktop-*.msi` files in `folder` are deleted. |
| `AVAILABLE` | `download()` | `DOWNLOADING(progress 0..1)` → the file `<folder>\<msiName>` checked against the `.sha256` → `READY(version)`. A mismatch: file deleted, `FAILED("The update did not match its checksum.")`. Other errors: `FAILED("Could not download the update.")`, no `.part` left. |
| `READY` | `install()` | `install(file)`; the state stays `READY`. |
| other | `download()`, `install()` | nothing. |

Every request: GET, redirects followed by hand (at most 5), each target checked with `trusted`; the API request has facts §11's headers and timeouts. The `.sha256` file is read whole (at most 1 KB).

- [ ] **Step 1: Failing tests.**
  - `GitHubReleasesTest`: `the msi and its checksum of the tag's version are found and the apk is ignored`; `a release without the .sha256 is null`; `an msi of another version than the tag is null`; `a tag without v works`; `isNewer`: `0.18.0` over `0.17.0-dev.codex171-1232` yes, `0.17.0` over `0.17.0-dev…` no, `0.17.1` over `0.17.0` yes, `1.0.0` over `0.99.0` yes, `garbage` no; `isTrusted`: `https://github.com/x` yes, `https://objects.githubusercontent.com/x` yes, `http://github.com/x` no, `https://evilgithub.com` no, `https://github.com.evil.io` no.
  - `DesktopUpdaterTest` (`ReleaseServer` on `127.0.0.1:0`; the internal constructor with `trusted` allowing it; `runTest`): `a newer release is AVAILABLE with its version and notes`; `the same version is IDLE`; `a server that is down is FAILED with the short sentence and no stack`; `download reports progress and ends READY with the file and no .part`; `a checksum that does not match is FAILED and nothing is left`; `a redirect to a host that is not trusted is refused`; `install from READY calls install with the file once`; `download and install in other phases do nothing`; `check during a download is ignored`; `an older msi in the folder is deleted at check`.
  - `UpdateScheduleTest` (virtual time): `the first check is at 30 s, then every 24 h`; `stop cancels the next one`.
  - `MsiInstallTest`: `the script waits for the pid, runs msiexec with the quoted msi, /passive and /norestart, waits, then starts the relaunch`; `no relaunch line when null`; `a path with Hebrew, spaces and a quote survives quote()`.
- [ ] **Step 2: Run; expected: FAIL. Implement. Run `gradlew.bat :desktop-app:test --no-daemon`; expected: PASS. Then run the gate of "How the work is split" (phase 1 ends here); expected: PASS.**
- [ ] **Step 3: Commit** — `feat(desktop-app): check, download and install an update from GitHub releases`.

---

## Phase 2: needs the finished node or the finished UI

### Task E8: The desktop node, part 2: `CodexPair`, instructions, the sweep, the node started

**After:** E6, and plan 2C task 16 merged into `feat/mike-desktop-2e`.

**Files:**
- Create (main, `…/desktopapp/node/`): `DesktopNode.kt`, `ChatFolderSweep.kt`
- Test (`…/desktopapp/node/`): `DesktopNodeTest.kt`, `DesktopEnginesPairTest.kt`, `ChatFolderSweepTest.kt`

**Interfaces:**
- Consumes: `LocalMikeNode`, `CodexPair`, `NodeInstructions` (plan 2C, facts §2: read the merged code first); E6's factory; `FakeAgentEngine` (`:node-conformance`).
- Produces:

```kotlin
class DesktopNode private constructor(val node: LocalMikeNode, val desktop: DesktopPlatform) : AutoCloseable {
    companion object {
        val PARTS: NodeParts            // ::CodexPair, NodeInstructions::codex, NodeInstructions::claude
        /** Builds the platform, sweeps chat folders with no chat, starts the node. Throws what the parts throw (a locked store, DPAPI). */
        fun start(hosts: DesktopHosts, version: AppVersion, secrets: SecretBox, updater: NodeUpdater, computerName: String,
                  factory: DesktopNodeFactory = DesktopNodeFactory(
                      codex = { h, m, n -> DesktopEngines.codex(h, PARTS, m, n) },
                      claude = { h, m, n -> DesktopEngines.claude(h, PARTS, m, n) }),
                  clock: () -> Long = System::currentTimeMillis): DesktopNode
    }
    /** node.close(); then hosts.stopAll() bounded to 3 s; then the store. Idempotent; never throws. */
    override fun close()
}
object ChatFolderSweep {
    /** Removes <node>\chats\<id> and <node>\claude-chats\<id> folders whose id is a plain chat id, has no chat, is a real folder (never a link or junction; one is removed as itself) and was last changed before startedAt - 60 s. Returns how many. */
    fun sweep(paths: DesktopPaths, liveChatIds: Set<String>, startedAt: Long, forgetClaude: (String) -> Unit): Int
}
```

The node name the Claude computer reads is `node.state.value.settings.nodeName`, through a holder set right after the node is built.

- [ ] **Step 1: Failing tests.** (`DesktopNodeTest` passes a `DesktopNodeFactory` whose `codex` and `claude` return `FakeAgentEngine`s, over `FakeHosts` of E6; roots named `צומת mike`.)
  - `DesktopNodeTest`: `a fresh root becomes READY with no chat`; `info is DESKTOP with a stable id across two starts`; `a chat is created, a turn gets the fake reply, and after close and start again the chat and its messages are there`; `close stops the hosts and frees the store: a second start on the same root succeeds`; `a start while another node holds the root fails at once with an exception, not a hang`; `the node name in settings is the computer name`; `a rename reaches the Claude computer's instructions` (`RenameNode`, then read `DesktopClaudeComputer.instructions` through a recording `claude` constructor).
  - `DesktopEnginesPairTest`: `with PARTS the Codex engine is a CodexPair`; `the chat profile's instructions are NodeInstructions.codex of the name and hold no word "phone"`.
  - `ChatFolderSweepTest`: `a folder with no chat older than the start is removed, in both places`; `a live chat's folder stays`; `a young folder stays`; `a name that is not a chat id stays`; `a link to an outside folder is removed as a link and the outside folder keeps its file` (skip with `assumeTrue` when links cannot be made; also a junction on Windows).
- [ ] **Step 2: Run; expected: FAIL. Implement. Run `gradlew.bat :desktop-app:test :node:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(desktop-app): the desktop node, with the two Codex servers as one engine`.

---

### Task E9: What 2E adds to `:desktop`: `AppControl`, the Claude terminal, Advanced, the system look

**After:** plan 2D task C4 merged into `feat/mike-desktop-2e`.

**Files:**
- Create: `desktop/src/main/kotlin/dev/androidagent/desktop/env/AppControl.kt`, `desktop/src/main/kotlin/dev/androidagent/desktop/app/SignInPoll.kt`, `desktop/src/main/kotlin/dev/androidagent/desktop/settings/AdvancedPage.kt`
- Modify: `desktop/.../env/AppEnvironment.kt` (one parameter, last, with a default), `desktop/.../app/AppState.kt` (`SettingsSection.ADVANCED`), the settings frame file that lists the pages, `settings/SettingsStrings.kt`, `settings/SettingsTags.kt`, `settings/EnginesPage.kt`, `firstrun/Engines.kt`, `firstrun/FirstrunStrings.kt`, `firstrun/FirstrunTags.kt`; `app/MikeApp.kt` only if step 1 finds the look is not applied; the files of the quit callback if step 1 finds one; `desktop/src/test/.../testing/Fakes.kt` (`RecordingAppControl`); the settings and first-run gallery case files (new cases)
- Test: `desktop/src/test/kotlin/dev/androidagent/desktop/product/AppControlTest.kt`, `ClaudeTerminalTest.kt`, `AdvancedPageTest.kt`, `SystemLookTest.kt`

**Interfaces:**
- Consumes: the merged `:desktop`; `Engine`, `RefreshAccount`, `SignIn` of the contract.
- Produces:

```kotlin
/** What the product does for the UI that no node and no plain OS call does. */
interface AppControl {
    /** Leave Mike through the product's shutdown. The UI asks first when chats work (the quit dialog). */
    fun quit()
    /** Where the logs are, to show; null when there are none. */
    val logsFolder: String?
    fun openLogsFolder()
    /** Writes a diagnostics bundle; its path, or null when it failed. */
    suspend fun writeDiagnostics(): String?
    /** Mike can open a terminal where the user signs in to [engine] inside the engine's own program. */
    fun canSignInInTerminal(engine: Engine): Boolean
    fun signInInTerminal(engine: Engine): Boolean
    object None : AppControl   // quit and openLogsFolder do nothing; logsFolder null; writeDiagnostics null; the two sign-in members false
}
// AppEnvironment gains, last: val control: AppControl = AppControl.None

/** While active: RefreshAccount(engine) every 5 s, for at most 10 minutes; ends when the engine reads SignedIn. */
class SignInPoll(private val client: NodeClient, private val engine: Engine, private val scope: CoroutineScope,
                 private val everyMillis: Long = 5_000, private val forMillis: Long = 600_000) {
    fun start(); fun stop(); val active: StateFlow<Boolean>
}
```

New strings, English / Hebrew (first run's and Settings' groups own theirs; share by reference where the group rules allow):

| Member | English | Hebrew |
|---|---|---|
| `openTerminalToSignIn` | Open a terminal to sign in | פתיחת מסוף להתחברות |
| `finishInTerminal` | Finish the sign-in in the terminal. Mike checks every few seconds. | יש להשלים את ההתחברות במסוף. Mike בודק כל כמה שניות. |
| `terminalFailed` | Mike could not open a terminal. | Mike לא הצליח לפתוח מסוף. |
| `advanced` | Advanced | מתקדם |
| `logsTitle` | Logs | יומנים |
| `openFolder` | Open folder | פתיחת התיקייה |
| `diagnosticsTitle` | Diagnostics file | קובץ אבחון |
| `diagnosticsNote` | A file with Mike's logs and versions, for a bug report. It holds no chat text and no sign-in details. | קובץ עם היומנים והגרסאות של Mike, לדיווח על תקלה. אין בו תוכן צ'אטים ולא פרטי התחברות. |
| `makeDiagnostics` | Make the file | יצירת הקובץ |
| `diagnosticsSaved(path)` | Saved: path | נשמר: path |
| `diagnosticsFailed` | Mike could not make the file. | Mike לא הצליח ליצור את הקובץ. |
| `firstRunSteps` | First-run steps | שלבי הפתיחה |
| `showAgain` | Show again | הצגה מחדש |

What to build: (1) `AppControl` and the parameter. (2) The Claude card of first run's Engines step and of Settings → Engines and accounts, state "found and signed out": a primary `Open a terminal to sign in` when `control.canSignInInTerminal(CLAUDE)`, beside `Check again`; on click `signInInTerminal(CLAUDE)`: true → start a `SignInPoll` and show `finishInTerminal`; false → show `terminalFailed` under the buttons. The poll stops when the card leaves the screen. (3) Settings → Advanced, after About in the page list: Logs (the path left-to-right, `Open folder`), Diagnostics file (`diagnosticsNote`, `Make the file` → a toast with `diagnosticsSaved` and a `Show in folder` action through `Platform.showInFolder`, or `diagnosticsFailed`), First-run steps (`Show again` opens first run at its first step without withdrawing consent; if the shell decides first run from consent alone, add an `AppState` flag the shell honours and the last step clears). A page with `logsFolder == null` shows Logs as `—` and no button. (4) If the merged app does not pass `env.look.textScale` as the outer `fontScale` and `env.look.reducedMotion` into the theme, make `MikeApp` do it. (5) If phase B added a quit callback somewhere else, make `AppControl.quit` the one way, move its callers, keep their tests green.

- [ ] **Step 1: Read** the merged `firstrun`, `settings` and `app` packages, `AppEnvironment`, and the quit dialog of B12; note in the report what (4) and (5) needed.
- [ ] **Step 2: Failing tests** (through the 2D harness `appTest`, with `RecordingAppControl` in the environment):
  - `AppControlTest`: `the environment's default control does nothing and offers nothing`; `Quit in the quit dialog calls control.quit once, after StopAll when chats work` (if (5) applied).
  - `ClaudeTerminalTest`: `a signed-out Claude card offers the terminal button only when the control can`; `a click opens the terminal and RefreshAccount(CLAUDE) is sent every 5 s` (`advance`); `the poll ends when Claude reads signed in`; `the poll ends after 10 minutes`; `a failed open shows the sentence and starts no poll`; `the same works on the Settings card`; `Codex has no terminal button`.
  - `AdvancedPageTest`: `Advanced is listed after About`; `Open folder calls the control`; `Make the file shows the saved path, and Show in folder shows it`; `a failed bundle shows the sentence`; `Show again opens first run at step one and consent is not withdrawn` (no `WithdrawConsent` sent); `with no logs folder there is no button`; `the page in Hebrew holds no forbidden word`.
  - `SystemLookTest`: `a system text scale of 1.5 makes a 15 sp text 1.5 times taller`; `reduced motion from the system stops the working arc` (`LocalReducedMotion` is true).
- [ ] **Step 3: Implement. Add gallery cases `settings/advanced`, `settings/claude-terminal`, `firstrun/claude-terminal`, `firstrun/claude-terminal-waiting`. Run `gradlew.bat :desktop:test --no-daemon`; expected: PASS. Run `gradlew.bat :desktop:renderScreens -Pscreens=settings --no-daemon` and `-Pscreens=firstrun`; open the dark English wide and light Hebrew narrow pictures of the new cases and check them against mockups 11 and 12.**
- [ ] **Step 4: Commit** — `feat(desktop): the product's control seam, Claude sign-in in a terminal, and Settings Advanced`.

---

### Task E10: `MikeApp` on the real node

**After:** plan 2C task 16 and plan 2D task C4, both merged.

**Files:**
- Modify: `desktop/build.gradle.kts` (`testImplementation` of `:node`, `:node-conformance`, `:store-jvm`; nothing in main)
- Create (test): `desktop/src/test/kotlin/dev/androidagent/desktop/product/RealNodeHarness.kt`, `RealNodeAppTest.kt`

**Interfaces:**
- Consumes: `uiTest` of plan 2D's `UiHarness`, `MikeApp`, `NodeClient`, `AppState`, `testEnvironment()`; `LocalMikeNode`, `NodePlatform`, `NodeEngine` (`:node`); `FakeAgentEngine` (`:node-conformance`); `JvmSessionStore`; `nodeViolations` (`:node-testkit`).
- Produces (test source set):

```kotlin
/** A UI test of the whole app on LocalMikeNode: a JvmSessionStore under a temporary folder named "צומת", FakeAgentEngines for CODEX and CLAUDE with READY runtimes, an in-test SecretBox, the test scheduler as the node's context and clock. */
fun realNodeTest(signedIn: Boolean = true, language: Language = Language.ENGLISH, block: RealNodeTest.() -> Unit)
interface RealNodeTest : UiTest {
    val node: LocalMikeNode; val codex: FakeAgentEngine; val claude: FakeAgentEngine; val ui: AppState
    fun refused(): List<Refusal>          // every Refused the client saw
    fun restartNode()                     // close node and store, open both again on the same folder, recompose
}
```

- [ ] **Step 1: Failing tests** (`RealNodeAppTest`; each ends with `nodeViolations` of the node's state empty and `refused()` holding only what the test expects):
  - `first run on a fresh node: consent, a fake Codex sign-in, the first place, then the main screen` (`signedIn = false`).
  - `a message in a general chat gets the fake reply, the row reads Done, then idle after it is seen`.
  - `an approval shows its card; Allow reaches the engine and the reply follows`.
  - `a question card; typing an answer in the composer answers it`.
  - `a stop the engine does not confirm shows Stop not confirmed; Force end ends it and the uncertain block shows`.
  - `a message queued during a run is under Up next and runs after; Edit changes its text before it runs`.
  - `after restartNode the list, the draft and the held queue come back, and the held banner shows Resume`.
  - `a pick of Claude on a running Codex chat waits and applies after the run`.
  - `deleting a working chat is refused with the node's sentence as a toast`.
  - `the app in Hebrew on the real node: the list on the right, a Hebrew message reads right to left`.
  - `no intent the UI sent was refused UNSUPPORTED or with "Not built yet."` (a walk: open every settings page, every menu of the pane, the palette; collect refusals).
- [ ] **Step 2: Run; expected: the tests fail only where the UI and the real node disagree. Fix each disagreement where the contract says it belongs: in `:desktop` main when the UI misreads the contract; if the node is wrong, stop and report it to the architect with the failing test (the node is plan 2C's). Run `gradlew.bat :desktop:test --no-daemon` three times; expected: PASS.**
- [ ] **Step 3: Commit** — `test(desktop): the whole app on the real node with scripted engines`.

---

### Task E11: The shell: `main`, the window, start, a failed node, shutdown

**After:** E2, E3, E4, E5, E6, E7, E8, E9.

**Files:**
- Create (main, `…/desktopapp/shell/`): `AppFolders.kt`, `NodeHolder.kt` (the starting and the failed stand-in nodes), `MainWindow.kt`, `WindowsEnvironment.kt`, `ProductControl.kt`, `StartupTasks.kt`, `About.kt`, `ProductOverrides.kt`, `ErrorBox.kt`; stubs with final signatures and no-op bodies for task E12: `TrayBinding.kt`, `QuitFlow.kt`, `AttentionDriver.kt`, `CloseRules.kt`
- Modify: `…/desktopapp/shell/ProductApp.kt` (replace the stub)
- Test (`…/desktopapp/shell/`): `AppFoldersTest.kt`, `NodeHolderTest.kt`, `StartupTasksTest.kt`, `ProductControlTest.kt`, `ProductStartTest.kt`, `MainWindowContentTest.kt`

**Interfaces:**
- Consumes: everything of E1–E9; `MikeApp`, `NodeClient`, `AppState`, `AwtPlatform`, `FileUiPrefsStore`, `windowTitle` of `:desktop`.
- Produces:

```kotlin
class AppFolders(val paths: DesktopPaths) {
    val desktop: File; val uiPrefs: File; val window: File; val updates: File; val diagnostics: File; val jna: File   // facts §9
    companion object {
        /** --root, else DesktopPaths.forUser(). IllegalStateException with one English sentence for: a relative root, a root inside the temp folder, a root that is, holds or is inside the launcher's folder. */
        fun resolve(args: LaunchArgs, env: Map<String, String> = System.getenv(),
                    tempDir: String = System.getProperty("java.io.tmpdir"), launcher: File? = launcher()): AppFolders
        fun launcher(): File?             // System.getProperty("jpackage.app-path")
    }
}

/** The node the window shows: a stand-in while the real one starts, the real one, or a stand-in that failed. */
class NodeHolder(info: NodeInfo) {
    val current: StateFlow<MikeNode>
    fun ready(node: MikeNode)
    fun failed(problem: String)
}
/** Phase STARTING, no chats; every intent Refused(NOT_READY, "Mike is starting."). */
class StartingNode(info: NodeInfo) : MikeNode
/** Phase FAILED with [problem]; every intent Refused(FAILED, problem). */
class FailedNode(info: NodeInfo, problem: String) : MikeNode
/** The sentence for a start failure; details go to the log only. */
fun problemOf(error: Throwable, root: File): String

class StartupTasks(private val perform: (Intent) -> Unit, private val newId: () -> String) {
    /** Ruling 6: at the first READY state, PrepareEngine for each engine of CODEX and CLAUDE whose runtime is MISSING; once per start. */
    fun onState(state: NodeState)
}

class ProductControl(/* lifecycle, folders, diagnostics, terminal, platform */) : AppControl

class ProductOverrides(
    val hosts: ((DesktopPaths) -> DesktopHosts)? = null,
    val factory: DesktopNodeFactory? = null,
    val updater: ((AppFolders, CoroutineScope) -> NodeUpdater)? = null,
    val install: ((File) -> Unit)? = null,
    val terminalSignIn: ((Engine) -> Boolean)? = null,
    val extraTrayEntries: List<TrayEntry> = emptyList(),
) { companion object { val None: ProductOverrides } }

object ProductApp { fun run(args: LaunchArgs, overrides: ProductOverrides = ProductOverrides.None) }

// E12 fills these; E11 calls them:
class TrayBinding(/* port, look, strings, actions */) { fun update(state: NodeState, ui: AppState); fun close() }
class AttentionDriver(/* planner, notifier, visible chats, in front, prefs, clock */) { fun onState(state: NodeState) }
class QuitFlow(/* control, ui, window */) { fun requestQuit(state: NodeState) }
object CloseRules { fun onClose(prefs: UiPrefs, traySupported: Boolean, noticeShown: Boolean): CloseAction }
enum class CloseAction { HIDE, HIDE_WITH_NOTICE, QUIT }
```

`problemOf`: a store whose lock is held → `Mike's data is in use by another Mike.`; a `GeneralSecurityException` → `Windows could not open Mike's saved keys.`; an `IOException` → `Mike could not read or write its folder.`; anything else → `Mike could not start (<simple class name>).`

`ProductApp.run`, in order:

1. `AppFolders.resolve(args)`; failure → `ErrorBox.show(cannotStartTitle, rootProblem(reason))` in the system language (`WinApi.userDefaultUiLanguage`), exit 2.
2. `System.setProperty("jna.tmpdir", folders.jna)`; the system look and feel for Swing.
3. `MikeLog.install(paths.logs)`; log one line: version, Windows version, Java version, `--background`. No path under the profile beyond the root.
4. `Lifecycle().install()`; `onStop("log") { MikeLog.flush() }`.
5. `SingleInstance(folders.desktop, WinApi::allowSetForegroundWindow).claim(onShow)`; not first → `askToShow()` unless `--background`; when it fails, `ErrorBox.show(noAnswer)`; exit 0. Else `onStop("instance") { close() }`.
6. `WindowsSystemLook`, `AwtTray`, `TrayNotifier`, `FileUiPrefsStore(folders.uiPrefs)`, `AwtPlatform`, `ProductControl`: one `AppEnvironment` (`WindowsEnvironment.create`). `AppState(env.prefs.load())`; `onStop("prefs") { env.prefs.save(ui.toPrefs()) }` (an `IOException` is logged).
7. `application(exitProcessOnExit = false)` with `MainWindow`; the window's exception handler and `LocalWindowExceptionHandlerFactory` go to `lifecycle.fatal`. Inside it, on `Dispatchers.IO`: hosts (`DesktopHosts.forWindows` or the override), updater (`DesktopUpdater(version, folders.updates, scope, install)`), `DesktopNode.start(...)` → `holder.ready(node)`, `onStop("node") { desktopNode.close() }`; a throwable → log it, `holder.failed(problemOf(it, root))`. After `READY`: `StartupTasks`, `UpdateSchedule.start()`, then E12's `TrayBinding`, `AttentionDriver`, and the start-with-Windows reconcile.
8. When `application` returns, `lifecycle.stop(0)`.

`install(file)` (the updater's callback): `PowerShell.start(MsiInstall.script(file, pid, AppFolders.launcher()), System.getenv())`, then `lifecycle.stop(0)`. Not installed (no launcher): the updater is `NodeUpdater.None`.

`MainWindow`: `Window(visible = !background || shown, title = windowTitle(state, strings), icon = mike-256.png, state = rememberWindowState(<WindowPlace.restore>))`; once displayable: `minimumSize = Dimension(560, 520)`, `TitleBar.apply(window, dark)` now and on each theme change, the placement saved 500 ms after the last move or resize and at stop; content `key(node) { MikeApp(NodeClient(node, uiScope, env), ui, env, env.themeMode(ui.prefs), env.language(ui.prefs)) }`. `bringToFront()`: visible, not minimised, `toFront()`, focus.

`About.kt`: `fun aboutLines(version: AppVersion, folders: AppFolders, state: NodeState?): List<String>` — version, package version, `os.name`/`os.version`, `java.runtime.version`, the root, each engine's runtime stage and version, the node phase. Nothing else.

- [ ] **Step 1: Failing tests.**
  - `AppFoldersTest`: `no --root gives LOCALAPPDATA\HeyMike` (made-up environment); `a root inside the temp folder is refused`; `a root that holds the launcher, that is its folder, or that is inside it is refused`; `a Hebrew root with spaces is taken`; `the 2E folders are where facts §9 says`.
  - `NodeHolderTest`: `the starting node is STARTING with no chats and refuses every intent NOT_READY`; `ready swaps to the real node`; `failed gives FAILED with the problem and refuses with it`; `problemOf gives each sentence and never a path under the profile or a stack`.
  - `StartupTasksTest`: `at READY a MISSING Codex is prepared, a READY one is not`; `an ERROR runtime is never prepared by itself`; `it happens once even when READY repeats`; `nothing before READY`.
  - `ProductControlTest`: `quit runs the lifecycle stop`; `writeDiagnostics writes a bundle under diagnostics and returns its path; a failure returns null`; `canSignInInTerminal is true for Claude only, when Claude Code is found`; `signInInTerminal for Codex is false`.
  - `ProductStartTest` (`run` split into a testable `start(args, deps)` with fakes for the instance, the node start, and `application`): `the order is folders, log, lifecycle, instance, environment, window, node`; `a second instance asks the first to show and exits 0 without building a node`; `a second instance with --background sends nothing`; `a root error shows the box and exits 2 before any log or lock`; `a node that throws while starting shows the failed node, and its folders and lock are released at stop`; `the node is closed before the store and after the window at stop`.
  - `MainWindowContentTest` (`runDesktopComposeUiTest` on the window's content composable, not a real window): `while the node starts the phase screen shows`; `a failed node shows its problem`; `the title follows the needs-you count`.
- [ ] **Step 2: Run; expected: FAIL. Implement. Run `gradlew.bat :desktop-app:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Manual check** on `--root <checkout>\desktop-app\build\qa\e11`: `gradlew.bat :desktop-app:createDistributable … ` and start `Mike.exe --root …`; the window opens at 1280 × 800 centred, the first-run screen shows, the Codex runtime starts downloading on its own (ruling 6), the title bar takes the theme. Start `Mike.exe --root …` again: the first window comes to the front, no second window. Close the window (until E12 the close button quits); within 5 s `tasklist` shows no `codex-app-server.exe`. **Sign in to nothing; send nothing.** Report what you saw.
- [ ] **Step 4: Commit** — `feat(desktop-app): main, the window, start and shutdown on the real node`.

---

### Task E12: The tray, close to the tray, notifications, quit, start with Windows

**After:** E11.

**Files:**
- Modify (fill the stubs): `…/desktopapp/shell/TrayBinding.kt`, `AttentionDriver.kt`, `QuitFlow.kt`, `CloseRules.kt`
- Create: `…/desktopapp/shell/StartWithWindowsSync.kt`
- Modify: `…/desktopapp/shell/ProductApp.kt`, `MainWindow.kt` (only the lines that call these classes)
- Test (`…/desktopapp/shell/`): `TrayBindingTest.kt`, `AttentionDriverTest.kt`, `QuitFlowTest.kt`, `CloseRulesTest.kt`, `StartWithWindowsSyncTest.kt`

**Interfaces:**
- Consumes: `TrayModel`, `NotificationPlanner`, `windowTitle`, the quit dialog and the "shown once" preference of plan 2D's B12 and B13 (read the merged `attention` and `overlays` packages first); E4's `StartWithWindows`, `WindowsSystemLook.lightTaskbar`; E5's tray classes.
- Produces: the stubs' signatures of E11, filled, and:

```kotlin
interface TrayActions { fun toggleWindow(); fun showWindow(); fun openChat(chatId: String); fun stopAll(); fun pauseNotifications(); fun resumeNotifications(); fun openSettings(); fun quit() }
class StartWithWindowsSync(private val target: StartWithWindows, private val log: Logger) {
    /** At start and at each change of UiPrefs.startWithWindows: make the registry match; a failure is logged and leaves the preference as it is. */
    fun apply(want: Boolean)
}
```

Rules:
- **Tray menu**, in this order (DESIGN §7): `trayOpen`; separator; `trayNeedsYou` (disabled heading) and one entry per needy chat from `TrayModel` (oldest first; opens that chat); `trayWorking(n)` (disabled) when something works; separator; `trayStopAll` when something works (shows the window and opens the Stop all dialog); `trayPause` or `trayResume`; `traySettings`; `trayQuit` (`QuitFlow`); then `overrides.extraTrayEntries`. Tooltip: `TrayModel.tooltip`. Badge: `NeedsYou(needYou)` when above 0, else `Working` when above 0, else `None`. Icon redrawn when the badge, the taskbar theme or the language changes. Left click: `toggleWindow`. Balloon click: `TrayNotifier.messageClicked` → show the window, open the chat in the focused pane.
- **Close** (`CloseRules`): `closeToTray` and a supported tray → `HIDE`, or `HIDE_WITH_NOTICE` when the notice was not shown yet (show the balloon `Mike is still running in the tray` once and set the preference); otherwise `QUIT` → `QuitFlow`.
- **Quit** (`QuitFlow`): no chat with `inProgress` → `control.quit()`. Else show the window and open plan 2D's quit dialog.
- **Attention** (`AttentionDriver`): on each new `NodeState`, `planner.plan(before, after, visibleChats, inFront, now)` → `notifier.show` for each; visible chats are the panes' chat ids while the window is visible; in front is the window focused and not minimised. Notification preferences (`UiPrefs.notifications`) and the pause are applied whether or not the planner applies them. Where the planner reports a chat that stopped needing the user, `notifier.clear(chatId)`.
- **Pause**: `TrayNotifier.pausedUntil = now + 1 h`; resume sets it to null. Not saved.
- **Start with Windows**: `StartWithWindowsSync.apply(ui.prefs.startWithWindows)` at start and when the preference changes, only when `AppFolders.launcher()` is not null.

- [ ] **Step 1: Failing tests.**
  - `TrayBindingTest` (`FakeTrayPort`, plan 2D's `SampleNodes.busy()` state; read the samples from `:node-testkit`): `the menu has the design's order for a busy node`; `the needy entries open their chats, oldest first`; `Stop all is absent when nothing works`; `the badge is amber with the count, blue when only working, none when idle`; `the tooltip is the tray model's`; `the menu is in Hebrew when the app is`; `a light taskbar redraws the icon dark`; `pause swaps to resume and back`.
  - `CloseRulesTest`: the four combinations of `closeToTray` and tray support, and the notice once.
  - `QuitFlowTest`: `nothing working quits at once`; `something working shows the window and the quit dialog, and does not quit`.
  - `AttentionDriverTest` (a recording `Notifier`): `an approval in a chat not shown gives one notification`; `the same chat visible while Mike is in front gives none`; `with notifications off none`; `while paused none`; `the first state seen gives none` (no notification for what was already waiting at start); `a chat that no longer needs the user is cleared`.
  - `StartWithWindowsSyncTest` (`MemoryRegistry`): `on writes, off removes`; `no launcher: nothing`; `a failing registry is logged and nothing throws`.
- [ ] **Step 2: Run; expected: FAIL. Implement. Run `gradlew.bat :desktop-app:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Manual check** on a `--root` under `desktop-app\build\qa\e12` with the distributable: the tray icon is there; a left click hides and shows the window; the close button hides it with the one-time balloon; the menu's Quit quits; with close-to-tray off in Settings the close button quits; Settings → Start with Windows on writes the `Run` value naming this `Mike.exe` (read it with `reg query HKCU\Software\Microsoft\Windows\CurrentVersion\Run /v HeyMike`), off removes it. **Leave it off.** Report.
- [ ] **Step 4: Commit** — `feat(desktop-app): tray, close to tray, notifications, quit and start with Windows`.

---

### Task E13: The fake-engine launcher for QA

**After:** E12.

**Files:**
- Modify: `desktop-app/build.gradle.kts` (one task `runFakeEngines`)
- Create (test source set, `…/desktopapp/qa/`): `QaMain.kt`, `QaEngines.kt`, `QaProcesses.kt`, `QaSleeper.kt`, `QaReleaseServer.kt`, `QaHooks.kt`
- Test: `…/desktopapp/qa/QaEnginesTest.kt`, `QaReleaseServerTest.kt`

**Interfaces:**
- Consumes: `ProductApp.run(args, overrides)`; `FakeAgentEngine`, `ScriptedRun` (`:node-conformance`, `:node-testkit`: read their KDoc); `EngineProcesses`.
- Produces:

```kotlin
/** `runFakeEngines`: the real product on the real node and store, with scripted engines. */
fun main(args: Array<String>)   // QaMain: --root <abs> required; --signed-out; --update; --lang en|he (written into ui-prefs before start)
/** Wraps a FakeAgentEngine: each turn's script is chosen from the start of its prompt (table below); connect starts one QaSleeper child through EngineProcesses and close stops it. */
class QaEngines(kind: EngineKind, scope: CoroutineScope, signedIn: Boolean) : AgentEngine
class QaReleaseServer(currentVersion: AppVersion) : AutoCloseable { val latestUrl: String }   // a newer release with a 1 MB msi and its .sha256
```

Prompt keywords (anything else replies `ok: <first 40 characters>`):

| Starts with | The turn |
|---|---|
| `qa:approval` | asks to run `git tag -a v9.9.9 -m "QA"`, then replies `approved` or `denied` |
| `qa:question` | asks `Which module should own the cache?` with three options, then replies with the answer |
| `qa:slow` | ten activity steps over 20 s, then a reply |
| `qa:fail` | fails with `QA failure` |
| `qa:limit` | ends with a usage limit that resets in 2 minutes |
| `qa:stuck` | runs until stopped and never confirms the stop |
| `qa:long` | a reply of about 3,000 words: headings, a table, a code block, a Hebrew paragraph with a path |

Sign-in with `--signed-out`: `StartSignIn(CODEX)` gives the link `https://example.invalid/qa-sign-in` and the code `QA12-3456`, and signs in by itself 5 s later; Claude reads signed out until `RefreshAccount(CLAUDE)` is sent after the terminal button (whose override records and returns true).

`QaHooks` tray entries (through `extraTrayEntries`): `QA: throw on the UI thread`, `QA: throw on a background thread`, `QA: show a test notification`. `--update` points the updater at `QaReleaseServer` and replaces `install` with: log the script, then `lifecycle.stop(0)`.

`QaMain` calls `ProductApp.run(args, overrides)` with `hosts` = E6's `FakeHosts` with `READY` runtimes and `factory` = a `DesktopNodeFactory` whose two lambdas return `QaEngines` (nothing else of the product is replaced).

`runFakeEngines`: `JavaExec` on the test runtime classpath, main `dev.androidagent.desktopapp.qa.QaMainKt`, properties `-Pqa.root=<abs>` (required), `-Pqa.signedOut=true`, `-Pqa.update=true`, `-Pqa.lang=he`, not headless.

- [ ] **Step 1: Failing tests.** `QaEnginesTest`: `each keyword plays its turn` (one test each, on virtual time); `connect starts one child and close ends it` (Windows: the pid is gone within 5 s); `signed out, then signed in 5 s after StartSignIn`. `QaReleaseServerTest`: `DesktopUpdater over it reaches READY`.
- [ ] **Step 2: Run; expected: FAIL. Implement. Run `gradlew.bat :desktop-app:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Manual check:** `gradlew.bat :desktop-app:runFakeEngines -Pqa.root=<checkout>\desktop-app\build\qa\e13 -Pqa.signedOut=true --no-daemon`; go through first run; send `qa:approval` and allow it; send `qa:stuck`, stop, force end; quit. `QA: throw on the UI thread` once on a second run: the crash dialog shows and within 5 s no `QaSleeper` is left. Report.
- [ ] **Step 4: Commit** — `test(desktop-app): a launcher of the real product with scripted engines, for QA`.

---

### Task E14: The records owed at the merge of stage 2

**After:** E13, the QA round below, and its fixes.

**Files:**
- Modify: `.github/workflows/android.yml`, `AGENTS.md`, `docs/ARCHITECTURE.md`, `PROGRESS.md`, `CHANGELOG.md`

What to write:

- **`android.yml`, job `check`:** add to the Gradle line `:node:test :node-conformance:test :runtime-desktop:test :text-rules:test :text-rules:animalsnifferMain :desktop:test :desktop-app:test` (every module's own test task; nothing else changes).
- **`android.yml`, new job `windows`** (`runs-on: windows-latest`): checkout, `actions/setup-java@v5` with Temurin 21 and then 17 (17 last, so it is `JAVA_HOME`), `gradle/actions/setup-gradle@v5`, then
  `./gradlew.bat :runtime-desktop:test :store-jvm:test :node:test :desktop:test :desktop-app:test :desktop-app:createDistributable "-Pmike.packagingJdk=$env:JAVA_HOME_21_X64" --no-daemon`, then a PowerShell step that runs `desktop-app\build\compose\binaries\main\app\Mike\Mike.exe --self-check self-check.txt`, prints the file, and fails unless the exit code is 0. (The JDK line follows the architect's answer to question 2.)
- **`AGENTS.md`:** the module list gains `:runtime-desktop`, `:node`, `:node-conformance`, `:desktop`, `:text-rules`, `:desktop-app`, one phrase each, in the style of the others; the full gate gains the new test tasks; the CI paragraph names both jobs; a "Desktop" paragraph: build and package only in an ASCII-path checkout, `-Pmike.packagingJdk`, `runFakeEngines`, `runSample`, `renderScreens`, `--root` for every manual run, `--self-check`; the release section gains the desktop MSI: `:desktop-app:releaseMsi` gives `artifacts/hey-mike-desktop-X.Y.Z.msi` and its `.sha256`, both attached to the tag's release, never replaced.
- **`docs/ARCHITECTURE.md`:** a "Mike Desktop" section: the modules and what depends on what; the rulings of plans 2B-2, 2C, 2D and 2E that change how code is written (each in one line, with the plan named); the start and shutdown sequence; the data root's folders (facts §9).
- **`PROGRESS.md`:** the gate's commands with test counts; the QA round's findings and fixes; the user's checklist results as the user reports them; the gaps: no WinRT toasts, no code signing, screen readers through the Java Access Bridge only, Windows contrast themes not designed, no ARM64 run, Linux rendering of `:desktop` tests as CI shows it.
- **`CHANGELOG.md`:** the desktop's first entry, including what Windows shows for an unsigned installer (SmartScreen: "More info" → "Run anyway") and that screen readers work through NVDA or JAWS, not Narrator.

- [ ] **Step 1: Write them. Run the stage gate (`AGENTS.md` full gate plus this plan's gate); expected: PASS. `git diff --check`.**
- [ ] **Step 2: Commit** — `docs: record Mike Desktop in CI, AGENTS, ARCHITECTURE and PROGRESS`.

---

## What the QA agents do

After E13 (and again after the fixes), QA agents operate the built app with the computer-use tool on this Windows machine and report what they saw, with screenshots. They never sign in to anything, never send a message to a real engine, never open `%LOCALAPPDATA%\HeyMike`, `%USERPROFILE%\.codex` or `%USERPROFILE%\.claude`, and leave Start with Windows off. Each run gets a fresh root `<checkout>\desktop-app\build\qa\<run-id>` (never under `%TEMP%`).

**What they start:**

| Mode | Command | Data |
|---|---|---|
| S, sample | `gradlew.bat :desktop:runSample -Psample=<live, busy, empty, firstRun, starting, failed, edge, signedOut> -Plang=en\|he -Ptheme=dark\|light --no-daemon` | plan 2D's fake node; screens only |
| F, fake engines | `gradlew.bat :desktop-app:runFakeEngines -Pqa.root=<root> [-Pqa.signedOut=true] [-Pqa.update=true] [-Pqa.lang=he] --no-daemon` | the real product, node and store; scripted engines (E13's keywords), one child process per engine |
| P, packaged | `gradlew.bat :desktop-app:createDistributable -Pmike.packagingJdk=<jdk> --no-daemon`, then `desktop-app\build\compose\binaries\main\app\Mike\Mike.exe --root <root>`; for P5 the MSI | the real hosts: Codex's runtime downloads into the root, its account server starts signed out; `claude` is found (`--version`, `auth status` through Mike only) |

**The checks** (each: what to do; what to look at; a failure):

| Id | Mode | Do | Look at | Fails when |
|---|---|---|---|---|
| P1 | F | Send `qa:slow` in two chats; Quit from the tray; confirm the dialog | `tasklist` for `java` children (`QaSleeper`) and the root's log | a child is alive 5 s after the window closed; the dialog's words claim anything was undone |
| P2 | F, then P | F: tray → `QA: throw on the UI thread`. P: kill `Mike.exe` with `taskkill /F` while `codex-app-server.exe` runs | crash dialog; `tasklist` | no dialog in F; any `QaSleeper` or `codex-app-server.exe` alive after 5 s; a background throw (`QA: throw on a background thread`) closes Mike |
| P3 | P | Make `<root>\node` a file, start; then start with `--root` inside `%TEMP%` | the window, the message box | a silent exit; a stack trace on screen; no `Copy details` |
| P4 | F, P | Start twice; start a second time with `--background`; start a QA root while another QA root runs | windows, `tasklist` | two windows on one root; the first does not come to the front; two roots block each other |
| P5 | P (MSI) | Install the MSI per user; check the Start-menu entry and the desktop shortcut exist **without launching them** (they use the real root); start the installed `Mike.exe` from a command line with `--root`; quit; uninstall | install folder, shortcuts and their icon, taskbar and title-bar icon; the QA root after uninstall | an administrator prompt; the program inside `%LOCALAPPDATA%\HeyMike`; a missing icon; the root removed by the uninstall |
| P6 | F | Resize to 600 × 540, maximise, move to a second screen if there is one, quit, start | the window's place and size | not restored; below 560 × 520; off every screen |
| P7 | F | Close with the X (close-to-tray on), then off; Alt+F4; tray left click; tray menu in English and Hebrew | tray icon and menu, the one-time balloon | the window gone with no tray icon; the balloon twice; a menu item missing or out of the design's order |
| P8 | F | Send `qa:approval` in a chat, then switch to another chat; minimise; send `qa:question`; pause notifications; click a balloon | Windows notifications, the chat that opens, the card focus | a notification for the chat in front; none when minimised; a balloon while paused; the click opens no chat or the wrong one |
| P9 | F, P | Switch Windows between dark and light; text size 150 %; animation effects off | title bar colour, the app's theme, text size, spinners | the title bar keeps the old colour on Windows 11; no change while the theme is System; motion goes on |
| P10 | F | Type `qa: sk-ant-api03-QA0000000000000000000000 eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJxYSJ9.c2lnbmF0dXJl` as a message; make a diagnostics file in Settings → Advanced | grep the logs and the unzipped bundle for `sk-ant`, `eyJ`, `qa:` and the profile path | any hit |
| P11 | F (`--signed-out`) | First run whole: language, consent, Codex sign-in (fake code), Claude terminal button (recorded), first place | every step in English and Hebrew, 1440 and 640 wide | an engine other than Codex and Claude offered; `Continue` with no ready engine; the poll text missing |
| P12 | F (`--update`) | Settings → About → Check for updates → Download → Restart to update | pill, About, progress, the logged install script | a version shown that the server does not give; Restart without the dialog when a chat works |
| P13 | P | Wait for the Codex download on a new root; then pull the network mid-download on another new root | the engine card's progress and error | no progress; a half folder under `runtime\codex`; a retry by itself after an error |
| P14 | S, F | The Hebrew app end to end at 1440 and 640: list, pane, settings, dialogs, tray menu, notifications | direction, glossary, isolated paths and commands | plan 2D's QA list, items 2 and 5 |
| P15 | F | Settings → Devices | the page | anything about a phone that is not the design's "first release" text |
| P16 | F | Leave Mike in the tray for 30 minutes with a `qa:slow` loop every 5 minutes | memory in Task Manager, log size | growth without bound; a log above 10 MB |

**Failures in general:** a crash or a silent exit; an engine or child process left behind; a secret or chat text in a log or bundle; a second window or process on one root; a window off-screen or below the minimum; text cut without `…` or overlapping; wrong language or direction; a file written outside the root (other than the MSI's install folder and its shortcuts); a real engine turn (stop at once and report).

**A QA report** names the check id, the mode, the root, what was seen (screenshots), what was expected, and the log lines around it. Findings go to one implementer at a time.

## The user's checklist

Run once by the user, on the installed MSI, with the real root and real engines, after the QA fixes. **At most three short turns per engine.** Results go into `PROGRESS.md`.

1. Install `hey-mike-desktop-<version>.msi`. Note what SmartScreen shows. Start Mike from the Start menu.
2. First run: language, consent. Watch the Codex download finish (`Codex <version>` and `sha256 verified` in Settings → Engines).
3. Codex: `Sign in`, enter the code on the OpenAI page, see `Signed in` with your account. Optional, for your own peace of mind: the modified time of `%USERPROFILE%\.codex\auth.json` is unchanged (roadmap "Open checks": option A of section 3a).
4. Claude: if Claude Code shows signed out, `Open a terminal to sign in`, finish `claude auth login` there; Mike shows signed in within a few seconds without a click.
5. **Codex turn 1** (general chat, Ask first): `Reply with the word ok.` — a reply arrives. This is the pinned Codex against your own `~/.codex` configuration.
6. **Codex turn 2** (a new chat on a scratch project folder with a Hebrew name, Ask first): attach a small text file and ask `Create hello.txt with the first word of the attached file.` — the file appears in the folder (proves `workspace-write` on Windows and that the sandbox reads Mike's private folder), and nothing of Mike's is written into the project folder besides `hello.txt`.
7. **Codex turn 3**: `Run git --version.` with Full access off — note whether an approval card appears; Allow it.
8. **Claude turn 1** (general chat): `Reply with the word ok.`
9. **Claude turn 2** (project chat, Ask first): `Run git status.` — an approval card; Allow.
10. **Claude turn 3**: `Count slowly from 1 to 60, one number per line.` then Stop — `Stopped`, with the note that steps that already ran are not undone.
11. During one of the turns, minimise Mike: a notification arrives when it finishes; clicking it opens that chat.
12. Quit Mike from the tray while nothing runs; Task Manager shows no `codex-app-server.exe` and no `claude.exe` of Mike.
13. Start Mike, then end `Mike.exe` in Task Manager: within a few seconds no `codex-app-server.exe` is left.
14. Optional: Settings → Start with Windows on, sign out of Windows and in: Mike is in the tray with no window. Turn it off again if you do not want it.
15. Optional: with NVDA running, the chat list reads row by row.
16. Uninstall from Windows Settings → Apps; `%LOCALAPPDATA%\HeyMike` is still there; install again and your chats are back.

## Left for later plans

- **The contract round** of the roadmap (structured activity steps and the counts of the stopped note, undo of a deleted chat or a removed queued message, several cards at once, multi-choice and recommended options, a connectivity field and the offline bar, `Restart Codex`, `RetryTurn`, byte counts of a download, usage per Codex account, `MarkAllSeen`, more `SettingsPage` values, live cards in a message). The app draws what the contract carries.
- **Stages 3 to 6:** the phone on the shared node, pairing and the link, one chat list, moves and takeover. The Devices page and the place picker show the first release's text.
- **Native Windows toasts** with buttons, grouping per chat in the Action Center, and removal when answered elsewhere (DESIGN §14.4).
- **The taskbar overlay badge and flash** (DESIGN §14.5).
- **Code signing** of the MSI; **automatic or delta updates**; "Restart when chats finish".
- **A native `IFileDialog` folder picker** if the Swing chooser of plan 2D's `AwtPlatform` falls short in QA.
- **Windows contrast themes**; **Narrator** (the Java Access Bridge reaches NVDA and JAWS only).
- **Windows on ARM64** on a real device; **macOS and Linux** packages.
- **A Codex app-server per chat**, so a force stop ends one Codex chat (plan 2C ruling 8).
- **Codex developer instructions that follow a rename at once** (ruling 8 here: next start).
