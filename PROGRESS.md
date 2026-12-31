# Progress

## 31 December 2026 · Fast screen control experiment (exp/fast-screen-control, dev build 1404)

- **Experiment A (Fast Jev System-1 Pilot + Vision `box`):**
  - Extended `JevClient` with `assets` + `box` localization (`TypeSafe-Danger-Zone-Images: true`) and added `FastScreenSnapshot` + `FastJevPilot` (`jev` `mode="pilot"`, still user-confirmed and Stop-revocable).
  - Replaced blind 300 ms polling in `JevScreenSurface` with event-driven `AccessibilityEvent` wake-ups (`awaitScreenSignal`), and added direct `A11yDeviceTools.readFastSnapshot` + downscaled JPEG `captureFastFrame` with 64-bit luma-hash diffing.
- **Experiment B (Skydive-style Gemini Live Screen Control + Phone A/B Lab):**
  - Extended `GeminiLiveVoice` with optional `LiveScreenHandler`, ~1 FPS differential `realtimeInput.video` JPEG streaming, compact numbered `[SCREEN]` snapshots, and direct async screen tools (`screen_tap`, `screen_type`, `screen_scroll`, `screen_key`, `screen_open`, `screen_mark`, `screen_fast_goal`).
  - Added non-touchable Skydive-style tap/callout pulse rings in `FloatingControlOverlay.flashTarget`, a `GeminiComputerUseClient` (`0..1000` visual fallback), and dev-only toggles + live 3-second countdown Phone A/B Benchmark Lab (`Jev A11y` vs `Jev Vision box` vs `Gemini Flash`) under `Settings > Screen control`.
- **Checks passed (Windows, Java 17, `--no-daemon`):**
  - `:checkModuleMap` (32 modules, 65 direct dependencies)
  - `:core:test` (1,421 tests, 0 failures; includes 6 new `FastScreenControlTest` cases), `:core:animalsnifferMain`
  - `:a11y:testDebugUnitTest` (57), `:overlay:testDebugUnitTest` (11), `:voice:testDebugUnitTest` (49; includes 3 new `GeminiLiveScreenControlTest` cases), `:voice:lintDebug`
  - `:app:testDevDebugUnitTest` (247), `:app:lintDevDebug`, `:app:assembleDevDebug` (`1.0.1-beta.1404-exp-fast-screen`, code `1404`)
  - Seeded the worktree build bucket `_runtime/musl-1.2.5-COPYRIGHT` from the tracked, SHA-256-verified file after `git.musl-libc.org` returned HTTP 401.
- **Phone check (1404 on WhatsApp):** `Jev A11y (choice)` matched `"חיפוש"` (`#2 [item] חיפוש... · search icon`) at 98% confidence in 743 ms (109 ms observe + 634 ms API, 48 KB JPEG). `Jev Vision (box)` returned HTTP 400 because `assets` was serialized as a data-URI string instead of TypeSafe's `{type, format, data_base64}` object; the bottom result card was also partially clipped below the screen on HyperOS.
- **Fix (1405):** Updated `JevClient.encodeAsset` to TypeSafe's `{type:"image", format, data_base64}` schema, surfaced redacted 4xx/5xx error details, moved the A/B lab card to the top of the experiment block, and added 112 dp bottom clearance. Re-ran `:core:test`, `:core:animalsnifferMain`, `:app:testDevDebugUnitTest`, `:app:lintDevDebug`, and `:app:assembleDevDebug` (`1405`, SHA-256 `53546c15…`).
- **Phone check (1404 Gemini Live WhatsApp call `aa6d22c0`):** Live video + `[SCREEN]` + direct tools opened WhatsApp search, typed Hebrew, opened chats, and navigated back cleanly. Three real-device issues surfaced: (1) `screen_scroll("up")` hit the top horizontal filter bar and did not fall back to a physical swipe; (2) batched `screen_*` calls executed concurrently, letting message #3 overwrite message #2; (3) no `longPress` or non-clickable bubble targeting for editing messages.
- **Fix (1406):** Serialized Gemini Live screen tool calls via a single FIFO queue + `Mutex`, added axis-aware largest-container scroll with automatic `swipe` fallback and `repeat=1..5`, added `longPress=true` (~700 ms) plus `FastScreenSnapshot.textAnchors` (`resolveTextCenter`) for non-clickable chat bubbles, removed unsupported `enter` from `screen_key`, and added tests for `resolveTextCenter` and sequential tool dispatch. Passed `:core:test`, `:core:animalsnifferMain`, `:voice:testDebugUnitTest`, `:voice:lintDebug`, `:app:testDevDebugUnitTest`, `:app:lintDevDebug`, and `:app:assembleDevDebug` (`1406`, SHA-256 `446888d2…`).
- **Not tested yet (needs real phone run on 1406):**
  - Re-test of `Jev Vision (box)` after the `assets` object fix, Gemini Flash A/B grounding, sequential 3-message WhatsApp sending, WhatsApp scroll-to-top fallback, and long-press message editing.

## 31 December 2026 · Media attachments

- Media selects photos and videos together. Keep the launch chat across recreation,
  tolerate missing metadata and report failed positions while importing the rest.
- Passed ./gradlew.bat :app:testDevDebugUnitTest --tests "*AttachmentImportTest" --no-daemon
  (6 tests). After HTTP 401, seeded the worktree build cache with the tracked, hash-checked
  musl license. Mixed selection and process recreation still need a phone check.

## 29 December 2026 · Share the screen between chats (1.0.1-beta.1402, branch feat/live-app-panels)

- Seen on the phone: a chat that worked only on a computer held the screen from 09:14 until
  its run ended. A second chat waited five minutes for each of show_route, a location read
  and read_ui, and all of them failed.
- A run now gives the screen to a waiting chat 20 s after its last screen call, or when the
  user taps **Use screen here** in the waiting chat. Never during a call or under an open
  approval. A tap planned before another chat used the screen is refused until a new read.
- Background reads run without the screen lease. A connected app's ALWAYS-UI capability
  takes the screen before the app gets the request, so a refusal means nothing ran.
- Settings says "Paired, not connected yet" when only the connection after pairing failed.
- Passed on Windows: :core, :remote, :ui-logic, :text-rules and :web `test`;
  :device-tools, :overlay and :adb `testDebugUnitTest`; :app:testDevDebugUnitTest. Pictures
  of the new row were checked with a long Hebrew title and at font scale 1.5.
- The user's phone: 1402 was installed over 1378 with APK Manager. Accessibility came back
  connected and the transit app's connection and its grants stayed: three reads answered.
- **Not checked: a phone with two chats.** The user chose to skip this check, so the 20 s
  release and **Use screen here** have only automated tests. Not explained: one SSH login
  failure at 07:52.

## 29 December 2026 · Live app cards (1.0.1-beta.1401, branch feat/live-app-panels)

- A panel can read values from a connected app by itself: `show_ui` binds a value to a
  Mike Connect READ capability, and the phone refreshes it every 15 to 300 seconds with
  no model call. Panels with the same read share one call. A value older than 120 s is
  marked as not up to date, and failures back off.
- New surface use: a card with a lifetime stays above the message field in chat and voice.
  A read-only chat card of up to 4 hours shows without approval; anything that acts waits
  for approval. Widget, notification and floating panels use the same reads.
- The agent-ui and connected-apps skills explain live cards, saved places, fallbacks after
  repeated failures and following a changing state.
- Passed :core:test, :overlay:testDebugUnitTest, :ui-logic:test and
  :app:testDevDebugUnitTest. Robolectric pictures of the card were checked in Hebrew,
  stale, with the keyboard and at font scale 1.5. A Hebrew title now mirrors the card.
- The user's phone (1402, a connected transit app), as reported by the user: a chat card bound to
  `get_journey_snapshot` every 30 s kept updating by itself, both the time of the app's last
  answer and the countdown. A 60 s floating card over the home screen showed its values.
  The agent's own screenshot did not contain the floating card.
- **Not checked on a phone:** a widget or notification panel, a card after Android ends
  the app's process, and the mark on an old value.
- Not built: events pushed from an app to Mike, maps, charts, bound lists, table sorting,
  and alerts while the screen is off.

## 29 December 2026 · Retry a dropped chat sync reply

- On dev base `6df421da`, dropping the first reply after a complete upload
  through a local SSH forward reproduced the background EOF report. The
  same test now verifies a fresh forward, the same page and saved progress.
  Two early closes still give one error and leave both cursors unchanged.
- Temurin 17.0.20, Windows. The first runtime setup got HTTP 401 for the
  musl licence. Used the tracked file after checking the pinned SHA-256.
  `gradlew.bat --no-daemon --max-workers=6 --offline :app:testDevDebugUnitTest --tests "*Desktop*Sync*" :workspace:testDebugUnitTest --tests "*LocalChatSync*" :desktop-app:test --tests "*ChatSyncIntegrationTest*" --continue`
  passed all 20 tests with none skipped. `git diff --check` passed.
- Installed on the phone in 1402; no live sync test. The report does not say what closed
  the real connection. The separate SSH login failure is unchanged.

## 28 December 2026 · Hey Mike 1.0.0 (1400)

- Built from main `296f33c1` (#199): dev `1fbe35d2` merged with main `600c264c`, plus the
  version and changelog. The merge conflicts were in docs and version.properties only.
- The full gate of AGENTS.md, :app:assembleProdRelease, :app:lintProdRelease and
  :desktop-app:releaseMsi passed on that commit: 848 XML files, 6,379 test executions,
  no failures or errors, 42 skipped. The Python suites passed too.
- Earlier runs failed for reasons on this PC, with no source change. The build storage
  wrapper sent the pinned musl licence to an empty cache and its site answered 401; the
  repository copy matches the pinned SHA-256. Building three app variants at once ran the
  Kotlin daemon out of memory; `-Pkotlin.daemon.jvmargs=-Xmx5g` with 8 workers passed.
- `hey-mike-1.0.0.apk`: dev.androidagent.app, 1400 / 1.0.0, 16 KiB zipalign, v3 signature,
  Codex 0.177.3, the same test certificate as 0.18.0 (f65c3469...). Not a production key.
  SHA-256 `99eaa50a95c53766573d1e8975e700a91c7700caf7c692749d62da9a8ab12167`.
- `hey-mike-desktop-1.0.0.msi`: unsigned, packaged Mike.exe --self-check passed (exit 0).
  SHA-256 `2bc3aa44059299d3531b45d4f3d437d6565f3bf03865fa7c957502cd6018260b`.
- Phone (A059, Android 17): updated the regular app from 0.17.0. The installed base APK
  matched the signed file, all 7 arm64 libraries were in nativeLibraryDir, and the chats and
  a draft stayed. Mike Dev was not changed. A Codex task then used 10 phone actions
  and answered with the battery level in the status bar (69%).
- Right after the update Codex was signed out: "refresh token was already used". The user
  had not used that app for a long time, and a new sign-in worked. This points to an old
  sign-in. The log starts after the update, so it does not prove the cause.
- Main CI (check, windows, workflow-policy) passed before tag v1.0.0 on that commit. The
  public downloads match the hashes above and releases/latest returns v1.0.0 with its
  Package line. The landing page is on GitHub Pages from the gh-pages branch.
- **Not checked: the update from 0.18.0 with its data, and installing this MSI.**

## 28 December 2026 · Follow the active desktop on Android (1.0.0-beta.1379)

- Review of #198 found two ways a watch could become stale. The same synced
  chat can be idle on one PC and running on another. Also a computer can
  revoke Live chats while keeping its connection open.
- Follow the computer reporting the active chat, ignore pushes from its old
  watch and detach when the viewing grant is removed. Resume on a new grant.
- Both new PcLiveRunsTest cases failed before the fix. All nine then passed
  with in-memory sessions. Passed :app:testDevDebugUnitTest, :app:lintDevDebug,
  :automations:testDebugUnitTest and :engine-codex:test (375 tests).
- Windows CI job 161599783122 counted approval answers before the engine
  received the winning decision. Wait for its completion message before
  checking for exactly one answer. No change to the timeout or production
  code. :desktop-app:test passed. PhoneHostAndSharedControlsTest also passed
  ten times in one JUnit run (20 tests).
- No installation of 1379. The device checks below are for 1378. Switching
  between two real desktops and revoking access on one remain untested.

## 28 December 2026 · Desktop projects and pins (1.0.0-beta.1378)

- 1377 could only group shared chats with a project hint or a local folder. A whole
  project pin, a saved empty project and a chat only known to an engine had no row.
- The phone now builds the list from the same project sections as its drawer.
  Projects and pinned chats shares the layout. Include this computer’s library adds
  saved projects and Codex and Claude titles for one linked computer. Import needs
  confirmation on the phone. The pin follows a conversation into Mike.
- Windows lists recent folders, shared projects and conversations in Projects.
  This PC uses the selected computer flag. Pinned shows projects and chats.
  Local folder bindings and local pins stay independent.
- Android passed :app:testDevDebugUnitTest, :app:lintDevDebug, :app:assembleDevRelease
  and the core and remote animalsnifferMain checks. Verified dev.androidagent.app.dev
  1378, zipalign, v3 and the dev certificate. This is a test key.
- The first no-projects example still had two recent folders. Fixed the fixture.
  The keyboard rule caught a missing focus ring on native chats. Added it.
  Reviewed the list/shared-pc, shared-pins and no-projects examples with sample data.
- Passed :checkModuleMap and tests for core, remote, node, node-contract,
  node-conformance, desktop and desktop-app. With the app unit tests the XML
  results show 3,612 passed and 8 skipped. The 840 desktop checks include the
  keyboard rule. ChatSyncIntegrationTest covers older peers, a cold start, a
  foreground request, restart, clearing a list and switching its source.
- The old unpacked app was still 1377 after releaseMsi alone. Ran createDistributable
  too. The 1378 app and a fresh extraction of the final MSI each passed --self-check.
- Updated both devices from 1377 to 1378. Windows Installer returned 0. The installed
  Mike.exe passed all eight self-checks and reopened with the existing history.
  The phone reported dev 1378. The installed base APK matched the signed file by SHA-256.
- On the first check of the installed pair, This PC and Pinned were empty even though
  the phone could list PC projects. The switches in Computers are user controls.
- After the user enabled sharing, counted the project headings from top to bottom
  in This PC on the installed Windows app. The count matched the phone's project
  count for that computer. The list included an empty project and both Claude
  and Codex rows. Pinned showed both projects and chats. No private screenshots
  were kept. This check did not import messages or verify each chat's contents.

## 28 December 2026 · Desktop chat fixes, and a run on the PC live on the phone (1.0.0-beta.1377)

- From use of 1376: no pasting of a picture, an answer cut into one block per line, `This PC`
  opened the settings, `Projects` did not divide the list, and the phone did not show a run of
  the computer.
- Desktop: Ctrl+V stages a picture. The messages of one answer are one block, with one Copy
  and one fork. `Projects` and `This PC` draw the list project by project.
- `This PC` shows the chats with a folder on the computer and what runs there now. A chat does
  not say which device it began on, so nothing else can be shown there.
- Live control: the status names the active chats, a watcher gets the run as it goes (at most
  one update per short interval), and a message can queue or join. The phone shows this in the
  chat with Stop, and takes approvals and questions.
- `LiveRunFromPhoneTest` runs it over the real link (TLS) with a scripted engine;
  `PcLiveRunsTest` and `PcLiveMessagesTest` cover the phone's side.
- A reply and Stop check the run ID before acting. The TLS test covers a late reply and Stop
  after the next turn started, and a Stop with an empty ID.
- Passed on Windows: `:checkModuleMap`, tests for core, remote, node, node-conformance,
  desktop, desktop-app, app (DevDebug) and ui-logic. The XML totals are 3,684 passed,
  8 skipped. Also passed: app DevDebug lint, DevRelease APK and DevDebugAndroidTest builds,
  core/remote/ui-logic animalsnifferMain, desktop-app releaseMsi and packaged self-check.
  Looked at the Projects, This PC and no-projects examples with sample data.
- Updated the installed Windows app from 1376 to 1377. The MSI returned 0. The installed
  Mike.exe --self-check passed and the window opened. All chats in the list were general.
  Phone project names need Projects and pinned chats on the phone. The setting was not checked.
  The real window has not been tested for paste, Copy, fork or switching list views.
- The signed devRelease APK ending in -live.apk matches the certificate of 1373 and has
  v3 signing. Copied to the phone. Wireless ADB disconnected at the install attempt.
- **Not checked: the phone's screens on a real phone, and a run of a real engine.**

## 27 December 2026 · Mike Desktop reads Claude's sign-in after it finds it

- Seen in the installed 1.0.0-beta.1375: a Claude chat said "Mike cannot tell whether Claude
  can run this chat" and "Sign in to send", and still did three minutes after the start.
  Claude Code on that computer was signed in.
- Cause: at the start Mike looks for Claude Code (`PrepareEngine`). The sign-in was read while
  the engine was still marked as being prepared, and a busy engine is not asked. Whether a
  second read came late enough was a matter of timing. The fault is older than the icons.
- Fix: the mark is taken off first, then the sign-in and models are read. A new test in
  `EngineIntentsTest` failed with `Unknown` before the change and passes with it. `:node:test`,
  `:node-conformance:test` and `:desktop-app:test` pass.
- The new icons were seen in the installed app (main window, one chat).

## 27 December 2026 · Mike Desktop gets the Pulse icons

- The user saw 1.0.0-beta.1374 on Windows and asked why it has no new icons. The set was
  drawn inside the Android app, so the desktop kept the Material icons.
- The drawings moved to a shared module, `:pulse-icons`. Each app only turns them into
  its own pictures and colours. Six signs that only Windows needs were added (124 in all).
- The phone's 118 icons are unchanged: a dump of every path, colour and size before and
  after the move is the same, except for object addresses. The dump test was temporary.
- On Windows the dots take the accent colour next to normal text and the icon's own colour
  in a coloured state such as an error. `MikeIconTest` also fails if a Material icon
  comes back.
- The 1080 desktop pictures were drawn before and after. The icon sheets, main window,
  settings, menus and command palette were looked at in dark or light.
- The full gate of AGENTS.md passed on 1.0.0-beta.1375, with the Python checks and
  `Mike.exe --self-check` (exit 0).
- **Not checked: the new icons in an installed Mike Desktop, and on real phone screens.**

## 27 December 2026 · All 1.0.0 work goes into dev (1.0.0-beta.1374)

- The user decided to bring all of the 1.0.0 work into `dev`, including the GPT-Live-1.2 voice
  trial with the live camera. New work starts from `dev` after the merge, no longer from
  `build/1.0-with-send-motion` or `release/1.0.0`.
- The app code is the same as 1.0.0-rc.18 (1373), which is on the user's phone. Only the
  version changed: the workflow check accepts `dev.N` and `beta.N`, not `rc.N`.
- Before the push, the added lines of all commits since `dev` were searched for keys, tokens,
  private names, addresses and phone numbers. The two matches are made-up test values.

## 27 December 2026 · Local Android dev build 1.0.0-rc.18 (1373)

- One build with both lines of work: voice messages for models that listen and the motion of
  the user's video (see "Voice messages: models that listen" below), and the Pulse icons of
  rc.17 (1372), which was built apart and never installed. Later builds must start from this
  branch, `build/1.0-with-send-motion`, or they lose the voice work.
- The recording keeps its own two locks, because the motion draws them; all its other signs
  are Pulse icons. The pictures of every state were looked at again, in both directions.
- The first full gate failed on one test: `VoiceMessageScreenTest` counted on the time that
  taking pictures costs. The test now waits for the hold itself.
- The full gate of AGENTS.md then passed on the merged code, with the Python checks and
  `Mike.exe --self-check` (exit 0). The APK is signed with the debug key (v3 only, for tests),
  with the same 42 permissions, 15 native files and certificate as 1365. SHA-256:
  `c166ec8ee3db51867be71ae42d3654f56ebc626c8e1ea8ddac631cb37d1ac53e`.
- Installed on the user's phone as an update; the app reports 1373.
- **Not checked on a phone: the motion under a finger, a heard voice message with a real
  account, and the Pulse icons on real screens.**

## 27 December 2026 · Current account banner in local Android 1.0.0-rc.16 (1371)

- rc.15 was installed (1370). Its compact table hid time to reset.
  Keep the current chat's bars and countdowns open. Expand one other
  account at a time without switching logins. Update the countdowns
  once per minute from provider timestamps.
- JDK 17 with ANDROID_HOME set, offline, no daemon. Gradle
  :app:testDevDebugUnitTest :app:assembleDevDebug :app:lintDevDebug
  passed. All 226 app tests passed. Lint report unchanged at 0 errors
  and 95 warnings. Reviewed both native Compose fixture renders with
  five sample accounts. git diff --check passed.
- aapt confirmed dev.androidagent.app.dev 1371 / 1.0.0-rc.16, zipalign
  and apksigner (v2 debug) passed. SHA-256
  0e64a304c7998c256c2c7988265fa9050722a971f1da101a9d5126b09f0a6060.
  copy_file completed (355,994,757 byte artifact, wire bytes unknown).
  Installation and a live account check remain unverified.

## 27 December 2026 · Local Android dev build 1.0.0-rc.15 (1370)

- Ran the rc.13 Gradle command set on JDK 17, offline, no daemon. Passed.
  Reports total 2,561 passed and 7 skipped, including unchanged results.
  All 224 app tests passed, including a switch between account snapshots.
  Lint reported 0 errors and 95 warnings. git diff --check passed.
- aapt verified dev.androidagent.app.dev 1370 / 1.0.0-rc.15. zipalign
  and apksigner (v2 debug) passed. SHA-256
  d1126f207e68ee19560daba6cca65bccfc514cdaf5e15a885ed8d7ddf69df19d.
  copy_file completed, 355,979,913 bytes in the artifact. Network
  bytes were not measured. Still needs a phone pass on rc.15.

## 27 December 2026 · Compact usage sheet

- The owner found the expanded rows and controls hard to scan on rc.13.
  Compare 5-hour and weekly balances in one row per account. Open one
  row at a time for model groups, reset times and the reading age.
  A row tap never changes the login. Account switching has a separate
  button with the same run and voice checks as Settings. Add and remove
  stay in Settings. Phone controls have their own tab.
- On JDK 17, :app:compileDevDebugKotlin and :app:testDevDebugUnitTest
  filtered to UsageSheetTest, AccountSwitcherTest and UsageBannerTest
  passed. Reviewed native Compose renders with five sample rows on a
  411 by 911 dp test device at 420 dpi. The collapsed table fit in under
  half the height. The test also opened a host, changed rows and selected
  the Controls tab. These are test fixtures, not live accounts.

## 27 December 2026 · Local Android dev build 1.0.0-rc.14 (1369)

- Built and checked dev.androidagent.app.dev version 1369 / 1.0.0-rc.14
  using aapt, zipalign -c 4 and apksigner (v2 debug signature).
  SHA-256 199ef485d88855bd97e1bf4cb34b656e3bf15411af7c8b88257b432f6c5e31f2.
  copy_file completed. The chat copy has 355,945,837 bytes. Network
  bytes were not measured. Still needs installation and launcher check.

## 27 December 2026 · Short labels on the usage widget

- Use the provider name and exact duration in days, hours or minutes.
  Keep the full window label in the sheet and accessibility description.
- The launcher-width regression below now passes on all five rows.
  Repeated the rc.13 Gradle command set on JDK 17, offline, no daemon.
  All tasks succeeded, including 222 app tests. The seven module reports
  total 2,559 passed and 7 skipped, including unchanged Gradle results.
  Lint reported 0 errors and 95 warnings. git diff --check passed.

## 27 December 2026 · rc.13 phone checks

- The installed dev package reported 1368. SHA-256 of base.apk matched
  the rc.13 build below. Accessibility and Wireless ADB were connected.
- Over Calculator, tapping the header expanded the window from 681 by
  156 px to 969 by 378. The next header tap moved it through intermediate
  frames into a 156 px orb at the right edge. Tapping the orb restored
  the compact controls. The same window ID survived these transitions.
  A separate idle check found one control at 0, 4 and 6 seconds and none
  at 9 seconds.
- Nothing Launcher displayed two Codex rows, Claude and two Antigravity
  hosts. Tapping the widget brought MainActivity and a dialog forward.
  A synthetic ACTION_SEND also reached MainActivity and opened a dialog.
  The app masks its own UI. The dialog contents, final draft, live login
  changes and sending to providers were not verified on this phone.
  No message was sent to a provider during the share check.
- Long provider names hid the quota period on every launcher row.
  A native RemoteViews regression test at 957 by 557 px and 420 dpi
  reproduced clipping on the original widget, including four hidden
  characters in the Codex weekly row.

## 27 December 2026 · Local Android dev build 1.0.0-rc.13 (1368)

- The owner confirmed the rc.12 gap fix on the phone. In rc.13 tap the
  compact controls to expand, then tap the header again to dock the orb.
  The chat keeps sync notices and moves idle Claude controls into status.
  The owner withdrew approval of the two icon sets. Neither ships here.
- Media accepts photos and videos. A share waits for a chat choice.
  The Android and Windows file flows no longer cap size or count.
  The first SFTP test caught a change to the one-folder-per-message rule.
  The corrected test also checks names differing only by case.
  Widget bars and the status sheet share saved quota readings.
- JDK 17, offline, no daemon. Ran :checkModuleMap, :core:test,
  :overlay:testDebugUnitTest, :app:testDevDebugUnitTest, :node:test,
  :remote:test, :engine-claude:test, :ui-logic:test, :app:assembleDevDebug,
  :app:lintDevDebug, :core:animalsnifferMain, :remote:animalsnifferMain
  and :app:assembleDevDebugAndroidTest together. Passed. Reports total
  2,558 passed, 7 skipped (6 remote, 1 node), 0 failed. Gradle reused
  unchanged results. The app ran 221 tests again including the 28-item
  share, 216 MiB stream, account rows, widget layout and tap-to-dock.
  Lint reported 0 errors and 95 warnings. git diff --check passed.
- Verified dev.androidagent.app.dev 1368 / 1.0.0-rc.13, zipalign -c 4
  and the v2 debug signature. DEX includes the share sheet and usage
  banners. Neither withdrawn icon class was present. SHA-256
  1070a192cf34b7b858814a5cc55ecb88e33e3833c430b3ed6c85a1e9c81462ed.
  copy_file completed and the chat copy has 360,190,343 bytes. Network
  byte count was not measured. No production release or full CI gate.
  Phone checks still needed for the gesture, external shares, launcher
  sizing and switching live accounts.

## 27 December 2026 · Local Android dev build 1.0.0-rc.12 (1367)

- Verified dev.androidagent.app.dev, version 1367 / 1.0.0-rc.12 with aapt,
  zipalign -c 4 and the v2 debug signature with apksigner.
  SHA-256 5b2f2d2ad5eff745b82d5e034daefba2b41dd32d219af275036a89ab8da2d9ba.
  The first transfer timed out. This build check does not cover installation.

## 27 December 2026 · Keep the floating window between screen actions

- The owner saw flashing on rc.11. In a phone test on that build, the
  controls appeared over Calculator, docked, restored and disappeared
  between calls. A new Robolectric check failed on rc.11 after a four
  second gap. It now checks the same window across four and six seconds,
  timer cancellation during a new action, immediate dismissal on other
  work and eventual dismissal after eight seconds.
- JDK 17, offline, no daemon. Passed :core:test (1378),
  :overlay:testDebugUnitTest (11), :app:testDevDebugUnitTest filtered to
  *AccountSwitch* and *FloatingControl* (8), :core:animalsnifferMain,
  :app:lintDevDebug (0 errors, 94 warnings) and :app:assembleDevDebug.
  Still needs a real sequence on rc.12, especially for slower replies.

## 27 December 2026 · Local Android dev build 1.0.0-rc.11 (1366)

- Based on 93cdd4ae. Ran the tests below with :core:animalsnifferMain,
  :app:lintDevDebug (0 errors, 94 warnings) and :app:assembleDevDebug.
  The first offline attempt missed a lint dependency and returned HTTP 401
  for the musl license. Used the tracked license and cached CA bundle with
  the pinned hashes in the worktree build cache and allowed Gradle to
  resolve its dependencies. The retry passed on JDK 17 with --no-daemon.
- aapt verified dev.androidagent.app.dev, 1366 and 1.0.0-rc.11. zipalign -c 4
  passed and apksigner verified v2. This is a debug build for testing.
  SHA-256 721cbf282b50f4933c8cc83160bd3e4a6fd1995a899edaaef04d0b3ee1eb5507.
  No production build or full release gate.

## 27 December 2026 · Floating controls between screen actions

- Added a screen-idle signal separate from the phone lease. Android hides
  after 350 ms and cancels the timer if another screen action starts.
  A voice task hides the controls before giving the phone back.
- Robolectric checked docking on both sides, restoring Stop, a draft between
  actions, a new action before timeout and leaving Mike while idle. JVM
  tests cover two chats sharing a phone and voice returning to listening.
- JDK 17, no daemon. Ran :core:test (1378), :overlay:testDebugUnitTest (11)
  and :app:testDevDebugUnitTest with *AccountSwitch* and *FloatingControl*
  (8). All passed. Still needs normal use on a real Android window host.

## 27 December 2026 · Android saved account switching on rc.10

- Reproduced a disabled row saying "Tap to switch" during another chat in
  Robolectric. The row now explains the block for chats and calls.
- Serialized account capture with swaps and checked the identity returned
  by Codex. Tested rollback with temporary files and fake account replies.
- JDK 17, offline, no daemon, skipped prepareCodexRuntime for JVM tests.
  AccountSwitcherTest and SavedAccountSwitchTest passed (7), as did
  CodexAccountVaultTest and UsageLimitRecoveryTest (28). No real sign-ins,
  device test or live reproduction of the reported intermittent failure.

## 2026-12-27 - Voice messages in the phone's chats

- Hold the voice button to record, release to send, slide up to lock, slide to the side to
  cancel. A tap is still a call. The user asked for it "like WhatsApp" and sent a video.
- The recording is written down by one Codex turn with a `localAudio` input, and the chat's
  own agent gets text. The bundled Codex 0.177.3 lists one model that takes audio
  (`gpt-6.3-astra`).
- Checked on the user's phone with the app's own Codex 0.177.3 binary, in an empty home
  without an account and against a local fake server: the same requests Mike sends are
  accepted, and the request for the model holds the m4a as `input_audio` (`audio/mp4`).
- The same probe showed that the turn still had a shell, the web and subagents. They are now
  switched off there and for the voice of a call (`NOTHING_TO_ACT_WITH`); the probe confirms
  that shell and subagents are gone. An edit tool stays in some models; the turn is read-only.
- Deleting a message while it was being written down left a copy of the sign-in in the app's
  private side folder. The same cleanup in the usage-window and memory jobs is fixed too.
- Checked by tests: delivery, order, Stop, retry, restart and a chat at its usage limit
  (`VoiceMessagesTest`, 15); the hold gesture and the recorder without Android; the whole chat
  screen under simulated touch, left to right and right to left (`VoiceMessageScreenTest`).
  Its pictures were looked at. That test found three faults, now fixed: a touch taken away by the
  system sent the message, the button showed under the moving microphone, and a missing
  recording said "0:00".
- On 1365 the user sent two voice messages in Hebrew in a Claude chat on their phone. Both were
  written down well and answered: the first live proof.
- **Not checked on a phone: lock, pause, cancel and playback, and a voice message in a Codex
  chat. `VoiceNoteController` has no unit test.** The speech
  service of Android is not used: Hebrew there is unproven.
- Known limits: "Send now" on a waiting voice message steers with its text only; no recording
  while the chat works; a recording that is still running is lost if Android ends the app.
- Build 1363 was installed on the user's phone on 2026-12-27.
- Build 1365 (1.0.0-rc.10; 1364 was a desktop test build) holds this work and the desktop side
  panel. The first full gate failed twice: lint refused the loader of a recording, which could
  also show the previous recording's length in a reused row, and an Antigravity test with a
  150 ms idle time lost a race on the busy computer. Both fixed; the second full gate passed
  (tests, lint, Windows package self-check). Signed with the test key, v3; permissions,
  native files and certificate equal 1363. APK SHA-256
  `ce5b2dbec0b801aff1d22bad170842c619e500052f86480e6ec0b2d87048e87c`. Installed on the user's
  phone on 2026-12-27.

## 2026-12-27 - Voice messages: models that listen, and the motion of the video

- The user asked that a model that takes audio gets the recording itself, now and for later
  models. The model list of the chat's Codex decides. In 0.177.3 only `gpt-6.3-astra` listens.
  Claude Code takes text and images, and `agy` 1.5.18 says it takes no audio.
- Proven on the phone's own Codex 0.177.3 binary, in an empty home and against a local fake
  server: a recording inside the message (`audio` with a data URL, as a chat on a computer sends
  it) reaches the model request as `input_audio`, also at 10 MB (13.4 MB as sent).
- The user asked for the motion to be exactly as in their video. Its sizes and times were
  measured frame by frame: the growth, the way up to the lock, the lock's badge, the way back
  and the message growing from its corner. `VoiceMessageScreenTest` draws the same moments
  and they were compared with the video in both directions and with large text.
- Different on purpose: Mike's own colours, and the button grows after 0.22 s and not at the
  first touch, because a short tap is a call.
- Known limits: when a chat moves from a model that heard a message to Claude and back to an
  older thread of a model that does not listen, that thread is not told the words. A message
  that failed and is sent again leaves two bubbles. A chat that starts with a heard message is
  called "Voice message".
- **Not checked: a heard voice message with a real account, in a phone chat and in a chat on a
  computer; the motion on a phone, where only the finger can tell.**

## 2026-12-27 - Trial `exp/desktop-panel`: the phone's side panel on Windows

- The user chose sketch B: a rail (All, Pinned, Projects, devices, Add, Settings) inside the
  chat list, a serif heading with the count, a New chat card and rows with a round badge.
- The rail and the list together are 320 wide at least (288 before, without a rail). Two panes
  now need a window of 1280; before, 1248 was enough. A saved narrower list grows to 320.
- The device buttons show the connection and open the Devices page. They do not filter: no
  chat carries the device it was started on (`homeNodeId` is always this node's).
- The time stays on the title's line. Centred at the row's end, as in the sketch, it took too
  much of the second line.
- Checked: `:desktop:test` (827) and `:desktop-app:test` (348) passed; `:desktop-app:releaseMsi`
  gave `hey-mike-desktop-1.0.0-rc.9-panel.1.msi`, code 1364, unsigned, SHA-256
  `3f9baa8dc953ceecfbff36b5f880cedeee397767f9f17185bcaa4dae549f6b53`. `Mike.exe --self-check`
  from that MSI (extracted, not installed): exit 0. A scripted run in a real window
  with fake engines, and the list pictures in dark, light and narrow.
- Code 1364 is used by this test MSI: the next desktop build needs 1365 or more.
- **Not checked: a real paired phone in the rail; installing or upgrading with this MSI; real
  engines. The full gate of AGENTS.md was not run (Android is unchanged).**

## 2026-12-27 - Build 1363: live voice in every chat, and Gemini Live

- `1.0.0-rc.9`, version code 1363. A review of the whole live voice path (`3d78f939`): the
  chat's context goes in with the opening, connecting waits about a second for network
  addresses instead of up to 15, a refusal is shown in its own words, a lost network says
  "Reconnecting", and a phone call holds the call.
- A chat on Claude or Antigravity keeps its own engine in a call: the voice only listens and
  passes work on (`1990ebff`). Gemini Live is a second voice, with the user's own key
  (`96c8ec16`). ChatGPT's voice stays the default.
- `1990ebff` had a fault that its focused tests did not reach: an engine error without a
  thread ended the router's whole event stream. The full `:remote:test` run found it
  (`7ba3dc0b`). It was never in an installed build.
- The first gate run failed on `ChatDockTest` only: two Compose tests in one process, and the
  second got no frames. The tests now finish their frames (`finishComposeFrames`). App code
  did not change, and the gate ran again.
- The full gate of AGENTS.md then passed (Gradle, the Python checks, `Mike.exe --self-check`,
  `git diff --check`). Signed with v3 and the debug key; certificate, permissions and native
  files are the same as 1362. SHA-256
  `e78a07dc9831072c46dba5b34badb4543c985f17baa8941a491ff47aef6bf117`.
- Checked against Google: only an invalid key and a missing key, and both are refused as the
  code expects. Sessions with a valid key are scripted (13 WebSocket tests).
- **Not checked: any call on a phone with this build, by ear or not; a call with a valid
  Gemini key; echo on the loudspeaker; a change from Wi-Fi to mobile data.**

## 2026-12-27 - Build 1362: an answer that was lost after a background command

- `1.0.0-rc.8`, version code 1362. A chat's earlier task had left a command running on the
  computer. When the chat went on, Claude Code first sent an empty result about that command,
  and Mike took it as the end of the new message: "The run ended without a final reply". The
  engine now keeps such a notice apart from the message's own result (`a17d8674`); a test with
  the recorded order of events failed on the old code.
- The full gate of AGENTS.md passed (7 min 58 s, 1321 tasks; the Python checks;
  `Mike.exe --self-check`; `git diff --check`). Signed with v3 and the debug key; certificate,
  permissions and native files are the same as 1361. SHA-256
  `b2f4bb257dd3936e7d6a4fa2bc2852d8007df3a97b2c1ff357ccec8d92dbe423`.
- Not installed: the next build carries it together with the work on live voice.

## 2026-12-27 - Build 1361: phone tools after a restart, an error that closes, and two automation checks

- `1.0.0-rc.7`, version code 1361, on `build/1.0-with-send-motion`: the relay answer for a
  phone that is away (next entry), Codex's own sentence at the usage limit, a workflow step
  in a rule with an unknown field is refused, and so is saving a workflow that calls a tool
  it cannot use.
- The first gate run failed: `ToolSchemaAuditTest` found that the new `parameters` field did
  not say that its names are open. Fixed in `c71b2f98`; the gate then ran again from the start.
- On the phone with 1360: a rule run by name handed its word to a workflow and the outcome
  said "Every action ran". Before that, the same rule stopped at a tool a workflow cannot
  call, and its outcome said so. The written file was not looked at: it is in Mike's private
  folder for rules, which no tool of a chat reads.
- The owner could not close an error over a chat (a usage limit from a voice start). The
  selection container around the text lost its weight, so the text took the whole width and
  the close button was laid out 0 dp wide, for every error; a 240 dp cap cut the card's
  bottom. `ChatDockTest` failed on the old code for that reason and passes on the new card
  (limit with and without a time, long text, 1.5 font). Pictures: Robolectric, not a phone.
- The owner saw "Codex connection ended: read interrupted by close() on another thread" in a
  Claude chat. `CodexEngine.close()` ends the process before it takes the lock, so the reader
  could report Mike's own close as a lost connection. A new test failed on the old code and
  passes now. A connection lost with nothing running is no longer shown either.
- The full gate of AGENTS.md passed on `8fdea611` (one parallel Gradle build, 7 min 21 s; the
  Python checks; `Mike.exe --self-check`; `git diff --check`). The APK is aligned to 16 KB and
  signed with v3 and the debug key; certificate, permissions and native files are the same as
  1360. SHA-256 `1020d4576318f7a76cd61193c3525ead79b03a58ec07c0e358d4efb3c6b51540`.
- Not done yet: the install, and a look at the new card on the phone.

## 2026-12-27 - A task on a computer no longer waits for a phone that is gone

- Cause of the hang found at the install of 1360: the Windows relay keeps the engine alive
  when Mike's process ends, but nobody answered the engine's phone tool calls, so Claude
  Code waited its own 10 minutes for each. The relay now answers them; the rules are in
  `docs/ARCHITECTURE.md`.
- Tests against the real relay script: four new cases in `CodexRelayHostTest` (a call that
  no phone got, a phone back in time, a late answer, Codex ids and other questions). All of
  `:remote:test` and `:checkModuleMap` passed.
- Tried with the real Claude Code on the PC in a script, with short limits: the client left
  during a tool call, Claude got the error, ended its turn and said what was left, and the
  client that came back saw the whole output and no call twice.
- Not checked yet: a real restart of Mike during a turn (the relay script comes from the
  app that starts the chat, so only turns after the next build have it), and a real Codex.

## 2026-12-27 - Build 1360: going back in a chat, on the desktop and between devices

- `1.0.0-rc.6`, version code 1360, on `build/1.0-with-send-motion`. Installed over 1359 on
  the owner's phone on 27 December at 01:04, and no data was removed.
- Found at the install: the computer engine of the chat that installed it went on, but its
  next phone tools got no answer from the new process and each waited 10 minutes. Not fixed.
- 1359 was installed over 1358 on the owner's phone. The owner changed the second of
  three messages in an older chat with Claude on the PC, one without turn points. Its two
  last turns went away, the chat got a new Claude thread whose file holds only the first
  turn, and the old thread file is untouched. Asked afterwards which made-up words it
  knows, Claude named only the first one.
- A removal by going back is now sent to paired devices (`cb1c8929`).
- The desktop has both actions as icons beside a message. While a message is edited its
  text is in the field, the draft waits, and the rows that will go are dimmed. Esc or the
  cross leaves the edit. Tests: `EditEarlierTest`, `RowsTest` and three gallery cases.
- The bar beside the first message of a chat lay over its words in a narrow pane. It now
  uses the free space above.
- The full gate passed on `8c6a469f` (7 minutes), with the packaged `Mike.exe` self-check.
  The APK is signed with the same test certificate as 1359 (scheme v3), SHA-256
  `3c7f24a3...688cb1ba`, with the same permissions and native files. No table changed since
  1359, and a peer without the new sync protocol gets no removals (tested in `:remote`).
- Not checked yet: "Continue in a new chat" with a real engine through the app, a restart
  between the cut and the next turn, an engine on the phone itself, Codex (usage limit
  until 27 December), a real pair of devices for the removal, TalkBack.

## 2026-12-26 - Build 1359: go back to an earlier message

- `1.0.0-rc.5`, version code 1359, on `build/1.0-with-send-motion`. Not on a phone when
  this was written.
- The owner asked to change an earlier message and run it again, and to go on in a new chat
  from any point. Both are in the menu of a message on the phone. How it works:
  "Going back in a chat" in `docs/ARCHITECTURE.md`.
- Tried first against the real engines in scripts, with made-up words: Claude Code 2.1.354
  (`--fork-session --resume-session-at`) and Codex 0.177.3 and 0.180.0 (`thread/fork` with
  `lastTurnId`) start a copy at any turn, and the first thread stays whole. A Claude copy
  that never had a turn leaves no session behind.
- Tests: the cut and the copy in both stores, the run with a changed message, a point found
  in the engine's own history, threads that were left stay out of the drawer, and pictures
  of the edit mode with the keyboard up, with large text and with files.
- The full gate passed on `9b18f269` (13 minutes), with the packaged `Mike.exe` self-check. The
  APK is signed with the same test certificate as 1358 (scheme v3), SHA-256 `64cdba42...8c2e83`,
  with the same permissions and native files. A database without the two new tables, as 1358
  left it, opens in the new Android store, and its chat can be cut and copied. The two engine
  scripts pass on Claude Code 2.1.358 too, the version on the phone.
- Codex could not be tried in the app: both accounts were at their usage limit until 27 December.
- Not checked yet: a real engine through the app on the phone, Antigravity (it always goes
  on from text), TalkBack.
- Not built yet: the same two actions on the desktop, and telling a paired device that
  messages were removed. Until then a paired desktop keeps showing the removed messages.

## 2026-12-26 - Build 1358: the field stays in view, subagents on the field

- `1.0.0-rc.4`, version code 1358, on `build/1.0-with-send-motion`. It takes the place of
  1357, which was never installed. Installed over 1356 on the owner's phone: the installed
  file is the built one, and no data was removed.
- The owner showed a question whose card covered the field. `ChatDockTest` reproduced it
  on the old code: with the keyboard up the field was 0 dp high, at normal and large text.
  The card was measured first and the field got what was left. Now it is the other way.
- Questions and approvals share one card. Subagents at work are the top line of the field,
  and are gone from the drawer and the top bar. Rules in `docs/release-1.0/DESIGN.md`.
- `ChatDockTest` draws the real chat screen in a JVM test, 12 scenes: keyboard up and down,
  text at 1.5, a long draft, one, several and no subagents.
- A rule whose wait for the screen ran out could take the screen just then and keep it
  (`f86de4b3`).
- The full gate passed: tests, lint, module map, API checks, the packaged self-check and
  the Python checks. The first run failed in `ChatDockTest`, which only laid the screen
  out when it also wrote pictures. The test now always draws.
- The owner looked at the subagents row and the question card on the phone and approved
  both. Not checked with TalkBack. The changed `ChildAgentsUiTest` was compiled, not run.
- The three cases that failed on 1356, run again on 1358 with real engines: a background
  chat works while another has the screen (PAR-03 passes); a chat that waits for the
  screen is told after five minutes and ends normally (PAR-02, one of three rounds); Stop
  ends the command on the Server in the same second (REMOTE-05, approval part not run).

## 2026-12-26 - Build 1357: chats no longer wait for each other's screen

- `1.0.0-rc.3`, version code 1357, on `build/1.0-with-send-motion`. Not on a
  phone when this was written.
- 1356 was installed over 1355 on the owner's phone with the file already
  there. The installed file is the built one, and no data was removed. Checked
  on it with a real engine: AUTO-01s and UI-02 pass; parameters in a nested
  workflow, 16 steps, `timeoutMs` in a plan, reading the screen right after an
  app opens or Home, and one update per child work.
- Found on 1355 and 1356, fixed in 1357:
  1. A rule can hand parameters to its workflow, and the list of rules shows
     how the last run ended and which limit held it back. The last result is
     kept in memory only.
  2. `act_and_observe` with Home could describe the screen it had left.
  3. A chat that only copied files or asked for the computers waited for the
     chat that had the screen (PAR-03). Those tools no longer wait.
  4. A chat that needs the screen waited without end, until Claude Code gave up
     after ten minutes (PAR-02). After five minutes it is told that the phone
     is busy.
  5. The list of child chats held every child's whole last text. It is short now.
  6. **Stop did not end a command of Codex** (REMOTE-05). Mike said "Stopped"
     while `sleep 121` went on on the Server. Codex keeps commands after an
     interrupt, by design. Mike now ends the commands of the stopped turn and
     leaves those of earlier turns, such as a server the user asked for. It
     cannot do so for a turn it took over after a reconnect.
- Contacts, calendar, media, messages and app settings still wait for the chat
  that has the screen, because their approvals go to that chat.
- The full release gate passes on `badec2a1`: 4832 unit tests (each Android module
  counted once), 0 failed, 28 skipped; module map, lint, animalsniffer, desktop
  package with self-check 0, Python checks, `git diff --check`.
- The dev release APK is aligned and signed (v3, debug key), with the same
  certificate, 42 permissions and 15 native files as 1356. SHA-256
  `67193abc9da4e8b640e16a9918b79102ba1977365e0c1168856dfc8af85da423`.
- Claude on Pc, driven from 1356: Stop ended a command in front and one in the
  background; none was left about five seconds later (one run each). Claude on
  the Linux Server was not tried.
- Not checked: the six fixes on a phone.

## 2026-12-26 - Build 1356: the fixes of 1355 and four more

- `1.0.0-rc.2`, version code 1356, on `build/1.0-with-send-motion`. It holds
  the six fixes below and:
  1. The keyboard is listed after the app it types into, so the first page of
     `read_ui` shows the app.
  2. A workflow or plan step with `timeoutMs` waits for its target to appear
     instead of failing at once.
  3. `read_ui` waits up to one second for the window in front. Between two
     apps it could return only the system bars with `stable=true` (seen once).
     If the window does not come it now says `stable=false`.
  4. Desktop: a crash is recorded before the stop steps run. The order could
     turn around under load. The gate found this one.
- Real engine on 1355: REMOTE-03, REMOTE-04 and MODEL-01 pass, and Codex on
  the phone itself ran for the first time in this version (AGENT-01).
- The full release gate passes on this code: 4809 unit tests (each Android
  module counted once), 0 failed, 28 skipped; module map, lint, animalsniffer,
  desktop package with self-check 0, Python checks, `git diff --check`.
- The dev release APK is aligned and signed (v3, debug key), with the same
  certificate, 42 permissions and 15 native files as 1355. SHA-256
  `771a5246442ae959b14a10df231e9a8fd54730d72e3b7bd844fea12fcf08a82d`.
- Installing 1356 with `install_apk` failed on the owner's phone: the Wireless
  ADB connection closed and the answer was only "Device action failed". The
  cause of the drop is not known. When ADB was back the same call installed it.
  Fixed after 1356: the answer
  says what happened, and a large file gets the time it needs (the tool asked
  for about 6 minutes, the transport cut it to 2). No automated test.

## 2026-12-26 - 1355 checked on the owner's phone, six faults found

- Mike 1355 runs on the owner's phone, updated in place from 1309. Data,
  accessibility and both computers are still there, with no crash.
- P0 cases that needed a real engine and accessibility ran from a Claude chat
  on Pc. Rows and limits are in `docs/release-1.0/E2E_RESULTS.md`. Codex on
  the phone was not used, so these runs say nothing about it.
- Found on the phone and fixed in the code, **not installed yet**:
  1. Claude could not create an automation rule (`rule_required`). The rule
     arrives as JSON text; the tool now takes that as well as an object.
  2. A child sent every streamed piece of its answer into the parent as a new
     input, about 14 for a five-second answer. A typed parent now gets the
     finished message once. Voice keeps the live pieces.
  3. `computers browse` called a missing folder an unreachable computer. It
     now says `folder_unavailable`.
  4. `open_app` on a locked phone did not say that the phone is locked. The
     fix has no automated test.
  5. `class=EditText` did not find search fields (`AutoCompleteTextView`), in
     `read_ui` and in plans.
- Found, and fixed later in 1356: with the keyboard up, `read_ui` lists about 130
  keyboard nodes before the app's own, so the first page can miss the app.
- Checks on the fixes: core 1321, app 195, desktop 808, node 423, remote
  224 and a11y 50 unit tests, 0 failed; `:checkModuleMap`,
  `:app:lintDevDebug` and animalsniffer for core and remote pass. The full
  release gate was not run.
- Not run: AUTO-01s, AUTO-03 and AUTO-09 again with the fix, PAR-02, PAR-03,
  UI-06, UI-08, UI-09, REMOTE-03 to 06, MODEL-01, voice, a reboot, and every
  case that needs a person at the phone.

## 2026-12-26 - Mike 1.0 joined with send motion (`build/1.0-with-send-motion`)

- Merged `release/1.0.0` with the send motion, voice experiment and scrolling
  work that ran on the owner's phone as 1309. Version 1355,
  `1.0.0-rc.1.1355-send-motion`, package `dev.androidagent.app.dev`.
- Unit tests, 0 failed: core 1316, app 195, ui-logic 104, voice 19.
  `:checkModuleMap` and `:app:lintDevDebug` pass. The first app test run
  failed to compile because the theme had moved package; the import in
  `SendMotionTest` was fixed and the suite ran again.
- The release APK is aligned and signed (v3, debug key). It has the same
  certificate, permissions and native file list as the installed 1309 APK.
  No service, receiver or activity in the release manifest was renamed or
  removed, so Android has no component change that would drop a grant.
- Upgrade on an x86_64 emulator with made-up data: 1309, then 1355 over it.
  60 chats, 1108 messages, 2 held messages, the draft and the preferences
  were unchanged. Sending, a first message in a new chat, changing chat,
  Settings and two restarts worked with no app crash.
- Not verified: a real engine turn (the x86_64 engine exits 159), accounts,
  accessibility, voice and camera, paired computers, and the owner's own
  data. The APK has not been installed on a phone.

## 26 December 2026 · Mike 1.0.0-rc.1, the unattended run

- Seven stages on `release/1.0.0`: stability, one chat design on phone and
  desktop, subagents that keep working on a computer without the phone, sync,
  removals and a freeze. Local commits only, nothing published.
- The full gate passed in parts on version code 1354 (`d0692855`): tests, desktop,
  Android release build, lint, animalsniffer, desktop package. The packaged
  `Mike.exe --self-check` ended with 0. Python tools 36 and 8 tests.
- On the Nothing A059, in a separate test app with a scripted engine: chats, Stop,
  queue, recovery, subagents, a paired desktop over the USB cable. Two hours of
  use: 37 groups of turns, one process, no crash.
- Release builds before and after, on that phone: warm start about 154 to 65 ms,
  memory about 45% less, cold start and scrolling without a clear change.
- P0 cases: 11 pass, 26 partly, 29 blocked, 1 not verified. See
  [E2E_RESULTS](docs/release-1.0/E2E_RESULTS.md).
- Gaps: no real engine or account, no accessibility, no Wi-Fi or SSH sync, no
  voice, no MSI install, and the release APKs carry the debug key. The list is in
  [REPORT](docs/release-1.0/REPORT.md).

## 22 December 2026 · Queue messages during a usage limit wait

- Android queues follow-ups during a scheduled wait, including PC history sync.
  They wait for a successful turn in the same chat and keep their order.
- Passed `:core:test --tests "*SessionRunQueue*" --tests "*UsageLimitRecovery*"`
  (63 tests), `:app:compileDevDebugKotlin -x :app:prepareCodexRuntime` and
  `git diff --check`. No APK, phone test or live provider retry.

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

## 24 December 2026 - A sent message rises into the chat

- A message shows in the chat at the tap on Send, before it is stored. The
  chat glides to it in one motion, also when the reader was far up. The
  stored message then takes over the same row. If nothing was submitted, the
  text and attachments return to the composer.
- Checked: SendMotionTest (Robolectric, one frame each 16 ms) on a long chat,
  from far up, a short chat and a first message. The bubble is laid out in
  view 3 frames after the state change in the long chat and never moves back
  down. Storing the message does not move the rows.
- The wait for the stored message has no time limit while the chat runs, so a
  slow run cannot put already sent words back in the composer. A message typed
  while a run starts or stops now stays in the composer with a note; before,
  the engine dropped it without a word.
- Passed: :checkModuleMap, :ui-logic:test, :ui-logic:animalsnifferMain,
  :app:testDevDebugUnitTest, :app:lintDevDebug and
  :app:assembleDevDebugAndroidTest.
- Gaps: not yet seen on a phone, so no real frame times. The view model's
  send, steer and take-back paths have no test of their own; the matching and
  waiting rules do. Voice, gate answers and queued messages show no bubble
  at the tap.

## 20 December 2026 · Chat navigation frames on the Nothing A059

- Built from `exp/gpt-live-1-2-nodes` plus the `refactor/chat-fps` perf
  commits, so the phone kept GPT-Live and the sync work. Same check each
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

## 19 December 2026 · GPT-Live-1.2 voice experiment (exp/gpt-live-1-2)

- Codex 0.177.3, 0.179.0 and 0.180.0-alpha.8 default WebRTC (v3) voice to
  `gpt-live-1.1-codex` and have no video support. `thread/realtime/start`
  accepts a `model`, and the app-server forwards the SDP offer unchanged.
- Dev Settings > Microphone can now request `gpt-live-1.2-codex` or
  `gpt-live-1.2` and offer the back camera (640x480, send-only). Each call
  writes a system line into the chat with the model requested, the model
  the service names on `oai-events` and the SDP answer's video verdict.
  Attempts run in this order: the requested model, the Codex default, then
  audio only. Prod has no CAMERA permission and no setting.
- JDK 21. `:voice:testDebugUnitTest` (RealtimeVideoAnswerTest 5/5),
  `:app:assembleDevDebug` and `:app:lintDevDebug` passed on `origin/dev`
  and on `feat/connected-nodes` (`exp/gpt-live-1-2-nodes`, likely the
  base of the phone's 1302). APK 1303 copied to the chat phone, not installed.
- Phone test 1303, 2026-12-19/20 (ChatGPT sign-in): `gpt-live-1.2-codex`
  started with no fallback. `oai-events` carried `session.started`,
  `session.context.appended`, `turn.*` and transcript events but no model
  name. With the camera on, the SDP answer accepted video and the camera
  reached "sending frames", yet the model said it could not see and
  called itself ChatGPT. So the transport takes video but the model on the
  Codex path does not use it, and the requested model is not confirmed.
- OpenAI's GPT-Live docs enable video with a send-only H.264 track on
  `POST /v1/live/sessions`, model `gpt-live-1.2`, with a project API key.
  No document says video works through ChatGPT or Codex sign-in.
- Untested: whether a made-up model ID also starts (would show the backend
  ignores `model`). The camera works only while Mike is on screen.

## 17 December 2026 · Signed join decisions

- [JoinIdentity](core/src/main/kotlin/dev/androidagent/core/JoinIdentity.kt)
  checks the phone, PC and roster signatures over the same proposal.
  Both stores check the receiver challenge before applying a peer event.
  The PC saves only the ticket hash until first use or expiry. A damaged
  saved signature blocks recovery. Earlier unsigned test rows have no
  upgrade path. No app has used the new flow for pairing.
- On Windows the first combined run crashed in the native SQLite finalizer.
  A retry reported invalid window pointers in the legacy SQLite shadow
  for all nine join tests. Set the workspace tests to native SQLite
  throughout. The suite passed twice after this change.
- JDK 17. Ran `gradlew.bat :checkModuleMap :core:test :store-jvm:test :workspace:testDebugUnitTest :core:animalsnifferMain --no-daemon`
  and repeated with `--rerun` on all three test tasks. JUnit XML showed
  1,413 passed, zero failures and 15 skips in ChosenId, native file and
  POSIX script tests. All 33 join tests passed, including nine cases
  on each of SQLite JDBC and Robolectric API 35.
- Used generated keys and isolated stores. Platform key protection, roster
  history, pinned TLS, QR and a real phone to Windows exchange remain open.
  No package, installation or change to the existing sync link.

## 17 December 2026 · Atomic join storage

- [SyncJoinStore](core/src/main/kotlin/dev/androidagent/core/SyncJoinStore.kt)
  saves the journal, local roster version and reservation in SQLite. A
  matching entry is required to advance. Closure and pending notices
  survive reopen. Neither app sends new protocol messages yet.
- JDK 17. Focused join tests on both stores passed. After adding rollback
  on activation and removal during admission, ran
  `gradlew.bat :core:test :store-jvm:test :workspace:testDebugUnitTest :core:animalsnifferMain --no-daemon`.
  JUnit XML showed 1,404 passed, zero failures and 15 skips in ChosenId,
  native file and POSIX script tests. All seven shared cases passed on
  SQLite JDBC and again on Robolectric API 35 with native SQLite.
- Tests reopened two databases per backend at all six delivery boundaries
  and injected SQL failures during reservation and activation. They did
  not kill an OS process or pair a real phone with Windows. Signed proofs,
  device keys, network and UI wiring remain outside this step. Eight
  paused Kotlin edits were present during testing and excluded from the commit.

## 17 December 2026 · Shared join reducer

- [SyncJoin](core/src/main/kotlin/dev/androidagent/core/SyncJoin.kt) models
  phone and PC enrollment, cancellation, ticket expiry, status recovery
  and stale worker callbacks. It is isolated from the installed pairing flow.
- JDK 17. The focused `:core:test --tests dev.androidagent.core.SyncJoinTest`
  passed. After adding duplicate status and missing prepare cases,
  `gradlew.bat :core:test :core:animalsnifferMain --no-daemon` passed.
  JUnit XML showed 1,233 tests including ten join tests, no skips or failures.
  The loss test covers six message positions and four restart combinations.
- Tests use in-memory journals and JSON round trips. Eight paused Kotlin
  edits remained in the checkout during testing, outside this commit.
  Real transactions, signature checks, transport, QR and device behavior
  remain untested. No application wiring or install.

## 17 December 2026 · Full sync state machines

- [Part 4](docs/design/FULL_SYNC.md#part-4-state-machines) defines five
  lifecycles across seven transition tables, including separate decisions
  on each side of a join and each side of a live request.
- An in-memory Python check read the Markdown tables. It found 135 distinct
  state and event pairs, all states reachable and a path to an end state
  from each. Seven example paths, 798 event orders and ten negative cases
  passed. Local links and table structure passed too.
- The check assumes valid guards and ignores unlisted events. It checks
  graph transitions only. No Kotlin, timers, effects, databases, network
  or physical devices were exercised. The library experiment stays paused.

## 17 December 2026 · Full sync protocol proposal

- Part 3 of the [design](docs/design/FULL_SYNC.md) covers first import,
  authenticated relay, receipt loss, gap repair, files and legacy isolation.
- Temporary Python models exercised 12,960 delivery and interruption cases
  with six changes, 120 staged imports and 120 two-PC relay cases. Additional
  checks rejected stale frame context and an acknowledgement past the offer.
  The models used synthetic data, in-memory copies and simplified digests.
- No application changes. The wire codec, signatures, TLS, real database
  transactions, Android scheduling and physical devices remain untested.

## 17 December 2026 · Shared data and conflict rules

- Part 2 of the [full sync proposal](docs/design/FULL_SYNC.md) defines
  portable fields, local data, merge rules and examples for both stores.
- A temporary Python model checked 24 scenarios in 5,698 delivery orders
  with duplicates and reverse replay. Two more checks covered a missing
  dependency and conflicting contents for one change ID. The model used
  synthetic data and a subset of the rules, including stale draft clears,
  pins, concurrent edits, deletion visibility and manual unread.
- Design only. No Kotlin, network, storage, migration or device tests.

## 17 December 2026 · Full sync identity proposal

- [Design only](docs/design/FULL_SYNC.md). Covers private libraries, a
  resumable join, multiple PCs, chat ownership, deletion and recovery.
- A temporary Python model explored 20 reachable states and 200 transitions
  for one join. It checked 128 input combinations each for sync admission
  and run routing. It assumes durable steps and treats a crash as losing
  the current exchange. It does not test real storage, transport or Kotlin.
- No build or device change. The two-way library experiment stays paused.

## 17 December 2026 · Full sync inventory

- [Source map](docs/design/FULL_SYNC_MAP.md) at `1cda49c7`. Traced pairing,
  history, project and pin views, live control and data kept on each device.
- Python and in-memory SQLite 3.45.3 reproduced 15 observations with each
  store as sender. Equal timestamps can give different message order.
  Imported messages can travel through a third store. Deletion stays local.
- SQL checks used synthetic data. No Kotlin build, device run, account use
  or protocol change. The local two-way library experiment remains paused.

## 17 December 2026 · Phone library on Windows

- Added an optional view of phone project groups and pins in the desktop
  list. Enable **Projects and pinned chats** in Computers on Android.
  Local folders and pins take priority. Desktop changes stay local.
- Windows JDK 17 passed `:checkModuleMap`, `:app:lintDevDebug` and 75 tests
  across DesktopChatSyncTest, ChatListProjectorTest, DesktopShapeTest,
  desktop.list.*, UiPrefsTest, ChatSyncIntegrationTest and
  LiveNodeLinkIntegrationTest. The TLS test covers an empty message page,
  restart, clearing and legacy field omission. Compose checked the chip and pin.
- Not installed. Check a paired phone and PC with existing history, pin
  and unpin without sending text, disable sharing and check local pins.

## 17 December 2026 · Temporary phone account on Windows

- A signed-out desktop can request one live Codex session. The phone
  asks before sharing and stops on background, disconnect or manual stop.
- Windows JDK 17 passed `:checkModuleMap :engine-codex:test :node:test
  :app:lintDevDebug` and scoped Gradle tests for PhoneCodexAccessTest,
  PhoneNodeLinkTest, EnginesPageTest, DesktopDeviceLinkTest, ProductStartTest
  and NodeLinkTransportTest. The loopback test uses fake tokens and checks
  denial, cancellation, account changes, redaction and status-only replies.
- Still needs a paired Android and Windows run with a real account, including
  a chat, loss of connectivity, expiry and a restart. No install or release.

## 17 December 2026 · Desktop Codex sign-in

- Added copy and browser actions in Settings and a URL-only phone QR
  in Settings and first run. No change to the phone, vault or live protocol.
- Windows JDK 17 passed `:checkModuleMap` and `:desktop:test` filtered to
  EnginesPageTest, EngineStepTest and GalleryTest (40 passed after fixing
  the gallery group ID). Rendered `settings/codex-login` and decoded the
  official device page from all four PNGs with OpenCV.
- `:desktop-app:createDistributable` with Temurin 21 and the packaged
  self-check passed (8 checks). QA root `desktop-app/build/qa/codex-signin`.
  No real login or install. The build still has the 1301 version number.

## 16 December 2026 · Connected devices: files, preview, setup and app wiring

- On `feat/connected-nodes` over dev `c6e60b4a`, after commits 1–6 of
  [CONNECTED_NODES](docs/design/CONNECTED_NODES.md). Before this entry,
  commits 3–6 existed only as classes exercised by tests. No production
  code created a peer record, a control credential or a live listener.
- Commit 7: scoped file transfer with SHA-256 and overwrite consent, and
  loopback-only preview tunnels bound to an approved run. Review found that
  chunks and tunnel frames were accepted from any linked peer and that the
  link handled frames concurrently, which could commit a file out of
  order. Frames now answer only their opening peer, each peer has limits
  and file and preview frames use an ordered lane.
- Added live-control setup (`mike-node-enroll/1`) over the chat-sync
  pairing, with consent on both devices. Wired it into both apps. Windows
  serves the link on the chat-sync listener, asks in a dialog and shows the
  phone in Settings → Devices with Change access, live switch, Stop remote
  work and Unpair. Android adds Set up live control, Change access,
  Reconnect and Unpair under the paired computer, and dials out only while
  Mike is in front.
- Windows JDK 17: `:core:test :remote:test :remote:animalsnifferMain
  :core:animalsnifferMain :node:test :node-conformance:test
  :runtime-desktop:test :desktop:test :desktop-app:test
  :app:testDevDebugUnitTest` across runs. XML counts: 1,223 core,
  208 remote (6 skipped), 756 desktop, 351+ desktop-app and 145 app tests.
  New tests cover setup (accept, decline, wrong key, second phone), the
  Windows wiring end to end, cross-peer frames, limits and zero peer calls
  without setup. `FirstDemoPcChatTest` counted engine starts before the
  start happened; it now waits for it.
- Review follow-up: the phone no longer limits itself to one computer
  and checks its own limits before a computer asks its person. Both
  dialogs offer only access the link serves today (Windows: live chats,
  runs, approvals, status; Android: status). 354 desktop-app tests and
  lint passed; `:desktop-app:createDistributable` with Temurin 21 and
  the packaged `Mike.exe --self-check` passed 8 checks, exit 0.
  `ProductStartTest` covers the product start path with the new link.
- Not done: no screen shows remote chats, and no engine uses remote tools,
  files or preview yet. Nothing ran on a real phone or an installed
  desktop, and nothing was installed. The Windows dialogs were not opened
  in an interactive session.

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

## 0.18.0 release candidate — 2026-11-30

Built from `fd7a3281` (merge `62901ab2` of `origin/dev` `21ef985b` plus Codex
`0.172.0` runtime pins `912f4b91` onto `main` `67368b19`, plus the `0.18.0` /
`1300` version and changelog commit). The Prod package is
`dev.androidagent.app`, 0.18.0 / 1300, bundling official Codex `0.172.0`.

The full local Gradle release gate plus Prod Release build and lint passed
(`.\gradlew.bat test assembleDevRelease assembleDevDebugAndroidTest
:voice:lintDebug :overlay:lintDebug :app:lintDevDebug :app:assembleProdRelease
:app:lintProdRelease --no-daemon --no-configuration-cache --console=plain`:
`BUILD SUCCESSFUL`, 1,614 actionable tasks; an earlier pass had one transient
network timeout in `:workspace:prepareFileDelta` and one timeout under parallel
load in `RoutingAgentEngineTest.antigravityChatRoutesToolCallsApprovalsAndRefusesVoice`,
both cleared cleanly on rerun). Local XML reports across 399 files contain
3,570 test executions, zero failures or errors, and 40 skips. Dev Debug, Prod
Release, Voice, and Overlay lint passed with zero errors. Python tests passed:
66 tests (1 skipped) across runtime, updater, Mike Connect packager, Claude
session/transcript, and host transfer suites, plus 8 CI maintenance tests.
`git diff --check` passed.

The aligned non-debuggable Prod APK (`artifacts/hey-mike-0.18.0.apk`,
327,720,245 bytes) passed 16 KiB zip alignment (`zipalign -c -P 16 4`) and APK
Signature Scheme v3 verification using the same Android test certificate as
0.16.0 and 0.17.0 (signer SHA-256
`f65c3469483d5b059543c7a67d369578bf3627a02795d77fc76a244444dda1ee`; not
production-key signing). APK SHA-256:
`511c666700e0b1d92e5214ef544857f7bb9eaed25d39e4e2d855ead754c54882`. `aapt2`
confirms `dev.androidagent.app`, versionCode 1300, versionName 0.18.0, label
"Hey Mike", `arm64-v8a` and `x86_64`, not debuggable. Every native entry under
`lib/` is named `lib*.so` (including `libcodex_app_server.so`,
`libcodex_codemode.so`, `libcodex_rg.so`, `libcodex_bwrap.so`, and ARM64
`libld_musl.so`); `libmike_delta.so` is excluded from Prod, and
`assets/runtime/runtime-manifest.json` reports version `0.172.0`.

Remaining gaps: physical phone installation and live on-device tool/runtime
verification of this exact `0.18.0` Prod APK were skipped at the user's explicit
request. Production-key signing, in-app updater delivery, live Codex 0.172.0
startup on ARM64, Antigravity computer sessions, `show_ui` panels/widgets,
deep device control, user memory, banked resets, voice, browser uploads, and
Mike Connect cross-app flows remain unverified on this release artifact.

Earlier release records: `git show 600c264c:PROGRESS.md`.
