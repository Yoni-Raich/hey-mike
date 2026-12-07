# Mike Desktop stage 1: shared JVM modules — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The engine modules and the phone's pure presentation logic build as plain JVM modules that a desktop app can depend on, with no change in how the phone app behaves.

**Architecture:** `:engine-codex`, `:engine-claude`, `:mcp-loopback` and `:remote` stop being Android libraries; their one Android class moves into `:app`. A new JVM module `:ui-logic` takes the presentation logic that has no Android or Compose dependency, with its tests. `:app` depends on all of them as before.

**Tech Stack:** Kotlin 2.1.0, Gradle 8.9, AGP 8.7.3, JUnit 4, Java 17 bytecode.

**Spec:** `docs/superpowers/specs/2026-12-07-mike-desktop-design.md` (stage 1) and `docs/superpowers/specs/2026-12-07-mike-node-contract-design.md` (section "Code layout"). Evidence that this works: `docs/superpowers/spikes/2026-12-07-spike-0a-jvm-engines.md`, and the throwaway branch `spike/0a-jvm-engines` whose diff may be read but not merged.

## Global Constraints

- No behaviour change in the phone app. No public signature changes except visibility widened where a moved declaration is now used across modules.
- Build on this machine: `JAVA_HOME=C:\Program Files\Android\Android Studio\jbr`, `gradlew.bat`, `--no-daemon`. The default `java` (26) must not be used. `ANDROID_HOME` is already set.
- `:app:lintDevDebug` must pass. Never add a lint baseline or weaken CI (`AGENTS.md`).
- New Kotlin files carry the licence header used by the file they came from, or by neighbouring files in their module.
- Commits: conventional messages, no `git commit -s`. Each message ends with the two lines `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and `Signed-off-by: Claude Opus 5.5 <noreply@anthropic.com>`.
- No push and no pull request. Work only in the stage checkout.
- Decisions are recorded in `docs/ARCHITECTURE.md`; command evidence and untested gaps in `PROGRESS.md` (`AGENTS.md`). Both files are long: add one short section at the top of each, in the style of the newest entries.

## Review Focus

1. **A release build with minify turned on later:** the JSch keep rules must be applied by `:app`, because a JVM module cannot carry consumer rules. Task 1 checks that `assembleDevRelease` still builds and that the rules file is named in the release build type.
2. **Phone logs:** the two log lines that used `android.util.Log` must still reach logcat. No test can show this without a phone; Task 1 records it as an untested gap in `PROGRESS.md` for the stage gate.
3. **`Dispatchers.Main` in the app:** the four modules stop bringing `kotlinx-coroutines-android`. Task 1 makes `:app` declare it and runs `:app:testDevDebugUnitTest`.
4. **CI task names:** a JVM module has `test`, not `testDebugUnitTest`. Task 1 runs the exact Gradle line of `android.yml` locally.
5. **Tests lost in a move:** Task 3 compares the number of tests run before and after; the totals must be equal.

---

### Task 1: The four engine modules build as JVM modules

**Files:**
- Modify: `engine-codex/build.gradle.kts`, `engine-claude/build.gradle.kts`, `mcp-loopback/build.gradle.kts`, `remote/build.gradle.kts`
- Delete: `engine-codex/src/main/AndroidManifest.xml`, `engine-claude/src/main/AndroidManifest.xml`, and the manifests of `:mcp-loopback` and `:remote` if they exist
- Modify: `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexEngine.kt` (the `android.util.Log.w` call near line 69)
- Modify: `remote/src/main/kotlin/dev/androidagent/remote/RemoteHub.kt` (the `android.util.Log` call near line 1021)
- Move: `remote/src/main/kotlin/dev/androidagent/remote/KeystoreSecretBox.kt` → `app/src/main/java/dev/androidagent/app/KeystoreSecretBox.kt`, package `dev.androidagent.app`; update its two users (`AgentApplication.kt`, `ConnectedAppsController.kt`)
- Move: `remote/consumer-rules.pro` → `app/jsch-rules.pro`; name it in the release build type's `proguardFiles(...)` in `app/build.gradle.kts`
- Modify: `app/build.gradle.kts` (declare `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0`)
- Modify: `.github/workflows/android.yml` (the Gradle line), `AGENTS.md` (the "CI" bullet, if its wording is no longer true)
- Modify: `docs/ARCHITECTURE.md`, `PROGRESS.md`

**Interfaces:**
- Consumes: `SecretBox` in `remote/src/main/kotlin/dev/androidagent/remote/RemoteStore.kt` (already an interface).
- Produces: JVM modules `:engine-codex`, `:engine-claude`, `:mcp-loopback`, `:remote` with unchanged packages and public API; `dev.androidagent.app.KeystoreSecretBox`.

- [ ] **Step 1: Record the baseline.** Run the Gradle line of `.github/workflows/android.yml` (line 39) as it is today, with `gradlew.bat` and `--no-daemon`, and keep the number of tests run per module. Expected: `BUILD SUCCESSFUL`. If it fails before any change, stop and report the failure as found.
- [ ] **Step 2: Convert the build files.** Each of the four modules: `plugins { kotlin("jvm") }` (keep `kotlin("plugin.serialization")` where it is used), `kotlin { jvmToolchain }` must not be added (the machine has JDK 21 only); set `java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }` and `kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }`, as `:core` does. Remove the `android {}` block, `kotlinx-coroutines-android` and `androidx.core:core-ktx`. Keep every other dependency.
- [ ] **Step 3: Replace the two log calls** with `java.util.logging.Logger.getLogger("CodexEngine").warning(...)` and `java.util.logging.Logger.getLogger("MikeSsh").info(...)`. On Android these reach logcat.
- [ ] **Step 4: Move `KeystoreSecretBox` and the JSch rules** as listed under Files.
- [ ] **Step 5: Update CI.** In `android.yml` replace `:engine-codex:testDebugUnitTest`, `:engine-claude:testDebugUnitTest`, `:mcp-loopback:testDebugUnitTest` and `:remote:testDebugUnitTest` with `:<module>:test`.
- [ ] **Step 6: Verify.** Run the new CI Gradle line. Expected: `BUILD SUCCESSFUL`, and per module the same number of tests as in step 1. Then run `gradlew.bat assembleDevRelease --no-daemon`. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 7: Write the records.** `docs/ARCHITECTURE.md`: a section "Engine modules are JVM modules — 2026-12-07" (what moved and why: a desktop node will run them). `PROGRESS.md`: the commands run with their results, and the gaps: not run on a phone; log lines not seen in logcat.
- [ ] **Step 8: Commit** as `refactor(build): make the engine modules plain JVM modules`.

### Task 2: Runtime staging cannot hang on a dead download

**Files:**
- Modify: `tools/prepare_runtime.py` (`download_package`, and any other `urllib.request.urlopen` call)
- Test: `tools/test_prepare_runtime.py`

**Interfaces:**
- Produces: every download in `prepare_runtime.py` uses a socket timeout of 60 seconds and makes at most 3 attempts; after the last failure the script exits with an error that names the URL.

- [ ] **Step 1: Write the failing tests** in `tools/test_prepare_runtime.py`: `test_download_passes_a_timeout` (patch `urllib.request.urlopen`; assert it was called with `timeout=60`), `test_download_retries_then_succeeds` (first two calls raise `TimeoutError`, third returns bytes; assert three calls and the bytes returned), `test_download_fails_after_three_attempts` (all raise; assert the error message contains the URL and that `urlopen` was called 3 times). Patch `time.sleep` so the tests do not wait.
- [ ] **Step 2: Run** `python -m unittest tools.test_prepare_runtime -v`. Expected: the three new tests fail.
- [ ] **Step 3: Implement** the timeout and retry in the script's download path. Keep the checksum verification and the fail-closed behaviour exactly as they are.
- [ ] **Step 4: Run** `python -m unittest tools.test_prepare_runtime tools.test_codex_runtime -v`. Expected: all pass.
- [ ] **Step 5: Commit** as `fix(runtime): time out and retry runtime downloads`.

### Task 3: `:ui-logic`, the presentation logic that needs no Android

**Files:**
- Create: `ui-logic/build.gradle.kts` (plugins `kotlin("jvm")`, `kotlin("plugin.serialization")`; `api(project(":core"))`, `api(project(":remote"))`; JUnit 4 and `kotlinx-coroutines-test:1.9.0` for tests; Java 17 as in Task 1)
- Modify: `settings.gradle.kts` (include `:ui-logic`), `app/build.gradle.kts` (`implementation(project(":ui-logic"))`), `.github/workflows/android.yml` (add `:ui-logic:test` to the Gradle line)
- Move into `ui-logic/src/main/kotlin/dev/androidagent/uilogic/`, package `dev.androidagent.uilogic`, with their tests into `ui-logic/src/test/kotlin/dev/androidagent/uilogic/`:
  - whole files: `app/.../ui/ChatRows.kt`, `ApprovalSummary.kt`, `PcChats.kt`, `ChatLibrary.kt`, and `app/.../app/EngineChoices.kt`
  - from `ComposerCommands.kt`: everything that does not take or return `AgentUiState`
  - pure functions extracted from files that also hold composables: `deliveryOf`, `composerAction`, `queuedTurnDetail` (`ChatComposer.kt`); `activityStep`, `activityHeader`, `shortCommand` (`RemoteActivity.kt`); `compactedNote`, `parseContextUsage`, `contextFill`, `formatTokens`, `elapsedLabel` (`CompactAndContext.kt`); `workspaceListing`, `kindOf`, `displayName`, `mimeTypeFor`, `isAgentFile` (`WorkspaceFiles.kt`); `modelGroups`, `effortLabel`, `shortModelName`, `modelTitle`, `effectiveEffort` (`ModelMenu.kt`); `resetClock`, `limitTimeLeft` (`LimitRecoveryUi.kt`)
- Modify: every file in `:app` that used a moved declaration (imports only)
- Modify: `docs/ARCHITECTURE.md`, `PROGRESS.md`

**Interfaces:**
- Consumes: the JVM `:remote` of Task 1.
- Produces: module `:ui-logic`, package `dev.androidagent.uilogic`, holding the declarations above with their names and signatures unchanged. A moved declaration that was `internal` or `private` and is used from `:app` becomes `public`; nothing else changes.

**Rule for what moves.** A declaration moves only if, after the move, `:ui-logic` compiles without any import of `android.*`, `androidx.*`, or a type declared in `:app`. If one in the list above fails that rule (for example it takes a Compose `Color` or an `:app` type), leave it in `:app` and name it in the report with the reason. Do not rewrite a function to make it fit. Types that a moved function needs and that are themselves pure (data classes, enums, sealed types declared next to it) move with it.

- [ ] **Step 1: Record the baseline.** Run `gradlew.bat :app:testDevDebugUnitTest --no-daemon` and keep the total number of tests run. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 2: Create the module** and include it. Run `gradlew.bat :ui-logic:test --no-daemon`. Expected: `BUILD SUCCESSFUL` with no tests.
- [ ] **Step 3: Move the whole files** and their test files with `git mv`, change the package lines, fix imports in `:app`. Run `gradlew.bat :ui-logic:test :app:testDevDebugUnitTest --no-daemon`. Expected: pass. Commit as `refactor(ui): move pure chat presentation logic to :ui-logic`.
- [ ] **Step 4: Extract the functions** from the mixed files, one source file per origin file (for example `ComposerDelivery.kt`, `ActivitySteps.kt`, `ContextUsage.kt`, `WorkspaceListing.kt`, `ModelLabels.kt`, `LimitClock.kt`), and move the test cases that cover them into matching test files. A test file whose cases all moved is moved with `git mv`; one that is split keeps the remaining cases in `:app`. Run the same two test tasks. Expected: pass.
- [ ] **Step 5: Check nothing was lost.** The sum of tests run by `:ui-logic:test` and `:app:testDevDebugUnitTest` equals the baseline of step 1. Then run `gradlew.bat :app:assembleDevDebug :app:lintDevDebug --no-daemon`. Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 6: Write the records.** `docs/ARCHITECTURE.md`: a section "Presentation logic shared by every UI — 2026-12-07" naming the module, the rule above, and what stayed in `:app` and why. `PROGRESS.md`: commands, test counts before and after.
- [ ] **Step 7: Commit** as `refactor(ui): extract pure composer, activity and model logic to :ui-logic`.

---

## Stage gate (run by the architect after Task 3)

1. A whole-branch review by an agent that did not write the code.
2. The full gate of `AGENTS.md`: `gradlew.bat test assembleDevRelease assembleDevDebugAndroidTest :voice:lintDebug --no-daemon`, `python -m unittest tools.test_prepare_runtime`, `git diff --check`.
3. On a phone, when the user attaches one: install the dev debug APK by the rules of `.agents/skills/phone-apk-delivery/SKILL.md`, open a chat, run one turn that uses a device tool, and see the `CodexEngine` and `MikeSsh` log lines in logcat. Until then this is an open gap, stated in `PROGRESS.md`.
