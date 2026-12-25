# Status of the 1.0.0 run

Update this file at every step. A session that remembers nothing must be able
to continue from here. Rules and stages: [PLAN.md](PLAN.md). Work list:
[BACKLOG.md](BACKLOG.md).

## Now

- **State:** running. Started by Yoni on 25 December 2026 (explicit go-ahead). The resume prompt is the start.
- **Stage:** 0 is done. Stage 1, research, is next: 1.3 feature table, 1.5 component table, the rest of 1.4, then one ordered backlog.
- **Already fixed from stage 2:** P0 (question loop) and P1 (cut-off reply). Next in stage 2: P6, Stop holds the queue of every chat.
- **Test app on the phone:** build `D:/mike-1.0-run/apk/mike-1.0-test-2.apk`, versionCode 1310.
- **Helpers outside the repository:** `D:/mike-1.0-run/bin/` `states.py` (scripted states), `cases.py` (chat, steer and Stop cases, read from the test database), `tour.py` (taps and pictures), `shot.sh` (one picture, refused when another app or a notification banner is in front).
- **Phone installs:** only with `python D:/mike-1.0-run/bin/install.py <apk>`. The guard hook refuses anything else.
- **Agents and worktrees opened by the run:** none open.
- **Phone:** Yoni's own Nothing A059 is connected, authorised and approved for this plan. Its serial is in `D:\mike-1.0-run\PHONE.txt`. The children's Redmi stays off limits. Work profile (user 11) and Private space (user 10) are not touched.

## Stage results

| Stage | State | Result and evidence |
| --- | --- | --- |
| 0 Baseline | done | Full baseline 772 s, 5,398 test results, 2 failures, both fixed. Numbers in [PERFORMANCE.md](PERFORMANCE.md), all 67 P0 cases have a status in [E2E_RESULTS.md](E2E_RESULTS.md) (3 PASS, 22 PART, 2 FAIL, 35 BLOCKED, 5 not verified), pictures in [BEFORE_PICTURES.md](BEFORE_PICTURES.md). |
| 1 Research | doing | 1.1, 1.2 and 1.6 are in the backlog. 1.4 has 9 of 30. |
| 2 Stability, errors, performance | not started | |
| 3 Design | not started | |
| 4 Subagents | not started | |
| 5 Desktop parity | not started | |
| 6 Full sync | not started | |
| 7 Freeze and report | not started | |

## Checks before the run, 25 December 2026

| Check | Result |
| --- | --- |
| `:core:test` | PASS, 60 s |
| `:app:assembleDevDebug` | First try FAILED after 188 s: the musl licence download timed out. Second try PASS, 348 s, with the run's own Gradle home. Task 0.1 removes the download. |
| Phone | Nothing A059 on ADB, authorised. Nothing was installed or changed. |

## Decisions for Yoni

| Date | Decision taken | Why | How to undo |
| --- | --- | --- | --- |
| 25 Dec | Test package is `dev.androidagent.app.v1` with its own empty data | It must stay apart from the installed Mike | Change the suffix in task 0.3 |
| 25 Dec | Cases that need accessibility, an engine sign-in or a paired computer are BLOCKED | Only a person can do these by hand in "Mike 1.0 Test". With them, 28 more cases could run | Turn on accessibility for the test app and sign it in, then say so in the session |
| 25 Dec | Notifications are off for the test app only | The prompt covered the app, and it must play no sound | Android settings, Mike 1.0 Test, Notifications |

## Findings while working

- Baseline failure 1, `NoticesTest`: three shipped libraries (Authlete CBOR, Gson, Bouncy Castle) were not named in the notices. Added.
- Baseline failure 2, `DesktopNodeTest`, line 238: the test sent a message before the chat could take one. The window offers Send only when `composer.canSubmit` is true, so the test now waits for that too. That this was the cause is a reading of the code: the refusal text was not captured.
- `:desktop:test` took over 8 of the 13 minutes in one process.

- `:adb` tests failed on Java 17 because Kadb is Java 21 bytecode, and CI never runs them. Fixed by running them on Java 21.
- `tools/e2e_validation/runner.py` and `measure_ui.py` read the screen with a tool the plan bans and default to Yoni's Dev package. Do not run them on the phone as they are.

## Not verified

- A complete release APK of this branch was not built. The release code compiles with the empty script stub.
- `DesktopNodeTest` passed once after its fix, not under load.
- What is not verified on the phone is listed per case in E2E_RESULTS.md.
