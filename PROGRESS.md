# Progress

## 20 December 2026 · Chat navigation frames on the Nothing A059

- Measured on builds of `exp/gpt-live-1-2-nodes` with these perf commits
  added, so the phone kept the experiment it already ran. Same check each
  time: a 30 s Perfetto trace and `dumpsys gfxinfo` while the person
  switched chats and opened Settings during an active run (120 Hz panel).
- 1304 (Debug): about 60 frames a second the whole time a run was active,
  main thread busy ~690 ms of each second, View traversal 9.2 ms a frame.
  The running orb redrew without its own layer, so each frame re-recorded
  the whole chat screen. Jank 3.7%, p99 53 ms.
- 1305 (Debug, orb, pulse, ring and transfer dot in their own layers):
  traversal 4.4 ms, idle seconds during a run at 114-120 fps with no late
  frame. Opening a screen still took 60-120 ms frames; jank 5.6%, p99
  89 ms, with about three times more navigation than the first run.
- 1306 (same code, dev Release, not debuggable, signed with the same
  debug key): main thread 100-330 ms busy a second, traversal 1.6 ms,
  worst navigation frames mostly 18-35 ms (one 73 ms), semantics updates
  up to 7.8 ms instead of 20 ms. Jank 2.0%, p90 14 ms, p99 34 ms.
- Gaps: runs were done by hand, so the amount of navigation differs; the
  first release run had little JIT warm-up. No baseline profile or R8 yet.
  A release build changes how Android treats native libraries; Codex and
  Claude on the phone were not re-checked beyond this chat running.

## 19 December 2026 - Scroll phase profile

- Built isolated QA 1307 from 35422ce6 plus phase reporting only, using
  :app:assembleDevDebug and :app:assembleDevDebugAndroidTest with debugging
  off. Verified both installed hashes. Redmi 12, battery 28 C, speed
  compilation. Ran ChatFramesTest#scrollHistory alone via am instrument.
  One warmup (35.33 window FPS), then three passes with zero lost reports.
  Counted each process once because adjacent logcat windows overlapped.
- Window FPS 59.29, 57.65, 58.96. Late frames 38/180, 38/175, 40/179.
  Median p95 frame time 57.10 ms. This is a different run order from the
  paired tests below. No production code changed. Do not infer a speedup.
- Median of per-run phase medians in ms (on time vs late). Animation
  callbacks 4.89 vs 21.96, delay 1.65 vs 11.52, draw 1.46 vs 4.65,
  GPU 1.98 vs 1.86. Inspect UI thread work during scroll callbacks next.
  FrameMetrics cannot isolate row composition or Markdown within them.
- Removed both QA packages. Verified Dev 1241, kid mode, VPN and lock.

## 19 December 2026 · Android chat frames

- Based on `origin/dev` at `40041145`. Compare the [frame cases](docs/TESTING.md#android-chat-frame-checks)
  at `18a47494` and `728e889f`. The latter reuses finished turns and
  Markdown setup and reads progress animation values later in each frame.
- Windows, JDK 17. Ran `gradlew.bat :ui-logic:test :ui-logic:animalsnifferMain :app:testDevDebugUnitTest :app:compileDevDebugAndroidTestKotlin :checkModuleMap --continue --no-daemon`.
  Passed 92 UI logic and 141 app tests with zero skips. After the animation
  change, `:app:assembleDevDebug :app:lintDevDebug :app:compileDevDebugAndroidTestKotlin :app:testDevDebugUnitTest`
  passed with 0 lint errors and 92 warnings. An earlier runtime download
  timed out. The license and CA bundle from the local 0.18.0 package
  matched both pinned hashes. All five tests in
  `python -m unittest tools.e2e_validation.test_latency` passed.
- JVM replay of 4,002 messages with 20 warmups and 100 measured updates.
  Full versus cached median row preparation took 1.2662 vs 0.0240 ms
  in the focused test and 0.9187 vs 0.0198 ms in the suite. All rows
  matched. These times exclude Android layout, drawing and the engine.
- Redmi 12, Android 15, 90 Hz, power saver off, animations at 1x.
  Ran both [frame cases](docs/TESTING.md#android-chat-frame-checks)
  on `18a47494` then `f427a9f7` (same app code as `728e889f`).
  The first debuggable baseline failed the scroll metrics check. Excluded
  those runs and built both revisions with debugging off. Used isolated
  QA builds 1305 and 1306 and verified the installed APK hashes over USB.
  The original Dev app stayed at 1241. Removed both QA packages after use.
- Each version passed one warmup and three measured pairs with no lost
  reports. Battery temperature was 29 C then 30–31 C. Medians follow.

| Case | Window FPS before / after | p95 ms before / after | Late frames before / after |
| --- | --- | --- | --- |
| Scroll | 35.32 / 37.62 | 101.19 / 98.50 | 48.15% / 47.41% |
| Follow reply | 39.01 / 46.02 | 86.72 / 58.80 | 46.56% / 38.82% |

The synthetic chat still falls short of 60 FPS. Profile scrolling first.
Live engines, chat switching, physical presentation and the Nothing phone
remain untested. The regular Dev Debug app and test APK also rebuilt.

## 15 December 2026 · Coordinator components

- Based on #189 at `1c26ecf0`. Split streamed messages, approval ownership
  and tool jobs into per-chat components. Added nine component tests and
  two coordinator tests for Stop during approval and revised tool replies.
- Windows JDK 17 passed `gradlew.bat :checkModuleMap :core:test :core:animalsnifferMain :engine-codex:test :engine-claude:test :device-tools:test :ui-logic:test :remote:test :app:testDevDebugUnitTest :app:lintDevDebug --continue --no-daemon`.
  XML reports show 2,144 passes, including both device-tools variants.
  Six remote cases skipped (Antigravity, Claude Desktop, Linux and SSH).
  The first integration run missed the expected timing summary in the
  test assertion. The final run checks its content and message order.
- No live engine, phone or desktop session tested. Verify Stop during
  approval on a device before release.

## 15 December 2026 · Early turn events

- Based on #188 at `8b9291f3`. Moved pending state and early events into
  `TurnStartBuffer`. The coordinator keeps its lock, run token and Stop order.
- Windows JDK 17 passed `gradlew.bat :checkModuleMap :core:test :core:animalsnifferMain --no-daemon`.
  XML reports show 1,218 core tests with no skips, including four new buffer
  tests and existing Stop, late reply and disconnect cases. No live engine
  or device test.

## 15 December 2026 · Turn event matching

- From dev `ad3700dd`. Moved event IDs and matching rules into `TurnEvents`.
  The coordinator still owns the lock, startup buffer and Stop sequence.
- Windows JDK 17 passed `gradlew.bat :checkModuleMap :core:test :core:animalsnifferMain --no-daemon`.
  XML reports show 1,214 core tests with no skips, including four new matching
  tests and the coordinator and parallel run suites. No live engine or device run.

## 15 December 2026 · Android chat controls

- Moved saved Codex accounts, computer connections and local chat settings
  out of AgentViewModel. Always release the account lock and restore queue
  state if refreshing saved accounts fails. Added four settings and SSH
  draft tests. The first compile missed a capabilities import. Four desktop
  pairing tests then hit EOF. With Conscrypt disabled in the new preferences
  test only, the command below passed and a second run with
  `:app:testDevDebugUnitTest --rerun` passed in the opposite test order.
  Final XML counts were 140 app, 89 UI logic and 8 remote, no skips.
  Live account changes and SSH connections remain untested.
- From dev `f31c416c`. Extracted engine eligibility, computer Claude history
  and Android update handling from AgentViewModel. Added tests for voice,
  setup and parked threads, per-chat sync state and preview dismissal keys.
- Windows JDK 17 passed `gradlew.bat :checkModuleMap :ui-logic:test :ui-logic:animalsnifferMain :app:testDevDebugUnitTest :remote:test --tests "*ClaudeHistorySyncTest*" :app:lintDevDebug --no-daemon`.
  XML reports show 89 UI logic, 136 app and 8 remote tests with no skips.
  No live SSH, device, account, installer or hosted CI test for this branch.

## 15 December 2026 · English Windows interface and shared orb

- From dev `d3191709`. Adopted the desktop preview's English interface, orb,
  header and compact composer. Kept bidirectional chat content. Excluded
  node changes, release numbering and the preview's older sync code.
- Windows with JDK 17, `gradlew.bat :desktop:test :desktop-app:test --no-daemon --no-parallel`.
  The first pass exposed two outdated gallery counts and an ambiguous text
  match. After fixing those assertions, 754 desktop and 337 desktop-app
  tests passed without skips.
- `:desktop:renderScreens` with `-Pscreens=shell` and `-Pscreens=composer`
  produced 28 and 108 PNGs. All hashes matched the saved preview.
  `:desktop-app:createDistributable` with Temurin 21 and the packaged
  `Mike.exe --self-check` passed (8 checks, exit 0). No install, interactive
  Windows session, live engine test or hosted CI run for this change.

## 15 December 2026 · Sync corrections to completed messages

- From dev `113e3354`. Before the fix, `:store-jvm:test --tests "*editsSurviveRestartAndStaleReplay"`
  failed on an empty edit page. After the fix, Windows JDK 17 passed
  `gradlew.bat :remote:animalsnifferMain :desktop-app:test --tests "*ChatSyncIntegrationTest*" :app:testDevDebugUnitTest --tests "*Desktop*Sync*" :workspace:testDebugUnitTest --tests "*LocalChatSync*" :store-jvm:test :core:animalsnifferMain :remote:test --no-daemon`.
- Covered retries, competing edits, restart, legacy frames, one upgrade replay,
  direct TLS and SSH on loopback. Preflight and diff checks passed.
  No real phone pairing, installed desktop, signed build or hosted CI for this change.

## 15 December 2026 · Workflow checks

- From `e525349a`. Added local preflight and audit plus a read-only GitHub
  workflow. Ran `python tools/workflow.py preflight` and `audit` against
  origin/dev at `2a9b2992`. No cleanup performed.
- `python -m unittest tools.test_workflow tools.test_prepare_runtime tools.test_codex_runtime`
  passed 35 tests. `python .agents/skills/repo-maintenance/scripts/test_ci_history.py`
  passed 8. Parsed YAML and ran the CI command locally with simulated PRs.
  Draft trial and normal PR passed. Ready trial failed as expected.
- No hosted run, branch rule changes, package build or device test.

## 15 December 2026 · Development workflow

- From `834c8faa`. Defined experiment decisions, test selection, integration,
  versioned release and cleanup in the existing guides and PR template.
- Checked 49 local Markdown links and anchors in six edited files with Python,
  compared triggers with both workflow files and ran `git diff --check`.
  Documentation only. No build, device test, CI run or publication.

## 15 December 2026 · Module boundaries

- From dev `2a9b2992`. On Windows with JDK 17,
  `gradlew.bat -q :moduleMap :checkModuleMap --no-daemon` passed for 31 modules
  and 60 direct dependencies. The printed graph matched the original.
- The check failed as expected with missing rows. A temporary Gradle init
  script added edges from core to app, store-testkit and engine-codex.
  The check reported cycles, app and test dependencies and undocumented edges.
  `git diff --check` passed. No app build, device test or hosted CI run.

## 15 December 2026 · Workflow previews, media access and location

- Based on dev bfc59f2b. Added resolved confirmation previews, an item read
  check before media handoff and fallback across live location providers.
- Windows: `gradlew.bat :core:test :device-tools:testDebugUnitTest --continue`
  passed after fixing the new media test fixture. Core 1,210 and device tools
  128, zero failures or skips. `git diff --check` passed.
- No APK or phone test. Check the visible card, Android URI grants and real
  provider timeouts on a device before release.

## 15 December 2026 · Manual dev releases

- From dev 9b1494fb. Only manual dispatch publishes the rolling preview.
  Retain update URLs and normal Android CI. See [version rules](docs/RELEASES.md).
- Local Dev Debug metadata showed dev.androidagent.app.dev 0.19.0-dev.1301
  (1301). All 7 AppUpdateManagerTest and 3 AppVersionTest cases passed.
  Ran the workflow number step with live metadata and checked duplicate
  commits, next code and missing metadata using fixtures.
- No live dispatch, release signing, phone installation or runtime check.

## 15 December 2026 · Optional Jev

- Settings > Jev controls a personal key. Saving a key keeps the feature
  off. The browser and screen tools ignore legacy files.
- Ran `:core:test :web:testDebugUnitTest :workspace:testDebugUnitTest
  :app:testDevDebugUnitTest :app:assembleDevDebug :app:lintDevDebug` on
  Windows with JDK 17. 1,461 passed, 14 skipped. Three DesktopChatSyncTest
  cases hit EOF once and passed on rerun. Lint had 0 errors and 101 warnings.
- Dev Debug 1248 built only. Store tests use a fake SecretBox on Android
  API 30 and 35 under Robolectric. No real Keystore, UI, live TypeSafe
  request or installation check. Test key can use paid credits.

## 15 December 2026 · PR 179

- Windows CI and all eight packaged checks passed at 6da5a4f6. Linux
  timed out in DesktopCodexHostTest. A fast file probe can return without
  a second dispatch. The test now runs that probe on the caller, waits at
  the installer lock and holds the resume until RUNNING. Production still
  uses Dispatchers.IO. Local Windows `:runtime-desktop:test --rerun`
  passed 133 and skipped 5. Both CI jobs need to run on this revision.

## 14 December 2026 · PR 179

- At b25a08cb Windows CI showed question marks in the JNA DLL path
  even on JDK 21. For Windows test hosts whose code page cannot encode
  the Hebrew fixture, put JNA and SQLite DLLs under build/tmp/test-native.
  The report, link and database paths still contain Hebrew. Local rerun
  with `-Dnative.encoding=Cp1252` passed and both DLLs used that folder.
  This tests the fallback in the suite only. A real app data root outside
  the Windows code page still needs a separate check.

- At 3bab5ab0 Windows CI passed the attachment test, then failed to load
  native libraries in desktop-app. Run that suite with the packaging JDK
  when supplied on Windows. Locally, inheriting PowerShell 7's module path
  hid Get-FileHash in Windows PowerShell. Let it find its own modules.
  With Gradle on 17 and the Windows package on 21, all 341 desktop-app
  tests passed. createDistributable and all eight Mike.exe --self-check
  checks passed here. The installer test uses a stand-in. CI still pending.

- The Windows run at e160ebf2 failed in StagedFilesTest. The prompt uses
  absolute paths while localFile returns canonical paths. Check the full
  attachment list by canonical path and require absolute input paths.
  Local JDK 17 `:node:test --no-daemon --no-parallel` passed 413, skipped 1.

- At 8875a6be the Windows and Linux jobs timed out on mid-download cancellation.
  On Windows with JDK 17 the test took 30.031 s. Closing the response on
  cancellation brought it to 0.010 s. The Linux Claude fixture now sets a
  UTF-8 locale. The routing test starts collectors before sending events.
- Local Gradle with JDK 17, --no-parallel and --no-daemon passed 162 tests
  with 5 skipped across :runtime-desktop:test and the RoutingAgentEngineTest,
  StagedFilesTest, BuildProofTest and SelfCheckTest filters in their modules.
- Windows CI now runs modules in sequence after native UI initialization
  failed on the clean runner. Full CI and live device checks remain open.

## 14 December 2026 · Local integration

Start with the [plan](docs/PLAN.md), [architecture](docs/ARCHITECTURE.md)
and [test guide](docs/TESTING.md). These results apply to individual commits.
The combined source still needs a full gate and device checks.

| Revision | Evidence |
| --- | --- |
| `33978aad` | Android preview plus dev. Dev Debug built. Scoped Jev, web, workspace and sync tests passed 106, skipped 14. The musl host timed out. The retry used hash-verified local files. |
| `84ed89e3` and `f4141e75` | Combined the Desktop and phone branches and kept legacy briefing compatibility. Dev Debug built. Ten sync tests passed across app, workspace and Desktop. The two Python runtime suites passed 28 tests. The separate English-only UI and orb preview stayed out. |
| `a62f7733` and `dd59ebb2` | Added the Gradle module map and refreshed developer guidance. The map matched all 31 modules. The filtered AgentRunsTest suite passed 56 tests. |

## Checks used

- Android preview used `:core:test --tests "*Jev*"`, `:web:testDebugUnitTest`,
  `:workspace:testDebugUnitTest`, the app sync filter and `:app:assembleDevDebug`.
- The combined build used the [sync command](docs/TESTING.md#useful-commands),
  `:app:assembleDevDebug` and `python -m unittest tools.test_prepare_runtime tools.test_codex_runtime`.
- The module check used `.\gradlew.bat -q :moduleMap :core:test --tests "*AgentRunsTest*" --no-daemon`.
- Documentation consolidation used `git archive` at `dd59ebb2`, a ZIP integrity
  and file comparison check, a local Markdown link scan and `git diff --check`.
  No app code changed in this pass. No new build or device run.

## Still open

- Check live pairing, direct and SSH transfers, retry after interruption,
  background resume and removal of a pairing on both devices.
- Check the Windows package and Android upgrade, sign-in, screen control and
  Stop on the intended devices. Run the full release gate before publishing.
- Review the separate Windows UI changes with English and Hebrew input.

## Earlier results

Use `git show dd59ebb2:PROGRESS.md` for the complete earlier log.
Dated [test records](docs/testing/) and [history](docs/history/) remain available.
Keep new entries short. Include the revision, commands, outcomes and gaps.
Put long investigations in a dated record and link to it.
