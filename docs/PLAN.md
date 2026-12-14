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

## Rebuild and migration decisions

The original proposal used source baseline `21ef985b`. Recheck each item
against both applications before scheduling a port. A separate Gradle root
and a new desktop host were proposed. The existing Windows app already has
a local node, store and runtime.

- Keep work in this repository on a side branch. Test a replacement beside
  the existing app under a temporary ID first. Keep the current app usable.
- For cutover, use the original IDs and signer with a higher version code.
  Preserve component names and migrate every store. Test an upgrade with
  the exact signed candidate. Check sessions, messages, files, rules, settings,
  memory and pairing recovery. Device transfer excludes sign-ins and
  device-bound secrets. Verify exclusions before enabling any transfer.
- Require real-phone parity, a successful in-place upgrade and owner sign-off
  before switching. Record the target devices, engines and providers.
- Keep SSH as a fallback. Decisions on a relay, Linux host, installer signing,
  backup policy, minimum Android version, memory scheduling and changes to
  permissions or feature scope remain open.

### Parity checklist

| Original scope | What to verify |
| --- | --- |
| P01–P06 | Setup, updates, library, composer, engine switching, account limits and recovery |
| P07–P13 | Steering, queue, Stop, delegation, screen access, ADB, phone tools, approvals and voice |
| P14–P16 and P23 | Computer reconnect, host pairing, browser navigation, workspace and file transfer |
| P17–P20 | Workflow resume, standing rules, panels, connected apps and account reads |
| P21–P22 | Restart, durable data, diagnostics, memory across engines and deletion |

### Windows review

Test permission changes during a running turn. Confirm what the current turn
can still do and make Stop easy to reach. Review edits to provider settings
across engines, consent text and the installer trust model. Check narrow panes,
rename fields, hover controls, keyboard focus, queued edits, mixed text and
tray behavior. Reproduce old findings on the candidate before filing a defect.

### Design references

- [Desktop mockups](design/mike-desktop/mockups/index.html) and [onboarding](design/NEW_USER_EXPERIENCE.md)
- [Chat workspace](rebuild/prototypes/chat-workspace.html), [active chat](rebuild/prototypes/active-chat.html) and [settings](rebuild/prototypes/settings-hub.html)
- For the original requirements run `git show dd59ebb2:docs/rebuild/README.md`.
  For the Windows checklist run `git show dd59ebb2:docs/MIKE_DESKTOP_HANDOFF.md`.
  List old plans with `git ls-tree -r --name-only dd59ebb2 docs/superpowers`.
