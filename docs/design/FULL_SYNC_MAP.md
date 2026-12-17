# Full sync between Android and Windows

Source map · 17 December 2026 · `feat/connected-nodes` at `1cda49c7`

This is the input to the protocol design. The goal is one library that works offline on either device. A person can start on either device and join the other by scanning once. Both devices may already hold work. Joining must preserve both histories. A phone with no computer must still work.

The baseline is the committed tree. It includes the optional phone library view. The eight local Kotlin edits for a two-way library experiment are paused and excluded. Do not treat those edits, the [connected devices plan](CONNECTED_NODES.md), or the installed build as proof of a shipped feature. At review time `origin/dev` was at `40041145` with separate changes to turn events, streaming, tools and approvals. Recheck those owners before integrating.

## What a person sees today

| Journey | Current path | Gap |
|---|---|---|
| Phone first, empty PC | Windows shows a QR. Android scans and sends finished messages. | A project name and a chat pin can appear on Windows only with a separate Android switch. Empty projects have no row to carry them. |
| PC first, empty phone | Same QR and network roles. Android pulls PC history. | A PC folder, pin, pin order and chat host are missing from that history. An unbound imported chat can appear under the phone. |
| Both have work | Both stores accept new IDs and merge some edits. | No first-join inventory, scope agreement, backup checkpoint, or report of conflicts and excluded items. |
| Work offline, then return | Local writes continue. Android resumes with two saved numbers. | Only some writes enter the history queue. A connection can be healthy while the libraries differ. |
| Open an active chat on the other device | The live protocol has watch and control messages. | The two normal chat screens do not both use that path. A history copy can be read even when the engine is unreachable. |
| Add a second PC | Each desktop has a separate link to the phone. Both links read the same message table. | A message from PC A can reach PC B via the phone. There is no library membership ID on the row. |

**Key finding.** The data model lacks a shared project record, a shared pin list and a stable owner for every existing chat. Sending another snapshot in reverse would keep those gaps.

## Three paths with different jobs

```mermaid
flowchart LR
  A[Android library] --> S[LocalSessionStore]
  A --> P[ChatSettings and RemoteStore]
  S <--> H[DesktopChatSync]
  P -->|optional labels and pins| H
  H <-->|pinned TLS direct or via SSH| W[ChatSyncServer]
  W <--> J[JvmSessionStore]
  W -->|sealed view| N[LocalMikeNode]
  J --> N
  N --> D[Windows library]
  L[PhoneNodeLink] <-->|separate live session| R[DesktopDeviceLink]
  R --> T[DesktopNodeHost]
  T --> N
  P --> C[SSH computer and native history]
```

- **History** uses both SQLite stores. The phone drives both directions. A direct link and an SSH tunnel carry the same sync protocol.
- **Live control** has its own keys, grants, requests and link lifetime. It can use the same listener. It can be closed while history still moves.
- **SSH projects and provider history** have a third identity. Android can show a conversation discovered on a computer even before it exists as a Mike session. See [ComputerChatHistory](../../app/src/main/java/dev/androidagent/app/ComputerChatHistory.kt#L74) and [PcChats](../../ui-logic/src/main/kotlin/dev/androidagent/uilogic/PcChats.kt#L69). A tunnel to a PC does not convert its CLI conversations into Windows Mike chats.

## Identity and ownership

| Item | Owner and key today | Consequence for a shared library |
|---|---|---|
| Device | [DeviceIdentity](../../app/src/main/java/dev/androidagent/app/DeviceIdentity.kt#L21) and [NodeIdentity](../../desktop-app/src/main/kotlin/dev/androidagent/desktopapp/node/NodeIdentity.kt#L31) save a local UUID. | Use stable device identity. A name, address or provider login can change. Detect identity reset. |
| Pairing | [DesktopChatSync](../../app/src/main/java/dev/androidagent/app/DesktopChatSync.kt#L30) stores desktop certificate pin, key, host, optional SSH ID and cursors. [ChatSyncServer](../../desktop-app/src/main/kotlin/dev/androidagent/desktopapp/shell/ChatSyncServer.kt#L43) keeps the certificate and one phone key in sealed state. | A pin authenticates a link. It does not identify a library or a version of its database. |
| SSH computer | [RemoteStore](../../remote/src/main/kotlin/dev/androidagent/remote/RemoteStore.kt#L40) and [DesktopChatSync](../../app/src/main/java/dev/androidagent/app/DesktopChatSync.kt#L118) tie a route to a saved computer and host key. | Keep this mapping explicit. Two addresses can lead to one device. An SSH computer can exist without Mike Desktop. |
| Chat and message | [Contracts](../../core/src/main/kotlin/dev/androidagent/core/Contracts.kt#L75) and [ChatSync](../../core/src/main/kotlin/dev/androidagent/core/ChatSync.kt#L11) use separate IDs. Most are UUIDs. Some old assistant messages use a manager brief ID. | Keep IDs through upgrades. Do not merge by title or timestamp. Quarantine one ID with incompatible immutable fields. |
| Project | [PcChats](../../ui-logic/src/main/kotlin/dev/androidagent/uilogic/PcChats.kt#L29) uses computer ID and normalized working path. [ChatMeta](../../core/src/main/kotlin/dev/androidagent/core/ChatMeta.kt#L33) uses an optional local folder. | Give the shared project an ID independent of any folder. Model its local mount on each host separately. |
| Chat host | [RemoteStore](../../remote/src/main/kotlin/dev/androidagent/remote/RemoteStore.kt#L72) stores a computer, working folder and active and parked threads. [ChatHostBinding](../../core/src/main/kotlin/dev/androidagent/core/ChatHostBinding.kt#L84) separately resolves live ownership. | A replicated message does not create either binding. Resolve unknown owners before running. Never infer the host from a label. |
| Run and request | [RequestLedger](../../core/src/main/kotlin/dev/androidagent/core/RequestLedger.kt#L82) records an outbound request and its payload hash. [RemoteNodeClient](../../remote/src/main/kotlin/dev/androidagent/remote/RemoteNodeClient.kt#L271) checks uncertain outcomes. | A chat can have many runs. Keep request IDs, run IDs, message IDs and replication positions distinct. |

### Why the library differs

**Android.** [ChatLibraryDrawer](../../app/src/main/java/dev/androidagent/app/ui/ChatLibraryDrawer.kt#L144) filters sessions with messages. [PcChats](../../ui-logic/src/main/kotlin/dev/androidagent/uilogic/PcChats.kt#L69) builds projects from saved folders, session bindings and discovered threads. It hides native threads already followed by a session. [ChatLibrary](../../ui-logic/src/main/kotlin/dev/androidagent/uilogic/ChatLibrary.kt#L23) puts sessions without bindings under the phone. [ChatSettings](../../app/src/main/java/dev/androidagent/app/ChatSettings.kt#L40) saves a set of strings. [AgentViewModel](../../app/src/main/java/dev/androidagent/app/AgentViewModel.kt#L962) toggles membership. There are different keys for a project, a chat and a native conversation. Changing where a chat is shown can change its key.

**Phone to Windows.** [DesktopSyncControls](../../app/src/main/java/dev/androidagent/app/ui/DesktopSyncControls.kt#L103) is off by default. [DesktopChatSync](../../app/src/main/java/dev/androidagent/app/DesktopChatSync.kt#L320) extracts chat IDs from `:chat-` keys and uses bindings to derive a name and an opaque group ID. It salts that ID with the receiving desktop's pin. The same folder can have different IDs on two PCs. It skips project pins and thread-only pins. No empty project, order or absolute path travels. The snapshot stops at 50,000 entries. A missing snapshot keeps the previous view. An empty one clears it. The view lives in the sealed pairing file on Windows.

**Windows.** [ChatIntents](../../node/src/main/kotlin/dev/androidagent/node/local/ChatIntents.kt#L256) restricts changes to the working folder after a chat starts, with a recovery path for a missing folder. [ChatIntents](../../node/src/main/kotlin/dev/androidagent/node/local/ChatIntents.kt#L356) writes a local pin and numeric order, including moves. [ChatStates](../../node/src/main/kotlin/dev/androidagent/node/local/ChatStates.kt#L462) joins phone hints by chat ID. [Sections](../../desktop/src/main/kotlin/dev/androidagent/desktop/list/Sections.kt#L29) gives local folders priority and combines local and phone pins with OR. Unpinning locally cannot cancel a phone pin. Windows puts local pins first, then phone pins by activity. Active chats and chats awaiting input can appear above the pinned group. [UiPrefs](../../desktop/src/main/kotlin/dev/androidagent/desktop/env/UiPrefs.kt#L80) can prefer date groups. The phone snapshot cannot create a missing chat. A reverse copy of the final displayed list would lose the source of each field.

**Design input.** Separate project membership, local folder access, run host and display choice. A project move must never redirect an active run. Define a shared order for each kind of pin. Decide how a thread-only pin follows its conversion into a Mike chat.

## What crosses the history link

The tables come from [LocalSessionStore](../../workspace/src/main/java/dev/androidagent/workspace/LocalSessionStore.kt#L271) and [JvmSessionStore](../../store-jvm/src/main/kotlin/dev/androidagent/store/JvmSessionStore.kt#L143). The wire contract is much smaller. Compare [ChatSync](../../core/src/main/kotlin/dev/androidagent/core/ChatSync.kt#L11) with the two merge paths at [LocalSessionStore](../../workspace/src/main/java/dev/androidagent/workspace/LocalSessionStore.kt#L71) and [JvmSessionStore](../../store-jvm/src/main/kotlin/dev/androidagent/store/JvmSessionStore.kt#L178).

| Data | Behavior at the baseline | Requirement to consider |
|---|---|---|
| Chat ID, creation time, engine | Copied at first eligible message. Existing session engine and creation time stay local. | Create a chat independently of a message. Distinguish chosen engine from the host actually running it. |
| Title and revision | Carried by a message. A rename requeues the first eligible message. A chat with no eligible message cannot send a rename. | Give title changes their own position. Keep draft and automatic titles distinct. |
| User and assistant text | Send completed rows, role, creation time, ID and text revision. A higher revision wins. For equal positive revisions the binary-greater text wins. A zero revision cannot edit existing text. | Preserve concurrent edits for recovery. Local row order cannot settle a timestamp tie across replicas. |
| Partial output, failures, tool activity, notes and approvals | A live view may show more. The durable history query selects completed user and assistant rows only under the normal triggers. | Define a stable final turn record. A copied approval must never execute. |
| Parent and child sessions | The parent foreign key and task records remain local. A child can appear as a separate top-level chat. | Sync parent edges even when child arrives first. Keep task execution with the host. |
| Thread, parked threads, catch-up marker | Local. A new or edited remote message can move the local engine catch-up point back. | A catch-up marker tracks model context. It is separate from delivery acknowledgement. |
| Model, effort, plan, read state | Session model and effort are absent. [ChatMeta](../../core/src/main/kotlin/dev/androidagent/core/ChatMeta.kt#L29) holds desktop plan mode, pending pick, seen marker, manual unread and last run data. | Separate personal intent, local reading position and host capabilities. Choose a shared unread rule. |
| Drafts | Both stores have local text drafts. See [LocalSessionStore](../../workspace/src/main/java/dev/androidagent/workspace/LocalSessionStore.kt#L238) and [JvmSessionStore](../../store-jvm/src/main/kotlin/dev/androidagent/store/JvmSessionStore.kt#L436). | Preserve parallel drafts or explicitly keep them per device. Never send a draft as a turn. |
| Attachments and workspace | Local message paths. A new remote message starts with an empty attachment list. Edits keep existing local paths. [NodeProtocol](../../core/src/main/kotlin/dev/androidagent/core/NodeProtocol.kt#L338) has distinct file transfer messages. | Use attachment IDs, size, digest and availability. Plan resumable transfer and missing-file UI. Never mirror a project tree by implication. |
| Delete and archive | [ChatSync](../../core/src/main/kotlin/dev/androidagent/core/ChatSync.kt#L77) hides a deleted session locally. No outgoing delete record or archive field. [AgentViewModel](../../app/src/main/java/dev/androidagent/app/AgentViewModel.kt#L969) and [ChatIntents](../../node/src/main/kotlin/dev/androidagent/node/local/ChatIntents.kt#L308) guard local deletion. Both stores can remove private chat files. | Separate hide here, archive, delete everywhere and file cleanup. Do not export old hidden IDs as global deletes. Protect work in progress. |
| Queue, task and retry state | Local run queue, agent tasks and computer tasks. See [SessionRunQueue](../../core/src/main/kotlin/dev/androidagent/core/SessionRunQueue.kt#L35) and [RemoteStore](../../remote/src/main/kotlin/dev/androidagent/remote/RemoteStore.kt#L123). | Share status and references. Only the owner may consume a queue or retry a request. |

### Outside the session tables

| Area | Location today | Boundary for the next design |
|---|---|---|
| User memory | [AgentApplication](../../app/src/main/java/dev/androidagent/app/AgentApplication.kt#L105) and [DesktopNodeFactory](../../desktop-app/src/main/kotlin/dev/androidagent/desktopapp/node/DesktopNodeFactory.kt#L76) create separate instances. [UserMemoryStore](../../core/src/main/kotlin/dev/androidagent/core/UserMemoryStore.kt#L345) has a profile, state, five backups and an 8,000-character limit. | A profile affects future model input. Show the scope at join. Keep both versions if they conflict or exceed the limit. Never truncate a merge silently. |
| Preferences | [ChatSettings](../../app/src/main/java/dev/androidagent/app/ChatSettings.kt#L37), [NodeSettingsFile](../../node/src/main/kotlin/dev/androidagent/node/local/NodeSettingsFile.kt#L54) and [UiPrefs](../../desktop/src/main/kotlin/dev/androidagent/desktop/env/UiPrefs.kt#L63) mix personal defaults, local UI, consent and folders. | List allowed fields. Keep OS startup, panes, hardware, consent, access policy and recent paths local. |
| Accounts, secrets and grants | [AgentApplication](../../app/src/main/java/dev/androidagent/app/AgentApplication.kt#L187) and [AgentApplication](../../app/src/main/java/dev/androidagent/app/AgentApplication.kt#L303) own local accounts and grants. [RemoteStore](../../remote/src/main/kotlin/dev/androidagent/remote/RemoteStore.kt#L165) stores passwords alongside remote state. | Never replicate whole files. No keys, tokens, passwords, provider cookies or permission decisions in history, snapshots or logs. |
| Temporary Codex use | [PhoneCodexAccess](../../app/src/main/java/dev/androidagent/app/PhoneCodexAccess.kt#L82) returns an access token, account ID and plan after consent. [DesktopDeviceLink](../../desktop-app/src/main/kotlin/dev/androidagent/desktopapp/shell/DesktopDeviceLink.kt#L134) uses these for the live session. See [privacy](../PERMISSIONS_AND_PRIVACY.md). | This is a real credential transfer outside history. Do not enable it by pairing. Disconnecting Mike cannot guarantee provider revocation. |
| Knowledge, workflows, automation, Jev and usage | [AgentApplication](../../app/src/main/java/dev/androidagent/app/AgentApplication.kt#L189), [AgentApplication](../../app/src/main/java/dev/androidagent/app/AgentApplication.kt#L311), [AgentApplication](../../app/src/main/java/dev/androidagent/app/AgentApplication.kt#L403), [AgentApplication](../../app/src/main/java/dev/androidagent/app/AgentApplication.kt#L424) and [AgentApplication](../../app/src/main/java/dev/androidagent/app/AgentApplication.kt#L532) create separate owners. | Inventory exportable definitions separately. Local triggers, paths, contact data, execution logs, enablement, grants and keys need separate treatment. No automatic second executor. |

## How a sync cycle works

1. **Pair.** [ChatSyncServer](../../desktop-app/src/main/kotlin/dev/androidagent/desktopapp/shell/ChatSyncServer.kt#L170) creates a three-minute, single-use ticket with the host and public key pin. [DesktopChatSync](../../app/src/main/java/dev/androidagent/app/DesktopChatSync.kt#L141) connects and sends a new sync key. Windows saves the key before replying. Android saves the link after the reply. Losing that reply can leave asymmetric state. There is no shared join commit. Test failed replacement of an existing link.
2. **Negotiate.** [ChatLink](../../remote/src/main/kotlin/dev/androidagent/remote/ChatLink.kt#L25) uses `mike-chat-sync/1` with optional edit and library support via TLS ALPN. A legacy peer gets the old JSON shape. The maximum frame is 32 MiB. A row count bound alone cannot ensure that a page fits.
3. **Select.** [ChatSync](../../core/src/main/kotlin/dev/androidagent/core/ChatSync.kt#L55) assigns a local sequence to an eligible message. Inserts, completion, edits and title changes feed the queue. A changed ID can get a new position. The table points to the latest row, so it cannot reconstruct every earlier change. The page has at most eight messages.
4. **Exchange.** [DesktopChatSync](../../app/src/main/java/dev/androidagent/app/DesktopChatSync.kt#L258) sends a page after `sent`, the PC position `received`, and optionally a library snapshot. [ChatSyncServer](../../desktop-app/src/main/kotlin/dev/androidagent/desktopapp/shell/ChatSyncServer.kt#L137) checks the key, merges the upload, reads its own page, applies the optional view and replies. Legacy brief IDs are filtered on the way to Android. An empty result can still have a higher cursor.
5. **Checkpoint.** The phone rechecks the peer and generation, commits the incoming page, then saves both positions in a different file. A crash in between can replay work. First contact with edit support after legacy progress resets both positions once. The two positions have no database generation. After a restore, an old high cursor could hide a new low sequence.
6. **Wait.** The phone waits about 40 ms while catching up or 3 seconds when idle in front. [MainActivity](../../app/src/main/java/dev/androidagent/app/MainActivity.kt#L256) switches both paths on activity changes. [DesktopSyncJobService](../../app/src/main/java/dev/androidagent/app/DesktopSyncJobService.kt#L16) asks for periodic background work and a catch-up job. [DesktopChatSync](../../app/src/main/java/dev/androidagent/app/DesktopChatSync.kt#L243) has a four-minute default budget and shares the transfer lock. Android controls scheduling. [PhoneNodeLink](../../app/src/main/java/dev/androidagent/app/PhoneNodeLink.kt#L78) closes live sessions in the background.
7. **Leave.** [PhoneNodeLink](../../app/src/main/java/dev/androidagent/app/PhoneNodeLink.kt#L107) and [DesktopDeviceLink](../../desktop-app/src/main/kotlin/dev/androidagent/desktopapp/shell/DesktopDeviceLink.kt#L189) drop local control and sync records on unpair. [ChatSyncServer](../../desktop-app/src/main/kotlin/dev/androidagent/desktopapp/shell/ChatSyncServer.kt#L163) drops the key and view. Previously copied chats can remain. A local disconnect is not proof that an offline peer erased anything.

## Live control and code that is not yet connected

- [ProductApp](../../desktop-app/src/main/kotlin/dev/androidagent/desktopapp/shell/ProductApp.kt#L301) attaches [DesktopNodeHost](../../desktop-app/src/main/kotlin/dev/androidagent/desktopapp/shell/DesktopNodeHost.kt#L132) through [DesktopDeviceLink](../../desktop-app/src/main/kotlin/dev/androidagent/desktopapp/shell/DesktopDeviceLink.kt#L79). [PeerGrantStore](../../remote/src/main/kotlin/dev/androidagent/remote/PeerGrantStore.kt#L356) checks the peer, target, grant and project scope for operations. Live enrollment is separate from the sync key.
- [AgentApplication](../../app/src/main/java/dev/androidagent/app/AgentApplication.kt#L624) supplies status and routes the phone's live message callback to temporary Codex access. [PhoneNodeHost](../../remote/src/main/kotlin/dev/androidagent/remote/PhoneNodeHost.kt#L171) implements chat control but this app wiring does not call it. [DesktopPhonePeerClient](../../desktop-app/src/main/kotlin/dev/androidagent/desktopapp/shell/DesktopPhonePeerClient.kt#L35) wraps the client. A search of production constructors found no caller creating this wrapper or connecting both normal chat screens to [RemoteNodeClient](../../remote/src/main/kotlin/dev/androidagent/remote/RemoteNodeClient.kt#L108).
- [RemoteNodeClient](../../remote/src/main/kotlin/dev/androidagent/remote/RemoteNodeClient.kt#L421) can drop stale deltas and re-watch on gaps. Its optional bridge at [RemoteNodeClient](../../remote/src/main/kotlin/dev/androidagent/remote/RemoteNodeClient.kt#L452) merges non-streaming UUID user and assistant messages into history. Both [PhoneNodeHost](../../remote/src/main/kotlin/dev/androidagent/remote/PhoneNodeHost.kt#L688) and [DesktopNodeHost](../../desktop-app/src/main/kotlin/dev/androidagent/desktopapp/shell/DesktopNodeHost.kt#L739) currently set text revision to zero. Non-streaming alone does not prove successful completion. Align eligibility and revisions before using both paths for one chat.
- [ChatHostBinding](../../core/src/main/kotlin/dev/androidagent/core/ChatHostBinding.kt#L84) needs a reliable history-only flag for an unbound chat. Otherwise it falls back to local. [RequestLedger](../../core/src/main/kotlin/dev/androidagent/core/RequestLedger.kt#L227) has a bounded record count. Define the outcome lookup window before promising recovery from long disconnects.

## Evidence from isolated checks

I used Python with SQLite 3.45.3 in memory. I read the two table definitions, ten schema statements and query constants with `git show 1cda49c7:<path>`. I replayed the SQL calls in merge order using synthetic UUIDs, then swapped the schemas. Each of the 15 observations below held in both directions. These are 30 observations of current behavior, including gaps. They do not test Kotlin transactions, threads, TLS, UI or real pairing.

| Setup | Observed result |
|---|---|
| Rename an empty session, insert a streaming reply, then finish it | (1) No page for the empty rename. (2) No page during streaming. (3) One row at completion. |
| Apply the same page twice to B. Feed B's outgoing page to an empty store C. | (4) Replay leaves one row and no new position. (5) Attachment list is empty and model and thread are null. (6) B can send A's imported message to C. |
| Change the engine on A, then edit the same reply to `left` and `right` independently | (7) No new page for the engine change. (8) Both stores keep `right`. (9) Existing engine values still differ. |
| Delete on A, replay B's copy | (10) A hides the ID. B retains the chat and A sends no deletion. |
| Create a child on X, seed the same chat ID without a parent on Y. Insert different messages at the same time on each and exchange | (11) [LocalSessionStore](../../workspace/src/main/java/dev/androidagent/workspace/LocalSessionStore.kt#L263) and [JvmSessionStore](../../store-jvm/src/main/kotlin/dev/androidagent/store/JvmSessionStore.kt#L541) sort by time then local row ID. One reads A,B and the other B,A. (12) Y still has no parent link. |
| Change attachment metadata and model only, then insert nine finished rows | (13) No new page for the metadata changes. (14) Two pages of eight and one. |
| Read a fresh populated log with the previous database's higher cursor | (15) No rows after the old cursor, despite a row at position one. This simulates mismatched restore state. |

Existing test entry points, inspected but not run here, include [LocalChatSyncTest](../../workspace/src/test/kotlin/dev/androidagent/workspace/LocalChatSyncTest.kt#L17), [JvmSessionStoreTest](../../store-jvm/src/test/kotlin/dev/androidagent/store/JvmSessionStoreTest.kt#L55), [DesktopChatSyncTest](../../app/src/test/java/dev/androidagent/app/DesktopChatSyncTest.kt#L46) and [ChatSyncIntegrationTest](../../desktop-app/src/test/kotlin/dev/androidagent/desktopapp/shell/ChatSyncIntegrationTest.kt#L22). Keep their retry, correction, filtering, route and legacy coverage when the contract changes.

## Inputs to the state machine

These are proposed boundaries. State is per peer, per library or per run. One global “connected” flag cannot answer all three questions.

| Owner | Events and transitions to specify | Required evidence before advancing |
|---|---|---|
| Pairing | Standalone → invite → verify → pending → paired. Expiry, rejection, lost response, replacement and revoke are separate exits. | Both devices agree on identities, selected library, scope and join attempt. Recover a lost reply without accepting a reused ticket. |
| Transport | Offline → dialing → authenticated → online. Background, route change, backoff, identity mismatch and version mismatch have distinct outcomes. | A route change proves the same peer. Stop on a trust failure. A legacy peer reports limited sync. |
| Replication | Inventory → merge → catch up → current. Resume after a crash. Rebuild after a log reset. | Persist a consistent snapshot boundary, changes made during the snapshot, and per-direction acknowledgements tied to the library and log generation. Report gaps separately. |
| Attachments | Known → needed → transferring → verified or unavailable. | Check size and digest before opening. Show text while a blob is pending. |
| Execution | History only → owner identified → watching → submitted → accepted → running → terminal. Include waiting for approval, stop requested and outcome unknown. | Owner verifies permission and request ID. On lost reply query the same owner before any retry. Never replay a command from the history log. |

A possible screen state is **History synced 5 minutes ago · 2 files pending · PC offline · Last run outcome unknown**. Show when history was last verified. Never equate an open socket with convergence.

### First join and migration questions, in order

1. **Who shares a library?** Recommend an explicit library ID and member list. A single scan should explain what joins. Adding a third member must disclose prior history and future forwarding. A saved SSH connection never grants membership. Existing pairs need a scope upgrade before sharing new private fields.
2. **Which data already matches?** Inventory both sides by stable IDs, including empty projects. Match existing Mike chats by ID. Keep similarly named projects separate when identity is unclear. Preserve old pins, mounts and hidden IDs locally until resolved. Do not reimport derived phone hints as authored Windows changes.
3. **How does the first merge survive failure?** Stage a resumable import with an agreed boundary and a record of applied items. Include local writes made during transfer. Simulate losing every reply, restarting each side and restoring an older database. Re-running join must neither duplicate nor drop work.
4. **Which conflicts need a choice?** Define ordering, concurrent edit recovery, moves, pin versus unpin, deletion versus offline edits, and parent removal. Keep both drafts or memory versions when a safe merge is impossible. Specify retention for deletions and peers that miss it.
5. **What does ready mean?** For phone-first, PC-first and two populated devices, compare normalized project IDs, chat membership, ordered pins, titles, messages, edit versions, parent edges and attachment availability after a quiet period. Repeat after disconnect, concurrent offline changes, restart and upgrade. No duplicate run, leaked grant or silent fallback to another host. Verify an unpaired standalone device still works.

The next design deliverable is the identity and ownership contract, followed by the state transition tables and protocol examples. Decide membership and deletion scope before defining the wire format.
