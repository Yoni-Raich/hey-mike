# Mike 1.0.0: report

## Where it stands after rc.1

Everything below this section describes rc.1. After it, builds 1355, 1356 and 1358 ran on
Yoni's own phone with real engines (Claude on Pc, Codex on the phone and on the
Server), with accessibility on.

| State | P0 cases | Which are not done |
| --- | --- | --- |
| PASS | 24 | |
| PART | 29 | A layer passed, the rest did not run |
| FAIL | 0 | PAR-02, PAR-03 and REMOTE-05 failed on 1356. On 1358 PAR-03 passes, the other two pass in part |
| BLOCKED | 10 | They need Yoni: another account, approvals at the phone, a reboot, sound, SSH keys, the MSI |
| not verified | 4 | UI-06, UI-08, UI-09, MODEL-02 |

The live runs found faults that the scripted engine could not show, one of them
serious: Stop left a command running on the computer. On 1358 it ends in the second
of the Stop. No P0 case fails now, but 1.0.0 needs the PART and BLOCKED cases first.

The branch also brings a voice experiment for dev builds (`gpt-live-1.2` and a live
camera), which was not part of rc.1. Decide whether it belongs in 1.0.0.

# The report of 1.0.0-rc.1

Written on 26 December 2026 for Yoni. The list of changes is in
[CHANGELOG.md](CHANGELOG.md).

## In short

- **What it is:** a release candidate, not 1.0.0. The full gate passes and no
  crash of the app is known. 29 of the 67 P0 cases are blocked: most need
  something only you can do, such as a sign-in or accessibility on the phone.
- **What is proven:** chats, Stop, the queue, errors, recovery, subagents, sync
  over a cable and the desktop, all with a scripted engine and test data.
- **What is not:** any run with a real Codex or Claude account, control of the
  phone's screen, sync over Wi-Fi or SSH, voice, and installing the MSI.
- **Nothing was published.** All commits are local, on `release/1.0.0`.
- **Your own Mike was not touched**, on the phone and on the computer.

## Do this first

1. In **Mike Dev** on your phone (`dev.androidagent.app.dev`), close the web page
   it has open, or restart it. The app and its page used about one and a half cores
   in the night and still 1.3 at nine in the morning. The phone was at 44 to 45 °C
   while this run measured on it, and 37 to 41 °C later. 1.0 fixes this (see "Heat").
2. In **Mike 1.0 Test** on the phone: turn on accessibility and sign in to an
   engine. Then say so in a session. That opens most of the blocked cases.
3. Decide on the points under "For you to decide".

## Before and after

Phone, release builds on the same phone, order before, final, final, before:

| | Before | Final |
| --- | --- | --- |
| Coming back to Mike | 159 and 148 ms | 62 and 69 ms |
| Memory after 50 chat switches | 331 and 257 MB | 160 and 165 MB |
| Longest frame when a long chat opens | 55 and 60 ms | 53 and 52 ms |
| Cold start | 573 and 621 ms | 530 and 616 ms, no clear change |
| Scrolling, longest frame | 13 and 14 ms | 13 and 13 ms, no change |
| Chat list opens, longest frame | 25 and 25 ms | 29 and 28 ms, a little slower |
| Processor while a task runs, debug build | 115 and 115% of a core | 39 and 47% of a core |

Desktop: the window opens after 1.26 s, before 1.29 s, no real change. With the
data on a slow second drive Mike was ready after about 1.6 s, before over 14 s. The
first start there is still slow. This one was measured after stage 5 and not
repeated on the final build.

Two hours of use with the scripted engine on the phone: 37 groups of turns, all
right, one process, no crash, no growth of memory. It ran in two parts of 53 and 70
minutes, 4 minutes apart, because the test script stopped (SOAK-01 in
[E2E_RESULTS.md](E2E_RESULTS.md)). The conditions and all other
numbers are in [PERFORMANCE.md](PERFORMANCE.md).

## P0 cases

| State | Cases | Which | Meaning |
| --- | --- | --- | --- |
| PASS | 11 | ENV-01, UPDATE-01, WF-03, AUTO-02, SYNC-04, SYNC-05, SYNC-08, NODE-02, DESK-01, DESK-02, DESK-03 | Every layer of the case ran here |
| PART | 26 | BOOT-01, CHAT-01, CHAT-02, CHAT-03, CHAT-04, ENGINE-01, ENGINE-02, PAR-01, PAR-04, API-08, WF-01, WF-05, AUTO-03, REMOTE-03, REMOTE-04, REMOTE-06, AGENT-01, ASK-01, ASK-02, FILE-02, SYNC-01, SYNC-03, NODE-01, NODE-03, SAFE-01, SOAK-01 | A layer of the case passed, the rest did not run. Those layers need a sign-in, accessibility, a computer set up for SSH, Wi-Fi or a second phone |
| BLOCKED | 29 | ACC-01, UI-01, UI-02, UI-03, UI-04, UI-06, UI-08, UI-09, PAR-02, PAR-03, INT-01, INT-02, INT-03, API-02/03, API-04, API-09, WF-02, AUTO-01s, AUTO-04, AUTO-09, REMOTE-01, REMOTE-05, FILE-01, SYNC-02, DESK-04, VOICE-01, VOICE-02, MODEL-01, MODEL-02 | Cannot run here. Most need a person: a sign-in, accessibility, a second account |
| not verified | 1 | ENV-02 | It needs your own installed Mike, which this run may not touch |
| FAIL | 0 | none | Does not work |

67 rows in all. Each row, with its evidence and reason, is in [E2E_RESULTS.md](E2E_RESULTS.md).

## The bar for 1.0.0

| The plan asks | State |
| --- | --- |
| All P0 cases that can run on this phone pass, no known crash | Every case ran as far as it can here. Many are PART, because a real engine is missing |
| The main screens follow the new design | Yes. Not looked at: the voice page, Accounts and the engine part of About |
| Subagents continue after a disconnect | Yes in tests with stand-ins, for a Windows computer. No real computer was used |
| APK, desktop build, pictures, changelog | Yes |

## Packages

All are in `D:\mike-1.0-run\output\`, each with a `.sha256` file.

| File | SHA-256 starts with |
| --- | --- |
| `hey-mike-desktop-1.0.0-rc.1.msi` | `f9551bee16b1` |
| `hey-mike-dev-1.0.0-rc.1-debugkey.apk` | `1ac3cb1f4bed` |
| `hey-mike-prod-1.0.0-rc.1-debugkey.apk` | `7275a6689ce2` |
| `mike-1.0-test-1.0.0-rc.1-debug.apk` | `500f73cf4a9b` |
| `mike-1.0-test-1.0.0-rc.1-release-debugkey.apk` | `365651db6be1` |

- **Every APK is signed with the debug key, so it is for tests only.** A real
  release needs your release key.
- All packages are built from `78f50103`. The commits after it hold documents and one
  command of the debug test script (`qa:call`), so the test case scripts for tools
  need a debug build from the branch.
- The MSI is not signed. Windows SmartScreen will warn. It was built, but not
  installed: that would replace your Mike.
- To try the desktop without installing: start
  `Mike-desktop\Mike\Mike.exe --root <an empty folder>`. Without `--root` it
  opens your real Mike data.
- `hey-mike-dev` and `hey-mike-prod` carry the package names of your own Mike.
  Install one only when you want to replace it, and see "Going back". It works only
  if your Mike has the same debug key and an equal or lower version code. If Android
  refuses, do not uninstall your Mike to get past it: that deletes its data.

### Going back

Android does not install an older version over a newer one. There is one more
reason not to try: 1.0 saves the time of the last sync with a paired computer,
and 0.19 closes at once when it finds it. This was seen on the test app. If you
must go back, press "Unpair" in 1.0 first.

## Removed

Three things, each with its own commit. The reasons, the commits and how to bring
one back are in [CHANGELOG.md](CHANGELOG.md#removed). It takes some work by hand.
No stored data was deleted.

## Pictures

In `D:\mike-1.0\artifacts\release-1.0\`, not in the repository.

| What | Before | After |
| --- | --- | --- |
| Phone: chat, list, settings, first start | `before/phone/` | `after/phone/` |
| Phone: subagents | none, it is new | `after/phone/sub2/`, `sub3/` |
| Desktop, rendered screens | `before/desktop/` | `after/desktop/` |
| Phone beside desktop | | `after/pairs/` |

## Heat

A web page that Mike opened stayed in a hidden window and kept drawing for ever.
In 1.0 it stops after a minute without a step and wakes at the next one.
Measured with a public animated page: 137% and 77% of a core before (app and
page), 0.4% and 0% after. Sound or video in a hidden page may pause too. That was
not tried.

## For you to decide

1. **Which gaps are acceptable for 1.0.0.** The blocked cases are listed in
   [E2E_RESULTS.md](E2E_RESULTS.md).
2. **The decisions this run took for you**, in
   [STATUS.md](STATUS.md#decisions-for-yoni), each with where to start to undo it.
   Most need conflicts settled by hand. The ones you will notice: Stop holds only its own chat; settings went from 17 rows to
   9; at most 6 subagents per chat and 12 in all; a computer keeps a turn going
   for up to two hours without the phone; Windows stays awake while a chat works.
3. **Full sync.** Its core parts are written and tested, but no app uses them.
   [BACKLOG.md](BACKLOG.md) lists what is missing.
4. **The release.** For `main`: set plain `1.0.0` and a higher versionCode, use
   your release key, then follow [RELEASES.md](../RELEASES.md).

## Not verified

- Any run with a real engine or a real account.
- Accessibility and everything that acts on the phone's screen.
- Sync over Wi-Fi, VPN or SSH, and reading the pairing code with the camera.
- A real computer that works on for a lost phone.
- The step "run one device tool on the signed release APK" of the release rules.
- Installing or upgrading with the MSI. Upgrading your own Mike with its data.
- Voice, and every sound.
- The Compose interface tests on a phone. They only compile.
- Screen readers. The names and order are tested, not heard.
- `python tools/workflow.py audit` does not finish: it stops at
  `.codex\worktrees\chat-fps-20261219`, which is not part of this run and was left
  alone.

## On the phone after the run

- **Mike 1.0 Test** (`dev.androidagent.app.v1`) is there with test chats only, as the
  release build of 1.0.0-rc.1. You can remove it like any app. Its notifications are off.
- "Display over other apps" was turned on for the test app for two checks and is
  back at its default. The run's log and scripts hold no other change to a setting
  of the phone.
- "Stay awake" while charging is on. The log holds no command that set it, so it
  was left alone. When it was first turned on is not known.
