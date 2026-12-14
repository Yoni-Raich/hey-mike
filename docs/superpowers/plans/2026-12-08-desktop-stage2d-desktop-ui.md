# Mike Desktop 2D: The Desktop UI on the Fake Node Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Status:** approved by the architect, 2026-12-08. Rulings 2, 6 and 12 narrow the first brief; all three are confirmed.

**Goal:** A new JVM module `:desktop` that draws every screen and state of the Mike Desktop design in Compose Multiplatform, in English and Hebrew, dark and light, driven only by the scripted fake node. It ends with a Gradle task that renders every state to PNG files and a Gradle task that opens the window on the fake node.

**Architecture:** `:desktop` talks to one interface, `MikeNode` of `:node-contract`. Everything it shows comes from `NodeState`, `ChatState` and `UiRequest`; everything it does is an `Intent` or a `Query`. What is only on the screen (open panes, open menus, the find bar, a typed draft) lives in one hoisted `AppState`, so a test or a picture can put the app in any state without clicking. Each part of the screen is a "slot": a composable with a fixed signature in its own package, with its own strings, tags and picture cases. Phase A builds the frame and empty slots; phase B fills the slots in parallel; phase C tests the whole app.

**Tech Stack:** Kotlin 2.1.0 on JVM 17, Gradle 8.9, Compose Multiplatform 1.8.2 (Gradle plugin `org.jetbrains.compose`, `compose.desktop.currentOs`, `compose.material3`, `compose.desktop.uiTestJUnit4`) with the Kotlin Compose compiler plugin 2.1.0 that the repository already declares, `org.jetbrains.compose.material:material-icons-extended:1.7.3`, `org.jetbrains:markdown-jvm:0.7.18`, kotlinx-coroutines 1.9.0 (`core`, `swing`, `test`), kotlinx-serialization-json 1.7.3, JUnit 4.13.2. Fonts Heebo and JetBrains Mono (OFL 1.1) as files in the module.

Versions, and what is proven:

| Thing | Version | Proven how |
|---|---|---|
| `org.jetbrains.compose` plugin | 1.8.2 | On Maven Central. JetBrains' docs: Compose Multiplatform 1.8.0 needs Kotlin 2.1.0 or newer. |
| `org.jetbrains.compose.material3:material3` | 1.8.2 | On Maven Central. |
| `material-icons-extended` | 1.7.3 | On Maven Central; it is the last release of that artifact. |
| `org.jetbrains:markdown-jvm` | 0.7.18 | On Maven Central; built on Kotlin stdlib 2.0.0. |
| `kotlinx-coroutines-swing` | 1.9.0 | On Maven Central. |
| `ui-desktop` 1.8.2 pulls kotlin-stdlib 2.1.21 and skiko 0.9.4.2 | | Read from its POM. Only `:desktop`'s own classpath gets the newer stdlib. |
| The plugin beside AGP 8.7.3 on Gradle 8.9 | | **Not proven.** Task A1 step 1. |
| `runDesktopComposeUiTest`, `captureToImage`, `mainClock.autoAdvance`, `ImageComposeScene` at 1.8.2 | | **Not proven.** Task A1 step 4. |
| Rendering with no display on Linux (CI) | | **Not proven, and this plan cannot prove it** (the build machine is Windows). See "For the report". |
| Heebo as static weight files, the desktop font loader | | **Not proven.** Task A2 step 2. |
| Drag and drop of files into a Compose window at 1.8.2 | | **Not proven.** Task B7 step 1. |
| LRI/PDI isolates and per-paragraph direction in Skia text | | **Not proven.** Task A2 step 5. |

**Spec:** `docs/design/mike-desktop/DESIGN.md` and `docs/design/mike-desktop/mockups/01…15`, `docs/superpowers/specs/2026-12-07-mike-node-contract-design.md` (amendments 1 to 11 and "Testability rules"), `docs/superpowers/plans/2026-12-07-desktop-stage2-roadmap.md` ("For 2D Desktop UI"). Facts with file and line, the full list of 179 screen states (ids like `L06`, `K14`) and the 57 interaction rules: `.superpowers/sdd/2d-facts.md` in the main checkout (the dispatch gives its absolute path). This plan names states and rules by the ids of that file.

## Rulings this plan is built on

These settle what the design and the specs left open. They are decided; do not reopen them. If one turns out to be impossible, stop and report.

1. **Compose Multiplatform 1.8.2, declared `apply false` in the root build and applied only in `:desktop`.** — It is the newest line whose floor is the repository's Kotlin 2.1.0; newer lines need a newer Kotlin, and no existing version may change. — If it cannot live beside AGP 8.7.3 (task A1 finds out in its first hour), the choices are a separate Gradle build that includes `:node-contract` and `:node-testkit` as a composite, or an older Compose line; the architect picks, nothing else in this plan changes.
2. **(Narrows the brief.) `:desktop` main code depends on `:node-contract` only. `:node-testkit` is a test dependency.** The picture cases, the UI tests and the sample window live in the test source set; `runSample` and `renderScreens` are `JavaExec` tasks on the test classpath. — Main code then cannot lean on anything only the fake has (`setChat`, `performed`), so plan 2E can put the real node in with no change to a screen. — A "sample mode" inside the shipped app would need one dependency line moved in 2E.
3. **Every overlay is drawn by the app itself, in one layer above the shell, in the same composition:** menus, popovers, dialogs, the palette, toasts, tooltips. No platform `Popup`, `Dialog` or `DropdownMenu`. — A platform popup is a second root: it does not appear in a captured image, its place in a right-to-left window is not ours to decide, and whether it is open hides inside it. — We write placement beside an anchor, closing on an outside click, and the focus trap ourselves (task A5).
4. **Nothing a picture needs is hidden in `remember`.** Which menu is open, the row being renamed, the selected step, the find bar, the text in the composer, "Show all" on a card: all in `AppState`. `remember` is for scroll positions and animations only. — Otherwise 179 states cannot be rendered without scripted clicks. — More state passes through parameters.
5. **Strings are Kotlin, not resource files.** One interface per group with an English and a Hebrew object; the language is a parameter of the theme, so one JVM renders both. Texts with a number in them are functions. — Compose resources in a plain `kotlin("jvm")` module are not proven, and the JVM default locale cannot be switched per picture. — A translator edits Kotlin files.
6. **(Confirmed.) The phone's right-to-left text rules move to a new module `:text-rules`** with no dependency: `RLM`, `containsRtl`, `endsRtl`, `withRtlLines`, `rtlLineStarts`, `keepListsTogether`, `bindNumbersToLabels` of `ui-logic/.../ChatRows.kt`, with their tests. Same package (`dev.androidagent.uilogic`), so no import changes in `:app`; `:ui-logic` gets `api(project(":text-rules"))`. — These rules were tuned on real Hebrew chats; a copy in `:desktop` would drift, and `:desktop` may not depend on `:ui-logic` (it brings `:core`, and its `Delivery` clashes with the contract's). — Three phone files are touched by a move with no change of behaviour. No other function of `:ui-logic` is used: the rest take `:core` types, or repeat what the contract already decides.
7. **Markdown is our own Compose renderer over the JetBrains Markdown parser (GFM).** — Find-in-chat must highlight inside a reply, each paragraph needs its own direction, code must stay left-to-right with a Copy header, and a reply arrives in pieces; no ready renderer gives all four. — About one task of work (B3). No network request is ever made from message content: an image in Markdown is drawn as its alt text and link.
8. **Icons come from one object, `MikeIcons`,** backed by Material Icons Extended (Outlined, and AutoMirrored for the icons that flip). — The design's Material Symbols set has no maintained Compose desktop artifact. — Shapes differ slightly from the mockups; one file changes if the set is replaced.
9. **No image goldens.** Pictures are rendered for people and QA agents to read; what must not break is pinned by tests on the semantics tree and on the intents sent. — Font rasterising differs between Windows and Linux, so pixel comparisons fail for no reason. — A visual regression is caught by a reviewer, not by CI.
10. **`DESIGN.md` wins over the mockups; mockup CSS fills what `DESIGN.md` does not give** (sizes of facts §3.5, the mockup-only tokens of §3.2). Where they disagree on words: the permission is `Ask first` on the chip and in the menu; the run pill says `Waiting for approval`, `Asks you`, `Waiting for your answer`; the button is `Allow for this chat`; a user bubble has padding 12/16; the update pill is `accent` text on `done-bg`; the list footer says `5 h · 62% left · week 81%`, each part made from `windowMinutes` of a usage window; the note under notifications is `Only when Mike is not in front`.
11. **Where the contract cannot hold what the design draws, the UI draws what the contract has and nothing more:**
    - Delete: a dialog, then `DeleteChat` at once, then the toast `Chat deleted`. No `Undo`.
    - Remove from the queue: `CancelQueued` at once. No `Undo` (a delayed intent could let the item run).
    - The note after a stop has no counts: `Stopped by you. Steps that already ran are not undone.`
    - One approval or question at a time: no `1 of 3`, no `Back`, no multi-choice, no `Recommended`.
    - An activity group's header is `N steps` (`1 step`); the Activity tab lists the chat's `TOOL` messages, and a selected step shows its full text in the mono font, left-to-right, with `Copy`. No exit chip, no diff.
    - `Retry` on a failed turn sends `Submit` with the text of the last user message; it is hidden when that message had attachments.
    - `RunResult.UNCERTAIN` draws `Ended. The outcome of the last step is unknown.` with `Copy details`. No `Restart Codex`.
    - A download shows a percentage, not megabytes. Usage is per engine, not per account.
    - `Mark all read` sends one `MarkSeen` per unread chat.
    - No offline bar.
12. **(Narrows the brief's list.) Engines other than `CODEX` and `CLAUDE` are not offered anywhere** (pickers, settings, first run). A chat that already has another engine shows that engine's name from the contract in neutral colour, and its composer shows what `ComposerState` says. Node phases `STARTING`, `FAILED` and `UNKNOWN` have no design: they are one centred state in the chat area (`Starting Mike…`; `Mike could not start` with `problem` and `Copy details`; `Mike is in a state this version does not know`), with the list hidden.
13. **Settings pages are the design's ten, minus Advanced** (its content is not specified; plan 2E owns it). `OpenSettings(page)` maps: general → General; engines, accounts → Engines and accounts; memory → Memory; devices → Devices; about → About and updates; anything else → General.
14. **The operating system is behind interfaces, each with a fake:** `Platform` (pick a folder, pick files, show in Explorer, open a link), `SystemLook` (theme, text scale, reduced motion, language), `Notifier`, `UiPrefsStore`. What a notification says and when (DESIGN §7) is pure logic in this plan; showing one, the tray icon, the taskbar and opening a terminal are plan 2E.
15. **Hebrew buttons are action nouns, not commands** (שליחה, עצירה, אישור, דחייה, העתקה, ביטול), so no text addresses the user as a man or a woman. Product and model names stay in Latin letters. The glossary in task A2 is a draft the user approves once; every group uses it.

## Global Constraints

- The phone app and the Android build behave exactly as before. No version of an existing dependency or plugin changes. This plan touches existing modules in three places only: one new plugin line in the root `build.gradle.kts` (task A1), the move of ruling 6 (task A3), and additions to `:node-testkit` (task A8), where no existing test is edited.
- `:desktop` is a JVM module, package `dev.androidagent.desktop`. Main code depends on `:node-contract`, and on `:text-rules` if ruling 6 stands. It never names a type of `:core`, `:ui-logic`, `:store-jvm` or `:runtime-desktop`.
- The UI computes nothing the contract already carries. What the user may do comes only from `ComposerState` (`canSubmit`, `canStop`, `choices`, `forced`, `blocked`, `answersRequest`, …), never from `RunView`. Sections of the list come from `needsYou` and `inProgress`, never from `status`.
- Every enum of the contract has `UNKNOWN`, and message roles and states are strings: every `when` has a neutral branch that draws something plain and offers nothing.
- An intent id is a fresh random UUID made by the UI. Intents are performed one after another, in order. Never read state right after `perform`: wait for the flow.
- Every time and every "x minutes ago" comes from `AppEnvironment.clock` and `AppEnvironment.zone`. No `System.currentTimeMillis()`, no `ZoneId.systemDefault()`, no `Locale.getDefault()` in main code outside the default values of `AppEnvironment`.
- Text the user reads is a member of a strings interface, in English and Hebrew, from the first commit of a file. Text that comes from the node (`Refused.message`, `RuntimeView.message`, `ApprovalCard.title` and `summary`, `RunView.status`, `problem`) is shown as it is, in English, with left-to-right direction.
- No text says or hints that a stop took back what already ran. The words cancelled and reverted (בוטל, שוחזר, הוחזר) never appear in a text about a stop, and undone appears only in the design's own sentence `Steps that already ran are not undone.` (Hebrew: say that what already ran stays as it is). "Forbidden word" in a test name below means this rule.
- No test starts a real engine, signs in or out of anything, opens a real window, shows a real file dialog, or reads or writes anything under `%USERPROFILE%\.codex`, `%USERPROFILE%\.claude` or the user's Mike folder. Tests use `FakePlatform`, `FakeSystemLook`, `RecordingNotifier` and a temporary folder.
- Tests run with `java.awt.headless=true` and must pass on Linux too.
- Paths with spaces and Hebrew letters must work everywhere.
- Every source file starts with the repository's licence header (copy it from `core/src/main/kotlin/dev/androidagent/core/Contracts.kt`).
- Build with `JAVA_HOME=C:\Program Files\Android\Android Studio\jbr`, `gradlew.bat`, `--no-daemon`. Wait for every build in the foreground.
- Do not edit `.github/workflows/android.yml`, `AGENTS.md`, `docs/ARCHITECTURE.md` or `PROGRESS.md`: other work is changing them. Put what belongs there in your report; the architect adds it at merge.
- In `settings.gradle.kts` add one new last line, `include(":desktop")` (task A1), and, if ruling 6 stands, one more after it, `include(":text-rules")` (task A3). Change no other line of it.
- Commits: conventional messages, no `git commit -s`, files staged by path, ending with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and `Signed-off-by: Claude Opus 5.5 <noreply@anthropic.com>`. No push, no pull request.

## Review Focus

1. A Hebrew sentence holding an English path, a command and a number: the words read in the right order, code stays left-to-right, the window is mirrored, and the icons that must flip do. (Task A2 `BidiTest`, task B3 `MarkdownDirectionTest`, task A7 `ShellLayoutTest`.)
2. A value this build does not know (an enum's `UNKNOWN`, a role or state string never seen): a plain neutral drawing, no crash, and no button the composer state does not allow. (Task A8 `edgeCases`, task C3 `UnknownValuesTest`.)
3. State arrives while the user types: a card never takes the focus from a composer with text in it; a refused `Submit` brings the draft back only if the user has not typed since; a `SaveDraft` never lands after its `Submit`. (Task B7 `DraftSyncTest`, task C1 `SendingRulesTest`, task C2 `CardFocusTest`.)
4. A 640-wide window, and 200 % zoom: every action is still reachable and no text is cut off without `…`. (Task A7 `ShellLayoutTest`, task C4 `NothingLostTest`.)
5. The node changes under an open surface: a chat is deleted elsewhere while its menu, its dialog or its pane is open; a pending model pick lands while the model menu is open; an approval is answered elsewhere while its card has the focus. The surface closes or redraws, and no intent is sent for a thing that is gone. (Task C3 `StaleSurfaceTest`.)

## How the work is split

- **Phase A, tasks A1 to A8, one implementer at a time, in this order.** A8 owns only files of `:node-testkit` and may run beside A2 to A6 in its own checkout; it must be merged before A7 ends.
- **Phase B, tasks B1 to B13, in parallel,** each in its own checkout branched from the commit that ends phase A. Each task owns the files named in it and edits no other file. So the thirteen branches merge in any order with no conflict; the architect merges them, runs the gate, and renders all pictures once.
- **Phase C, tasks C1 to C4, one at a time,** on the merged result. They add whole-app tests and fix what the tests and the pictures show, in any file of `:desktop`.

The gate, run at the end of phase A, after the phase-B merge and at the end of phase C:

```
gradlew.bat :desktop:test :node-contract:test :node-testkit:test :ui-logic:test :ui-logic:animalsnifferMain :app:testDevDebugUnitTest :app:assembleDevDebug :app:lintDevDebug --no-daemon
```

plus `:text-rules:test :text-rules:animalsnifferMain` if ruling 6 stands, and `git diff --check`.

---

## Phase A

### Task A1: The module, and proof that it can live in this build

**Files:**
- Modify: `build.gradle.kts` (root; one new line in `plugins {}`), `settings.gradle.kts` (one line, see Global Constraints)
- Create: `desktop/build.gradle.kts`
- Create: `desktop/src/main/kotlin/dev/androidagent/desktop/Probe.kt` (deleted again in task A7)
- Test: `desktop/src/test/kotlin/dev/androidagent/desktop/testing/UiHarness.kt`, `desktop/src/test/kotlin/dev/androidagent/desktop/BuildProofTest.kt`

**Interfaces:**
- Consumes: nothing of this repository yet.
- Produces (test source set; every later task draws and tests only through these):

```kotlin
/** A picture of [content] at [widthPx] x [heightPx] and [density], after effects and flows have settled, with all animation frozen at time 0. */
fun renderToPng(widthPx: Int, heightPx: Int, density: Float = 1f, content: @Composable () -> Unit): ByteArray

/** A UI test with no window: virtual time, a virtual clock for animations. [advance] moves both clocks together. */
fun uiTest(widthPx: Int = 1440, heightPx: Int = 900, density: Float = 1f, block: UiTest.() -> Unit)
interface UiTest {                      // wraps the Compose test scope that step 4 proves
    fun setContent(content: @Composable () -> Unit)
    val compose: androidx.compose.ui.test.ComposeUiTest
    val scope: kotlinx.coroutines.CoroutineScope      // give this to a ScriptedNode; its delays run on virtual time
    fun advance(millis: Long)                         // node time and animation time together, then idle
    fun png(): ByteArray                              // the current picture, for a failing test's report
}
```

- [ ] **Step 1: Prove the plugin can be declared.** First look the versions of the Tech Stack table up on Maven Central again; if one has gone, stop and report. Add `id("org.jetbrains.compose") version "1.8.2" apply false` to the root `plugins {}` block, after the Kotlin lines. Touch nothing else. Run `gradlew.bat :app:assembleDevDebug :app:lintDevDebug :core:test :ui-logic:test --no-daemon`; expected: BUILD SUCCESSFUL, with the same task outcomes as before the line. **If it fails because of the new line, undo the line, stop, and report the exact error: do not change any version to get past it.**
- [ ] **Step 2: The module.** `desktop/build.gradle.kts`: `kotlin("jvm")`, `kotlin("plugin.compose")`, `kotlin("plugin.serialization")`, `id("org.jetbrains.compose")`; JVM 17 as in `node-testkit/build.gradle.kts`; `implementation(project(":node-contract"))`, `compose.desktop.currentOs`, `compose.material3`, the icons and Markdown artifacts and `kotlinx-coroutines-swing` and `kotlinx-serialization-json` at the versions of the Tech Stack table; `testImplementation(project(":node-testkit"))`, `compose.desktop.uiTestJUnit4`, JUnit 4.13.2, `kotlinx-coroutines-test:1.9.0`. `tasks.test { systemProperty("java.awt.headless", "true"); maxHeapSize = "2g" }`. No `compose.desktop { application { … } }` block: packaging is plan 2E. Add the `settings.gradle.kts` line. `Probe.kt`: one composable that draws a Material 3 `Text("Mike שלום")` on a coloured box. Run `gradlew.bat :desktop:compileKotlin --no-daemon`; expected: BUILD SUCCESSFUL.
- [ ] **Step 3: Check the classpaths did not move.** Run `gradlew.bat :app:dependencies --configuration devDebugRuntimeClasspath --no-daemon` before and after steps 1 and 2 (use `git stash` for "before") and compare the two outputs; expected: identical. Put the comparison result in the report.
- [ ] **Step 4: Prove drawing and testing with no window.** Read the Compose Multiplatform 1.8 pages on desktop UI testing and on `ImageComposeScene` first. Write `UiHarness.kt`. Prefer `runDesktopComposeUiTest(width, height)` with `mainClock.autoAdvance = false` and `onRoot().captureToImage()`; if a piece does not exist at 1.8.2, use `ImageComposeScene` rendered for several frames until two frames in a row are equal. The kotlinx test scheduler behind `scope` and the Compose clock are two clocks: `advance` must move both and then wait for idle. Failing tests first (`BuildProofTest`):
  - `a composable renders to a picture`: `renderToPng(400, 200) { Probe() }` decodes as a 400×200 PNG with more than 2 different colours.
  - `a test finds a node by tag and clicks it`: a button with `testTag("probe:button")` that adds 1 to a counter text; after `performClick()` the text is `1`.
  - `time stands still until it is advanced`: a `LaunchedEffect` that sets a text after `delay(150)`; the text is unset after `advance(149)` and set after `advance(1)`.
  - `an endless animation does not hang a test or change a picture`: a composable with `rememberInfiniteTransition`; `renderToPng` returns, and two calls give equal bytes.
  - `a flow value reaches the picture`: a `MutableStateFlow` collected with `collectAsState`, set to a new value from the test; the new text is found after `advance(0)`.
- [ ] **Step 5: Run `gradlew.bat :desktop:test --no-daemon`; expected: PASS. Run the full gate of "How the work is split"; expected: PASS.** In the report: which of the APIs named in step 4 exist at 1.8.2 and which the harness uses; the wall time of `:desktop:test`.
- [ ] **Step 6: Commit** — `build(desktop): Compose Multiplatform module beside the Android build`.

---

### Task A2: Tokens, fonts, themes, icons, strings, direction

**Files:**
- Create: `desktop/src/main/kotlin/dev/androidagent/desktop/theme/Colors.kt`, `Type.kt`, `Dimens.kt`, `Motion.kt`, `Fonts.kt`, `MikeTheme.kt`, `MikeIcons.kt`
- Create: `desktop/src/main/kotlin/dev/androidagent/desktop/text/Strings.kt`, `CoreStrings.kt`, `Bidi.kt`, `Formats.kt`
- Create: `desktop/src/main/resources/fonts/` (font files, `OFL-Heebo.txt`, `OFL-JetBrainsMono.txt`, `SOURCES.txt`)
- Test: `desktop/src/test/kotlin/dev/androidagent/desktop/theme/ColorsTest.kt`, `FontsTest.kt`, `desktop/src/test/kotlin/dev/androidagent/desktop/text/StringsTest.kt`, `BidiTest.kt`, `FormatsTest.kt`

**Interfaces:**
- Consumes: `UiHarness` of task A1.
- Produces:

```kotlin
enum class ThemeMode { DARK, LIGHT }
enum class Language(val rtl: Boolean) { ENGLISH(false), HEBREW(true) }

/** Every colour of DESIGN §10.1 and the mockup-only tokens of facts §3.2, by the design's names. */
class MikeColors(/* one val per token */) { companion object { val Dark: MikeColors; val Light: MikeColors } }
object MikeType     // one TextStyle per row of DESIGN §10.2, each with TextDirection.Content
object MikeDimens   // spacing 2..56, radii 6/8/12/16/20/full, the sizes of facts §3.5 by name
object MikeMotion   // the durations of DESIGN §10.4
object MikeIcons    // one val per icon the design names; `mirrored` ones flip in a right-to-left layout

@Composable fun MikeTheme(
    mode: ThemeMode, language: Language,
    scale: Float = 1f,                 // 0.8 to 2.0: multiplies the density
    reducedMotion: Boolean = false,    // true: no pulse, no slide, spinners become still glyphs
    content: @Composable () -> Unit,
)
val LocalMikeColors: ProvidableCompositionLocal<MikeColors>
val LocalReducedMotion: ProvidableCompositionLocal<Boolean>
val LocalStrings: ProvidableCompositionLocal<MikeStrings>

/** One member per group; phase A makes every group's interface empty, phase B fills it. */
class MikeStrings(val language: Language, val core: CoreStrings /*, val list: ListStrings, … added in task A7 */)

object Bidi {
    fun ltr(text: String): String        // wrapped in LRI … PDI: code, paths, commands, keys, node text
    fun auto(text: String): String       // wrapped in FSI … PDI: a title or a name of unknown direction
    fun middle(text: String, max: Int): String   // shortened in the middle with …, before any wrapping
}
class Formats(val language: Language, val zone: ZoneId) {
    fun clock(atMillis: Long): String                       // 14:20
    fun resetTime(atMillis: Long, nowMillis: Long): String  // 14:20 today, else a short day and time
    fun ago(atMillis: Long, nowMillis: Long): String        // now, 12 min, 3 h, yesterday, a short date
    fun elapsed(millis: Long): String                       // 3:12, 1:03:12
    fun percent(fraction: Double): String
    fun size(bytes: Long): String                           // 48 KB
    fun tokens(count: Long): String                         // 241k
}
```

The Hebrew glossary every group uses (a draft; the user approves it once): Needs you צריך אותך · Working עובד · Pinned מוצמדים · Today היום · Yesterday אתמול · This week השבוע · Earlier מוקדם יותר · chat צ'אט · New chat צ'אט חדש · Send שליחה · Steer הכוונה · Queue לתור · Up next הבאים בתור · Stop עצירה · Stop all עצירת הכול · Allow אישור · Deny דחייה · Allow for this chat אישור לצ'אט הזה · Ask first לשאול קודם · Full access גישה מלאה · Activity פעילות · Files קבצים · Details פרטים · Settings הגדרות · Resume המשך · Clear ניקוי · Copy העתקה · Copied הועתק · Cancel ביטול · Done הושלם · Failed נכשל · Stopped נעצר · Starting… מתחיל… · Stopping… עוצר… · Joins the running turn מצטרף לריצה הנוכחית · Runs after this turn ירוץ אחרי הריצה הזאת. It lives in `CoreStrings` so that a group reuses the member instead of writing the word again.

- [ ] **Step 1: Failing tests for the tokens** (`ColorsTest`): `every dark and light colour is the design's hex` (a table in the test copied from facts §3.1 and §3.2, compared token by token); `text on its ground reaches 4.5 to 1` for the pairs DESIGN §12 names, in both themes; `no token is the same in both themes by accident` (allow-list for the ones the design keeps equal). Implement `Colors.kt`, `Dimens.kt`, `Motion.kt`, `Type.kt` from facts §3.1 to §3.5 (where §3.6 lists a disagreement, ruling 10 decides). Run; expected: PASS.
- [ ] **Step 2: The fonts.** Fetch Heebo and JetBrains Mono from their own repositories (Google Fonts or the Heebo project; the JetBrains Mono release page). Prefer static files for weights 400, 500 and 600 of Heebo and 400 and 500 of JetBrains Mono. Record in `SOURCES.txt`, for each file: the URL, the version, the sha256. Add both licence texts. Failing tests (`FontsTest`): `every font file loads from the classpath`; `Hebrew and Latin letters come from Heebo` (render `שלום Mike` with the family and with the platform default family at a size where they differ; the pictures differ); `weights 400 and 600 differ` (same word, two weights, pictures differ: this is what fails when a variable file ignores the weight); `the mono family has equal advance for i and W`. Implement `Fonts.kt`. Run; expected: PASS.
- [ ] **Step 3: The theme.** `MikeTheme` provides the colours, `LocalLayoutDirection` from `language.rtl`, a density multiplied by `scale`, a Material 3 colour scheme filled from the tokens (so a stray Material component is not purple), `LocalStrings`, `LocalReducedMotion`. Failing tests: `Hebrew sets a right-to-left layout`, `scale 2 doubles a 100 dp box in the picture`, `a Material surface inside the theme has the design's ground colour`. Run; expected: PASS after implementing.
- [ ] **Step 4: Strings.** `CoreStrings` (interface, `CoreStringsEn`, `CoreStringsHe`): the glossary above, the words of facts §4.4 that more than one group uses (button words, statuses, day names), and count functions (`chats(n)`, `steps(n)`, `messages(n)`, `needYou(n)`), with Hebrew singular, dual where natural, and plural. `MikeStrings.of(language)`. Failing tests (`StringsTest`, written so that task A7 can pass every group's strings through them): `no member is blank` (by reflection over every `String` property and over every function called with 0, 1, 2, 3 and 11); `Hebrew differs from English` except an allow-list (`Mike`, `Codex`, `Claude`, key names); `Hebrew holds no Latin letters outside the allow-list and what Bidi.ltr wraps`; `no text holds a forbidden word` (cancelled, reverted, בוטל, שוחזר, הוחזר anywhere; undone outside the sentence `Steps that already ran are not undone.`; the button word `Cancel` is allowed); `no English text ends with a space or has two spaces`. Run; expected: PASS after implementing.
- [ ] **Step 5: Direction and formats.** Read how Skia paragraphs treat U+2066 to U+2069 first; then failing tests (`BidiTest`, by picture and by text layout result, not by string equality alone): `a path inside a Hebrew line keeps its order` (lay out `קובץ ` + `ltr("C:\\Users\\me\\a b\\x.kt")` + ` נשמר` right-to-left; the bounding box of `C:` is to the left of the box of `x.kt`, and both are between the two Hebrew words); `an English title in a Hebrew window starts at the right edge but reads left to right`; `middle keeps both ends` (`middle("C:\\Users\\me\\projects\\recipe-box\\src\\main", 24)` starts with `C:\`, ends with `main`, has one `…`, length ≤ 24; text shorter than `max` is unchanged; a surrogate pair is never split); `a Hebrew paragraph and an English paragraph in one column align to opposite edges` (`TextDirection.Content`). `FormatsTest`: each function, in both languages, at `nowMillis = 1_765_800_000_000` in zone `UTC`, with the expected text written in the test (for example `ago(now - 12 min)` is `12 min` and `12 דק׳`; `resetTime` of a time tomorrow names the day). Run; expected: PASS after implementing. If isolates do not work in Skia text at this version, stop and report with the failing picture.
- [ ] **Step 6: Run `gradlew.bat :desktop:test --no-daemon`; expected: PASS. Commit** — `feat(desktop): design tokens, fonts, themes and the strings framework`.

---

### Task A3: The right-to-left text rules in a module of their own

Ruling 6 is confirmed: this task is done as written.

**Files:**
- Modify: `settings.gradle.kts` (one line), `ui-logic/build.gradle.kts` (one `api` line), `ui-logic/src/main/kotlin/dev/androidagent/uilogic/ChatRows.kt` (the seven declarations leave), `ui-logic/src/test/kotlin/dev/androidagent/uilogic/ChatRowsTest.kt` (their tests leave), `desktop/build.gradle.kts` (one `implementation` line)
- Create: `text-rules/build.gradle.kts`, `text-rules/src/main/kotlin/dev/androidagent/uilogic/RtlText.kt`, `text-rules/src/test/kotlin/dev/androidagent/uilogic/RtlTextTest.kt`

**Interfaces:**
- Produces, in package `dev.androidagent.uilogic`, with bodies moved unchanged: `const val RLM`, `fun containsRtl(text: String): Boolean` (now public), `fun endsRtl`, `fun withRtlLines`, `fun rtlLineStarts`, `fun keepListsTogether`, `fun bindNumbersToLabels`, each with the signature it has today.

- [ ] **Step 1: Read `ChatRows.kt` lines 216 to 312 and find every private helper and regex the seven declarations use.** One used only by them moves; one also used by code that stays is copied, and the copy in `:text-rules` becomes private.
- [ ] **Step 2: The module.** `text-rules/build.gradle.kts` in the shape of `ui-logic/build.gradle.kts` (the same Animal Sniffer set-up, because this module ships in the APK), with no project dependency. Move the code and the test methods that test only these functions; do not change an assertion. Add `api(project(":text-rules"))` to `:ui-logic` and `implementation(project(":text-rules"))` to `:desktop`.
- [ ] **Step 3: Run `gradlew.bat :text-rules:test :text-rules:animalsnifferMain :ui-logic:test :ui-logic:animalsnifferMain :app:testDevDebugUnitTest :app:assembleDevDebug :app:lintDevDebug :app:assembleDevDebugAndroidTest --no-daemon`; expected: PASS, and the number of test methods in `:text-rules` plus `:ui-logic` equals the number `:ui-logic` had before.** No file under `app/` changes: if one must, stop and report.
- [ ] **Step 4: Commit** — `refactor(text-rules): move the right-to-left text rules out of ui-logic`.

---

### Task A4: The gallery of screen cases and `renderScreens`

**Files:**
- Modify: `desktop/build.gradle.kts` (two tasks)
- Create (test source set): `desktop/src/test/kotlin/dev/androidagent/desktop/gallery/ScreenCase.kt`, `Gallery.kt`, `RenderScreens.kt`, `Inventory.kt`, `cases/ThemeCases.kt`
- Test: `desktop/src/test/kotlin/dev/androidagent/desktop/gallery/GalleryTest.kt`

**Interfaces:**
- Consumes: `UiHarness`, `MikeTheme`.
- Produces:

```kotlin
sealed interface Frame {
    data object Window : Frame                               // 1440x900 and 640x900
    data class Part(val wide: DpSize, val narrow: DpSize) : Frame   // a region or a card drawn alone
}
class ScreenCase(
    val id: String,                    // "<group>/<kebab-name>", e.g. "list/row-approval"
    val states: List<String>,          // the inventory ids it shows, e.g. listOf("L06")
    val look: List<String>,            // what a reviewer must see, one short line each; never empty
    val frame: Frame = Frame.Window,
    val extraSizes: List<DpSize> = emptyList(),
    val content: @Composable CaseScope.() -> Unit,
)
interface CaseScope { val mode: ThemeMode; val language: Language; val wide: Boolean }

object Gallery { val all: List<ScreenCase> }               // the sum of every group's list
object Inventory {                                          // every id of facts §1, 179 of them
    val owner: Map<String, String>                          // id -> group, e.g. "L06" -> "list"
    val leftOut: Map<String, String>                        // id -> why, the ids of "Left for later plans"
}
```

`renderScreens` is a `JavaExec` task on the test runtime classpath. It writes `desktop/build/screens/<group>/<name>/<dark|light>-<en|he>-<wide|narrow>.png` (extra sizes as `…-<w>x<h>.png`), one `index.html` per group that shows each case's eight pictures beside its `look` lines, a top `index.html`, and `manifest.json` (`id`, `states`, `look`, files). `-Pscreens=<prefix>` renders only the cases whose id starts with the prefix. It prints the number of pictures and fails if a case throws. (Task A7 gives a case the app, a node and an `AppState`; this task needs only `content`.)

- [ ] **Step 1: Failing tests** (`GalleryTest`):
  - `case ids are unique and well formed` (`^[a-z]+/[a-z0-9-]+$`).
  - `every case names at least one thing to look at`.
  - `every state id a case names exists in the inventory`.
  - `the inventory has 179 ids, each with an owner or a reason for being left out, never both`.
  - `a group that has cases covers every id it owns` (for each owner with at least one case in `Gallery.all`: the union of `states` of its cases holds every id of `Inventory.owner` with that value). An owner with no case yet passes: that is phase A.
  - `every case renders in dark English wide and in light Hebrew narrow` (not blank: more than 2 colours; same size as asked).
  - `two renders of one case are equal` (run on `ThemeCases`).
- [ ] **Step 2: Implement.** `Inventory.owner` from the "States" line of each phase-B task of this plan; `leftOut` from "Left for later plans". `ThemeCases`: `theme/colours` (a swatch of every token with its name), `theme/type` (every style with one English and one Hebrew sample line), `theme/icons` (every icon, mirrored ones marked). Run; expected: PASS.
- [ ] **Step 3: Run `gradlew.bat :desktop:renderScreens --no-daemon`; expected: 24 pictures and three HTML files under `desktop/build/screens`.** Open four of the pictures with your file reader and check: the Hebrew type sample is right-aligned and reads correctly; the light and dark swatches differ; no letter is a missing-glyph box. Put what you saw in the report.
- [ ] **Step 4: Commit** — `test(desktop): the gallery of screen cases and the renderScreens task`.

---

### Task A5: The shared components and the overlay layer

**Files:**
- Create: `desktop/src/main/kotlin/dev/androidagent/desktop/components/` — `Buttons.kt`, `Chips.kt`, `Fields.kt`, `Lists.kt`, `Glyphs.kt`, `KeyCap.kt`, `Scroll.kt`, `Focus.kt`, `Overlay.kt`, `Menu.kt`, `DialogFrame.kt`, `Toast.kt`, `Tooltip.kt`, `Tabs.kt`, `Switches.kt`, `ComponentTags.kt`
- Test: `desktop/src/test/kotlin/dev/androidagent/desktop/components/OverlayTest.kt`, `MenuTest.kt`, `DialogFrameTest.kt`, `FocusTest.kt`, `ButtonsTest.kt`; `desktop/src/test/kotlin/dev/androidagent/desktop/gallery/cases/ComponentCases.kt`

**Interfaces:**
- Consumes: the theme, strings and `Bidi` of task A2; `ScreenCase` of task A4.
- Produces (sizes, radii and colours from DESIGN §11 and facts §3.5; states: rest, hover, pressed, focused, disabled):

```kotlin
@Composable fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, key: String? = null)
@Composable fun QuietButton(...)   @Composable fun DangerButton(...)   @Composable fun IconButton(icon, label: String, onClick, ...)  // label is the accessible name and the tooltip
@Composable fun Chip(text: String, onClick: (() -> Unit)?, leading: ImageVector? = null, selected: Boolean = false, ...)
@Composable fun MikeTextField(value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit, placeholder: String, ...)   // text direction by content
@Composable fun StatusGlyph(status: ChatStatus, ...)      // the glyph table of DESIGN §4.1; UNKNOWN is a plain dot; pulse and spin stop under reduced motion
@Composable fun KeyCap(keys: String)                      // always left-to-right
@Composable fun ScrollArea(...)                           // with the design's thin scrollbar on the end edge
fun Modifier.focusRing(): Modifier                        // 2 dp `focus`, 2 dp gap, shown for keyboard focus
@Composable fun Tabs(...)   @Composable fun Toggle(...)   @Composable fun Checkbox(...)   @Composable fun RadioRow(...)   @Composable fun Select(...)

/** The one layer above the shell. Things drawn through it sit above everything, in the same composition. */
@Composable fun OverlayHost(content: @Composable () -> Unit)
/** Draws [content] beside the node tagged [anchorTag]: below it, start edges aligned, moved to stay inside the window, mirrored in right-to-left. */
@Composable fun Anchored(anchorTag: String, onDismiss: () -> Unit, content: @Composable () -> Unit)
@Composable fun Menu(items: List<MenuItem>, onDismiss: () -> Unit, ...)       // arrows, Home, End, type-ahead, Enter, Esc; a disabled item is skipped
class MenuItem(val text: String, val onClick: () -> Unit, val key: String? = null, val icon: ImageVector? = null, val enabled: Boolean = true, val danger: Boolean = false, val checked: Boolean? = null, val note: String? = null)
@Composable fun DialogFrame(title: String, onDismiss: () -> Unit, primary: DialogAction, secondary: DialogAction? = null, destructive: Boolean = false, content: @Composable () -> Unit)
@Composable fun ToastStack(toasts: List<ToastModel>, onAction: (ToastModel) -> Unit)
```

- [ ] **Step 1: Failing tests.**
  - `OverlayTest`: `an anchored surface opens below its anchor and inside the window` (anchor at the bottom edge: the surface opens above); `in a right-to-left window it aligns to the anchor's right edge`; `a click outside calls onDismiss and does not reach what is under it`; `Esc calls onDismiss`; `the surface is in the same root as the shell` (`onAllNodes(isRoot())` has one node while it is open).
  - `MenuTest`: `Down and Up move over enabled items and wrap`; `typing a letter moves to the next item starting with it`; `Enter runs the focused item and closes`; `the focus returns to the node that had it before the menu opened`.
  - `DialogFrameTest`: `Enter runs the primary action, Esc the dismiss`; `a destructive dialog opens with the focus on the secondary action`; `Tab stays inside the dialog`; `the dialog has the Dialog role and its title as its name`.
  - `FocusTest`: `the ring shows for keyboard focus and not after a mouse click`.
  - `ButtonsTest`: `a disabled button does not call onClick and says so in semantics`; `an icon button's name is its label`.
- [ ] **Step 2: Implement. Run; expected: PASS.**
- [ ] **Step 3: `ComponentCases`** (`components/…`, `Frame.Part`): every component in every state on one sheet each; a menu open with a checked, a disabled, a danger and a noted item; a dialog and a destructive dialog; a toast stack of three; a tooltip. Run `gradlew.bat :desktop:renderScreens -Pscreens=components --no-daemon`, open the Hebrew pictures and check: text starts at the right, chevrons point the other way, key caps still read left to right.
- [ ] **Step 4: Run `gradlew.bat :desktop:test --no-daemon`; expected: PASS. Commit** — `feat(desktop): shared components and the overlay layer`.

---

### Task A6: The node client, the app state, the keys, the preferences

**Files:**
- Create: `desktop/src/main/kotlin/dev/androidagent/desktop/app/NodeClient.kt`, `AppState.kt`, `KeyMap.kt`, `AppActions.kt`
- Create: `desktop/src/main/kotlin/dev/androidagent/desktop/env/AppEnvironment.kt`, `Platform.kt`, `SystemLook.kt`, `Notifier.kt`, `UiPrefs.kt`
- Test (test source set): `desktop/src/test/kotlin/dev/androidagent/desktop/testing/Fakes.kt` (`FakePlatform`, `FakeSystemLook`, `RecordingNotifier`, `MemoryPrefsStore`, `testEnvironment()`); `desktop/src/test/kotlin/dev/androidagent/desktop/app/NodeClientTest.kt`, `AppStateTest.kt`, `KeyMapTest.kt`; `desktop/src/test/kotlin/dev/androidagent/desktop/env/UiPrefsTest.kt`

**Interfaces:**
- Consumes: `MikeNode`, `LocalNode`, `Intent`, `Query`, `IntentResult`, `UiRequest`, `NodeState`, `ChatState` of `:node-contract` (read the KDoc of `MikeNode.kt` and `Intents.kt` before writing a line).
- Produces:

```kotlin
class AppEnvironment(
    val clock: () -> Long, val zone: ZoneId, val newId: () -> String,
    val platform: Platform, val look: SystemLook, val notifier: Notifier, val prefs: UiPrefsStore, val tempDir: File,
)
interface Platform {
    suspend fun pickFolder(start: String?): String?
    suspend fun pickFiles(): List<String>
    fun showInFolder(path: String)
    fun openLink(url: String): Boolean        // http and https only; anything else returns false and opens nothing
}
interface SystemLook { val dark: StateFlow<Boolean>; val textScale: StateFlow<Float>; val reducedMotion: StateFlow<Boolean>; val language: Language }
interface Notifier { fun show(note: Notification); fun clear(chatId: String) }
class Notification(val chatId: String?, val title: String, val body: String)

@Serializable data class UiPrefs(/* language, theme, zoom, enterSteers, sendWithCtrlEnter, showWork, closeToTray, notifications, groupByProject, showHelpers, list width, side width, open panes, key bindings; every field has a default; unknown keys are ignored */)
interface UiPrefsStore { fun load(): UiPrefs; fun save(prefs: UiPrefs) }
class FileUiPrefsStore(file: File) : UiPrefsStore      // JSON, written through a temp file and a rename

/** The only way a screen reaches the node. */
class NodeClient(val node: MikeNode, scope: CoroutineScope, env: AppEnvironment) {
    val state: StateFlow<NodeState>
    fun chat(chatId: String): StateFlow<ChatState?>     // one shared collection per chat while a pane shows it; null until the first value
    val requests: Flow<UiRequest>
    fun perform(intent: Intent, onResult: (IntentResult) -> Unit = {})   // queued; one at a time, in the order called
    val refusals: SharedFlow<Refusal>                   // every Refused result, with its intent
    suspend fun ask(query: Query): QueryResult
    fun localFile(ref: FileRef): File?                  // null when the node is not a LocalNode
}

/** Everything that is only on the screen. Snapshot state; a picture case sets it directly. */
class AppState(prefs: UiPrefs) {
    val panes: SnapshotStateList<PaneModel>            // 0 to 3
    var focusedPane: Int
    var listVisible: Boolean;  var drawerOpen: Boolean
    val list: ListModel                                 // filter, grouping, the focused row, the row being renamed
    val side: SideModel                                 // open, tab, width, the selected step
    var surface: Surface?                               // the one open menu, popover, dialog, palette, key map, picker
    var screen: Screen                                  // MAIN, FIRST_RUN, SETTINGS(page)
    val toasts: SnapshotStateList<ToastModel>
    fun openChat(chatId: String, newPane: Boolean = false)   // a chat is open in one pane only: opening it again focuses that pane
    fun closePane(index: Int)                                // does nothing when one pane is left
    fun chatGone(chatId: String)                             // closes its pane, its surfaces, its rename
}
class PaneModel(val chatId: String) { var composer: TextFieldValue; var typedSince: Long; var find: FindModel?; val expanded: SnapshotStateSet<String>; var showAllCard: Boolean; var editingQueued: String?; var refusal: RefusalNote?; var escArmedAt: Long? }
sealed interface Surface   // RowMenu(chatId), ListMenu, PaneMenu(pane), ModelMenu(pane), PermissionMenu(pane), SlashMenu(pane), UsagePopover, Palette(query), KeyMapSheet, NewChat, Dialog(kind)

/** Keys as data: a command, its default chord, its scope. Physical keys, so a Hebrew layout gives the same commands. */
enum class Command { /* every row of DESIGN §6 */ }
class KeyMap(bindings: Map<Command, Chord>) { fun commandFor(event: KeyEvent, scope: KeyScope): Command?; fun chord(command: Command): Chord; fun rebind(command: Command, chord: Chord): KeyMap /* refuses a chord in use in the same scope */ }
```

- [ ] **Step 1: Failing tests.**
  - `NodeClientTest` (with `ScriptedNode`, on `runTest`): `intents are performed one at a time in the order called` (an `onIntent` handler that suspends on the first; the second is not in `performed` until the first returns); `a refusal reaches the callback and the refusals flow, with its intent`; `two panes on one chat share one collection` (count subscriptions through a wrapping `MikeNode`); `the collection of a chat ends when its last pane closes`; `a chat that is gone reports gone and its flow is released` (`removeChat`); `state is not read after perform` (a perform whose handler changes state: the callback sees the result, and `state.value` changes only through the flow); `localFile is null for a node that is not local`.
  - `AppStateTest`: `a chat opens in one pane only`; `a fourth pane is refused`; `closing the last pane does nothing`; `one surface at a time: opening one closes the other`; `chatGone closes the pane, the row menu and the delete dialog of that chat and nothing else`.
  - `KeyMapTest`: `every command of the design has a default chord and no two in one scope share a chord`; `a chord resolves by scope` (`Y` is Allow in a card and a letter in the composer); `rebind refuses a chord in use and returns a new map otherwise`; `bindings survive a round trip through UiPrefs`.
  - `UiPrefsTest`: `defaults when there is no file`; `a file with an unknown key and a missing key loads`; `a broken file gives defaults and is kept beside as .broken`; `save then load is equal`; `the folder may have spaces and Hebrew letters`.
- [ ] **Step 2: Implement. `AppActions.kt` holds the few actions more than one group needs** (`deleteChat(chatId)` opens the dialog; `stopAll()`; `newChat()`; `copy(text)` with the `Copied` toast; `markAllRead()`), each a function of `(NodeClient, AppState, AppEnvironment)`. **Run `gradlew.bat :desktop:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `feat(desktop): node client, app state, key map and preferences`.

---

### Task A7: The shell, the slots, and the sample window

**Files:**
- Delete: `desktop/src/main/kotlin/dev/androidagent/desktop/Probe.kt`
- Modify: `desktop/build.gradle.kts` (the `runSample` task), `desktop/src/main/kotlin/dev/androidagent/desktop/text/Strings.kt` (one member per group), `desktop/src/test/kotlin/dev/androidagent/desktop/gallery/ScreenCase.kt` and `Gallery.kt`
- Create: `desktop/src/main/kotlin/dev/androidagent/desktop/app/MikeApp.kt`, `Shell.kt`, `Regions.kt`, `KeyRouter.kt`, `Requests.kt`, `AwtPlatform.kt`
- Create, for each group `g` of the table below: `desktop/src/main/kotlin/dev/androidagent/desktop/<g>/<G>Slots.kt`, `<G>Strings.kt`, `<G>Tags.kt`; `desktop/src/test/kotlin/dev/androidagent/desktop/gallery/cases/<G>Cases.kt`
- Create (test source set): `desktop/src/test/kotlin/dev/androidagent/desktop/sample/SampleMain.kt`, `desktop/src/test/kotlin/dev/androidagent/desktop/testing/AppHarness.kt`
- Test: `desktop/src/test/kotlin/dev/androidagent/desktop/app/ShellLayoutTest.kt`, `KeyRouterTest.kt`, `RequestsTest.kt`, `SlotsTest.kt`

**Interfaces:**
- Consumes: everything of tasks A2, A4, A5, A6; `SampleNodes`, `SampleIds` and the helpers of task A8.
- Produces:

```kotlin
/** The whole app in one composable. Plan 2E puts it in a real window on a real node. */
@Composable fun MikeApp(client: NodeClient, ui: AppState, env: AppEnvironment, mode: ThemeMode, language: Language)

// Test source set:
/** A case that shows the whole app, or one slot, on a fake node. */
fun appCase(id: String, states: List<String>, look: List<String>, node: () -> ScriptedNode = SampleNodes::busy,
            frame: Frame = Frame.Window, arrange: Arranged.() -> Unit = {}, content: (@Composable Arranged.() -> Unit)? = null): ScreenCase
class Arranged(val node: ScriptedNode, val client: NodeClient, val ui: AppState, val env: AppEnvironment)
/** A UI test on the whole app. */
fun appTest(node: (CoroutineScope) -> ScriptedNode = { SampleNodes.live(it) }, language: Language = Language.ENGLISH,
            widthPx: Int = 1440, heightPx: Int = 900, density: Float = 1f, block: AppTest.() -> Unit)
interface AppTest : UiTest { val node: ScriptedNode; val ui: AppState; val env: AppEnvironment; val platform: FakePlatform; val notifier: RecordingNotifier
    fun sent(): List<Intent>          // node.performed
    inline fun <reified T : Intent> lastSent(): T }
```

The groups, their packages, and the slots the shell calls. Each slot is created here with its final signature and a body that draws a labelled box (`<slot name>` in `text-low` on `surface-1`), so the shell and its tests work before phase B. **A phase-B task may not change a slot's signature.** Every slot takes `modifier: Modifier = Modifier` last; `act` below stands for `(client: NodeClient, ui: AppState, env: AppEnvironment)` passed as those three parameters.

| Group | Package | Slots |
|---|---|---|
| list | `list` | `ChatList(node: NodeState, act)` ; `ListSurfaces(node, act)` (row menu, list menu, drawn in the overlay layer) |
| status | `status` | `ListFooter(node, act)` ; `StatusSurfaces(node, act)` (usage popover) ; `NodePhaseScreen(node, act)` ; `NoChatScreen(node, act)` ; `EngineNotice(node, chat: ChatState, act)` |
| markdown | `markdown` | `MarkdownText(text: String, streaming: Boolean = false, highlights: List<IntRange> = emptyList(), currentHighlight: Int = -1, onLink: (String) -> Unit = {})` ; `CodeBlock(code: String, language: String?, onCopy: () -> Unit)` |
| pane | `pane` | `PaneHeader(summary: ChatSummary, chat: ChatState?, pane: PaneModel, paneIndex: Int, act)` ; `PaneState(summary, chat, pane, act)` (loading, gone, compacting, folder gone, helper banners, the find bar) ; `PaneSurfaces(node, act)` (the pane menu) |
| messages | `messages` | `MessageList(chat: ChatState, pane: PaneModel, paneIndex: Int, act)` |
| dock | `dock` | `Dock(chat: ChatState, pane: PaneModel, paneIndex: Int, act)` |
| composer | `composer` | `Composer(node: NodeState, chat: ChatState, pane: PaneModel, paneIndex: Int, chips: @Composable () -> Unit, act)` |
| chips | `chips` | `ComposerChips(node, chat, pane, paneIndex, act)` ; `ChipSurfaces(node, act)` (model, permission and slash menus) |
| side | `side` | `SideArea(node, chat: ChatState?, pane: PaneModel?, act)` ; `NewChatPicker(node, act)` |
| firstrun | `firstrun` | `FirstRun(node, act)` |
| settings | `settings` | `SettingsScreen(node, page: SettingsTab, act)` |
| overlays | `overlays` | `Palette(node, act)` ; `KeyMapSheet(act)` ; `Dialogs(node, act)` |
| attention | `attention` | `fun windowTitle(node: NodeState, strings: MikeStrings): String` ; `class NotificationPlanner` ; `class TrayModel` ; `@Composable fun Announcer(node, act)` (the live regions) |

Tags: `<group word>:<name>` or `<group word>:<name>:<id>`, lower camel case words, ids last: `chatRow:<chatId>`, `composer:<paneIndex>`, `approval:allow`, `pane:stop:<paneIndex>`. Each group's `<G>Tags.kt` is an object of constants and functions; a tag is never written as a string outside a tags file.

What the shell does (DESIGN §3): three regions, list (288, 240 to 400), chat area (1 to 3 panes, each at least 480, the message column at most 760), side area (360, 300 to 560); splitters dragged by mouse and moved by keys; the width classes and the shrink order of §3.3 (side area becomes an overlay, then extra panes fold into header chips, then the list becomes a drawer of 320 with a scrim and a header button with the needs-you count); the focused pane has the accent line; `Ctrl+B` hides the list, `Ctrl+J` the side area; `F6` and `Shift+F6` move the focus between regions; zoom `Ctrl+=`, `Ctrl+-`, `Ctrl+0` in steps of 10 % from 80 to 200; `screen` chooses between first run (when `consent.accepted` is false), settings, a node phase screen (when `phase` is not `READY`), and the main shell; the overlay layer draws the open `Surface` by calling the owning group's `…Surfaces` slot; the toast stack sits at the bottom end corner. `KeyRouter` turns a key event into a `Command` through the `KeyMap` and runs the commands that belong to the shell; a command that belongs to a group is offered to that group through `AppState`. `Requests` collects `client.requests`: `OpenChat` opens the chat, `OpenSettings` opens the page of ruling 13, `Notice` shows a toast, `SeedDraft` is left to the composer; each is acknowledged with `AcknowledgeRequest` once shown, and one for a chat that does not exist is acknowledged and dropped.

- [ ] **Step 1: The slots.** Create every file of the table. `MikeStrings` gets one member per group (empty interfaces with empty `En` and `He` objects); `StringsTest` of task A2 now walks all of them. `Gallery.all` is the sum of every `<G>Cases.kt` list (empty lists). Failing test (`SlotsTest`): `every group has slots, strings in two languages, tags and a cases list` (by name, through a list in the test); `no tag is used by two groups` (every tags object's values and the results of its functions with `"x"` start with different first words, except words a later task shares on purpose: none).
- [ ] **Step 2: Failing tests for the shell** (`ShellLayoutTest`, on `SampleNodes.busy()` with the stub slots):
  - `at 1440 the list, one pane and the side area sit side by side` (bounds of the three slot boxes; widths 288, the rest, 360).
  - `in Hebrew the list is on the right and the side area on the left`.
  - `at 1100 the side area is an overlay above the pane` and the pane keeps its width.
  - `at 1100 with three panes two fold into chips` (two `pane:chip:<i>` nodes; clicking one swaps it in).
  - `at 640 the list is a drawer`: closed at start, the header button shows the needs-you count, opening shows a scrim, a click on the scrim or `Esc` closes it.
  - `the message column is never wider than 760 and a pane never narrower than 480`.
  - `a splitter moves with the mouse and with the arrow keys and stops at the limits`; `in Hebrew dragging left makes the list wider`.
  - `Ctrl+B and Ctrl+J hide and show`; `F6 moves list, pane, side area and back, skipping a hidden region`.
  - `at zoom 200 % on 1440x900 the layout is the one of a 720-wide window`.
  - `first run shows while consent is not accepted, and nothing of the shell is reachable behind it` (`SampleNodes.firstRun()`).
  - `a node that is starting shows the phase screen and no list` (`SampleNodes.starting()`).
  - `the window layout is saved to preferences and restored` (pane ids, widths; a chat that no longer exists is dropped on restore).
- [ ] **Step 3: Failing tests** (`KeyRouterTest`): `Ctrl+1 to Ctrl+9 open the nth chat of the list`; `Ctrl+W closes a pane and does nothing with one left`; `Ctrl+Tab goes to the chat used before`; `a key a text field wants is not taken from it` (typing `y` in the composer types a letter). (`RequestsTest`): `OpenChat opens and acknowledges`; `OpenSettings("accounts") opens Engines and accounts`; `OpenSettings("nonsense") opens General`; `a Notice becomes a toast for 5 s`; `a request for a chat that is gone is acknowledged and nothing opens`; `pendingRequests is empty after each`.
- [ ] **Step 4: Implement the shell, `MikeApp`, `KeyRouter`, `Requests`, `appCase`, `appTest`. Run; expected: PASS.** Add `ShellCases` to `gallery/cases/` (`app/wide`, `app/medium` at 1100×800, `app/narrow`, `app/narrow-drawer-open`, `app/two-panes` at 1600×900, `app/three-panes`, `app/zoom-200`; states W03 to W07) and render them: the stub boxes must show the layout of DESIGN §3 in both directions.
- [ ] **Step 5: The sample window.** `AwtPlatform` (main; a folder and a file chooser, `Desktop.browse` after the scheme check, `explorer /select,` for show in folder; never used by a test). `SampleMain` (test source set): a real `application { Window { MikeApp(…) } }` on `SampleNodes.live(scope)`, with `MemoryPrefsStore`, a notifier that prints to the console, the system clock replaced by `SampleNodes.NOW` plus the time since start, minimum window size 480×480, the title from `windowTitle`. Task `runSample` (`JavaExec`, test classpath), with `-Psample=live|busy|empty|firstRun|starting|failed|edge|signedOut`, `-Plang=en|he`, `-Ptheme=dark|light`. Run `gradlew.bat :desktop:runSample --no-daemon` once, see that a window with the stub boxes opens and that dragging a splitter works, close it, and say so in the report. (This is the only real window any task of phases A and B opens.)
- [ ] **Step 6: Run the gate of "How the work is split"; expected: PASS. Commit** — `feat(desktop): the shell, the slots of every screen, and the sample window`.

---

### Task A8: Sample data the screens need

Owns only files of `:node-testkit`. Everything is added; no existing declaration changes its meaning and no existing test is edited.

**Files:**
- Modify: `node-testkit/src/main/kotlin/dev/androidagent/node/testkit/SampleNodes.kt` (the catalog; three new functions)
- Create: `node-testkit/src/main/kotlin/dev/androidagent/node/testkit/SampleIds.kt`, `EdgeChats.kt`, `SampleFiles.kt`, `SampleSearch.kt`
- Test: `node-testkit/src/test/kotlin/dev/androidagent/node/testkit/EdgeSamplesTest.kt`, `SampleFilesTest.kt`, `SampleSearchTest.kt`

**Interfaces:**
- Produces:

```kotlin
object SampleIds { const val WORKING = "chat-working"; /* one constant per sample chat id of facts §5.4, and per edge chat below */ }

object SampleNodes {   // added
    /** `busy()` plus the chats of [EdgeChats]: every state the design draws that `busy()` does not hold. */
    fun edgeCases(): ScriptedNode
    /** A ready node where Codex is signed out, and Claude is found but signed out. */
    fun signedOut(): ScriptedNode
    /** A ready node whose Codex runtime is in ERROR with the checksum message. */
    fun runtimeError(): ScriptedNode
}
/** Writes sample files under [folder] and registers them on [node], so `Query.Files` and `localFile` have something. */
object SampleFiles { fun install(node: ScriptedNode, folder: File) }
/** Makes [node] answer `Query.SearchChats` from chat titles and message text, case-insensitively. */
object SampleSearch { fun install(node: ScriptedNode) }
```

The catalog (additive): "Codex standard" gets efforts `low`, `medium`, `high`, `xhigh`; "Claude standard" keeps none; add "Codex fast" (efforts `low`, `medium`) and "Claude deep" (efforts `low`, `medium`, `high`, `xhigh`).

The edge chats (ids `edge-…`), each one thing: a title of 140 characters; a title of Hebrew and English mixed; `titlePending`; a blank chat with a folder; one chat with a message of each role `SYSTEM`, `REMOTE_ACTIVITY`, `SUBAGENT` and of a role string no build knows; one chat with a message in each state `ERROR`, `FAILED`, `EXPIRED_AFTER_TAPS` and in a state string no build knows; a command approval of 30 lines; an approval of kind `UNKNOWN`; an approval whose composer has `answersRequest = true` (only if `nodeViolations` allows it; say in the report if not); a running chat with `forced = ENGINE_CANNOT_STEER`; `blocked = HOME_NOT_REACHABLE`; `blocked = UNKNOWN`; limit stage `SWITCHING`; limit stage `CONTINUING`; a held queue with reason `RESTARTED`; a running chat with three queued items, one with its own model and effort and one with an attachment; a run with result `UNCERTAIN`; a chat with status `UNKNOWN`; a chat of 60 messages; chats last active yesterday, four days ago and forty days ago; a user message with an image attachment (the file comes from `SampleFiles`).

`SampleFiles.install`: for the folder of `chat-working`, at least eight entries in two sub-folders with every value of the contract's file change enum, one PNG of 64×64, one text file of 40 KB, one name in Hebrew, one name with spaces.

- [ ] **Step 1: Read `NodeInvariants.kt`, `SampleChats.kt`, `DefaultHandling.kt` and the KDoc of the contract types used above. Failing tests:**
  - `EdgeSamplesTest`: `every new node passes nodeViolations` (`edgeCases`, `signedOut`, `runtimeError`: `violations()` is empty); `every chat of busy is still in edgeCases, unchanged`; `each edge chat holds the one thing it is for` (one assertion per chat of the list above); `every SampleIds constant names a chat of edgeCases, and every chat has a constant`; `the catalog still starts with the two models it had, and efforts are as written above`; `signedOut and runtimeError hold exactly the engine states written above`.
  - `SampleFilesTest`: `Files for chat-working lists the entries, each with its change`; `localFile gives the real file for each`; `the PNG decodes`.
  - `SampleSearchTest`: `a word of a title finds that chat`; `a word of a message finds its chat and says where`; `Hebrew is found`; `no match is an empty result, not an error`; `a node without install still answers with no hits`.
- [ ] **Step 2: Implement. Run `gradlew.bat :node-testkit:test :node-contract:test --no-daemon`; expected: PASS, with every earlier test of `:node-testkit` unchanged and green.**
- [ ] **Step 3: Commit** — `test(node-testkit): sample data for the states the desktop design draws`.

---

## Phase B

### Rules for every phase-B task (the dispatch sends this section with each one)

- You own the files of your group and nothing else: `desktop/src/main/kotlin/dev/androidagent/desktop/<g>/**`, `desktop/src/test/kotlin/dev/androidagent/desktop/<g>/**`, and `desktop/src/test/kotlin/dev/androidagent/desktop/gallery/cases/<G>Cases.kt`. If you need a change in another file (a shared component, `AppState`, a slot's signature, a sample), do not make it: build what you need inside your package and name it under "Wanted in shared code" in your report.
- Start by reading: your group's stub files; `AppState.kt`, `NodeClient.kt`, `AppActions.kt`; the `components` package; `CoreStrings.kt`; the `DESIGN.md` sections and mockups your task names; the rows of your states in facts §1; the KDoc of the contract types you read.
- Fill your slots. A slot draws from its parameters only. It reads the node through its parameters, sends through `client.perform` with a fresh `env.newId()`, and keeps what is only on the screen in `AppState` (ruling 4).
- Every text is a member of your `<G>Strings` in both languages, or a member of `CoreStrings`. Follow the glossary and ruling 15. Fixed English wording is in facts §4.4 by place: use it letter for letter, except where a ruling of this plan says otherwise.
- Every node your tests need has a tag from your `<G>Tags`. Every control has an accessible name; a control with only an icon uses `IconButton(label = …)`.
- Picture cases: at least one `appCase` per state id of your task's "States" line, whole-window where the state changes the window, `Frame.Part` where it is one part. Each case has `look` lines a reviewer can check against the mockup. `GalleryTest` must pass with your group.
- Tests: the ones your task names, written first, plus `every enum's UNKNOWN and an unknown string draws the neutral branch` for the contract values your group reads.
- Before you commit: run `gradlew.bat :desktop:test --no-daemon` (expected: PASS) and `gradlew.bat :desktop:renderScreens -Pscreens=<g> --no-daemon`; open, for every case, the dark English wide picture and the light Hebrew narrow picture, compare with the mockup your task names, and fix what is off. In the report: the cases you looked at, what you changed after looking, and anything that still differs from the mockup, with the reason.
- Other slots are still stubs in your checkout. A neighbour you need for a picture (for example the composer under your dock) shows as a labelled box: that is expected.

---

### Task B1: The chat list

**States:** L01 to L31, L35, L37. **Design:** DESIGN §4.1, §5.10; mockups 01, 04 (A to D), 03. **Samples:** `SampleNodes.busy()`, `empty()`, `edgeCases()`.

**Files:** `list/ListSlots.kt` (fill), `ChatRow.kt`, `Sections.kt`, `Filters.kt`, `RowMenu.kt`, `ListStrings.kt`, `ListTags.kt`; tests `list/SectionsTest.kt`, `ChatRowTest.kt`, `ListKeysTest.kt`, `RowMenuTest.kt`; cases `ListCases.kt`.

**Interfaces:** Consumes `ChatSummary` (`needsYou`, `inProgress`, `pinned`, `pinOrder`, `status`, `statusDetail`, `statusSince`, `resumesAt`, `fromHelper`, `unread`, `preview`, `queuedCount`, `helperCount`, `parentChatId`, `folder`, `blank`, `titlePending`), `Formats`, `StatusGlyph`, `Menu`, `AppActions.deleteChat`. Produces `fun sections(chats: List<ChatSummary>, now: Long, zone: ZoneId, filter: ListFilter, byProject: Boolean, showHelpers: Boolean): List<ListSection>` (pure), and the two slots.

What to build: sections in the order Needs you (oldest `statusSince` first), Working, Pinned (by `pinOrder`), Today, Yesterday, This week, Earlier, each chat once, empty sections not drawn, a need wins over a pin; or one section per folder plus `General chats` when grouping by project. A helper chat is nested under its parent with an indent of 20 and shown only when "Show helpers" is on; a parent shows `· 2 helpers`. Filter chips, and under them `2 more need you in other filters` when a filter hides chats that need the user. A row: glyph, title (middle-shortened, direction by content, `Bidi.auto`), second line by status per the table of DESIGN §4.1 (`Wants to run …` with the command wrapped by `Bidi.ltr`, `Asks: …`, `Waiting for your answer`, `Codex limit reached · resets 14:20`, `Stop not confirmed`, `2 messages held · Resume`, `Failed: …`, `Starting…`, `Running …`, `Stopping…`, `Continues at 14:20`, `Done · 12 min`, `Stopped`, `Failed`, the preview), unread in SemiBold, a quiet `Folder missing` mark, `New chat · not started` for a blank chat, a shimmer line for a pending title. Row states: hover, selected, open in another pane (a bar), keyboard focus. The row menu (Open, Open in new pane, Rename, Pin or Unpin, Mark unread, Show in Explorer for a folder chat, Stop for a working chat, Delete) and the list menu (Group by project, Show helpers, Mark all read). Inline rename on `F2`: Enter sends `RenameChat`, Esc leaves, an empty name leaves. Rows change place with a 240 ms slide, except a hovered or focused row, and not under reduced motion. A refused `DeleteChat` shows the node's message as a toast. A file dropped on a row calls `fun onFilesDropped(chatId, paths)` which sends `StageFiles` (test the function; the drop wiring itself is checked in the sample window in phase C).

- [ ] **Step 1: Failing tests.**
  - `SectionsTest`: `the order of sections is the design's and empty ones are absent` (on `busy()`: the exact list of section names and chat ids, written in the test); `a pinned chat that needs you is under Needs you only`; `Needs you is oldest request first`; `a chat appears once`; `Today, Yesterday, This week and Earlier split at local midnight of the given zone` (the three dated edge chats; and one chat at 23:59 against 00:01 in zone `Asia/Jerusalem`); `by project gives one section per folder and General chats last`; `helpers are hidden unless shown, and a hidden helper that needs you still counts on its parent row`; `a filter that hides needy chats reports how many`; `sections never read status to decide a section` (two summaries equal but for `needsYou`: only that flag moves the chat).
  - `ChatRowTest`: one test per row state L06 to L25, each asserting the second line's text in English and that a command or path in it is isolated left-to-right; `an unread done chat has a heavier title and says unread to a screen reader`; `status UNKNOWN shows a plain dot and the preview`.
  - `ListKeysTest`: `Up and Down move the focus over rows across sections`; `Enter opens, Ctrl+Enter and middle click open in a new pane`; `F2 renames, P pins, U marks unread, Del asks before deleting`; `rename sends one RenameChat with the typed text, and none on Esc`; `Resume on a held row sends ResumeQueue for that chat`.
  - `RowMenuTest`: `the menu of a working chat offers Stop and its Delete is disabled with the reason`; `Mark all read sends one MarkSeen per unread chat and none for read ones`; `a chat removed while its menu is open closes the menu`.
- [ ] **Step 2: Implement. Run; expected: PASS.**
- [ ] **Step 3: Cases** (`list/…`): the grouped list, the list by project, each row state, the Hebrew rows, the long and the pending title, hover/selected/other-pane/focus on one sheet, the row menu open, the list menu open, a row in rename, filters with the "more need you" line, the empty list, the drawer form at 320. Render, look, fix (see the rules above).
- [ ] **Step 4: Commit** — `feat(desktop): the chat list`.

---

### Task B2: Node status: footer, usage, update, phase screens, engine notices

**States:** L32, L33, L34, W08, W09, W10, W11, O01, O02, O04, O05, C11. **Design:** DESIGN §4.1 (footer), §8; mockups 04, 07-A, 14. **Samples:** `busy()`, `starting()`, `failed()`, `signedOut()`, `runtimeError()`; update phases by `setState`.

**Files:** `status/StatusSlots.kt` (fill), `Footer.kt`, `UsagePopover.kt`, `UpdatePill.kt`, `PhaseScreens.kt`, `EngineNotice.kt`, `StatusStrings.kt`, `StatusTags.kt`; tests `status/FooterTest.kt`, `UsagePopoverTest.kt`, `PhaseScreensTest.kt`, `EngineNoticeTest.kt`; cases `StatusCases.kt`.

What to build: the footer usage ring and text `5 h · 62% left · week 81%` for the default engine (each part from one usage window: its label from `windowMinutes`, its number from what is left; a window the node does not give is not shown; no usage at all shows `Usage not read yet` and a refresh button that sends `RefreshUsage`); `Signed out` in the footer when the default engine is signed out; the usage popover with one block per offered engine (ruling 12) and, for Codex, the saved accounts with the active one marked, where a click sends `SwitchCodexAccount`; the update pill for `AVAILABLE` (`Update 2.5.0 available`), `DOWNLOADING` (percent), `READY` (`Update 2.5.0 ready · Restart`, which opens the restart dialog through `AppState` when a chat is working and sends `InstallUpdate` otherwise), `FAILED` (`Update failed`, opens About), nothing for `IDLE`, `CHECKING` and `UNKNOWN`; the three node phase screens of ruling 12, where `STARTING` lists each engine's runtime stage and progress; the no-chat screen (`Pick a chat or start a new one`, `2 chats need you.` as a link to the first of them, `New chat`); `EngineNotice`, the block a pane shows above its composer when the chat's engine cannot run: signed out (`Codex is signed out on this computer.` with `Sign in` → `StartSignIn` and `Use Claude for this chat` → `PickModel` when Claude is ready), preparing (`Sends when Codex is ready` with the percent), runtime error (the node's `message`, left-to-right, with `Download again` → `PrepareEngine`), a sign-in or runtime state this build does not know (one neutral line, no button), an engine that is not offered (its name and `This engine is not available on this computer.`).

- [ ] **Step 1: Failing tests.** `FooterTest`: `the text is built from the windows the node gives` (on `busy()`: the exact string, written in the test from the sample's numbers); `a missing window is left out, not shown as 0`; `the refresh button sends RefreshUsage for that engine`; `a signed-out default engine says Signed out`. `UsagePopoverTest`: `it lists Codex and Claude and never another engine`; `choosing the other account sends SwitchCodexAccount with its id and closes`; `the active account cannot be chosen again`. `PhaseScreensTest`: `STARTING shows each engine's stage`; `FAILED shows the problem text left-to-right and Copy details copies it`; `UNKNOWN shows the neutral line and no button`; `the no-chat screen counts chats with needsYou whose parent is null, and its link opens the oldest`. `EngineNoticeTest`: one test per kind above asserting the text and the intent each button sends; `no button is offered that the composer state forbids` (`canSubmit` false and `blocked` set: only the buttons named above).
- [ ] **Step 2: Implement. Run; expected: PASS.**
- [ ] **Step 3: Cases** (`status/…`): the footer in each form; the popover; the pill in each phase; the three phase screens; the no-chat screen with and without needy chats; each engine notice. Render, look, fix.
- [ ] **Step 4: Commit** — `feat(desktop): footer, usage, update pill, node phase screens and engine notices`.

---

### Task B3: Markdown

**States:** the reply body of P09 and P14. **Design:** DESIGN §4.2 (messages, code blocks), §5.10, §10.2; mockups 01, 03. **Samples:** none: this task is a component.

**Files:** `markdown/MarkdownSlots.kt` (fill), `Blocks.kt`, `Inline.kt`, `CodeBlock.kt`, `Highlighter.kt`, `MarkdownStrings.kt`, `MarkdownTags.kt`; tests `markdown/BlocksTest.kt`, `MarkdownDirectionTest.kt`, `HighlighterTest.kt`, `StreamingTest.kt`, `LinksTest.kt`; cases `MarkdownCases.kt`.

**Interfaces:** Consumes `org.intellij.markdown` (GFM flavour), the text rules of task A3, `Bidi`, `MikeType`, the syntax colour tokens. Produces `fun parseBlocks(text: String): List<Block>` (pure: paragraph, heading 1 to 4, bullet and numbered list with nesting, task list, quote, code block with language, table, rule) and the two slots.

What to build: each block is its own text layout, so each paragraph takes its own direction from its content; a list's markers sit on the side its text starts; inline code, links' addresses and file paths are isolated left-to-right; `keepListsTogether` and `bindNumbersToLabels` run on the text before parsing; a code block is always left-to-right, mono, scrolls sideways, and has a header with the language and `Copy`; a small highlighter (keywords, strings, comments, function names, numbers) for Kotlin, Java, JavaScript and TypeScript, Python, JSON, shell and PowerShell, XML and HTML, and diff (added and removed lines in the done and failed tints), plain for anything else; a table scrolls sideways and its columns align by the Markdown; links are underlined, and a click calls `onLink` with the address (the caller checks the scheme); an image is its alt text as a link; raw HTML is shown as text; text can be selected and copied; `highlights` paints ranges of the source text and `currentHighlight` one of them in the stronger colour; while `streaming`, an unfinished code fence is drawn as an open code block and an unfinished emphasis as plain text, and blocks that did not change are not laid out again.

- [ ] **Step 1: Failing tests.**
  - `BlocksTest`: one test per block kind, asserting the parsed structure for a short input written in the test; `nested lists keep their depth`; `a table keeps its alignments`; `a code fence with an unknown info string is a code block with that language name`; `a fence with the info string mike-card is an ordinary code block`.
  - `MarkdownDirectionTest`: `a Hebrew paragraph after an English one aligns right, the English one left` (bounds); `a Hebrew bullet list has its bullets on the right`; `inline code inside a Hebrew sentence keeps its order` (the box of the first code character is left of the last); `a code block inside a Hebrew reply is left-aligned and left-to-right`; `a Hebrew label with a number after it stays together` (the `bindNumbersToLabels` case of the phone's tests); `in an English window a Hebrew reply is still right-aligned`.
  - `HighlighterTest`: per language, one line whose tokens are asserted (`val x = "a" // c` gives keyword, plain, string, comment); `an unknown language gives one plain token per line`; `ten thousand lines finish within a second`.
  - `StreamingTest`: `an open fence draws as a code block`; `text arriving in six pieces ends equal to the text set at once` (same layout result); `an earlier block's node is not recomposed when a later one grows` (a composition counter in the test).
  - `LinksTest`: `a click calls onLink with the address`; `an image makes no request and shows its alt text`; `raw HTML is text`; `a highlight range paints the background of exactly those characters, also across bold`.
- [ ] **Step 2: Implement. Run; expected: PASS.**
- [ ] **Step 3: Cases** (`markdown/…`, `Frame.Part` 760 and 448 wide): every block kind in English; the same in Hebrew; a mixed Hebrew and English reply with a path, a command and numbers; each highlighted language; a wide table and a long code line (sideways scroll); a streaming reply cut inside a fence; find highlights. Render, look, fix: read the Hebrew pictures word by word.
- [ ] **Step 4: Commit** — `feat(desktop): Markdown renderer with per-paragraph direction and code highlighting`.

---

### Task B4: The pane header and the pane's states

**States:** P01 to P08, P24, P25, P28, P29, P30, P32. **Design:** DESIGN §4.2, §5.4, §5.9, §8, §11; mockups 01, 05, 09, 14. **Samples:** `busy()`, `edgeCases()`.

**Files:** `pane/PaneSlots.kt` (fill), `Header.kt`, `RunPill.kt`, `PaneMenu.kt`, `FindBar.kt`, `Banners.kt`, `PaneStrings.kt`, `PaneTags.kt`; tests `pane/HeaderTest.kt`, `StopTest.kt`, `FindTest.kt`, `BannersTest.kt`; cases `PaneCases.kt`.

**Interfaces:** Consumes `ChatSummary.folder`, `ChatState.selection`, `run` (`stage`, `startedAt`, `approval`, `question`, `panel`), `composer.canStop`, `compactingSince`, `helpers`, `loading`, `gone`, `messages` (for find). Produces `fun findMatches(messages: List<ChatMessageView>, query: String): List<FindMatch>` (pure; case-insensitive; a match is a message id and a range) and the three slots. `FindModel` in `AppState` carries the query, the matches and the current index; task B5 reads it to paint and scroll.

What to build: the header line (`📁` and the folder path middle-shortened and left-to-right, or `General chat`; the engine; the model and effort from `selection`), the title with inline rename, the run pill (`Starting…`, `Working · 3:12` counted from `startedAt` on the injected clock, `Stopping…`, `Waiting for approval`, `Asks you`, `Waiting for your answer`; none when no run is live), the Stop button (enabled only by `composer.canStop`; tooltip with `Ctrl+.`; sends `StopChat`), `Esc` twice within 1.5 s with the hint `Press Esc again to stop`, the side-area and split buttons, the pane menu (Rename, Pin, Open in new pane, Find, Compact, Show in Explorer, Delete); the pane's states: loading (skeleton lines), gone (`This chat no longer exists.` and the pane closes on the next action), compacting (a quiet banner with the elapsed time), folder gone (`The folder … is gone.` with `Choose a new folder` → `Platform.pickFolder` then `SetChatFolder`, offered only when `composer.canChangeFolder`), the parent banner in a helper chat (`Helper of <title>`, opens the parent) and the helper cards in a parent (title, status, `Stop` → `StopChat` of the helper when it is in progress); the find bar (`Ctrl+F`, the field, `2 of 9`, previous and next with `Shift+F3` and `F3`, `Esc` closes and returns the focus to where it was).

- [ ] **Step 1: Failing tests.** `HeaderTest`: `a folder chat shows its path left-to-right and shortened in the middle, also in a Hebrew window`; `a general chat says General chat`; `the pill text for each run stage` (one assertion per stage, on the sample chats); `the pill's time moves with the injected clock and not with the wall clock`; `a stage this build does not know shows a neutral pill`. `StopTest`: `Stop sends one StopChat and is disabled while canStop is false` (`chat-stopping`); `Stop is enabled by canStop even when the run view says nothing is running, and disabled by it even when a run is shown`; `Esc once shows the hint and sends nothing; Esc again within 1.5 s sends StopChat; after 1.5 s the hint is gone and the next Esc starts over`; `Esc with a menu open closes the menu and does not arm the stop`. `FindTest`: `findMatches finds across messages, ignores case, and finds Hebrew`; `F3 and Shift+F3 step and wrap`; `the counter says 2 of 9`; `no match says No results and the field keeps the focus`; `new messages while the bar is open update the count and keep the current match`. `BannersTest`: `the folder block offers a new folder only when canChangeFolder, and sends SetChatFolder with the picked path` (`FakePlatform`); `a picker closed without a choice sends nothing`; `a helper card's Stop targets the helper's id`; `a chat that becomes gone shows the gone state and sends nothing more for it`.
- [ ] **Step 2: Implement. Run; expected: PASS.**
- [ ] **Step 3: Cases** (`pane/…`): the header for a folder chat, a general chat, a Hebrew title, each pill, Stop enabled and disabled, the Esc hint, the pane menu, rename, loading, gone, compacting, folder gone, the parent banner, helper cards, the find bar with results and without. Render, look, fix.
- [ ] **Step 4: Commit** — `feat(desktop): pane header, stop, find and the pane's states`.

---

### Task B5: The messages

**States:** P09 to P23, P26, P27 (P31 is left out; P09's and P14's reply body is task B3's). **Design:** DESIGN §4.2, §5.2, §5.8, §11; mockups 01, 06, 14. **Samples:** `busy()`, `live(scope)`, `edgeCases()` with `SampleFiles.install`.

**Files:** `messages/MessagesSlots.kt` (fill), `Rows.kt`, `Bubble.kt`, `ActivityGroup.kt`, `Blocks.kt`, `Attachments.kt`, `Thumbnails.kt`, `MessagesStrings.kt`, `MessagesTags.kt`; tests `messages/RowsTest.kt`, `MessageListTest.kt`, `ActivityGroupTest.kt`, `AttachmentsTest.kt`; cases `MessagesCases.kt`.

**Interfaces:** Consumes `ChatState.messages` (role and state are strings: compare with the contract's constants), `run` (`stage`, `tool`, `status`, `result`, `failure`), `MarkdownText`, `FindModel`, `NodeClient.localFile`, `PaneModel.expanded`, `SideModel`. Produces `fun messageRows(chat: ChatState): List<Row>` (pure: a user row, an assistant row, an activity group of the `TOOL` messages between two other rows, a note, a thinking line, an error block, an uncertain block) and the slot.

What to build: the user bubble (padding 12/16, direction by content, `withRtlLines` on its text, a `Steered` tag when the message was steered), the assistant reply through `MarkdownText` (streaming while its state says so), an interrupted reply (dimmed, with `Interrupted`), an expired panel message (one quiet line), messages in the error states (the text with a failed mark), system and note lines (quiet, centred), remote activity and helper messages (a quiet line with the role's name), an unknown role or state (the text, plain); the activity group (`4 steps`, collapsed when finished; while live the newest four steps and a line `Running …` from the run's tool and status; `Ctrl+E` or a click toggles; a click on a step selects it in the side area and opens the Activity tab); the thinking line (`Thinking…` while the stage is thinking, with the spinner; nothing after); the error block for a failed run (`This turn failed`, the node's failure text left-to-right, `Details` unfolds it, `Retry` per ruling 11, `Copy details`); the uncertain block of ruling 11; the stopped note of ruling 11; attachment chips on a message (name, size; a click on a local node shows the file in its folder) and an image thumbnail of 32 decoded with Skia off the UI thread from `localFile`, for image types only, never for a file over 20 MB, with the chip as fallback; hover actions on a message (`Copy`, `Copy as Markdown`, `Quote in reply`, which puts the quoted text in the composer through the pane model); the list itself: it stays at the end while the user is at the end, it does not move when the user has scrolled up, `Jump to latest` with the count of messages that arrived below, `End` jumps, the current find match is scrolled into view and painted.

- [ ] **Step 1: Failing tests.** `RowsTest`: `tool messages between two messages form one group`; `a group at the end of a live run is live`; `each role and each state maps to its row kind` (the edge chat with every role and the one with every state); `an unknown role and an unknown state give a plain row and no crash`; `a failed run adds one error block after the last row, an uncertain run one uncertain block, a stopped run the stopped note`; `Retry is present when the last user message has no attachment and absent when it has`. `MessageListTest`: `at the end, a new message keeps the view at the end`; `scrolled up, a new message leaves the view where it was and Jump to latest says 1`; `End and the button jump and clear the count`; `the current find match is brought into view`; `Retry sends Submit with the text of the last user message and a fresh id`; `Quote in reply puts the text, quoted, at the end of the composer and does not send`; `Copy puts the plain text on the clipboard and shows Copied` (through the fake); `Ctrl+Shift+C copies the last reply`. `ActivityGroupTest`: `a finished group is closed and says 4 steps`; `a live group shows the newest four and the running line`; `Ctrl+E toggles the group nearest the view's end`; `a click on a step selects it in the side model`. `AttachmentsTest`: `an image attachment on a local node shows a thumbnail`; `a node that is not local shows the chip`; `a file that does not decode shows the chip and logs nothing to the user`; `a 21 MB image is not read`.
- [ ] **Step 2: Implement. Run; expected: PASS.**
- [ ] **Step 3: Cases** (`messages/…`): a normal exchange with a steered message; each row kind; a live run (thinking, a live group, a streaming reply) at three moments of `SampleNodes.live` (set by `advance` in `arrange`); the failed turn with details open; the uncertain block; the stopped note; attachments and a thumbnail; hover actions; a long chat scrolled up with `Jump to latest (3)`; a Hebrew exchange. Render, look, fix.
- [ ] **Step 4: Commit** — `feat(desktop): messages, activity groups and turn outcomes`.

---

### Task B6: The dock: approvals, questions, panels, limits, the queue, stop not confirmed

**States:** K01 to K08, K10 to K12, K14 to K24 (K09 and K13 are left out). **Design:** DESIGN §5.3 to §5.6, §8, §14; mockups 05, 06, 14. **Samples:** `busy()`, `edgeCases()`.

**Files:** `dock/DockSlots.kt` (fill), `ApprovalCard.kt`, `QuestionCard.kt`, `PanelCard.kt`, `LimitCard.kt`, `QueueList.kt`, `HeldBanner.kt`, `StopCard.kt`, `DockStrings.kt`, `DockTags.kt`; tests `dock/ApprovalTest.kt`, `QuestionTest.kt`, `PanelTest.kt`, `LimitTest.kt`, `QueueTest.kt`, `StopCardTest.kt`, `DockOrderTest.kt`; cases `DockCases.kt`.

**Interfaces:** Consumes `run.approval` (kind, title, summary, command, working folder, files, reason, `choices`), `run.question`, `run.panel`, `run.stopConfirmed`, `limit` (stop, options, plan, stage, `continueAt`), `queued`, `queueHeld`, `queueHoldReason`, `composer.answersRequest`; `PaneModel.showAllCard`, `editingQueued`. Produces the slot.

What to build, top to bottom in this order when several apply: the stop-not-confirmed card (`Mike sent Stop but could not confirm it. The agent may finish its current step.` with `Check again` → `CheckStop`, `Force end` → `ForceStop`); the limit card (`Codex 5-hour limit reached. Resets at 14:20.` with one button per option the node gives → `ContinueAtReset`, `SwitchAfterLimit`, `SaveLimitPlan` as the option says, and a close → `DismissLimit`; stage `WAITING`: `Continues at 14:20` with `Don't wait` → `CancelLimitWait`; stages `SWITCHING` and `CONTINUING`: one line with a spinner and no button; an unknown stage: a neutral line); the approval card (the kind's icon and title; for a command the command in mono, left-to-right, and the working folder; for a file change the file list with marks; for network the host and reason; for a tool and for other the node's title and summary; an unknown kind draws title and summary; text over 12 lines folds with `Show all`; buttons `Allow` (Y), `Deny` (N), and `Allow for this chat` (S) only when `choices` holds it; `Or type your answer below` only when `composer.answersRequest`); the question card (the question with direction by content, options numbered 1 to 9, a click or the digit sends `AnswerQuestion` at once, `Other answer` (O) moves the focus to the composer, `Skip` (K) when the node allows it; the hint `1–3 to answer · or type below`); the panel card (the panel's text and its buttons, the primary one marked → `AnswerPanel`); the held banner (`Stop held 2 messages. Resume runs them in order.`, or for reason `RESTARTED` `Mike restarted with 2 messages waiting. Resume runs them in order.`, with `Resume` → `ResumeQueue` and `Clear` → one `CancelQueued` per item after a confirmation); the Up next list (each item: its text on two lines at most, its own model and effort chip when it has them, an attachment mark; `Edit` turns the row into a field where Enter sends `EditQueued` and Esc leaves; `Send now` → `SendQueuedNow`; `Remove` → `CancelQueued`; the header hint `Alt+↑ edits the last · Ctrl+Enter sends the first now`). A card takes the keyboard focus when it appears only if the pane's composer is empty and the pane is focused; `Esc` in a card returns the focus to the composer; `Ctrl+Shift+A` (handled by the shell) lands on the oldest card.

- [ ] **Step 1: Failing tests.** `ApprovalTest`: `Y, N and S send AnswerApproval with ALLOW, DENY and ALLOW_FOR_CHAT and the card's id`; `S does nothing and the button is absent when choices lacks ALLOW_FOR_CHAT` (the four sample approvals without it); `the keys do nothing while the composer has the focus` (typing `y` there types a letter and sends nothing); `a 30-line command shows 12 lines and Show all, then all`; `each kind draws its fields` (five tests on the five samples); `kind UNKNOWN draws title, summary, Allow and Deny`; `the command is left-to-right in a Hebrew window`; `the card says Approval needed in <chat title> assertively to a screen reader`; `two fast key presses send one answer`. `QuestionTest`: `digit 2 sends AnswerQuestion with the second option`; `a digit above the number of options does nothing`; `O moves the focus to the composer and sends nothing`; `K sends the skip only when offered`; `a Hebrew question is right-aligned with its numbers on the right`. `PanelTest`: `each button sends AnswerPanel with its value; the primary one is marked`. `LimitTest`: `each option's button sends the intent that option names`; `WAITING shows the time from continueAt on the injected clock and zone, and Don't wait sends CancelLimitWait`; `SWITCHING and CONTINUING offer no button`. `QueueTest`: `Edit, change, Enter sends EditQueued with the item's id and the new text; Esc sends nothing`; `Send now and Remove send for the right item`; `an item with its own model shows the chip, one without does not`; `Resume sends ResumeQueue; Clear asks, then sends one CancelQueued per item, in order`; `the banner's words for STOPPED and for RESTARTED`; `a queue of another chat is not shown or touched`. `StopCardTest`: `Check again sends CheckStop, Force end sends ForceStop, each once`. `DockOrderTest`: `with a stop card, an approval and a queue, they stack in the order above`; `the dock never grows over half the pane's height: the queue scrolls`.
- [ ] **Step 2: Implement. Run; expected: PASS.**
- [ ] **Step 3: Cases** (`dock/…`, `Frame.Part` 760 and 448 wide, and three whole-window ones): each approval kind; the long one folded and unfolded; with and without `Allow for this chat`; the typed-answer hint; the Hebrew question; the panel; each limit stage; the held banner for both reasons; Up next with one, three, and an item in edit; the stop card; a full stack. Render, look, fix.
- [ ] **Step 4: Commit** — `feat(desktop): the dock: approvals, questions, limits, the queue`.

---

### Task B7: The composer

**States:** C01 to C10, C12, C16 to C20, L37's drop target. **Design:** DESIGN §4.2, §5.1, §5.2, §5.8; mockups 01, 06-A, 08, 14. **Samples:** `busy()`, `live(scope)`, `edgeCases()`.

**Files:** `composer/ComposerSlots.kt` (fill), `Field.kt`, `DeliverySwitch.kt`, `SendButton.kt`, `Staged.kt`, `DraftSync.kt`, `Drop.kt`, `ComposerStrings.kt`, `ComposerTags.kt`; tests `composer/DraftSyncTest.kt`, `SendTest.kt`, `DeliveryTest.kt`, `StagedTest.kt`, `BlockedTest.kt`; cases `ComposerCases.kt`.

**Interfaces:** Consumes `ChatState.composer` (every field), `draft` (text, version), `staged`, `queued`; intents `SaveDraft`, `Submit(id, chatId, text, delivery, skill)`, `StageFiles`, `UnstageFile`; `PaneModel.composer`, `typedSince`, `refusal`; `UiPrefs.enterSteers`, `sendWithCtrlEnter`. Produces `class DraftSync` (pure, on a coroutine scope: debounce, cancel, version) and the slot. The `chips` parameter of the slot is drawn in the composer's bottom row; this task does not know what is in it.

What to build: the field (placeholder `Message, or type / for skills and commands`; grows to 8 lines then scrolls; direction by content per line, like the phone's composer; Enter sends, Shift+Enter adds a line, or Ctrl+Enter sends when the preference says so); the send button with the delivery the composer state gives: `Send` when the choices are only `SEND`; the Steer/Queue switch when the choices hold both, with the note `Joins the running turn` or `Runs after this turn` and the hint `Ctrl+Enter: Queue instead` (or `Steer instead`); a forced queue with its reason from `forced` (`Files go in a turn of their own`, `Queued until the run has started`, `This engine cannot take messages while it works`, `Steer is off while stopping`, a neutral `Runs after this turn` for an unknown reason); blocked states from `blocked` (`Loading…`, `Sign in to send` with the engine notice of task B2 above it, `Waits for the other device`, `This chat's folder is gone`, `Compacting…`, a neutral `Cannot send right now` for unknown), where the field stays editable and only sending is off; `Or type your answer below` behaviour: when `answersRequest`, the send button says `Answer`; the turn is captured at the key press: text, delivery and staged files as they are at that moment, then the field clears at once; on `Refused` the node's message shows under the field in the failed colour for 6 s and the text comes back only if the user has not typed since the press; drafts: `SaveDraft` 150 ms after the last change, a pending one is dropped before a `Submit`, the field takes the node's draft when the pane opens and whenever `draft.version` differs from the one last seen; staged files as chips (name, size, remove → `UnstageFile`), the attach button (`Platform.pickFiles` → `StageFiles`), paste of more than 32 KB becomes a `.txt` file in `env.tempDir` that is staged, a drop zone `Drop to attach to this chat` over the pane; `↑` in an empty field recalls the last user message; `Alt+↑` starts editing the last queued item (through the pane model); `Ctrl+Enter` in an empty field sends the oldest queued item now.

- [ ] **Step 1: Read the Compose Multiplatform 1.8 page on drag and drop, and write `Drop.kt` so that everything but the modifier call is the plain function `fun dropped(paths: List<String>, chatId: String)`.** If the API of 1.8.2 cannot give file paths, leave the modifier out, keep the function and its test, and say so in the report.
- [ ] **Step 2: Failing tests.**
  - `DraftSyncTest` (pure, `runTest`): `one SaveDraft 150 ms after the last change, with the last text`; `typing again inside 150 ms restarts the wait`; `a Submit drops the pending save: performed holds the Submit and no SaveDraft after it`; `a save already sent before the Submit is not sent again after it`; `a draft version that differs replaces the field's text, an equal one never does` (also when the new version is lower: inequality only); `the user's text typed after a seed is not overwritten by the same version arriving again`; `leaving the pane sends the pending save at once`.
  - `SendTest`: `Enter sends Submit with the text, a fresh id and delivery from the composer state; the field is empty at once`; `Shift+Enter adds a line and sends nothing`; `with the preference, Enter adds a line and Ctrl+Enter sends`; `an empty or blank text sends nothing`; `canSubmit false sends nothing and keeps the text`; `a refusal shows the node's message for 6 s and restores the text` (`onIntent` returns `Refused`); `a refusal does not restore when the user typed after the press`; `the turn is what it was at the key press` (a state change between the press and the result changes nothing sent); `two Enters send two Submits with different ids, in order`; `when answersRequest the button says Answer and still sends Submit`; `Up in an empty field recalls the last user message, and does nothing in a field with text`.
  - `DeliveryTest`: `running: the switch shows, Steer chosen, the note says Joins the running turn` (`chat-working`); `choosing Queue sends Submit with QUEUE and the note changes`; `Ctrl+Enter sends the other choice once and the switch stays`; `starting: only Queue with its reason` (`chat-starting`); `stopping: Steer disabled, Queue on` (`chat-stopping`); `files staged: Queue forced with Files go in a turn of their own`; `ENGINE_CANNOT_STEER and an unknown reason each show their text`; `the switch is drawn from choices and forced only: a chat whose run view says idle but whose choices hold STEER and QUEUE shows the switch`; `Ctrl+Enter in an empty field with a queue sends SendQueuedNow for the oldest`.
  - `StagedTest`: `picked files send one StageFiles with their paths`; `a closed picker sends nothing`; `remove sends UnstageFile for that file`; `a paste of 40,000 characters stages one .txt in the temp folder and leaves the field as it was; a paste of 100 characters goes into the field`; `dropped sends StageFiles for the chat under the pointer`; `paths with spaces and Hebrew letters arrive unchanged`.
  - `BlockedTest`: one test per `blocked` value asserting the text, that typing still works and saves the draft, and that Enter sends nothing; `UNKNOWN shows the neutral line`.
- [ ] **Step 3: Implement. Run; expected: PASS.**
- [ ] **Step 4: Cases** (`composer/…`, `Frame.Part` 760 and 448 wide): idle empty and with text (English, Hebrew, mixed, eight lines); running with Steer and with Queue chosen; each forced reason; each blocked state; a refusal note; staged chips; the drop zone; the answer mode. Render, look, fix.
- [ ] **Step 5: Commit** — `feat(desktop): the composer: sending, drafts, delivery, attachments`.

---

### Task B8: Composer chips and their menus

**States:** C13, C14, C15, M01 to M07. **Design:** DESIGN §4.2, §5.7, §11; mockups 01, 07 (A to D). **Samples:** `busy()` with the catalog of task A8, `firstRun()`, `edgeCases()`.

**Files:** `chips/ChipsSlots.kt` (fill), `ChipRow.kt`, `ModelMenu.kt`, `PermissionMenu.kt`, `SlashMenu.kt`, `ContextChip.kt`, `ChipsStrings.kt`, `ChipsTags.kt`; tests `chips/ModelMenuTest.kt`, `PermissionTest.kt`, `SlashMenuTest.kt`, `ChipRowTest.kt`; cases `ChipsCases.kt`.

**Interfaces:** Consumes `ChatState.selection` (engine, model, effort, catalog, `pending`), `permission`, `planMode`, `usage` (context, context window), `skills`, `commands`, `composer` (`canPickModel`, `canPlan` and the like: read the KDoc for the exact names), `NodeState.engines`; intents `PickModel`, `PickEffort`, `SetPermission`, `SetPlanMode`, `Submit(skill = …)`. Produces `fun slashMatches(skills, commands, query: String): List<SlashItem>` (pure) and the two slots.

What to build: the chip row (`/ Skills`, the model chip `GPT-5.5 · High`, or with a pending pick `→ Claude`; the permission chip `Ask first` or `Full access` in the caution colour; the `Plan` chip, on or off, `Ctrl+Shift+P`; the context chip `94%` with a ring, caution from 80 %, failed from 95 %, a tooltip with `241k of 258k`), each disabled exactly when the composer state says so; the model menu (`Ctrl+M`; two columns of 200 and 300: engines with their state on the left — `Signed out`, `Not installed`, `Preparing 40%` make a row unpickable and say why — models of the chosen engine on the right with the effort choices of the chosen model under them, `Low · Medium · High · Extra High` from the catalog's values, a model with no efforts shows none; while a run is live the header says `For your next message — the running turn keeps its model`; choosing another engine while a run is live says `Switches after the running turn and the queued messages`; only Codex and Claude are listed); the permission menu (two rows with one line of explanation each, no shortcut; `Full access` asks once per chat with a dialog before `SetPermission`); the slash menu (opens when the field's text starts with `/`, or from the chip; lists skills then commands filtered by what is typed, with the matched letters marked; arrows and Enter pick; a picked skill sends the next `Submit` with `skill`, a picked command runs what the contract says a command does: read the KDoc of `ChatState.commands`; Esc closes and keeps the text).

- [ ] **Step 1: Failing tests.** `ModelMenuTest`: `it lists the catalog's models by engine and no engine but Codex and Claude`; `choosing a model sends PickModel with its engine and id; choosing an effort sends PickEffort`; `a model with no efforts shows no effort row`; `while a run is live the header and the switch note are shown` (`chat-working`); `a pending pick shows as → Claude on the chip and as chosen in the menu`; `an engine that is not installed is listed, greyed, with Not installed, and cannot be picked` (`firstRun()`); `a pending pick that lands while the menu is open moves the mark and keeps the menu open`; `the menu closes when its chat is gone`. `PermissionTest`: `Ask first sends SetPermission at once; Full access asks first, and sends only on confirm`; `the chip shows the chat's permission and the caution colour for full access`; `an unknown permission value shows a neutral chip and the menu still offers the two known ones`. `SlashMenuTest`: `slashMatches filters by prefix then by contained text, skills before commands, case-insensitive`; `typing / opens the menu and typing further filters`; `Enter on a skill puts its name as a chip in the field's row and the next Submit carries skill`; `Esc closes and the text stays`; `an empty list says No skills or commands`. `ChipRowTest`: `the context chip's percent is context over context window, absent when either is missing`; `Ctrl+Shift+P sends SetPlanMode with the other value, and nothing when the composer state forbids it`; `each chip is disabled by its own composer flag`.
- [ ] **Step 2: Implement. Run; expected: PASS.**
- [ ] **Step 3: Cases** (`chips/…`): the row idle, running with a pending switch, plan on, full access, context at 94 %; the model menu idle, running, with an engine missing, on a model without efforts; the permission menu; the full-access dialog; the slash menu unfiltered, filtered and empty; all in Hebrew too (the two columns swap sides, model names stay Latin). Render, look, fix.
- [ ] **Step 4: Commit** — `feat(desktop): composer chips, the model, permission and slash menus`.

---

### Task B9: The side area and the new-chat picker

**States:** S01 (as text, ruling 11), S02, S03, N01 to N04. **Design:** DESIGN §4.3, §4.4; mockups 01, 08. **Samples:** `busy()`, `edgeCases()` with `SampleFiles.install`.

**Files:** `side/SideSlots.kt` (fill), `ActivityTab.kt`, `FilesTab.kt`, `DetailsTab.kt`, `NewChat.kt`, `SideStrings.kt`, `SideTags.kt`; tests `side/ActivityTabTest.kt`, `FilesTabTest.kt`, `DetailsTabTest.kt`, `NewChatTest.kt`; cases `SideCases.kt`.

**Interfaces:** Consumes `ChatState.messages` (the `TOOL` ones), `engineThreadId`, `helpers`, `NodeInfo`, `NodeState.settings.nodeName`, `recentFolders`, `engines`, `settings.defaultEngine`; `Query.Files` and its result; intents `CreateChat(id, engine, folder)` (its accepted value is the new chat's id), `SetChatFolder`, `CloseBlankChat`, `StopChat`. Produces `fun fileTree(entries: List<FileEntry>, filter: String): List<TreeRow>` (pure) and the two slots.

What to build: the three tabs (`Activity`, `Files`, `Details`), the tab remembered per pane. Activity: the chat's steps, newest turn first, each one line (the first line of the `TOOL` text, left-to-right, shortened in the middle); the selected step below with its full text in mono, left-to-right, selectable, with `Copy`; no chat or no steps: `Nothing yet`. Files: asks `Query.Files` when the tab opens and when the chat's run ends; a tree by folder with change marks `A`, `M`, `D` in their colours (an unknown change: no mark), a filter field, a count; a click shows the file in its folder on a local node; `No files changed` when empty; a failed query shows one line and `Try again`. Details: `This computer · <node name>`, the engine and its thread id (left-to-right, `Copy`), the folder, the chat id, created and last active times, helpers with their status and `Stop` for one in progress. The new-chat picker (`Ctrl+N`; the surface `NewChat`): `Where should Mike work?`, the recent folders (name, path left-to-right and shortened in the middle, a missing one greyed), `Choose a folder…` (`Ctrl+O`, `Platform.pickFolder`), `General chat, no folder`, and a line for engine and model that opens the same choices as the model menu's left column; Enter on a row sends `CreateChat` and opens the new chat from the accepted value when it arrives in the state; `Ctrl+Shift+N` skips the picker and creates with the last choices; a blank chat's pane shows `New chat · not started` with its folder and `Change folder` (`SetChatFolder`), and closing a blank chat's pane sends `CloseBlankChat`.

- [ ] **Step 1: Failing tests.** `ActivityTabTest`: `the steps are the chat's TOOL messages, newest turn first`; `selecting a step shows its whole text, left-to-right also in a Hebrew window`; `Copy copies exactly the step's text`; `a step selected from a message group (side model set from outside) is shown and scrolled to`. `FilesTabTest`: `fileTree groups by folder, folders first, names sorted without regard to case`; `the filter keeps matching files and their folders`; `each change value has its mark and UNKNOWN has none`; `the query is asked once on open and again when the run ends, not on every state change` (count through `onQuery`); `a Hebrew file name and a name with spaces show whole`; `a refused or failed query shows Try again, which asks again`. `DetailsTabTest`: `it shows the node name, the thread id and the chat id, each copyable`; `a helper's Stop sends StopChat with the helper's id and is absent for a finished helper`. `NewChatTest`: `Enter on a recent folder sends CreateChat with that folder and the default engine`; `General chat sends CreateChat with no folder`; `the new chat opens when it appears in the state, by the id of the accepted result, and not before`; `a refused CreateChat keeps the picker open and shows the node's message`; `a missing folder cannot be chosen`; `a picked folder outside the recent list is sent as picked` (`FakePlatform`); `Ctrl+Shift+N sends CreateChat at once with the last engine and folder`; `closing a blank chat's pane sends CloseBlankChat; closing a started chat's pane sends nothing`.
- [ ] **Step 2: Implement. Run; expected: PASS.**
- [ ] **Step 3: Cases** (`side/…`): each tab filled and empty; a selected step; the file tree with every mark and a filter; details with helpers; the side area as an overlay at 1100 wide; the picker with folders, with a missing folder, with an engine missing; the blank chat pane. Render, look, fix.
- [ ] **Step 4: Commit** — `feat(desktop): the side area and the new-chat picker`.

---

### Task B10: First run

**States:** F01 to F10. **Design:** DESIGN §4.5; mockup 11. **Samples:** `firstRun()`, `starting()`, `signedOut()`, `runtimeError()`; sign-in states through `StartSignIn` on the fake and `setState`.

**Files:** `firstrun/FirstrunSlots.kt` (fill), `Welcome.kt`, `Consent.kt`, `Engines.kt`, `FirstPlace.kt`, `FirstrunStrings.kt`, `FirstrunTags.kt`; tests `firstrun/StepsTest.kt`, `ConsentTest.kt`, `EngineStepTest.kt`; cases `FirstrunCases.kt`.

**Interfaces:** Consumes `NodeState.consent`, `engines` (runtime stage, progress, message, version; sign-in: signed out, in progress with `userCode`, `loginUrl`, `needsPastedCode`, signed in with a label, failed with a message, unknown); intents `AcceptConsent(textVersion)`, `PrepareEngine`, `StartSignIn`, `CancelSignIn`, `CompleteSignIn`, the intent that re-reads an engine's install and sign-in state (facts say `RefreshAccount`; read its KDoc first), `CreateChat`. The step shown is in `AppState.screen`.

What to build: four steps with a step line and Back. 1 Welcome: `Get started`, and `Language: System ▾` (System, English, עברית), which changes the language of the whole app at once and is saved in the preferences. 2 Consent: the three statements of the design, each with a checkbox, `I agree` enabled only when all three are ticked; it sends `AcceptConsent` with the text version the node gives. 3 Engines: a card per engine. Codex: preparing with a bar and a percent (and the node's `message` under it); ready and signed out with `Sign in`; sign-in in progress with the code in mono 28, `Copy code`, `Open sign-in page` (`Platform.openLink` of `loginUrl`), `Cancel`; the pasted-code form when `needsPastedCode` (a field and `Continue` → `CompleteSignIn`); signed in (`Codex is ready · signed in` and the label); failed with the node's message and `Try again`; runtime error with the message and `Download again`. Claude: not installed (`Open install page`, `Check again`); found and signed out (`Sign in inside Claude Code, then check again.` with `Check again`; the button that opens a terminal is plan 2E's); signed in. `Continue` is enabled when at least one engine is ready and signed in; `Skip for now` is always there. 4 First place: recent folders if any, `Choose a folder…`, `General chat`, and the two checkboxes of the design (stored in the preferences); `Start` sends `CreateChat` and leaves first run when the chat appears.

- [ ] **Step 1: Failing tests.** `StepsTest`: `the steps go 1 to 4 and Back returns without losing ticks`; `the language choice changes the texts of the open step at once and is saved`; `in Hebrew the step line runs right to left and Back's arrow points right`; `first run ends only when consent is accepted and the place step is done or skipped`. `ConsentTest`: `I agree is disabled until all three are ticked`; `it sends AcceptConsent with the node's text version, once`; `a refused AcceptConsent stays on the step and shows the message`. `EngineStepTest`: one test per card state above, asserting the texts and the intent of each button; `the code is left-to-right and Copy code copies exactly it`; `Open sign-in page opens the node's URL, and a URL that is not http or https is not opened`; `Continue is enabled by a ready signed-in engine and by nothing else`; `an engine other than Codex and Claude has no card`; `a sign-in state this build does not know shows one neutral line and Check again`.
- [ ] **Step 2: Implement. Run; expected: PASS.**
- [ ] **Step 3: Cases** (`firstrun/…`): each step; the consent with one tick and with three; each card state of both engines; the first place with and without recent folders; every one in Hebrew and at 640 wide. Render, look, fix.
- [ ] **Step 4: Commit** — `feat(desktop): first run`.

---

### Task B11: Settings

**States:** G01 to G08, G10 to G12 (G09 is left out). **Design:** DESIGN §4.6, §6; mockup 12. **Samples:** `busy()`, `signedOut()`, `runtimeError()`; update phases and paired nodes by `setState`.

**Files:** `settings/SettingsSlots.kt` (fill), `Frame.kt`, `GeneralPage.kt`, `ChatsPage.kt`, `EnginesPage.kt`, `MemoryPage.kt`, `UsagePage.kt`, `KeyboardPage.kt`, `DevicesPage.kt`, `PrivacyPage.kt`, `AboutPage.kt`, `SettingsStrings.kt`, `SettingsTags.kt`; tests `settings/FrameTest.kt`, `PrefsPagesTest.kt`, `EnginesPageTest.kt`, `MemoryPageTest.kt`, `KeyboardPageTest.kt`, `AboutPageTest.kt`; cases `SettingsCases.kt`.

**Interfaces:** Consumes `UiPrefs` and its store, `KeyMap`, `NodeState.settings`, `engines`, `codexAccounts`, `memory`, `consent`, `update`, `nodes`, `NodeInfo`; the intents the facts name for each page (row G02 to G10 of facts §1.7): read the KDoc of each before use. `SettingsTab` (an enum made in task A7) has the nine pages.

What to build: a page list on the start side and the page on the other, `Esc` or the back arrow returns to the main screen, `Ctrl+,` opens it. General (preferences only): language (System, English, עברית), theme (System, Dark, Light), text size (80 to 200 %), what the close button does (to the tray or quit), start with Windows (stored only; plan 2E acts on it), notifications (on or off, with the note `Only when Mike is not in front`). Chats: Enter steers or queues while a run is live, send with Enter or Ctrl+Enter, show work (collapsed or open), default permission (`SetDefaultPermission`). Engines and accounts: per engine its state and version line (`0.166.0 · sha256 verified` from the node's fields), sign in and sign out, the default model and effort (`SetEngineDefault`), the default engine (`SetDefaultEngine`), long context where the node offers it (`SetLongContext`); Codex accounts: the list, add (`AddCodexAccount`), switch, remove with a confirmation; reset credits where given. Memory: every field of `NodeState.memory` with its intent; the profile text is asked with `Query.MemoryProfile`, edited in a field and saved with `WriteMemoryProfile`; `Clear memory` and `Restore backup` behind confirmations; `Review now`. Usage: per engine each window with a bar, what is left and when it resets, when it was read, `Refresh`. Keyboard: every command with its chord; a click on a chord waits for the next key press and rebinds, a chord in use is refused with the name of the command that has it, `Reset` per row and `Reset all`. Devices: `Name other devices will see` (`RenameNode`), the node id left-to-right with `Copy`, paired nodes if any with reachable or not, else `No other devices yet`. Privacy: the consent text and when it was accepted, `Withdraw consent` behind a confirmation (`WithdrawConsent`), what is stored where. About and updates: the version, the update state in each phase with its button (`Check for updates`, `Download`, `Restart to update`, `Try again`), the third-party notices (the font licences and the libraries' names).

- [ ] **Step 1: Failing tests.** `FrameTest`: `each tab shows its page and the choice survives leaving and coming back`; `OpenSettings from the node lands on the mapped page` (the screen state is set by the shell; assert the page drawn for each mapped value); `Esc returns to the main screen with the focus where it was`. `PrefsPagesTest`: `each control of General and Chats writes its preference and the store is saved`; `language and theme change the open page at once`; `text size 200 % relays out the page without cutting a control off` (every tagged control is displayed or reachable by scrolling); `default permission sends SetDefaultPermission and shows the node's value, not the clicked one, until the state arrives`. `EnginesPageTest`: `the version line is built from the node's fields`; `Sign out asks, then sends SignOut for that engine`; `Remove account asks; Switch does not`; `only Codex and Claude have a section`; `a control the node refuses shows the node's message beside it`. `MemoryPageTest`: `the profile is asked once when the page opens`; `Save sends WriteMemoryProfile with the edited text; an unchanged text sends nothing`; `Clear memory sends only after the confirmation`. `KeyboardPageTest`: `a rebind changes the chord shown and the key map in the preferences`; `a chord in use is refused and names the other command`; `Reset all gives the defaults`; `Esc while waiting for a key leaves the chord as it was`. `AboutPageTest`: one test per update phase asserting the text and the button's intent; `UNKNOWN shows the version only`.
- [ ] **Step 2: Implement. Run; expected: PASS.**
- [ ] **Step 3: Cases** (`settings/…`): each page in dark and light as the matrix gives; Engines with a signed-out engine and with a runtime error; Keyboard while waiting for a key and with a refused chord; About in each update phase; every page in Hebrew and at 640 wide (the page list becomes a top row). Render, look, fix.
- [ ] **Step 4: Commit** — `feat(desktop): settings`.

---

### Task B12: The palette, the key map and the dialogs

**States:** Q01, Q02, Q03, X01 to X04. **Design:** DESIGN §4.7, §4.8, §5.4, §6, §7, §8; mockups 14, 15. **Samples:** `busy()` with `SampleSearch.install`; update `READY` by `setState`.

**Files:** `overlays/OverlaysSlots.kt` (fill), `Palette.kt`, `PaletteModel.kt`, `KeyMapSheet.kt`, `Dialogs.kt`, `OverlaysStrings.kt`, `OverlaysTags.kt`; tests `overlays/PaletteModelTest.kt`, `PaletteTest.kt`, `KeyMapSheetTest.kt`, `DialogsTest.kt`; cases `OverlaysCases.kt`.

**Interfaces:** Consumes `NodeState.chats`, `recentFolders`, `Query.SearchChats` and its result, `Command`, `KeyMap`, `AppActions`, `DialogFrame`; the dialog kinds of `Surface.Dialog` (made in task A6: stop all, delete chat, quit, restart to update, full access, clear queue, and the confirmations of settings). Produces `class PaletteModel` (pure: `fun results(query: String, node: NodeState, hits: List<…>): List<PaletteGroup>`) and the three slots.

What to build: the palette (`Ctrl+K`; a field with `Search chats and actions`; groups `Needs you`, `Chats`, `Folders`, `Actions`, in that order, each at most five rows with `Show all`; an empty query lists the chats that need the user, then recent chats, then actions; text filters titles at once and asks `SearchChats` 200 ms after the last key for hits in messages, shown with the matching line; `>` first shows actions only; arrows, Enter opens or runs, `Ctrl+Enter` opens a chat in a new pane; every action shows its chord from the key map; a folder row starts a new chat there); the key map sheet (`F1` or `Ctrl+/`: every command by group with its current chord, a filter field, a link to the Keyboard settings); the dialogs: stop all (`Stop 3 working chats?` / `Steps that already ran are not undone.`; `Stop all` sends `StopAll`), delete (`Delete "<title>"?` / `This removes the chat and its messages from this computer.`; focus on `Cancel`; `Delete` sends `DeleteChat` and then the toast `Chat deleted`, or the node's refusal as a toast), quit (`Quit Mike? 2 chats are working.` with `Stop all and quit`, `Cancel`: it sends `StopAll` and then calls the quit callback of the environment; with no working chat there is no dialog), restart to update (`Restart to update? 1 chat is working.` with `Restart` → `InstallUpdate`, `Later`). Every count in a dialog is read from the state when it is drawn, and a dialog whose subject is gone closes.

- [ ] **Step 1: Failing tests.** `PaletteModelTest`: `the groups come in the design's order and empty ones are absent`; `an empty query lists needy chats first`; `a title match ranks a start-of-word match above a contained one`; `> lists only actions and filters them by the rest`; `a hit in a message shows under Chats with its line, and a chat matched by title and by message appears once`; `each group is cut at five with a Show all row`. `PaletteTest`: `typing asks SearchChats once, 200 ms after the last key, with the text`; `a slow answer for an older text is dropped`; `Enter on a chat opens it and closes the palette; Ctrl+Enter opens it in a new pane`; `Enter on an action runs the command`; `an action's chord is the key map's current one`; `Esc closes and the focus returns`; `Hebrew text finds Hebrew titles`. `KeyMapSheetTest`: `it lists every command once`; `a rebound chord shows as rebound`; `the filter matches the command's name in the UI language`. `DialogsTest`: `Stop all shows the number of chats in progress and sends one StopAll`; `the count follows the state while the dialog is open`; `Delete opens with the focus on Cancel, Enter there cancels, and Delete sends one DeleteChat`; `a refused delete shows the node's message`; `the delete dialog closes when its chat is gone`; `quit with nothing working calls quit at once and sends nothing`; `quit with work sends StopAll and then quits`; `Restart sends InstallUpdate; Later sends nothing`; `no dialog text holds a forbidden word in either language`.
- [ ] **Step 2: Implement. Run; expected: PASS.**
- [ ] **Step 3: Cases** (`overlays/…`): the palette empty, with a query, with `>`, with no result; the key map; each dialog; all in Hebrew and at 640 wide. Render, look, fix.
- [ ] **Step 4: Commit** — `feat(desktop): command palette, key map and dialogs`.

---

### Task B13: Attention: the window title, notifications, the tray, live regions

**States:** W01, W02, T01, T02, T03, X05, X06's wording. **Design:** DESIGN §3.1, §7, §12, §14 (no buttons on a notification); mockup 05-C. **Samples:** `busy()`, `live(scope)`, `empty()`.

**Files:** `attention/AttentionSlots.kt` (fill), `WindowTitle.kt`, `NotificationPlanner.kt`, `TrayModel.kt`, `Announcer.kt`, `AttentionStrings.kt`, `AttentionTags.kt`; tests `attention/WindowTitleTest.kt`, `NotificationPlannerTest.kt`, `TrayModelTest.kt`, `AnnouncerTest.kt`; cases `AttentionCases.kt`.

**Interfaces:** Consumes `NodeState.chats` (old and new), `Notifier`, `AppState` (which chats are visible), `AppEnvironment.clock`. Produces:

```kotlin
fun windowTitle(node: NodeState, strings: MikeStrings): String     // "Mike", "Mike — 1 needs you", "Mike — 2 need you"
/** Pure. Given the state before and after, what is visible and whether Mike is in front, what to tell the system. */
class NotificationPlanner(strings: MikeStrings) {
    fun plan(before: NodeState, after: NodeState, visibleChats: Set<String>, inFront: Boolean, now: Long): List<Notification>
}
class TrayModel(node: NodeState, strings: MikeStrings) { val tooltip: String; val needYou: Int; val working: Int; val items: List<TrayItem> }
```

What to build: the title; the planner (one notification when a chat starts to need the user — approval, question, panel, limit, stop not confirmed, held queue — and when a run ends as done or failed; none while Mike is in front and that chat is visible; none when notifications are off; events of several chats within 5 s become one (`3 chats need you`); the title is the chat's title, the body one line by kind, with no command text longer than 80 characters and never a file's content; a click target is the chat id; a notification is cleared when its chat no longer needs the user); the tray model (the tooltip `Mike — 2 need you · 3 working`, items: the chats that need the user by title, `New chat`, `Stop all` when something works, `Settings`, `Quit`); `Announcer`, an invisible composable with two live regions: polite for run status, at most one per 5 s per chat, and assertive for approvals and questions (`Approval needed in <title>`); the in-window notice shown once when the window is first closed to the tray (`Mike is still running in the tray`) — the text and the "shown once" preference only; the tray itself is plan 2E.

- [ ] **Step 1: Failing tests.** `WindowTitleTest`: `no one, one, two` in both languages; `helpers are not counted: only chats whose parent is null`. `NotificationPlannerTest`: `a chat that starts to need approval gives one notification with its title`; `one per kind of need` (six tests) and `one for done and for failed`; `nothing for a chat that is visible while Mike is in front, and one when Mike is not in front`; `nothing when notifications are off`; `three chats within 5 s give one merged notification, two events 6 s apart give two`; `no change of need gives nothing` (a status that changes from one working stage to another); `a long command is cut at 80`; `a chat that no longer needs you asks for its notification to be cleared`; `the same state twice gives nothing the second time`. `TrayModelTest`: `the tooltip counts as the design says`; `Stop all is present only when something works`; `the needy chats come oldest first`. `AnnouncerTest`: `an approval is announced assertively once`; `status changes of one chat inside 5 s are announced once, the latest`; `two chats are announced independently`.
- [ ] **Step 2: Implement. Run; expected: PASS.**
- [ ] **Step 3: Cases** (`attention/…`): one sheet that prints, for `busy()`, the window title, the tray tooltip and items, and the notifications a `live` run produces, in both languages (pictures of text, since the real surfaces belong to the system). Render, look, fix.
- [ ] **Step 4: Commit** — `feat(desktop): window title, notification rules, tray model and live regions`.

---

## Phase C

Each phase-C task starts from the merged phase B. It may fix any file of `:desktop`; every fix has a test. Tests are whole-app tests through `appTest`, on `SampleNodes.live(scope)` unless said, and assert on the intents the node received (`sent()`), on the semantics tree, and on `node.violations()` being empty at the end. Rule numbers are those of facts §2.

### Task C1: Sending, steering and the queue, end to end

**Files:** Test: `desktop/src/test/kotlin/dev/androidagent/desktop/rules/SendingRulesTest.kt`, `SteerQueueRulesTest.kt`, `QueueRulesTest.kt`. Modify: what the tests show to be wrong.

- [ ] **Step 1: Failing tests** (one test per line; the rule in brackets).
  - `SendingRulesTest`: `Enter in the composer of an idle chat makes one Submit, the message appears from the state, and the row moves to Working` [1, 9]; `the same with Ctrl+Enter when the preference is set` [1]; `a state change between the key press and the node's answer does not change what was sent` [2]; `a refusal restores the draft, shows the reason for 6 s, then hides it` [3]; `a refusal after the user typed again leaves the new text alone` [3]; `typing makes one SaveDraft 150 ms after the last key; closing and reopening the app state on the same node shows the draft` [4]; `typing then Enter inside 150 ms: Submit is the last intent, no SaveDraft follows` [5]; `the node seeds a draft (SeedDraft): the field shows it and the request is acknowledged` [6, 7]; `while a question waits, typed text and Enter send Submit and the card goes when the state says so` [8]; `ten intents fired in one frame arrive in order` [10]; `no control is enabled that the composer state forbids, for every sample chat` (walk all chats of `edgeCases()`: Stop, Send, the switch, the chips against the flags) [12].
  - `SteerQueueRulesTest`: `the switch is visible for the whole life of a run and gone after` [13]; `the note follows the choice` [14]; `Ctrl+Enter sends the other choice once` [15]; `each forced reason shows its text and Submit carries QUEUE` [16]; `a steered message shows the Steered tag in the list; a queued one shows only under Up next` [17]; `the presets of the fake for starting, running, stopping and idle each draw as the design says` [18].
  - `QueueRulesTest`: `Edit, Enter saves; Esc leaves the item as it was` [19]; `Alt+Up edits the last queued item; Ctrl+Enter in an empty composer sends the oldest now` [20]; `the held banner's Resume runs the items in order, and Clear removes them after a confirmation` [21]; `stopping one chat holds its queue and leaves another chat's queue running` [22]; `Remove sends CancelQueued at once and there is no Undo` [23, ruling 11].
- [ ] **Step 2: Run; fix what fails in the screens; run `gradlew.bat :desktop:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `test(desktop): sending, steering and queue rules across the app`.

### Task C2: Stop, cards, and model choices, end to end

**Files:** Test: `desktop/src/test/kotlin/dev/androidagent/desktop/rules/StopRulesTest.kt`, `CardRulesTest.kt`, `CardFocusTest.kt`, `ModelRulesTest.kt`. Modify: what the tests show to be wrong.

- [ ] **Step 1: Failing tests.**
  - `StopRulesTest`: `Ctrl+., Esc Esc, the row menu, the palette action and the tray model's item each send StopChat for the focused or chosen chat` [24]; `Ctrl+Shift+. opens the dialog with the number of working chats, and Stop all sends one StopAll` [25]; `no text reachable in any gallery case holds a forbidden word, in English or Hebrew` (walk the semantics tree of every case) [26]; `with stopConfirms false: the stop card appears, Check again and Force end work, and after Force end the uncertain block is drawn` [27, 28]; `after a stop the pill, the row and the composer all follow the state, with no moment where Stop is enabled while canStop is false` [28].
  - `CardRulesTest`: `Y, N, S answer the card of the focused pane only` [29]; `Allow for this chat is offered exactly when the node offers it` [31]; `a long approval folds at 12 lines` [32]; `Ctrl+Shift+A opens the chat with the oldest request and puts the focus on its card` [33]; `the assertive announcement names the chat` [34]; `digits answer a question, O goes to the composer, K skips` [35]; `a denied approval ends the run and the note You denied: … is drawn` [36].
  - `CardFocusTest` (Review Focus 3): `a card that appears while the composer has text leaves the focus and the caret where they were, and the next key is a letter in the field`; `a card that appears while the composer is empty and its pane is focused takes the focus`; `a card in a pane that is not focused never takes the focus`; `Esc in a card returns to the composer`; `when the card goes, the focus returns to the composer`.
  - `ModelRulesTest`: `the running-turn header and the switch note are shown while a run is live` [37, 38]; `the chip shows → Claude until the state applies the pick, then the new engine` [38]; `the permission menu has two choices and no shortcut` [39]; `Ctrl+Shift+P toggles plan mode` [40].
- [ ] **Step 2: Run; fix; run `gradlew.bat :desktop:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `test(desktop): stop, approval, question and model rules across the app`.

### Task C3: The list, panes, keys, unknown values and stale surfaces

**Files:** Test: `desktop/src/test/kotlin/dev/androidagent/desktop/rules/ListPaneRulesTest.kt`, `KeyboardRulesTest.kt`, `TimingRulesTest.kt`, `UnknownValuesTest.kt`, `StaleSurfaceTest.kt`, `AccessTest.kt`. Modify: what the tests show to be wrong.

- [ ] **Step 1: Failing tests.**
  - `ListPaneRulesTest`: `while a live run plays, a chat moves Working → Needs you → Working → Today as its flags change, and is never in two sections` [41, 42, 48]; `a hovered or focused row does not change place until the pointer or focus leaves` [43]; `a chat opens in one pane only; Ctrl+W with one pane does nothing` [44]; `Ctrl+\, Ctrl+Enter and middle click open a new pane` [45]; `Ctrl+B and Ctrl+J` [46]; `the shrink order at 1279, 1100, 899 and 640 wide with one, two and three panes` [47].
  - `KeyboardRulesTest`: `every command of the key map does something or is disabled with a reason in at least one state` (a table in the test: command, set-up, expected effect; one row per command of DESIGN §6) [49, 50, 51]; `commands are found by key, not by the character typed: an event with a Hebrew character and the key of K opens the palette` [52]; `in every dialog Enter is the primary action and Esc dismisses; destructive ones open on Cancel` (walk every dialog kind) [53]; `every focusable node of every gallery case shows the focus ring when focused by keyboard` (walk with Tab; assert the ring modifier's semantics flag) [54]; `Tab order in a pane is header, messages, dock, composer, chips, and reversed order with Shift` (DESIGN §6 focus rules).
  - `TimingRulesTest`: `status announcements: at most one per 5 s per chat; approvals at once` [55]; `a toast lasts 5 s on the injected clock; two notifications inside 5 s merge` [56]; `every relative time changes when the injected clock moves and not otherwise` (walk the gallery: render twice with the wall clock an hour apart and the injected clock the same; equal pictures) [57].
  - `UnknownValuesTest` (Review Focus 2): `every chat of edgeCases opens in a pane without an exception, in both languages`; `for each enum of the contract that the UI reads, a state holding UNKNOWN draws and offers no action beyond what the composer state allows` (a table: the enum, where it is set, the tag of the neutral drawing); `an unknown role string and an unknown state string draw as plain text`.
  - `StaleSurfaceTest` (Review Focus 5): `removeChat while its row menu is open: the menu closes, no intent is sent`; `while its delete dialog is open: the dialog closes`; `while it is open in a pane: the pane shows gone, then closes, and its draft save is dropped`; `while the palette lists it: the row goes`; `a pending pick applied while the model menu is open: the mark moves`; `an approval answered elsewhere while its card has the focus: the card goes, the focus returns to the composer, and a Y pressed in the same frame sends nothing for the old card`; `a queued item that ran while it was being edited: the edit field closes and says the message was sent`.
  - `AccessTest`: `every clickable node of every gallery case has a name` (walk the semantics tree; a list of allowed exceptions in the test, empty at the start); `no two siblings share a name and a role`; `headings are marked as headings in settings, first run and dialogs`; `the list, each pane and the side area are named regions`.
- [ ] **Step 2: Run; fix; run `gradlew.bat :desktop:test --no-daemon`; expected: PASS.**
- [ ] **Step 3: Commit** — `test(desktop): list, pane, keyboard, unknown-value and stale-surface rules`.

### Task C4: The whole-app pass over the pictures

**Files:** Test: `desktop/src/test/kotlin/dev/androidagent/desktop/rules/NothingLostTest.kt`, `desktop/src/test/kotlin/dev/androidagent/desktop/gallery/cases/JourneyCases.kt`; Modify: `GalleryTest.kt` (two tests added), and what the pass shows to be wrong.

- [ ] **Step 1: Close the inventory.** Add to `GalleryTest`: `no group is without cases`; `every one of the 179 ids is shown by a case or named in leftOut`. Run; add the cases that are missing.
- [ ] **Step 2: Failing tests** (`NothingLostTest`, Review Focus 4), for each whole-window case of the gallery, at 640×900 and at 1440×900 with zoom 200 %, in both languages: `every tagged control of the case at 1440 wide is still in the tree, displayed or reachable by one named action` (the drawer button, the side-area button, a scroll); `no text node is clipped unless its semantics say it is shortened` (compare each text node's laid-out size with its bounds); `no two controls overlap` (bounds of clickable nodes do not intersect, except a parent and its child).
- [ ] **Step 3: Journeys.** `JourneyCases` (`journey/…`): eight whole-window cases, each a moment of real use on `SampleNodes.live`, set by `advance` and intents in `arrange`: a first message sent; a run thinking with a queued message; an approval waiting with a draft half typed; two panes, one working and one asking; a stop not confirmed; a limit reached; a Hebrew chat with the side area open on a step; the narrow window with the drawer open on a needy chat.
- [ ] **Step 4: Render everything and read it.** Run `gradlew.bat :desktop:renderScreens --no-daemon` and note the number of pictures and the time. Open every group's `index.html` list through `manifest.json`, and for every case read at least the dark English wide and the light Hebrew narrow pictures against its `look` lines and its mockup. Fix what is wrong at its cause: a shared component if several groups differ in the same way (move a private copy a group made into `components` and use it in the others), a token if a colour or size is off everywhere. Write, in the report, a table: case, what was wrong, what changed.
- [ ] **Step 5: The sample window.** Run `gradlew.bat :desktop:runSample --no-daemon` and `gradlew.bat :desktop:runSample -Plang=he -Ptheme=light --no-daemon`. In each: send a message and watch the scripted reply; drag a file onto the composer and onto a list row; drag both splitters; resize the window through the three width classes; open the palette, the model menu and settings with the keyboard only; with a Hebrew keyboard layout active, press `Ctrl+K`. Say in the report what worked and what did not. (No real engine is involved: the node is the fake.)
- [ ] **Step 6: Run the gate of "How the work is split"; expected: PASS. Commit** — `test(desktop): whole-app picture pass, journeys, and nothing lost when narrow or zoomed`.

---

## What the QA agents look at

After phase C the architect sends QA agents over `desktop/build/screens`. Each takes some groups and reads `manifest.json` for the cases and their `look` lines. For every case, in all eight pictures:

1. **The mockup.** Layout, spacing, sizes and colours against the mockup named in the case's task, with `DESIGN.md` deciding where the two differ (ruling 10).
2. **Hebrew.** Read every Hebrew text: is it correct, natural, consistent with the glossary, free of gendered address? Does it start at the right? Are paths, commands, code, model names and key caps left-to-right and in one piece? Do numbers sit beside the word they belong to? Do chevrons, back arrows and the send-to-side icon point the other way, and do Stop, the bolt, the clock and the check not flip?
3. **The two themes.** The same information in both; no text that disappears into its ground; the amber, red and green states still tell themselves apart in light.
4. **Narrow.** Nothing cut off, nothing overlapping, the drawer and the overlay side area in place, every action still there.
5. **Words.** Short and plain; the fixed strings of the design letter for letter; node text left as the node gave it; nothing that says a stop took back what already ran.
6. **State honesty.** A disabled control looks disabled and says why where the design says so; an unknown value looks plain, not broken; a picture never shows a count, a time or a name the sample does not hold.
7. **Across groups.** The same thing looks the same everywhere: a chat's title, a status glyph, a model name, a time, a key cap, a danger button.

A QA finding names the case id, the picture file, what is seen and what is expected. Findings go to one implementer at a time after phase C.

## For the report (the architect adds these at merge)

- `android.yml`: add `:desktop:test` (and `:text-rules:test :text-rules:animalsnifferMain`) to the Gradle line. **Rendering on Linux with no display has not been run**: the first CI run is the proof. If it fails for a missing system library, the fix belongs in the workflow (a package to install, or a virtual display), not in the tests.
- `AGENTS.md`: the modules `:desktop` (the desktop UI, Compose Multiplatform, on `MikeNode` only) and `:text-rules`; the commands `:desktop:renderScreens` (`-Pscreens=<prefix>`) and `:desktop:runSample` (`-Psample`, `-Plang`, `-Ptheme`); the full gate gets `:desktop:test`.
- `docs/ARCHITECTURE.md`: rulings 1 to 5, 7 to 9, 11 and 14 of this plan; the slot and group structure; the rule that `:desktop` main code never depends on `:node-testkit`.
- `PROGRESS.md`: the command evidence of the gate, the number of pictures rendered, what the sample-window checks of tasks A7 and C4 showed, and the gaps: no real node, no real window behaviour (tray, notifications, title-bar tint, start with Windows), no screen-reader run, Linux rendering unproven.
- `settings.gradle.kts`: this plan and plan 2B-2 each add a last line; the merge keeps both.
- Third-party notices: Heebo and JetBrains Mono (OFL 1.1), JetBrains Markdown (Apache 2.0), Compose Multiplatform and Material Icons (Apache 2.0).
- The Hebrew glossary of task A2 and the Hebrew of every group are drafts until the user has read them.

## Left for later plans

Each line names the contract change it waits for, or the plan that owns it. No file of `:node-contract` is changed by this plan.

- **`Undo` after deleting a chat** (L36). Needs an undelete intent, or a delete that the node holds back for some seconds.
- **`Undo` after removing a queued message** (rule 23). Needs the same for `CancelQueued`, or an intent that puts an item back at its place.
- **Counts in the stopped note and in an activity group's header** (P31, P11's `Ran 4 commands, changed 2 files · 1 failed`). Needs structured activity steps: kind, command, exit code, files changed, failed or not.
- **The Activity tab's command, exit chip, output and diff** (S01 as drawn). The same structured steps, with output and diff.
- **Several approvals or questions at once, `1 of 3`, `Back`, multi-choice, `Recommended`** (K09, K13). Needs a list of cards in `RunView`, a multi-choice question, a recommended option.
- **The offline bar** (O03). Needs a connectivity field in `NodeState`.
- **`Restart Codex`** (P17). Needs an intent that restarts an engine's process.
- **A real retry** (P16). `Retry` re-sends the text; a `RetryTurn` intent would keep attachments and not repeat the user message.
- **Megabytes while downloading** (F03). Needs byte counts beside `RuntimeView.progress`.
- **Usage per account** (mockup 07-A). Needs usage on each Codex account.
- **`Mark all read` as one action.** Works today as one `MarkSeen` per chat; a `MarkAllSeen` intent would make it one step.
- **Settings pages the node can open.** `SettingsPage` lacks chats, usage, keyboard, privacy; they open only from the UI.
- **Settings: Advanced** (G09). The design does not say what is on it. Plan 2E.
- **Live cards inside a reply** (`mike-card` fences). Drawn as a code block. Needs the card to be part of the contract's message.
- **Other devices: the phone as a node, moving a chat, takeover** (R01, C09's full design). Later stages; the composer already draws `HOME_NOT_REACHABLE` plainly.
- **The taskbar badge** (T04), **the tray icon, real notifications, the title-bar tint, start with Windows, the close-to-tray behaviour, opening a terminal for Claude's sign-in, a native folder dialog, reading the system theme, text scale and reduced-motion settings.** Plan 2E, behind the interfaces of ruling 14.
- **A screen-reader run** (the Java Access Bridge with NVDA or Narrator). Plan 2E; this plan pins names, roles and live regions in the semantics tree only.
- **Image goldens in CI.** Not planned (ruling 9).
