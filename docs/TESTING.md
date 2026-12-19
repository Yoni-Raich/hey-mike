# Testing and evidence

Tests in this repository cover different boundaries. Keep those boundaries
explicit when reporting a result.

## Choose checks

Use every applicable row. Start with the smallest check, then test the
boundaries the change crosses. See the [workflow](../CONTRIBUTING.md#development-workflow).

| Change | Before review | Additional evidence |
| --- | --- | --- |
| Docs | Check links, examples and diff | Compare instructions to the current scripts |
| Module or dependency | Run `:checkModuleMap` and affected tests | Review ownership and callers manually |
| Shared logic or storage | Unit tests plus both implementations | Retry, old data and migration on a disposable copy |
| Android UI or tool | Affected unit tests, dev build and lint | UI before/after, denied permission and Stop on real hardware where relevant |
| Windows | Affected desktop tests and fake engines under an isolated QA root | For packaging, run the packaged self-check. For UI, check a Windows session |
| Phone and desktop sync | Sync suite below | Disconnect, reconnect and compare both ends on direct and SSH routes |
| Versioned release | Full gate and exact package checks | [Release checklist](RELEASES.md#versioned-release) |

For each check record the revision, environment, command or steps, expected
and observed result. Mark failed, skipped and untested cases separately.
If a required check is blocked, name the blocker and keep that gate open.

## Useful commands

Run the relevant commands from the root. Windows examples use PowerShell.

```powershell
.\gradlew.bat -q :moduleMap :checkModuleMap --no-daemon
.\gradlew.bat :core:test --tests "*AgentRunsTest*" --no-daemon
.\gradlew.bat :device-tools:testDebugUnitTest :automations:testDebugUnitTest --no-daemon
.\gradlew.bat :app:assembleDevDebug :app:lintDevDebug --no-daemon
.\gradlew.bat :desktop-app:test --tests "*ChatSyncIntegrationTest*" :app:testDevDebugUnitTest --tests "*Desktop*Sync*" :workspace:testDebugUnitTest --tests "*LocalChatSync*" --no-daemon
python -m unittest tools.test_prepare_runtime tools.test_codex_runtime
python -m unittest tools.test_workflow
python .agents/skills/repo-maintenance/scripts/test_ci_history.py
git diff --check
```

The [CI workflow](../.github/workflows/android.yml) lists the Ubuntu and Windows
jobs. The full release gate is in [AGENTS.md](../AGENTS.md). Record the commit,
JDK, task filters and skipped cases. Keep device and package checks separate.

For a sync change, verify pairing on both routes, background resume after a
disconnect, cancellation, retries without duplicates and a page of legacy IDs.
Check text and titles only. Confirm permissions and engine sessions stay local.

## Local setup and installation

Use Git, Python 3, JDK 17, Android SDK platform 35 and platform tools.
Set ANDROID_HOME in a new worktree. See the [CI workflow](../.github/workflows/android.yml)
for the NDK version. Use the matching build folder if outputs are redirected.

Run `adb devices -l` first. Select the intended entry in state `device`.
Check the package, signer and version. Stop on a mismatch. Use an in-place
update only on the approved target. Replace both placeholders below.

```powershell
adb -s <serial> install -r <apk>
adb -s <serial> shell am start -n dev.androidagent.app.dev/dev.androidagent.app.MainActivity
```

Use ARM64 hardware for runtime checks. The x86_64 emulator has seen SIGSYS
(exit 159). Start the app before enabling accessibility by hand. A cold
service can stay unbound. Respect Xiaomi installation restrictions.
Wireless ADB is optional. Check permissions, floating Stop, sign-in and a real
tool call separately. Check microphone and audio routing for voice changes.
See [permissions and privacy](PERMISSIONS_AND_PRIVACY.md).

## Windows checks

Use an ASCII checkout path, JDK 17 and a dedicated QA root. Package with
Temurin 21 and jpackage. Never use the live profile for tests.

```powershell
.\gradlew.bat :desktop:runSample -Psample=live -Ptheme=dark --no-daemon
.\gradlew.bat :desktop-app:runFakeEngines "-Pqa.root=$PWD\desktop-app\build\qa\sample" --no-daemon
```

The first command shows a fake node. The second uses the real product with
scripted engines. Try `qa:approval`, `qa:question`, `qa:slow`, `qa:limit`,
`qa:fail` and `qa:stuck`. Check tray, restart, keyboard and cancellation.
Check English controls with a non-English system locale. Try mixed Hebrew
and English messages, keyboard focus and text selection at narrow widths.
Run the packaged self-check and record its exit code before a separate
live-engine test. See [release checks](RELEASES.md).

## Evidence levels

- **PASS** means the named command or observation completed successfully.
- **NOT TESTED** means no evidence was collected for that behavior.
- **BLOCKED** means a known environment or product limit prevents the check.

Builds prove compilation and packaging. Unit tests prove the covered logic.
Compose fixture tests prove fixture UI behavior. APK installation proves only
that Android accepted the APK. None of these alone proves real account sign-in,
streamed chat, visual quality, device control, or voice success.

## Verifying standing rules on a phone

Nothing about a standing rule is proven by a unit test except the decision it
makes. The wake-ups — an alarm landing, a notification arriving, a rule taking
the screen — have only ever been reasoned about, so this is the checklist that
turns that into evidence. Run it on a phone with the app already set up
(accessibility on, signed in) and record the result per step, with the phone
model and Android version.

Grant these first, in Settings > Standing rules:

- **Notification access** — needed for step 4 only. No app can grant it itself.
- **Exact alarms** — if the screen says "Alarms: approximate", step 2 may land
  late, and that is a result worth recording rather than a broken step.

### 1. The spine — does a rule run at all

Ask Mike: *"Make a rule called `check-one` that just notifies me 'rule ran', and
run it now."* It should call `automation_rule` with `mode:"create"` then
`mode:"run"`.

- [ ] A notification saying "rule ran" appears.
- [ ] `automation_rule(mode:"describe", rule:"check-one")` shows `firedToday: 1`.

A `run` that reports `started` but produces nothing means the host fired and the
evaluator refused: `describe` will show the count unchanged, and `mode:"test"`
with the same moment names the clause.

### 2. The clock — does an alarm land

Ask for a rule scheduled two or three minutes ahead that notifies. Then **lock
the phone and put it down.**

- [ ] The notification arrives within a minute of the stated time.
- [ ] It arrives with the screen off and the app not in front.

This is the step that Doze and OEM battery management break. A miss here is the
most important result in the whole checklist — record the phone model, and
whether the app is exempted from battery optimisation.

### 3. Surviving a restart

With the rule from step 2 still saved, reschedule it a few minutes out, then
**reboot the phone** and leave it alone.

- [ ] The notification still arrives.

An alarm does not survive a restart; only the boot receiver re-arming it does.
If this fails, scheduled rules silently stop after every reboot.

### 4. Notifications — does the filter hold

Ask for a rule on one app you can trigger easily (a message to yourself), whose
action is `notify` and whose text uses `{{notification.title}}`.

- [ ] Sending yourself a message in that app fires the rule.
- [ ] A notification from **any other app** does not fire it.
- [ ] Mike's own notification from step 1 does not fire it (no loop).

### 5. The device claim and Stop

Ask for a rule whose action is `run_workflow`, naming a workflow already proven
on this phone, and run it with `mode:"run"`.

- [ ] The floating control card appears, labelled `Automation · <workflow>`.
- [ ] The workflow runs.
- [ ] Firing it again **while a chat turn is working** waits for that turn and
      then runs, rather than reporting the phone busy.
- [ ] Tapping **Stop** while the rule is driving stops it, and the reply names
      the step it stopped at without claiming earlier steps were undone.

### 6. Asking, and not answering

Ask for a rule with an `ask` action followed by a `notify`.

- [ ] Running it puts up a notification with Yes and No.
- [ ] **No** stops the run: the second notification never appears.
- [ ] Ignoring it for five minutes has the same effect as No.

### What a failure here means

A step that fails is a real defect, not a flaky test: every one of these is the
feature's actual job. Record it in `PROGRESS.md` under "Not proven yet" with the
phone and Android version before changing any code.

## Current gaps

Run the automation unit tests above for rule changes. Use the phone checklist
for real alarms, permissions, notification delivery and rule actions.
For parallel chats, check that only one run controls the screen and that Stop
blocks new calls for that run. Use an ARM64 phone for runtime evidence.
Check voice, overlays and ADB recovery on the hardware you intend to support.

CI runs `:app:lintDevDebug` and it is expected to pass. Do not claim that
project-wide lint is green because scoped tests or `:voice:lintDebug` pass;
run `:app:lintDevDebug` itself.

## Android chat frame checks

Use an idle QA phone on Android 12 or newer, with animations on. Use the
same screen refresh setting, power mode and build type for both revisions.
Keep the phone unlocked. Use the safe install steps below. Run this test
on the measurement commit first and then on the candidate.

```powershell
$since = (adb -s <serial> shell date +%s).Trim() + ".000"
adb -s <serial> shell am instrument -w -e class dev.androidagent.app.ui.ChatFramesTest dev.androidagent.app.dev.test/androidx.test.runner.AndroidJUnitRunner
adb -s <serial> logcat -d -T $since -s MikeChatFrames:I
```

Match each summary to the phase lines that follow it. Each line reports
median/p95 in ms for frames that met or missed the deadline. A group
with no frames has no line. Delay means time waiting for the UI thread.
Animation includes frame callbacks, which can also run Compose work.
Phase times can overlap, so do not add them. Repeat three times and compare
the median of each case. The test opens a synthetic chat with 1,000 turns.
It scrolls eight viewports in three seconds or follows 60 reply updates
about 50 ms apart. A missing reply, no scroll or lost frame reports fails
the test. Compare p95 frame time and the share of frames over Android's
deadline. Aim for under 1% late frames. Investigate a rise in either metric.

Window frames per second count app rendering during the measured interval.
They include any running animation. They do not measure physical display
presentation, input latency or model speed. Check the actual app on the
target phone before claiming 60 or 120 FPS.

For an isolated comparison, give the QA app a separate application ID.
Check the test APK targets it. Keep that ID for both builds. The Redmi
12 run used a temporary Gradle override to set the dev suffix to
`.dev.fps` and `debuggable = false` on the debug build type. After each
install, run `adb -s <serial> shell cmd package compile -m speed -f <id>`
for each QA package. Run a warmup pair before the three measured pairs.
Keep debuggable samples separate.

If HyperOS rejects the background activity start (result 102), bring
the test window to the foreground while the runner waits. Check the
exported component in the debug manifest first.

```powershell
adb -s <serial> shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n <qa-id>/androidx.activity.ComponentActivity
```

On a shared test device, arrange a timed return to its original mode
before starting. Verify the lock and network policy after the run.

## Protecting a configured phone

Do not run `connectedDevDebugAndroidTest` against a phone whose app data matters.
The Android Gradle test flow installs the test APK and then uninstalls the app
and test APK. That removes app-private sign-in, sessions, and staged runtime
files, and installing the test APK can disable the Accessibility service.

For a stateful phone, install both APKs with `adb -s <serial> install -r`, enable
Accessibility by hand if needed, and run only a selected instrumentation class
with `adb -s <serial> shell am instrument ...`. Even then, instrumentation
force-stops the package, so it cannot observe a live Accessibility service in
the same process. Check accessibility separately outside instrumentation.
