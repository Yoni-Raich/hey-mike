# Connected devices and engines

Implementation handoff · 15 December 2026 · source inspected at dev `c6e60b4a`.
This is a proposed design. The tests below are acceptance criteria.

## What the user should be able to do

1. Install Mike on Android, skip computer setup and use a supported phone
   engine, history, files and phone tools. No PC check on the local send path.
   An online model may still need internet and a provider account.
2. Use Mike on Windows with no phone. Closing the window to the tray keeps
   the host available. Explain what happens on Quit, sign-out or sleep.
3. Pair once. See **Pc** on the phone and **Mobile** on the PC. Each device
   decides which actions the other can request. A device can share history
   alone. A third device needs its own direct trust relationship.
4. Start a project chat on the PC from the phone. See the same live answer
   on both screens. Disconnect the phone, continue on the PC and reconnect
   to the same run. Open the phone's chat from the PC in the other direction.
5. Ask a PC engine to check phone battery level, then try a phone action that
   needs approval. From a phone engine, start a test server in an allowed PC
   project and open its preview on the phone. Keep both engines in place.

## One owner for each run

Keep three choices independent. The screen displays the chat. The host runs
the engine and owns the project, native thread, run state and approvals. The
target checks and performs a tool call. A single device can fill all roles.

| Screen | Engine host | Tool target | Example |
| --- | --- | --- | --- |
| Phone | Phone | Phone | Read local device status |
| PC | PC | PC | Work in a Windows project |
| Phone | PC | Phone | Check an Android app from a PC project |
| PC | Phone | Phone | Follow a phone chat from Windows |
| Phone | Phone | PC | Preview a server running on the PC |

Bind each live chat to one host. Both UIs submit to that host. Serialize
competing sends there using the existing chat queue. Keep parallel chats.
Changing the viewing device never changes the project or starts a second
engine. Keep a thread per engine and host. A copied history record alone
cannot resume a native thread. If the home is unknown, show history and
offer an explicit new local continuation. Never guess by title or PC name.

## Start from the current code

Read [AGENTS](../../AGENTS.md), [progress](../../PROGRESS.md), the
[module map](../MODULES.md), [architecture](../ARCHITECTURE.md) and
[desktop interaction notes](mike-desktop/DESIGN.md). Recheck the base.

| Area | Today | Change |
| --- | --- | --- |
| Android | `:app` uses AgentCoordinator in `:core`, plus `:workspace` and `:device-tools` | Expose a small phone endpoint over those owners. Keep the local path working without a peer. |
| Windows | DesktopNode builds LocalMikeNode. The UI uses MikeNode in `:node-contract`. | Host the remote endpoint beside the local node. Share the same running instance and store. Keep process and account work in `:runtime-desktop`. |
| Connections | DesktopChatSync, ChatLink and ChatSyncServer exchange completed text and titles. RemoteHub also starts engines over SSH. | Add a separate live channel. Prefer the paired node for new supported desktop runs. Preserve existing SSH chats and tunnels. |
| Engines | AgentEngine, RoutingAgentEngine and provider adapters already exist. Windows has local Codex and Claude support. | Reuse these contracts. Add Antigravity to the desktop host. Keep provider details out of both UIs. |

Keep shared run rules in `:core`. Put portable request types at the contract
boundary and transport in `:remote`. Keep wire data small and independent of
UI classes. Check the module graph before adding dependencies. Avoid a
dependency from `:core` to `:node`, or a dependency from Android to Windows.

## Connection and access rules

- Use the existing QR and pinned TLS trust flow. Preserve the current limit
  of one phone per desktop for the first release. Keep stable device IDs
  separate from display names, SSH entries, addresses and provider accounts.
- The phone opens an outbound, two-way connection to the desktop, directly
  or through its pinned SSH tunnel. The PC can send requests back on that
  connection. No public phone listener. Use a distinct versioned protocol,
  for example `mike-node/1`. Check both peers, protocol and capability
  versions before accepting live requests. Keep old sync frames unchanged.
- Existing pairings stay sync-only. To enable control, confirm the peer on
  the target and bind separate control credentials to this pair and direction.
  A sync key alone cannot invoke tools. Use the existing protected stores.
  An SSH route grants no new access. Never fall back to direct SSH execution
  when the node denies a request or goes offline.
- Start with explicit grants for live chat viewing, starting runs in selected
  projects, answering approvals, reading device status, screen control,
  file transfer, command execution and port forwarding. Show what a run can
  do with the engine's own tools. If its native access cannot be limited to
  the granted scope, disable that mode or require explicit wider access.
- Enforce grants on the target for every request and again after approval.
  Bind each approval to the peer, run, exact action and expiry. Keep local
  OS prompts and send confirmations on the device that requires them.
  A remote client cannot grant itself more access. Never expose the full
  MikeNode intent set, raw NodeState, credentials or arbitrary local paths.
- Revoking a grant closes affected streams, invalidates pending actions and
  blocks further access. Stop affected remote work at the host when access
  is withdrawn. Unpair also drops keys and background retries. A lost link
  alone is different from revocation. Already copied data may remain.
- Start with a live phone link while Mike is open. Report actual reachability.
  Background history jobs do not imply live control. Add opt-in background
  reachability only with visible status, a local Stop and real idle tests.
  No promise of waking a closed app. Show “Open Mike on your phone” when needed.

## Requests, recovery and sync

1. Negotiate identity, allowed operations, supported engines and limits.
   Filter results per peer. Bound frame size, queue depth and request time.
   Keep Stop and approvals responsive during text streaming or file transfer.
2. Begin with a narrow set of messages for status, watching a chat, submit,
   outcome, Stop, approval, tool request and result. Include a stable request
   ID, host and chat ID, plus run ID when known. Resolve the caller from the
   authenticated link. Reject wrong targets and reused IDs with changed data.
3. Save the request ID before sending. The host records acceptance before
   dispatch and returns a run or queue ID. Map to MikeNode.perform and
   Query.Outcome where available. Its current result cache has limits.
   Persist enough state across restarts to prevent duplicate side effects.
   After a lost reply, ask for the outcome. If unknown, show “Outcome unknown”
   and require a decision. Never replay a prompt, tool or approval on reconnect.
4. Subscribe with a host snapshot and per-run sequence. Ignore duplicates.
   On a gap, refresh the snapshot. On reconnect, restore pending approvals,
   queue and final state. Merge final messages by stable ID and revision with
   the existing sync store. A live preview and a later history page must
   produce one row. Preserve edits, deletions and old peer support.
5. The host can keep working while a viewer is away. For a missing tool
   target, wait with a deadline or return unavailable. Keep drafts local.
   Never send them on reconnect. An interrupted host reports the actual
   result, including unknowns. Do not claim the provider survived a restart.
6. Stop targets a specific run. Revoke new tool calls before interrupting.
   Cancel pending approvals and propagate cancellation to active targets.
   Show “Stop not confirmed” until the host confirms. A delayed Stop must
   never cancel a newer run. First valid approval wins across both screens.
   Keep local Stop available even if a remote client disappears.

## Engine behavior

Use one shared lifecycle per host and engine, with separate account and
session state. Keep idle worker cleanup separate from sign-out. Show host
reachability, engine availability, account status and the last successful
model or usage refresh independently. Unknown is a valid account state.
Do not launch a login flow as a health check.

| Evidence | Expected behavior |
| --- | --- |
| Transport lost or timeout | Reconnect with bounded backoff and jitter. Retry safe reads only. |
| Worker exited while idle | Reopen on demand and resume the stored thread if supported. |
| Explicit account rejection | Show the provider's supported sign-in action on the host. Refresh after sign-in. |
| Usage limit, missing CLI or incompatible version | Give a specific explanation. Keep the account state separate. |
| Catalog refresh failed | Keep the last successful list marked stale for that same account and host. Clear it on account change. |

Start with Antigravity. In `AntigravityEngine`, connect currently does
nothing and account reports success before ACP opens a session. In
`RemoteHub`, model and usage errors can become login advice through broad
text matching. The 90-second idle timeout is another distinct event. The
reported recurring disconnect still needs a trace. Capture phase, duration,
exit category, route and a short correlation ID. Exclude chat text, raw
stderr, keys, account identifiers and private paths.

Test ACP session/new and session/load after idle, a failed catalog read
during a healthy turn, and a genuine sign-in failure. Use typed errors when
available and narrow tested CLI messages otherwise. Keep `agy acp --login`
as a host action only for confirmed need. Verify the CLI, Mike's catalog,
the visible picker and an actual turn separately. Keep Codex and Claude
login flows and supported features. Advertise unsupported operations clearly.

## Delivery order

Use one feature branch from refreshed `origin/dev` and one reviewable PR
with focused commits. If the plan is only on `docs/connected-nodes`, carry
its documentation commit onto the feature branch once. Preserve any newer
changes to the main plan. Check
current PRs before touching the coordinator. Keep existing local behavior
available at each step. Start with fake engines and two isolated stores.

| Commit | Work | Evidence before moving on |
| --- | --- | --- |
| 1 | Baseline and Antigravity diagnostics | Standalone phone and PC work with zero peer calls. A failing test separates timeout, sign-out and idle exit. |
| 2 | Shared engine states and provider adapters | All three providers pass the same error and recovery cases where supported. Desktop can list Antigravity models and resume a session by stored ID. |
| 3 | Peer identity, local grant controls and two-way link | The phone sees Pc and Pc sees Mobile. Each can read allowed status. A legacy peer still syncs. A sync-only key and a third device cannot control either host. |
| 4 | First live PC chat from Android | One PC run appears in both UIs. Drop the reply after acceptance, reconnect and verify one start, one final row and no second billable prompt. |
| 5 | Phone host and shared controls | Windows follows and controls an allowed phone run. Race two approvals, disconnect during Stop and reject a stale Stop. |
| 6 | Tools in both directions | PC reads allowed phone status through the device gateway. Phone runs an allowed PC project task. Denied and revoked actions never reach the tool. |
| 7 | Files, preview and device settings | Transfer one selected file with integrity checks. Start a test server, open its preview and close the tunnel. Show route, host, grants, reconnect and unpair on both devices. |
| 8 | Compatibility and recovery | Verify both routes, old versions, restart, idle and rollback. Record exact builds and remaining gaps. |

**First demo after commit 4.** Use a fake PC engine that counts starts.
Show a local phone chat before pairing. Pair, grant access to one test
project and start a PC turn. Drop the link after acceptance. Finish the
turn on the PC, reopen the phone and check the count and history. Revoke
access and prove the next request is denied. Send a local phone message again.
This demo proves the path in one direction. Finish the reverse path too.

Keep new UI text in English. On an unpaired device, leave peer controls in
Settings. Do not show connection warnings in a local chat. In a paired chat,
label the host near the composer and name the target in each tool approval.
Show active work and a local Stop on the target. In Settings, distinguish
“What this device shares” from “What I can use on Pc”. Test a narrow window,
phone rotation and mixed-direction messages. Attach before and after evidence
using test content.

For phone tools, preserve DeviceLease, the visible control overlay and local
permissions. Route only directly to an authorized target. For files, use
scoped references, bounded transfers and explicit overwrite consent. For
preview, bind the tunnel to the approved run and host-local service. Open
only the selected port through a local endpoint. No public listener or
arbitrary forwarding. Close on Stop, expiry, revoke or disconnect.

## Verification and rollback

Run focused tests per [testing guide](../TESTING.md). Start on Windows with
JDK 17. Run the relevant lines separately.

```powershell
.\gradlew.bat :checkModuleMap :core:test :remote:test :engine-codex:test :engine-claude:test --no-daemon
.\gradlew.bat :node:test :node-conformance:test :runtime-desktop:test :desktop:test :desktop-app:test --no-daemon
.\gradlew.bat :app:testDevDebugUnitTest :workspace:testDebugUnitTest :app:lintDevDebug --no-daemon
git diff --check
python tools/workflow.py preflight
```

- Add deterministic tests for duplicate requests, gaps, revoked grants,
  expired approvals, restart after dispatch, two competing senders, wrong
  peer, malformed frames and a busy phone screen. Run both new and legacy
  sync suites. A skipped live test is a gap.
- On a test phone and Windows QA root, verify direct and SSH routes,
  Wi-Fi loss, phone background, tray, full Quit, resume and unpair. Verify
  that denying a PC request leaves local phone use intact. Use the repo's
  device and packaging rules. Get approval for installs and paid model calls.
- Keep live access disabled until granted. Provide a local switch on each
  side to close live channels while preserving local chats, old sync and SSH
  profiles. Preserve host bindings on rollback. Test the switch mid-run.
- Record architecture changes, privacy updates, tests and gaps in the
  existing docs. Run the workflow audit. Do not merge, publish or install
  as part of this handoff.

Later work includes a standalone Linux host, additional simultaneous phone
pairings, moving active chats between hosts, and broader sync of selected
files and settings. Keep secrets and device permissions local. Leave the
retired Manager experiments, coordinator refactor and FPS work separate.
