# Status of the 1.0.0 run

Update this file at every step. A session that remembers nothing must be able
to continue from here. Rules and stages: [PLAN.md](PLAN.md). Work list:
[BACKLOG.md](BACKLOG.md).

## Now

- **State:** started by Yoni on 25 December 2026 (explicit go-ahead). The resume prompt is the start.
- **Stage:** 0, baseline.
- **Done:** 0.1. PR #193 and PR #192 merged. `:ui-logic:test`, `ChatMarkdownTest`, `:adb:testDebugUnitTest` and the Python tools tests pass.
- **Done:** 0.2. Baseline of 25 December, 16:15 to 16:28, log `1225-161514-mike-1.0.log`.
- **Paused:** 25 December, about 16:35, because the usage limit was reached.
- **Done:** 0.3 and 0.4 are built and unit tested (`1225-162806-phone-qa.log`, exit 0). `NoticesTest` and `DesktopNodeTest` pass (one run, not repeated under load).
- **Not verified:** a release build has no scripted engine, a wrong `testIdSuffix` is refused, a normal build keeps its ID, and anything on the phone. Nothing is installed yet.
- **Next step:** check those three points, then measure the uncommitted change in the worktree's `desktop/build.gradle.kts` (up to four processes for `:desktop:test`, never run) and commit or drop it. Then install the test package, run `perf_phone.py` (0.5), fill E2E_RESULTS.md (0.6) and take the "before" pictures (0.7).
- **Stage 1 left:** 1.3 feature table, 1.5 component table, the rest of 1.4, then one ordered backlog.
- **Phone installs:** only with `python D:/mike-1.0-run/bin/install.py <apk>`. The guard hook refuses anything else.
- **Agents and worktrees opened by the run:** `D:\mike-1.0-wt\phone-qa`, branch `work/1.0-phone-qa` (test package and scripted engine).
- **Phone:** Yoni's own Nothing A059 is connected, authorised and approved for this plan. Its serial is in `D:\mike-1.0-run\PHONE.txt`. The children's Redmi stays off limits. Work profile (user 11) and Private space (user 10) are not touched.

## Stage results

| Stage | State | Result and evidence |
| --- | --- | --- |
| 0 Baseline | doing | 0.1 and 0.2 done. Full baseline 772 s, 5,398 test results, 2 failures, both explained below. |
| 1 Research | not started | |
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

## Findings while working

- Baseline failure 1, `NoticesTest`: three shipped libraries (Authlete CBOR, Gson, Bouncy Castle) were not named in the notices. Added.
- Baseline failure 2, `DesktopNodeTest`, line 238: the test sent a message before the chat could take one. The window offers Send only when `composer.canSubmit` is true, so the test now waits for that too. That this was the cause is a reading of the code: the refusal text was not captured.
- `:desktop:test` took over 8 of the 13 minutes in one process.

- `:adb` tests failed on Java 17 because Kadb is Java 21 bytecode, and CI never runs them. Fixed by running them on Java 21.
- `tools/e2e_validation/runner.py` and `measure_ui.py` read the screen with a tool the plan bans and default to Yoni's Dev package. Do not run them on the phone as they are.

## Not verified

Nothing on a phone has been checked on this branch yet.
