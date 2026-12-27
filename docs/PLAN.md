# Development plan

This plan starts from `dev` at `2a9b2992` on 15 December 2026. Check the
target branch and [release channel](RELEASES.md) before promising a feature
to a user. Use the [module map](MODULES.md) when choosing where to work.

## What works together in source

Android and Windows share engine adapters, storage contracts and chat sync.
The phone can run chats in parallel. Only one run can hold the screen lease.
Windows can run through a local node. An SSH computer, a paired desktop and
a phone chat have separate identities. Pairing for history sync does not give
a desktop permission to control the phone.

See [the record](../PROGRESS.md) for checks and remaining gaps. Verify live
pairing and a signed phone upgrade on the exact release candidate.

## Current priority · 17 December 2026

Use the [source map](design/FULL_SYNC_MAP.md) for current behavior and the
[full sync proposal](design/FULL_SYNC.md) for ownership, shared records,
conflicts and the proposed wire protocol. [Part 4](design/FULL_SYNC.md#part-4-state-machines)
defines the state machines. Both stores now check signed proposals and
fresh peer proofs in the atomic join journal. Next, protect device keys
on each platform and check the signed roster history. Bind local consent
and the QR to a pinned TLS exchange before enabling the new link.
Keep the two-way library experiment paused and the current link unchanged.

## Connected devices · 15 December 2026

Follow the [connected devices and engines plan](design/CONNECTED_NODES.md).
Start with the standalone checks and Antigravity diagnosis. Then prove one
phone and one PC can work in both directions. Keep the coordinator cleanup
paused. Android frame performance is a separate task.

## Earlier order of work

| Order | Work | Ready for review when |
| --- | --- | --- |
| 1 | Establish module ownership before changing sync or splitting large classes. | All modules have a role. CI checks the map and rejects dependency cycles. |
| 2 | Fix and test history sync across Android and Windows. | A corrected message reaches the other store exactly once. An older replay cannot undo it. Test direct and SSH resume, legacy IDs and removal of pairing. |
| 3 | Adopt the desktop orb and compact composer with an English-only Windows interface. | Verify English controls, mixed-direction chat text, keyboard use and focus. |
| 4 | Reduce the size of the Android run and screen code in small changes. | Each extraction has a test for the old behavior and a clear caller. No engine JSON reaches the UI. |
| 5 | Prepare a release only after the owner chooses the channel. | The [release checks](RELEASES.md) pass on the exact packages. Record gaps before tagging. |

## Android chat performance

Measure this work separately from sync. Use the [same two chat cases](TESTING.md#android-chat-frame-checks)
before and after changes. Check scrolling on a 120 Hz screen and aim for
60 FPS during active reply animation on a 60 Hz screen. Record missed
deadlines separately. Test switching chats and live streaming on the
actual app before reporting user-visible improvements.

## Run and screen refactors

- PR #187 split Android chat settings, saved accounts, updates and computer
  workflows out of `AgentViewModel`. Keep permission prompts in Android.
- `TurnEvents` matches engine events to a thread and turn. Keep lifecycle
  locking, steering, Stop and the screen lease in their current owners.
- When this work resumes, review startup buffering. Cover events before the start reply,
  a lost reply and Stop during startup before changing the buffer.
- `TurnStartBuffer` holds early events until the engine confirms the turn.
  Keep tests for a lost reply, Stop during startup and reuse of the same
  coordinator when changing how runs start.
- After splitting responses, approvals and tool jobs, check the whole flow
  on a device. Stop while waiting for approval, then start another turn.
  Check that partial text remains and no old approval can run a tool.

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
