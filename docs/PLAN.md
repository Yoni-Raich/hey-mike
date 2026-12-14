# Development plan

This plan covers the Android and Windows integration reviewed on 14 December
2026 at `f4141e75`. It describes a local candidate. Check the target branch
and [release channel](RELEASES.md) before promising a feature to a user.

## What works together in source

Android and Windows share engine adapters, storage contracts and chat sync.
The phone can run chats in parallel. Only one run can hold the screen lease.
Windows can run through a local node. An SSH computer, a paired desktop and
a phone chat have separate identities. Pairing for history sync does not give
a desktop permission to control the phone.

The candidate built a debug APK and passed scoped sync and runtime tests.
See [the record](../PROGRESS.md) for commands. Live pairing, the Windows
package and a signed phone upgrade still need evidence on this revision.

## Order of work

| Order | Work | Ready for review when |
| --- | --- | --- |
| 1 | Check the combined source against the intended dev base. Keep the Android preview and Desktop changes traceable. | Both parents are known, the diff has no duplicate sync controls and scoped tests pass. |
| 2 | Test history sync across Android and Windows. | Direct and SSH transfers resume after disconnect, retry and restart. Old briefing IDs advance the cursor. A removed pairing cannot continue. |
| 3 | Review the separate Windows UI changes. | Compare the orb and composer with the existing UI. Verify English, Hebrew, mixed text, keyboard use and focus. Decide on language support separately. |
| 4 | Reduce the size of the Android run and screen code in small changes. | Each extraction has a test for the old behavior and a clear caller. No engine JSON reaches the UI. |
| 5 | Prepare a release only after the owner chooses the channel. | The [release checks](RELEASES.md) pass on the exact packages. Record gaps before tagging. |

## First two refactors to consider

- In `AgentViewModel`, take one workflow such as update checks. Keep permission
  prompts in Android. Test an available update, a failed check and a dismissed banner.
- In `AgentCoordinator`, start with event-to-turn matching. Test late events,
  steering, cancellation and two simultaneous chats before moving ownership.
  Leave the screen lease and Stop order unchanged.

## How to keep this plan useful

Update this file when priorities or acceptance criteria change. Put completed
checks in [progress](../PROGRESS.md) and durable rules in [architecture](ARCHITECTURE.md).
Use [the module map](MODULES.md) to select an owner. Keep one logical change per commit.

The [rebuild proposal](rebuild/README.md) covers a possible replacement and
migration. Its baseline and feature IDs belong to that proposal. The
[Desktop handoff](MIKE_DESKTOP_HANDOFF.md) records the stage 2 review.
Recheck open findings before treating them as current defects.
