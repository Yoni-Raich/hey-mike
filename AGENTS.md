# AGENTS.md — Hey Mike

Read the latest entries in [PROGRESS.md](PROGRESS.md) and the relevant parts of
[architecture](docs/ARCHITECTURE.md) before work. Use short, clear English.
Hey Mike includes Android, a Windows desktop client and shared JVM code.
Check the branch before relying on any feature or command. A local integration
build can include changes that have not reached dev or a published release.

## Start here

1. Run `git status -sb`, `git worktree list` and `git log -1 --oneline`.
   Check the intended base. Keep other people's edits intact.
2. Read the [current plan](docs/PLAN.md) and [module map](docs/MODULES.md).
   A dated plan records the scope at that time. Check the current code first.
3. Pick a focused test before editing. Report what ran, what failed and what
   still needs a real phone, Windows session, account or signed package.

## Build / test (Windows uses `gradlew.bat`)

- Quick: `./gradlew :app:assembleDevDebug`; unit: `./gradlew :core:test`; scoped: `./gradlew :device-tools:test :core:test`
- Full gate (evidence for releases): `./gradlew.bat :checkModuleMap test :node:test :node-conformance:test :runtime-desktop:test :text-rules:test :pulse-icons:test :desktop:test :desktop-app:test assembleDevRelease assembleDevDebugAndroidTest :voice:lintDebug :connect-protocol:animalsnifferMain :core:animalsnifferMain :engine-codex:animalsnifferMain :engine-claude:animalsnifferMain :mcp-loopback:animalsnifferMain :remote:animalsnifferMain :ui-logic:animalsnifferMain :text-rules:animalsnifferMain :pulse-icons:animalsnifferMain :app:assembleDevDebug :app:lintDevDebug :desktop-app:createDistributable -Pmike.packagingJdk=<JDK with jpackage> --no-daemon` + `Mike.exe --self-check <file>` from that build (exit 0) + `python -m unittest tools.test_prepare_runtime tools.test_codex_runtime` + `python .agents/skills/repo-maintenance/scripts/test_ci_history.py` + `git diff --check` (covers everything CI runs)
- [CI](.github/workflows/android.yml) defines the exact jobs. Ubuntu runs
  Python, JVM and Android checks on Java 17. Windows builds with Java 17 and
  packages with Temurin 21, then runs the packaged self-check. A green CI run
  covers only those jobs. See [testing](docs/TESTING.md) for scoped checks.
- `:app:lintDevDebug` is expected to pass. A new lint error is a real failure: fix it, or suppress that one issue with `tools:ignore` and a stated reason (as for `QUERY_ALL_PACKAGES` in the manifest). Never add a lint baseline or weaken CI to go green.
- `preBuild` runs `tools/prepare_runtime.py`: stages pinned Codex app-server ARM64+x86_64 binaries, patches helper lookup to `libcodex_codemode.so`, fails closed on upstream layout change. Every staged native file must be named `lib*.so`: Android extracts nothing else from a release (non-debuggable) APK, so a helper named otherwise works in debug builds and vanishes in release builds. Runtime sources live under `research/runtime/`, never in the APK directly.
- Flavors: `dev` (`dev.androidagent.app.dev`) for daily work, `prod` for release. `version.properties` is the single version source (`app/build.gradle.kts` reads it).

## Architecture (see `docs/ARCHITECTURE.md`)

- Use [module ownership](docs/MODULES.md) and `./gradlew -q :moduleMap --no-daemon`.
  Run `:checkModuleMap` when changing modules or dependencies.
  Keep shared contracts platform neutral. Keep phone actions behind the device
  gateway and Windows UI behind the node contract. Document boundary changes.
- Rules: UI observes app events, never raw Codex JSON. All device ops go through `device-tools`; arbitrary shell = visible-control mode with overlay states Starting/Thinking/Running/Controlling/Stopping/Done/Error. The engine (Codex or Claude) belongs to the turn: a chat keeps one thread per engine and can change engine between turns (`EngineSwitch`, `ChatHandoff`). Chats run in parallel, uncapped (`AgentRuns`); the phone's screen goes to one run at a time (`DeviceLease`: a run that reads or acts on the screen keeps it to its end, any other tool holds it for one call). Stop revokes new tool calls first, then interrupts — never claim completed side effects were undone.
- On-device skills: canonical sources `app/src/main/assets/agent_stack/skills/*/SKILL.md`, installed at startup to app-private `$HOME/.agents/skills`; engine discovers via `skills/list`. No hard-coded slash list.

## Desktop (`Mike.exe`, Windows)

- Use an ASCII checkout path, JDK 17 for Gradle and `--no-daemon`.
  Windows packaging uses Temurin 21 with jpackage via `-Pmike.packagingJdk=<path>`.
  Use `:desktop:runSample` for fake data, `:desktop:renderScreens` for PNGs or
  `:desktop-app:runFakeEngines -Pqa.root=<folder>` for a scripted run.
- Every manual run uses `--root <absolute folder>` under `desktop-app\build\qa\`. Never start Mike on `%LOCALAPPDATA%\HeyMike`, and never read `%USERPROFILE%\.codex` or `.claude`. Tests start no real engine and sign in to nothing. `Mike.exe --self-check <file>` checks the packaged runtime with no window (exit 0 = all lines PASS).
- A Compose `performScrollTo` can hang for ever on a long page: use the shared `bringIntoView` test helper (`desktop/.../testing/Scrolling.kt`). Text a person can click or select must not hold the isolate marks U+2066..U+2069: use `Bidi.ltr` / `Bidi.auto`.

## Device

- Any Android device or emulator shown by `adb devices -l` with state `device` may be used for scoped work. Before every device operation, select the target serial deliberately and pass it as `adb -s <serial>`; never rely on a default or guess when multiple devices are attached. Do not use entries in `unauthorized` or `offline` state. The designated physical test phone is the former Nothing A059 target; its Work profile (user 11) and Private space (user 10) notes apply only to that device.
- **Never run `./gradlew connectedDevDebugAndroidTest` against a device you care about.** AGP installs the app and the test APK, runs, and then **uninstalls both**. That deletes the app's private data with it: the Codex sign-in under `CODEX_HOME`, every session, and the staged runtime binaries, which then have to be downloaded and prepared again. Installing the test APK also **disables the accessibility service**, and Android 13+ restricted settings mean it cannot be re-enabled from adb - `settings put secure enabled_accessibility_services` is silently rejected and reads back `null`. This was learned by doing it: 2026-09-08.
- To run instrumented tests without losing that state: `adb -s <serial> install -r` the app APK, `adb -s <serial> install -r` the androidTest APK, enable accessibility by hand, then invoke the runner directly with `adb -s <serial> shell am instrument -w -e class <fqcn> <pkg>.test/androidx.test.runner.AndroidJUnitRunner`. Nothing is uninstalled and the permissions survive.
- Instrumented tests that need the accessibility service must `assumeTrue` on it rather than fail. There is no programmatic way to grant it, so a hard failure would only report that a human has not touched the phone.
- **Instrumented tests can never see a live accessibility service.** `am instrument` force-stops the package to take its process, which unbinds the service; the manager marks it crashed and does not rebind while instrumentation owns the package. Verified with a 45s per-test wait: every test still skipped. `A11yServiceHandle` is process-local, so no process arrangement fixes this. Cover the a11y path some other way.
- Enable the accessibility service only **after** the app process is running. Enabling it against a cold package leaves it in `Crashed services` and it never binds. Start `MainActivity`, wait, then flip the setting.
- Xiaomi/HyperOS devices refuse `adb install` without a SIM card (`INSTALL_FAILED_USER_RESTRICTED`, raised by `com.miui.securitycenter`). Not something to work around - it is a device security control.
- x86_64 emulator app-server exits `SIGSYS` (159) — not a valid runtime target; Q8 is. Emulator Compose fixture tests do not prove real chat, ADB, or voice.

## Workflow
- Run `python tools/workflow.py preflight` before a PR (add `--base main`
  for a release) and `python tools/workflow.py audit` at handoff. Refresh
  origin first. An audit is never permission to delete files or branches.
  Test changes to these checks with `python -m unittest tools.test_workflow`.
- Follow the [development workflow](CONTRIBUTING.md#development-workflow).
  Keep trials on `exp/<topic>` until the user decides what to adopt. Report
  the result, retained work and next decision before closing the task.
- On `rebuild/next`, commit each logical change as soon as it is ready to review. Keep the implementation, its tests and the docs needed to explain it together. Give independent features, fixes and cleanups their own commits.
- Use a Conventional Commit subject that names the outcome. For a non-obvious change, explain why in the body and record what you checked. Include the build-plan task ID when one applies. Preserve these commit boundaries when integrating work into the rebuild branch.
- **Phone APK delivery:** never copy a full APK to a phone. Use `copy_file` (delta) and read `.agents/skills/phone-apk-delivery/SKILL.md` before building for, copying to or installing on a phone.

- Worktrees and temporary builds: follow `.agents/skills/worktree-lifecycle/SKILL.md`. Close and delete every worktree, build bucket and temp folder you opened before the task ends (`worktree.ps1 remove`), or name it in your report. Never delete another agent's worktree without the user's OK.
- `dev` = integration, `main` = validated releases. Conventional commits, `git commit -s` with your own model identity only (`Signed-off-by: <model>`; verify with `git show -s --format=%B HEAD`). Work only in assigned paths; read-only tasks never write files.
- Preserve `android_ai_agent_mvp_brief.md`. Record decisions in `docs/ARCHITECTURE.md`, real command evidence + untested gaps in `PROGRESS.md` (build/install alone prove nothing). PRs use `.github/pull_request_template.md` (Change / Checks / Remaining gaps + UI evidence for visual changes).
- Release: bump `versionCode`+`versionName` in `version.properties` first, then build, verify APK metadata (package, version), zipalign + APK Signature Scheme v3 (debug key = test-only), install that exact signed APK on a phone and run one task that uses a device tool (release APKs are not debuggable and Android treats them differently), then tag `vX.Y.Z` with matching `artifacts/hey-mike-X.Y.Z.apk` (`android-agent-X.Y.Z.apk` up to v0.7.3). Never replace a published asset. Desktop: `:desktop-app:releaseMsi` (same `version.properties`) gives `artifacts/hey-mike-desktop-X.Y.Z.msi` and its `.sha256`; attach both to the tag's release, never replace them. The MSI is unsigned: the checksum proves integrity, not origin.
- Never commit `local.properties`, `*.keystore`/`*.jks`, pairing codes, credentials, tokens, or raw personal screen captures (`artifacts/`, `**/build/`, logs already gitignored).
