# One Mike library across devices

Design proposal · 17 December 2026 · Identity, shared data, protocol and state machines

[Current behavior](FULL_SYNC_MAP.md) · [Live control](CONNECTED_NODES.md) · [Development plan](../PLAN.md)

This contract describes a target. Existing builds still use the history link and a separate live connection. Parts 1 and 2 define ownership and shared records. Part 3 proposes how the devices exchange them. [Part 4](#part-4-state-machines) defines the transitions and recovery rules.

## Part 1. Identity and ownership

### The promise

Open Mike on either device and start working. To connect, choose **Connect a device** on the PC and scan its QR in Mike on Android. The PC shows the scope before it displays the code. The phone shows the peer bound to that code and the same scope as part of joining. The join screen makes clear that history, projects, pins, drafts, memory, portable preferences and attachments will be shared. Live control and account use stay separate. One scan covers the whole shared library. Either side can already have years of work.

After joining, pin a chat on Windows and see the same pin on Android without sending a message. Create an empty project on the phone and see it on Windows. Open a PC chat on the phone while the PC is asleep and read the last copy. Save a draft there. When the PC returns, send to the original host. The draft never submits itself.

Both devices have a complete local working store. Opening Mike, reading history and starting local chats require neither an online peer nor a provider account on another device. A particular engine can still need its own sign-in and network.

### One person and one library

- **Person.** The person controlling the installations owns the library. No cloud account is required. A provider login, an email, a Windows user name or a network address cannot join devices. Switching Codex accounts does not switch libraries. Keep different people's Mike profiles in separate local stores.
- **Device.** A Mike installation in one local profile has a stable `deviceId` bound to protected proof of identity. Reuse the existing node ID when its binding can be established. A UUID alone conveys no trust. A reinstall that loses the proof is a new device. A rename or route change keeps the same ID.
- **Library.** A standalone profile has a private namespace. On first join, create one fresh shared `libraryId` for the two private namespaces, independent of which was used first. Neither private store wins. Keep a durable import map. A new installation joining an existing shared library uses that library's ID.
- **Membership.** For the current one-phone and many-PC topology, the phone records membership changes in order and relays approved history between PCs. It coordinates admission and removal. It has no special right to edit content or take over a run. Each PC can keep editing and running its own work while the phone is offline. New member admission and PC-to-PC delivery wait for it. A PC can stop sharing locally at any time.
- **Trust.** A direct connection is between two installations. A joining device shares the library with all its current members, including its history and future updates. Show the device list and the effect of adding a PC on the join screen. A newly saved SSH host, nearby machine or old pairing never joins silently. Only authenticated members of that same library may receive relayed records. No relay of live grants, approvals or commands.

#### Decide the destination before sharing content

| Phone | PC | Result |
|---|---|---|
| Private, empty or populated | Private, empty or populated | New shared library. Import both, including writes made during join. |
| Shared | Private | Join the existing library with its member list. Import the PC's local work once. |
| Already paired in the same library | Same verified member | Resume or repair this link. No new library, new identities or duplicate import. |
| Private replacement phone | PC still in a shared library | Recover explicitly from a chosen trusted copy. A normal scan cannot take over the old roster. |
| Different shared libraries | Different shared libraries | Keep both intact. No silent library merge or automatic bridge. |
| Legacy history only | Legacy or older build | Keep the old scope until both support the upgrade and the person accepts it. Show limited sync. |

The device showing the QR is always Windows in this version. The library may have started on either side. Android still dials out by pinned TLS, directly or through an approved SSH tunnel. There is no incoming phone listener.

### Identity contract

Use opaque, stable IDs for new records. Scope every shared lookup, cache, attachment and retry by library. Keep the original ID and author when forwarding. The immediate sender and the author may be different.

| Key | Meaning and lifetime |
|---|---|
| `libraryId` | One sharing boundary. A record cannot change libraries in place. A reviewed import creates a mapping into the destination. |
| `deviceId`, `memberId` | Installation and its admission to this library. Rejoining after removal creates a fresh membership. Never revive an old grant. |
| `rosterVersion`, `linkId` | Ordered version of the member list and a direct pairing instance. Repair can rotate a link without changing the library. An authenticated current roster governs admission. |
| `joinId` | One durable join attempt bound to the proposed library, both identities, agreed scope and expected roster version. A retry uses the same attempt. |
| `replicaId`, `changeId` | Each local database has a generation ID. Rotate it on restore or replacement. New changes use the originating replica and its increasing sequence. A received change keeps that original key. |
| `checkpoint` | One direction between two replica generations in one library and scope version. Advance only over durably covered changes. Never reuse a cursor after a restore or scope expansion. |
| `projectId`, `chatId`, `messageId` | Independent records. Empty projects and chats exist. A message keeps its chat, role and creation identity. Rename, edits and activity time never change these IDs. |
| `pin` | One record per library, target kind and target ID, including an explicit unpin and an order value. A native thread without a Mike chat ID keeps a local shortcut until imported. |
| `attachmentId`, `contentDigest` | Logical attachment and expected bytes. A digest checks the download. It cannot grant access or identify the owner. |
| `homeDeviceId`, `requestId`, `runId` | Chat execution owner, one user submission and one accepted execution. Remember the owner and payload hash with each request. Keep provider thread IDs local. |

A relay must preserve verifiable origin and the authorized scope. If origin cannot be verified, hold the item for repair. Never accept a claimed author merely because the last hop is trusted. The protocol design must specify the proof, key rotation and replay checks.

### Who can change what

| Data | Writer | What other devices receive |
|---|---|---|
| Project, chat title, membership in a project, pins, order and archive | Any current member, including offline edits | Shared records, with revisions and conflict history. A move changes organization only. |
| Chat home and native thread | The creating host claims the chat once. Existing imports need evidence. | Home device ID or an explicit unresolved state. Native bindings and parked threads remain at home. |
| Submitted turns and run results | The chat host accepts requests, serializes them and records final results. | Stable chat and message IDs, final history and status. A live viewer can also see partial output with a grant. |
| Corrections to saved text | A member may submit a revision under the editing rules. | A correction preserves the original. Editing history cannot rerun a tool, change an approval or rewrite provider state. |
| Shared memory and portable preferences | Members within the accepted scope | Profile revisions and an explicit allowlist of fields. Preserve divergent profiles for review before using them in prompts. Never silently truncate. |
| Drafts, read position and unread intent | Each device writes its own draft and read position. Manual unread is a user action. | Separate draft versions, read progress and manual unread intent. Never replace text under the cursor. A shared draft needs an explicit Send. |
| Attachments | A member publishes a reference. An authorized member with verified bytes may serve it. | Name, size, digest and availability. A missing file does not hide its message. |
| Folder mapping, account, permission, local logs, queue and automation | The device that owns the resource | Only needed availability and status through the appropriate channel. Never copy local paths, vaults, prompts awaiting approval or executable queues as library facts. |

**Example.** A project named Garden has ID P. Windows maps P to a local working folder. A phone can rename P and pin one of its chats without access to that folder. A second PC can map P to its own folder. The existing chat still runs on its original PC. The second PC can read its history. It cannot send a live turn through the phone as a shortcut around host permissions. Removing P leaves the chats ungrouped and the folders intact.

### A join that can resume

The person sees **Connecting**, **Merging libraries**, then an honest progress summary. These steps happen behind that one flow. They do not require another QR per feature.

| Durable step | What is allowed | What happens if the reply is lost |
|---|---|---|
| 1. Phone prepares | Authenticate the invitation, reserve one join ID, lock the agreed scope and roster version. | Resume the same attempt with proof of possession. An unused expired invite cannot create a join. |
| 2. PC prepares | Persist the same proposal, peer binding and resume proof. Consume the invitation once. Keep the prior working link until replacement succeeds. | Return the saved preparation for that verified attempt only. If no usable proof was saved, fail closed and offer a fresh scan. |
| 3. Phone records commitment | Verify the exact PC receipt and expected roster. Persist a pending admission. Serialize competing changes to this roster. | Resend the same commitment. A different scope or identity requires a new decision. |
| 4. PC records commitment | Save membership pending activation and return its receipt. | A duplicate commitment returns the receipt. Do not import or export content yet. |
| 5. Phone acknowledges receipt | Record the matching receipt and issue activation for this membership. | The PC can query the same join after reconnect. Its old private store still works. |
| 6. PC accepts activation | Open an authenticated session with matching active membership on both ends. Make the new link eligible for inventory. | Verify both sides again before transfer. Repeated activation never starts a second import. |

A pending member has no content access. Expose no new data to any member on the strength of a local flag alone. Each side checks the peer's proof, the current roster, scope and session before exchanging records. A delayed packet cannot reactivate a locally cancelled attempt. Record cancellation durably. After a commitment, cancellation removes the pending or active admission through a newer roster decision. Keep the old attempt closed. A timeout alone never proves that the other side rolled back.

Keep accepting local edits during join. Capture a consistent cut of each store and retain changes after that cut. Use a durable map keyed by source namespace, record kind and source ID, with a unique destination per approved match. Stage the join separately. Persist each imported batch with its map and checkpoint in one transaction. Publish the joined view only after validation. A failed import leaves the original view readable. Resume from the saved boundary or explicitly abandon the import. A successful link can still have a pending import.

#### Rules for existing data

1. Preserve stable Mike IDs for matching records. Compare immutable evidence. For two unrelated private sources, a matching string alone is insufficient. Isolate contradictions without overwriting either source. Keep old non-UUID IDs under a typed legacy alias.
2. Import authored project records, including empty ones. Keep local mounts on the owning device. Match across devices only with a known common identity or a reviewed mapping. Identical folder names and salted display hints do not prove a match.
3. Import real local pins once. Keep Windows order where available. Append other positive pins in stable target-ID order for the first merge. Missing legacy pins carry no unpin intent. Do not import phone hints back from Windows. Preserve unresolved project and thread shortcuts locally.
4. Preserve existing parent edges. Hold a missing reference until its parent arrives or report it as unresolved. Never invent a parent from a title. Retain both local drafts. Keep existing hidden entries local.
5. Reject mixed-mode forwarding. Before the first new library record enters a store exported to old peers, isolate old exports by their original scope or pause those links with a clear warning. Never feed shared rows into the unrestricted legacy message queue. Old clients cannot erase fields they do not understand.

### Execution authority

The viewing device, chat host and tool target may be different. Apply these rules in order.

1. **Unconfirmed submission.** Check the same request on its recorded host when reachable. Keep the outcome unknown if evidence is missing or expired. Never submit elsewhere on timeout. Reusing an ID with different content is a conflict.
2. **Unknown or conflicting home.** Show history and drafts. Record the conflict. An imported transcript, a provider sign-in and a matching folder are insufficient proof. Prefer a verified existing host binding or proof from the original local runtime. Two competing claims stay unresolved.
3. **Known local home.** Use the local queue and local policy. The host can keep working offline. A missing required folder blocks that run. Never silently use another directory.
4. **Known remote home.** Send only to that authenticated active member, with an explicit directional grant and a valid host-side project mapping when required. Recheck the target's permissions at execution and after approval. Neither a sync key nor an SSH fallback can replace a denied grant.
5. **Unavailable home.** Keep the history and draft. Offer **Continue as a new chat here** with a new ID, a link back to the source and a clear warning that a previous run may still be active. Carry selected history only. Do not carry a pending command, tool approval, credential or live run. The original chat never changes owner automatically.

Legacy SSH sessions keep their existing route on the originating installation. A copy on another device has history only until an explicit owner is established. A member may ask for a new chat on a remote host. Only that host creates its authoritative ID and records the request outcome. Offline work can start immediately as a new local chat.

### Deletion, leaving and recovery

- **Hide here** changes only this device. **Archive** is shared and reversible. **Delete everywhere** is an explicit, confirmed library action. It creates a durable deletion record. An old replay cannot recreate the same ID. Retain conflicting offline edits separately for recovery. A deletion is never a Stop command.
- While work is active or its outcome is unknown, show deletion as pending on the host. Defer private file cleanup until work is safe and references are gone. Never delete mapped project files. Retain deletion markers until all current replicas have covered them, or require a new snapshot from peers older than the retained history.
- **Disconnect** pauses transport. **Remove device** ends that membership and its live access. Invalidate the local link immediately, cancel affected work under the existing host rules and reject further writes from that membership. A removed member's unsent changes require a reviewed import. Already accepted history retains its author. Existing copies do not vanish.
- Revocation takes effect locally as soon as known. An offline PC cannot know a remote decision instantly. Before resuming, verify the current roster and deny stale sessions. A PC that leaves while offline must refuse the old link locally. Other members show removal pending until the phone learns it.
- **Lost phone or identity proof.** Preserve remaining stores. On a trusted surviving device, offer an explicit recovery into a fresh library with a replacement phone. Warn about missing offline changes. Re-admit other devices individually. Never inherit grants. An unreachable old installation may retain data. A new roster cannot remotely erase it.
- **Database restore with valid identity.** Register a new replica generation and inventory against a known current member before sharing. Do not reuse numeric checkpoints or republish stale records as new edits. If freshness cannot be established, stay in local recovery mode.

### Review cases for the next stage

| Scenario | Required outcome |
|---|---|
| Phone first, PC first, or populated on both sides | Same membership rules. Both sets of chats survive. Same names alone never collapse two projects. |
| QR replay, lost receipt, crash at each durable step, cancellation followed by delayed success | One admission at most. No content before mutual activation. A cancelled attempt stays closed. |
| Offline pin and edit during import, then restart | Keep edits made after the cut. Reapplying a batch creates no duplicate rows or pins. |
| Two PCs with one phone, plus a legacy peer | Relay only inside the approved library. Preserve authorship. The legacy peer receives no new library record. |
| PC unavailable after Send, another screen opens the chat | No second run. Query the original request when reachable. A new local chat has a separate identity. |
| Remove and rejoin, stale backup, conflicting home or lost phone | Old grants and positions remain invalid. Preserve history and resolve ambiguity explicitly. |

#### Example trace

1. Android already has chat A in project P. Windows has chat B in project Q. Both projects are named Garden. Neither profile has joined a library.
2. After one scan the two stores agree on library L. The two project IDs survive. Android still owns A. Windows still owns B. Each list shows both projects with the host label to distinguish them.
3. The phone goes offline. Windows unpins A and the phone renames P. These edits affect different records. After reconnect both lists show the rename and the unpin. Neither chat changes host.
4. Windows submits a turn to A with permission. The phone accepts it and the reply is lost. Windows records the unknown outcome and queries the phone with the original request ID. A history update alone never submits a second turn.

## Part 2. Shared records and merge rules

**Proposal for both stores.** This is the logical data contract. SQLite tables, message encoding and transport limits come later. All records below belong to one `libraryId`. The same authorized set of changes must produce the same shared state after restart, retries, forwarding or out-of-order delivery. Local folders, available files and live connections may differ.

### What travels with a change

| Fields | Meaning |
|---|---|
| `libraryId, schemaVersion, scopeVersion, rosterVersion` | Which library, contract, accepted sharing scope and membership decision apply. Validate against current authority before accepting a new write. A past roster does not grant fresh access. |
| `memberId, replicaId, seq` | Original writer and registered replica generation. `changeId = (replicaId, seq)`. Allocate positive consecutive numbers inside the local transaction for this library. A relay preserves these values. |
| `parents` | IDs of the latest changes this operation depends on. Include the previous local change and the versions actually used by the editor. Keep the dependency graph acyclic. |
| `kind, recordKey, operation, fields, bases` | One typed create, patch, move, removal or resolution. Only the fields listed below are legal. Group related fields into one value. `bases` maps each changed value to the specific earlier versions it replaces. |
| `payloadDigest, originProof` | Bind the original author to the immutable change, including its scope and dependencies. Verification and canonical bytes belong to the protocol. Do not trust a sender-supplied ordering number. |

New entity and replica IDs use UUIDs. A version ID is the change ID that wrote that value. Canonical comparisons use unsigned UUID bytes and positive integer sequence numbers. Text must be valid Unicode. Keep message and draft text exactly as written. Times are UTC epoch milliseconds for display. A local clock, arrival time, SQLite row number or translated label never settles a conflict.

A missing field leaves its value alone. Explicit null clears only an optional value. An absent row in a snapshot never means deletion. An unknown required operation or unsupported field pauses that scope for upgrade. Do not acknowledge it as applied, erase it by writing defaults, or silently fall back to a wider legacy export.

### Portable record catalog

The first column gives the key within the library. Fields in parentheses form one value. All mutable values retain their change IDs. Fields marked optional may be null. Creation facts are immutable unless a rule below explicitly allows an update.

| Record and key | Fields and writer | Merge or display rule |
|---|---|---|
| Project · `projectId` | Creator supplies `createdAt`. Members edit `name` and `archived`. | Empty projects exist. Names need not be unique. Archiving a project hides its section and keeps its chats reachable. |
| Chat · `chatId` | Creator supplies `createdAt` and optional `continuedFromChatId`. Members edit `(title, titleSource)`, optional `projectId` and `archived` independently. | One project at a time. Manual titles outrank automatic and provisional titles. A new user rename can replace a previous user rename. |
| Home · `chatId` | Creating host supplies `homeDeviceId`. A reviewed import may start unresolved. | Require verified evidence to bind. Competing claims block execution until reviewed. Never elect a host by last activity. |
| Parent · `childChatId` | Host supplies `parentChatId` for a delegated chat. | Keep the edge pending when the parent is missing. Reject self-links. Quarantine all edges in a cycle or with competing parents. Show affected chats at top level. A continuation is separate from a child. |
| Chat choices · `chatId` | Member intent `(engine, model?, effort?)` and separate `planMode`. | Keep each model with its engine. A changed preference applies to future turns. Only the host can accept a turn with that choice. |
| Message · `messageId` | Host supplies `chatId, position, role, createdAt, text, attachmentIds[], runId?, requestId?, steering` when a message is complete. | Only final user and assistant content enters history. Attachment order is fixed. Stream fragments, approval prompts and tool traces stay outside it. |
| Text revision · `messageId, changeId` | Members provide replacement `text` and the revision IDs edited. | Keep original and competing revisions. A correction changes the transcript only. It cannot resubmit the message. |
| Run result · `runId` | Host supplies `chatId, requestId, (engine, model?, effort?), startedAt, endedAt, outcome`. | A final outcome is completed, failed or stopped. An unknown outcome is pending verification. Conflicting terminal records require host repair. Keep raw failures and live state local. |
| Pin · `targetKind, targetId` | Members set `pinned` for chat or project. A move names `pinChangeId` and optional `beforeTargetId` of the same kind. | Separate ordered lists for projects and chats. Explicit unpin has its own change. See ordering below. |
| Draft · `chatId, memberId` | Only the named member writes `(text, attachmentIds[])` or clears that version. | Show each device's draft separately. Copying another draft creates a local version. Sending clears only the exact local version accepted by the host. Preserve later typing and concurrent versions. |
| Read position · `chatId, memberId` | Reader advances `throughPosition` over contiguous displayed history. | Take the maximum per member and across members for shared read progress. A late gap cannot be marked read by jumping over it. |
| Unread marker · `chatId` | Members set or clear `markedUnread`. | A manual mark stays until a read or explicit clear that saw it. A newer message beyond shared progress still counts as unread. |
| Attachment · `attachmentId` | Author supplies `(displayName, mediaType, byteCount, sha256)`. | Immutable metadata. Use only a safe base name. Bytes transfer separately. Track local missing, fetching, verified or failed state. Only verified bytes may open. |
| Memory · `profile` | Members write the full `profileText` with base revision IDs. | Keep the existing Markdown as one value in this version. Do not infer fact identity from line numbers. Require review of competing profiles before using them. |
| Defaults · `defaultEngine` or `engineDefault, engine` | Members set `engine` or `(model?, effort?)` per engine. | Only these preference keys travel. Preserve unsupported choices for display. Ask for a supported choice before execution. |
| Deletion · `kind, id` | Confirmed removal of a project or chat records `deletedAt` and the deletion change ID. | Permanent for that ID. A recovery creates a new ID. A deleted project cannot delete a chat or files. |

**Local only.** Keep mounts, folder paths, native threads, parked threads, engine catch-up, pending model switches, queue payloads, request details, approval state, account files, keys and grants outside these records. Keep memory enablement, learning, schedules, backups, usage, automation, device knowledge, notification settings, keyboard, window layout and presentation filters local. Link keys and membership changes use the separate join protocol. Shared text and files can themselves contain private information. Include that scope in the join notice.

**Derived locally from the same shared values.** Compute message count, pin order, unread state, child groups and attachment references. For the default recent list, use the greatest final message time in each chat, falling back to creation time, then ascending chat ID for ties. Use descending activity and ascending project ID for projects, including empty ones. Use the same grouping and pin lists by default on both devices. A local filter may temporarily narrow that view.

### Map existing fields into the shared view

- Import each confirmed Mike session and message once through the Part 1 map. Preserve public message text only. Never copy the injected prompt, tool payload, diagnostic log or local attachment path as the user's message. For old messages without a known request or run ID, leave those references empty.
- Map a pending generated title to provisional. Import a known user title as manual. Treat a legacy title of unknown origin as protected from automatic edits. An automatic title update cannot retire a manual or protected title. Translate legacy revision numbers into import evidence only. Never compare them with new replica sequences.
- Use a local folder or SSH binding to suggest a project during migration. A reviewed mapping gives the shared project ID. Keep execution bindings local. Map desktop pin order and Android chat or project keys only after the targets have identities. A display hint never counts as a second pin.
- Import legacy read times conservatively. Advance only through messages known to have been displayed. If several messages tie at the time boundary, leave the ambiguous ones unread. Keep an existing manual unread mark. Do not create activity for a rename, pin or download.
- Keep the original engine, model and effort as historical evidence where known. Never invent missing run history from the current engine choice. Unsupported defaults stay visible. Project changes do not change the choices for a running turn.

### How two stores reach the same result

1. **Validate first.** Check library, origin, allowed writer, field types, references and scope. Verify that the same change ID has the same content. Ignore exact duplicates. On conflicting content for one ID, isolate both versions and their dependents, flag the replica and rebuild affected views from trusted facts. Never let the first packet decide.
2. **Wait for dependencies.** Save a pending change when a parent or a required creation record is missing. Ask for the gap or a verified checkpoint covering it. Do not advance past a hole. Reject cycles, invalid references and cross-library edges. Optional links such as a missing project may render unresolved.
3. **Compute a stable order.** Height is one plus the largest verified parent height, starting at one with no parents. Compare `(height, replicaId, seq)` in that order. This puts dependencies before their effects and breaks ties without a shared clock.
4. **Merge each value separately.** Each edited value names the exact earlier versions it replaces. These must be dependencies for that same value. A create has an empty base. Keep an edit's base separate from any extra dependencies acquired before saving. Keep all versions that no accepted edit of that value has replaced, including through a chain of replacements. These are its current heads. Receiving a newer packet while typing never silently changes the base of the edit. A dependency for delivery alone cannot discard a value the editor never saw.
5. **Resolve from the whole set of heads.** Equal content can display once while keeping all source IDs. Apply the table below to distinct concurrent values. A resolution is an ordinary edit naming every version the person reviewed. If another edit arrives later with an unseen base, preserve it too.
6. **Commit atomically.** Save accepted changes, new heads, derived indexes and covered positions together. Only then publish and acknowledge. Receiving or replaying changes cannot create a fresh outbound edit. Keep the original change ID when sending it onward.

| Concurrent values | Result |
|---|---|
| Different fields | Keep both. A title change and a move do not overwrite each other. |
| Project name, chat project or two manual titles | Display the head with greatest stable order. Keep the alternative in history with a restore action. Automatic titles cannot replace a manual title. Among automatic titles prefer final over provisional. |
| Message edits | Display the last common base with a conflict indicator and both candidates. For several common ancestors use the greatest stable order. If there is no shared text base, show the alternatives without choosing one. |
| Memory profiles | Keep both for review. Suppress disputed profile input until resolved. Pause automatic consolidation while disputed. Keep an oversized import for review outside the active profile. Current limits are 8,000 UTF-16 code units for a profile and 400 for an appended fact. Never truncate. |
| Draft changes to one slot | Keep both until the editor chooses. A stale clear cannot erase later text. If the clear competes with nonempty text, display the text and keep the clear in history. Different device slots never compete. |
| Engine choices, plan mode or defaults | Show the competing choices and require selection before a turn that depends on them. No automatic switch to a different provider or account. |
| Archive and unarchive, mark unread and clear | Concurrent true wins. A later explicit false that covers all current heads clears it. |
| Pin and unpin | Concurrent unpin wins. Pinning again after seeing the unpin starts a new pin instance. |
| Deletion and any edit | Hide the deleted ID. Keep conflicting content for explicit recovery. Ignore later stale replays. Never run a command or remove a workspace because a deletion arrived. |

Deletion applies before display. A deleted project makes its chats ungrouped. A deleted parent leaves surviving children at the top level. A deleted chat hides its messages, pins, drafts and results. Preserve pending work and its outcome lookup until the host is safe. Manual hiding on one device never emits a deletion. A file remains while another live reference, pending transfer, run or recovery item needs it. Removing a memory profile uses an explicit empty revision and the memory conflict rule.

### Stable ordering

**Messages.** At first join, agree on one deduplicated history cut per existing chat. Freeze its prefix in ascending `(createdAt, canonicalMessageId)` order. Map legacy aliases before comparing IDs. Give those messages positions `(0, ordinal)` starting at one. New chats start with an empty prefix. The verified home allocates increasing positions `(1, ordinal)` in the same transaction that records a final message. Include writes during import once, after the cut. Never insert a late import by renumbering a published prefix. Append reviewed additions through the home or hold them for repair. Compare positions lexicographically. Adding another device to an established library preserves its existing positions. An edit keeps its position. Different messages claiming one position require repair. Never sort by local insertion order.

**Pins.** Use the agreed first-join order from Part 1 as the initial list. Give imported pins stable instance IDs in that order. For each target find its current pin heads. If any is an unpin, exclude the target. Otherwise the greatest head identifies its active instance. Keep surviving imported instances in the initial order and append new instances in ascending stable order. Replay moves in ascending stable order for the active instance only. Remove the target from the list and insert it immediately before the named target, or append if that target is absent or null. Ignore a self-move. A destination refers to the target ID, so it can be found after a re-pin. A source refers to one pin instance. Moving an old instance never moves a new one. Filter archived, deleted or locally hidden rows only after computing the shared order. Recompute from the agreed base when an earlier move arrives.

**Checkpoints.** A snapshot needs more than displayed values. Keep version heads, revision ancestry needed for recovery, pin instances and ordering history, deletion markers, generation IDs, heights and covered ranges. Keep any move that could affect a late replay until a safe common cut is established. Require a fresh snapshot for replicas behind retained history. No compaction is safe solely because a wall-clock deadline passed.

### Examples for both implementations

| Starting point and disconnected changes | Expected shared result |
|---|---|
| One chat. Android renames it Garden. Windows moves it to Q. | Garden in Q. Host and native folder unchanged. |
| Both edit reply M from version 1. Android changes its own edit again before reconnecting. | Keep the last Android edit and the Windows edit. A resolution that names both leaves one head. |
| Pins A, B, C. Android moves C before A. Windows unpins A. | B, C. The missing destination sends C to the end. |
| Pins A, B, C. One side moves A before C. The other unpins A and pins it again. | B, C, A. The old move refers to the retired instance. |
| A user marks a chat unread while the other device reads through position 7. | Progress reaches 7 and the marker stays. Reading after observing that mark clears it. |
| A draft is sent on the phone while the PC edits its own draft. | Clear only the accepted phone version. The PC draft remains editable. |
| Delete a chat while a reply finishes offline. | Keep the deletion visible in recovery and preserve the reply there. No automatic restore or second run. |
| Deliver the same event twice, then a stale earlier event. | One effect. A missing dependency waits for repair. Contradictory bytes under the same ID block that change. |

## Part 3. Sync protocol

**Proposed version 2.** A change from Part 2 may arrive more than once. Each store applies it once. No sync frame can start a run, invoke a tool, accept an approval or grant account access.

### What the user sees

- **Connecting** covers identity checks. **Merging libraries** covers the initial import. Keep the current library usable. Show committed record progress and a separate attachment count.
- **Last synced with this PC** refers to a completed exchange with that peer. A phone can be current with PC A and still be waiting for PC B. Show when each was last verified.
- **Needs review** counts conflicts with saved alternatives. **Sync blocked** names the gap, version, identity or storage problem. Preserve the last good copy. Missing file bytes do not block chat text.

### Transport and compatibility

Reuse the pinned Windows TLS 1.3 listener. Android opens a two-way connection directly or through its trusted SSH tunnel. Live control uses a separate connection so a file transfer cannot block Stop. Disable early data for sync. See [TLS replay considerations](https://www.rfc-editor.org/rfc/rfc8446.html#section-8).

Offer only `mike-sync/2` in ALPN for full sync. In `ChatSyncServer.serve`, dispatch on the negotiated value **before** the existing `readUTF()` call. The client closes on a missing or different selection before sending any frame, ticket or credential. A version 2 link never retries as version 1.

Existing history pairs keep their old framing on separate connections until the user accepts the new scope. Before activation, isolate or pause every legacy export that might send newly shared rows, including background jobs and other paired PCs. Verify isolation before inserting the first new row. Report limited sync on older links.

### Frame format and limits

Prefix each frame with its unsigned four-byte big-endian length, excluding the prefix. Encode one deterministic CBOR map with text keys per frame. Follow [RFC 8949 section 4.2.1](https://www.rfc-editor.org/rfc/rfc8949.html#section-4.2.1). Reject duplicate keys, indefinite lengths, invalid UTF-8, floats, trailing bytes and unknown required fields. UUIDs use 16 bytes. SHA-256 digests use 32 bytes. Sequence numbers start at one and fit positive signed 64-bit integers. Zero denotes an empty prefix. Rotate the replica before exhaustion.

| Proposed limit | Rule |
|---|---|
| 1 MiB per frame, 16 KiB before authentication | Check before allocation. Close on zero or excessive length. No compression in version 2. |
| 32 nesting levels and 4,096 values per frame | Bound decoding. Page inventories, manifests and proofs. |
| 128 changes per batch and 256 KiB per chunk | Stop at the first count or byte bound. Transfer an oversized change as a verified object. Never truncate text. |
| Four in-flight data frames and 2 MiB per direction | Honor both limits. Reserve control capacity for receipts, gap requests and errors. Return flow credit separately from apply progress. |

Use the smaller limits offered by the two devices. Declare object lengths, check overflow and available quota, and stream into private storage with bounded memory. Reject unsupported sizes with an actionable error. These limits need measurement on Android and Windows.

### Trust and proof of origin

The phone holds a protected roster signing key. Each member holds its own protected signing key. Bind the public keys to member IDs and authorized replica generations in the roster. Keep TLS pins, signing keys, link credentials and live control grants distinct.

Use [COSE Sign1](https://www.rfc-editor.org/rfc/rfc9052.html#section-4.2) with [ESP256](https://www.rfc-editor.org/rfc/rfc9864.html#section-2.1), P-256 with SHA-256, algorithm −9. Require the algorithm and key ID in the protected header, an attached payload, empty external AAD and no unprotected fields. Select the verification key from the trusted roster.

Encode `["mike-sync/2/change", body]` using the deterministic encoding above. The body includes every Part 2 change field except `payloadDigest` and `originProof`. Hash exactly those bytes for the payload digest. Sign the same bytes as the COSE payload. Verify before comparing digests. Duplicate detection compares content because signatures can differ. Use distinct purpose strings for join, handshake, roster, import and checkpoint records. The phone can read the data it relays as a library member.

#### First scan and lost replies

1. Windows displays its endpoint, public key pin, invitation ID and random 32-byte single-use ticket in the QR. Expire unused tickets after three minutes. Show scope beside the code. Never encode a reusable credential or personal content. Android verifies the pin before disclosing the ticket.
2. Exchange fresh nonces and proposed keys. Bind the invitation ID, PC pin, both device keys and identities, roster key, proposed members, library, link, join ID, scope, versions and nonces to one signed proposal. Both sides prove possession of their keys. The PC verifies the invitation. An existing phone checks its saved roster and shows the new member before admission.
3. Use Part 1's durable steps. The phone sends `JOIN_PREPARE`, receives `PREPARED`, sends `JOIN_COMMIT`, receives `COMMITTED`, sends `ACTIVATE` and receives `ACTIVE`. Each response identifies the join and proposal digest. Consume the ticket atomically with PC preparation. Persist decisions before replying. Pending members have access only to their join exchange.
4. On reconnect, `JOIN_STATUS` uses the saved join ID with fresh proof from the bound keys. Return the last durable step only for that proposal. Never reuse the ticket to recover. Reject a changed proposal or cancelled attempt. After activation open a normal authenticated session before inventory.

#### Every connection after joining

1. Android sends `HELLO` with versions, required features, limits, fresh nonce and opaque link ID. Windows replies with `CHALLENGE` carrying its nonce, offer, selection and fresh session ID. No roster contents, titles, history or cursors yet.
2. Both send role-specific `PROOF` messages covering both offers, selected version and features, both nonces, session ID, pinned server key, identities, link, library and last known scope and roster versions. Verify the best common selection and the keys already bound to the link. Refuse an incompatible requirement.
3. The phone checks membership before releasing a signed `ROSTER` chain to an authorized but stale PC. Each version binds its predecessor digest, active members, replica and key bindings, retirements and scope. Reject rollback and conflicting digests for one version. Both send `READY` for the same roster digest, scope, replica generations and session. Until both validate, allow only handshake and repair traffic.
4. Each reconnect replaces the previous session for that link. Fence old workers from committing, including jobs crossing foreground and background. A roster or scope change closes the data window until agreement resumes. Check access on receipt and inside the commit boundary.

For planned key rotation, require the old and new keys to prove the transition and the coordinator to certify it. Retain the old public key and its final accepted sequence and digest for history. Route key loss, an unproved change or roster rollback to Part 1 recovery. Unpair invalidates the link. Never trust a removed peer's timestamps to establish when a change was made.

### Data frames and coverage

After `READY` each frame includes `version, type, sessionId, frameNo, libraryId, scopeVersion, rosterVersion, linkId, fromReplica, toReplica, body`. Replies include `replyTo`. Number frames separately per direction starting at one. Reject stale sessions, wrong generations or directions and unexpected frame numbers. A retry uses a new frame number and the original change ID.

Coverage maps each **origin replica** to the last consecutive sequence durably applied or covered by a verified baseline. An absent origin starts at zero. Bind every prefix to its contents. Start with SHA-256 of the deterministic CBOR array `["mike-sync/2/prefix", libraryId, origin]`. At step n hash the encoded array `[previousDigest, n, payloadDigest]`. Persist the chain with the changes. Different digests at the same position require repair.

| Frame | Required body and effect |
|---|---|
| `SUMMARY` | Exchange ID, baseline ID, frozen applied vector with prefix digests, earliest retained ranges and logical state digest. Page large summaries with an index, count and overall digest. |
| `WANT` | Exchange ID and inclusive ranges by origin, bounded by the sender's offer. Include missing dependencies from other origins. |
| `BATCH` | Exchange ID, batch ID and signed changes or object descriptors. Send parents first when possible. Preserve the original author, body and signature on relay. |
| `CREDIT` | Data frame number from this session. Release its reserved bytes and frame slot once, after processing or bounded staging. Ignore duplicate returns. Never advance coverage. |
| `STAGED` | Transfer ID and verified chunk ranges saved locally. Allows resuming the transfer. The sender still needs `CREDIT` to reclaim the frame slot. |
| `APPLIED` | Exchange ID, consecutive positions and prefix digests actually committed by this receiver. May repeat. |
| `NEED_BASE` | Origin, unavailable range and reason. Request a verified baseline. Never skip the range. |
| `BARRIER`, `MATCH` | Exchange ID, baseline ID, agreed cut and logical state digest. Confirm both stores cover the same cut with identical results. |
| `CHANGED` | Offer of later positions. Coalesce bursts. A notification carries no acknowledgement. |
| `ERROR` | Code, exchange or object ID, safe reason and retry class. No raw frames, user text, paths or keys in diagnostics. |

**Compare shared state.** At a cut that includes all dependencies, sort portable records by kind then canonical key. Hash a deterministic CBOR array with the library, schema and scope header, records, sorted head IDs and content digests, conflict candidates, ordered pins, message positions, unresolved links and deletion markers. Exclude local data, receipt times, file availability and signatures. Exclude hidden recovery content from the shared view on every device. Include its deletion markers. A matching count alone cannot establish convergence.

### First import and replica rebuild

1. **Capture both sources.** Each store captures a consistent cut and starts tracking subsequent writes at the same durable boundary. Private sources use a source namespace, import ID and local position. Shared stores use their current vector. Persist the cut IDs. Keep local editing available throughout transfer.
2. **Agree on identity.** Exchange paged `INVENTORY` records with typed IDs, immutable evidence and digests. Apply Part 1 matching rules. The phone offers an `IMPORT_PLAN` with both cuts, ID map, pin order, message prefix and unresolved items. Both verify and sign its digest. Preserve established IDs and positions. A new plan needs separate staging. Never attribute a legacy import to a device that did not sign it.
3. **Offer a baseline.** A signed `MANIFEST` binds library, roster, scope, snapshot ID, schema, cut, mapping digest, ordered page hashes, sizes, page count and logical digest. Page the manifest if needed. For the first join use the jointly approved plan and signed sources. For recovery use a coordinator-certified checkpoint with covered origin prefixes. Preserve signed changes where available. A checkpoint attests historical state and confers no new rights.
4. **Stage and verify.** `GET_PARTS` requests missing indexes. `PART` identifies the manifest, index, offset, length, digest and bytes. Verify each against the manifest and persist progress. Reject overlaps, conflicting duplicates, surplus bytes and wrong scope. Resume only with fresh authentication and the same verified manifest. Keep the old library readable. Preserve Part 2's heads, ancestry, moves, deletion markers and prefix evidence.
5. **Publish once.** Validate all pages, references or explicit unresolved edges, coverage and the logical digest in a shadow view. Retain unsent work with its original IDs. Translate private edits since the cut once using a durable source-position map. Hold ambiguous items for review. In one short transaction apply the last local tail, switch the active view, commit maps and coverage and record the import receipt. A crash leaves the old view or the validated new one. A retry finds the saved receipt.
6. **Catch up.** Both stores advertise the published baseline and request changes beyond it. A local publish makes no claim about the other side. First join is current only after the shared barrier.

After database replacement, register a fresh generation and preserve trustworthy unsent changes separately. Never reuse an old generation's cursor. Give a new member a scoped baseline without private recovery copies or deleted payloads. The certified prefixes and deletion markers cover omitted history. Never send an old payload to fill a deliberately excluded range.

### Incremental sync and reconnect

```text
Android                               Windows
   |--------- SUMMARY A:8 W:3 ---------->|
   |<-------- SUMMARY A:6 W:4 -----------|
   |--------- WANT W:4 ----------------->|
   |<-------- WANT A:7..8 ---------------|
   |--------- BATCH A:7,A:8 ------------>|
   |<-------- BATCH W:4 -----------------|
   |<-------- APPLIED A:8 ---------------|
   |--------- APPLIED W:4 -------------->|
   |<------- BARRIER A:8 W:4 ----------->|
   |<------- MATCH same state ---------->|
```

A and W are origin replicas. Requests and replies may cross. Each round freezes two offers that include all their dependencies. The target is the per-origin maximum of those vectors. Check the smaller common prefix for each origin against the longer log, requesting proof or a baseline where needed. Compute the barrier digest at the agreed cut, even if writes have since arrived. Each side records success only after validating the other side's matching barrier and confirmation. Immediately offer later changes in the next round.

**Receiver.** Stage out-of-order items by original ID. Check authorization, origin, digest, dependencies and writer rights. Apply only the next consecutive item per origin with all parents covered. After each advance reconsider pending items across origins. Commit effects, deduplication keys, heads, prefix digests and coverage together. Only then issue `APPLIED`. For a verified duplicate return current coverage. Bound pending storage by credit and quota. Ask for gaps before accepting more dependent items. Other independent origins can progress.

**Sender.** Accept receipts only from the authenticated receiver in the current exchange. Verify each position and digest against the offered cut or previously verified prefix. Ignore older matching receipts. Reject impossible advances or wrong digests. After reconnect compare fresh receiver coverage with saved progress. Investigate a regression as a possible restore. Socket writes, timeouts, empty batches, file receipts and returned credit never prove application.

**Lost receipt.** If Windows commits A:7 and disconnects before replying, its next summary covers A:7. If the phone repeats A:7, Windows verifies the duplicate without applying it again. If A:8 arrived first, Windows holds it and reports six until A:7 arrives and both commit.

**Multiple PCs.** The phone acknowledges PC A for itself only. It later offers the same origin and sequence to PC B. No transitive acknowledgement or legacy forwarding. On removal, the coordinator signs the last prefix it had accepted for the retired origin. Other members verify old history against that cut. Hold work beyond it for review. Revalidate an active offline writer against the current roster. A changed scope requires new agreement and inventory before delivery.

Keep the change log in the first implementation. Prune only with a verified checkpoint that covers every dependency and either confirmed coverage by all current members or a requirement for lagging devices to rebuild. A timer cannot prove a peer has a recovery path.

### Files, scheduling and failures

Use the manifest and chunk path for large changes and attachments. Bind purpose, object ID, length, SHA-256, chunk layout and owner reference. A large change enters coverage only after full validation and application. File bytes may follow the text. Check the current shared reference before transfer and final publication. Verify the full digest before making a file available. Failed downloads leave retryable placeholders. Stop when authorization ends. Never accept a remote path or expose a folder browser through sync.

Prioritize revocation, errors and gap repair, then chat changes, then bulk files. Alternate directions fairly. While in front, wait for `CHANGED` or heartbeat traffic. On Android background entry, checkpoint work and resume in bounded scheduled jobs. Avoid simultaneous writers for one link. Changing between direct and SSH transport keeps the same identities and coverage.

| Condition | Required action |
|---|---|
| Network loss or process death | Reconnect with capped backoff and jitter. Authenticate again, compare summaries and request missing parts. |
| Expired invitation, invalid proof, changed pin or removed member | Close and stop automatic retries for this condition. Offer explicit repair. Never downgrade. |
| Unsupported schema, scope or required operation | Pause this exchange. Preserve pending work and identify the device needing an update or scope decision. |
| Bad digest or conflicting content for one ID | Isolate the item. Check the common prefix and request verified repair. Stop repeated identical failures. |
| Disk full | Withhold receipts for uncommitted changes. Stop bulk transfer, keep the previous view and resume when space returns. |
| Same coverage but a different shared digest | Compare per-kind digests at the same cut. Rebuild local derived state and verify again. Preserve both copies if disagreement persists. |

Before shipping, test the actual codecs, key storage, TLS negotiation, SQLite crashes, upgrades and a real phone with two PCs. Keep the paused library experiment outside this baseline.

## Part 4. State machines

**Design only.** Keep five independent answers for each device. Has it joined? Can we talk now? Which library changes match? Which files can I open? What did the host do with my request? A standalone installation starts with an editable private library and no peer workers. Either side can be the first to hold data.

### One rule for all transitions

Use a pure reducer in `:core`. It takes a saved state and a typed event and returns the next state, writes and effects. Android and Windows use the same rules. Keep transport in `:remote`, transactions in `:workspace` and `:store-jvm`, and scheduling in `:app` and `:desktop-app`. Expose the Windows view through `:node-contract`. Keep phone actions behind `:device-tools`.

- Serialize decisions for one key. Check the expected state revision in the transaction. Order roster changes and initial library publication at library level. Two links can receive data together. They must use the same unique change IDs and recheck dependencies under the store lock. Never hold a transaction open for network, user input or hashing a file.
- Save state, effects that require recovery and their stable IDs with the affected records before replying. After a crash, reload facts and reconcile unfinished effects. Only retry safe reads and idempotent protocol steps. A recorded intent to run a tool is never proof that it did or did not run.
- Each worker carries a local ownership epoch. On replacement, invalidate it before starting its successor. Check the epoch, peer, link, current rights, roster, scope, both replica generations, session and operation ID again at commit and before releasing data. For pending joins use the bound proposal instead. Drop stale callbacks, including timers and failures. A late close cannot close a newer session.
- Rows below describe successful guards. Comma-separated states mean any one of them. Unlisted transitions have no effect. A valid repeated request gets its saved receipt after fresh authorization. Wrong identity, conflicting bytes, lost rights and unsupported versions follow the failure rules in Part 3. Never treat them as ordinary retries. Local edits continue during every wait.

### 1. Enrollment

Key by join ID and proposal digest. Track the two durable journals separately. The phone coordinates admission for both phone-first and PC-first users. Windows shows the invitation in both cases. Existing links keep working within their prior scope until replacement. Store a closed attempt as a tombstone so delayed success cannot recreate it.

#### Phone journal

| From | Event | To | Guard and effect |
|---|---|---|---|
| Idle | Scan | Checking | Verify the invitation and show the proposed library, members and scope. |
| Checking | Consent | Prepared | Verify both proofs, reserve the roster version, save the proposal and send `JOIN_PREPARE`. |
| Prepared | PC prepared | Committed | Validate `PREPARED`, commit pending admission and send `JOIN_COMMIT`. |
| Committed | PC committed | Activating | Save `COMMITTED` and the activation decision. Send `ACTIVATE`. |
| Activating | PC active | Active | Verify `ACTIVE` or equivalent saved status. Enable normal handshake only. |
| Checking, Prepared | Cancel | Closed | Record cancellation and notify the PC if bound. Release the reservation. |
| Committed, Activating, Active | Remove | Closed | Fence access and issue a newer roster decision. Cancel after commitment uses this path. |

#### Windows journal

| From | Event | To | Guard and effect |
|---|---|---|---|
| Idle | Invite | Offered | Show scope and create one expiring ticket. |
| Offered | Prepare | Prepared | Check ticket and agreed proposal. Consume ticket with the durable binding and reply `PREPARED`. |
| Prepared | Commit | Committed | Verify phone commitment and save receipt before `COMMITTED`. |
| Committed | Activate | Active | Verify the matching activation and reply `ACTIVE`. Await a fresh handshake. |
| Offered | Expire | Closed | Invalidate the unused ticket. |
| Offered, Prepared, Committed, Active | Leave | Closed | Deny the old link locally. Save a pending notice if the phone is away. |

A local cancellation or a verified remote cancellation closes that attempt on the receiving side. A leaving PC may deliver a signed leave notice on a restricted control path with fresh proof, even when normal sync is disabled. Allow only its own removal and receipt. A new scan creates a new attempt. Resolve any pending roster decision first. On restart discard unconsumed invitations and recheck unfinished proposals. If either side has committed, offer explicit removal instead of letting an abandoned join lock admission forever.

**Resume.** On a lost reply use `JOIN_STATUS` with fresh proof. If the PC has saved the expected step, consume its receipt. If it is one step behind, resend the same decision. If the PC never saved a binding, close that uncommitted attempt and scan again. Never resend a ticket for recovery. A missing committed record, conflicting proof or impossible gap blocks for recovery. Expiry applies only to an unused invitation. A pending commitment survives every timeout. No content or live grant crosses a pending join.

### 2. Connectivity

Key by link and channel. The table describes sync. Android owns dialing. Windows waits for an incoming connection and enters negotiation after selecting the protocol. An invitation uses its own restricted exchange. The live channel has separate rights and can be down while sync is ready.

| From | Event | To | Guard and effect |
|---|---|---|---|
| Offline, Backoff | Eligible | Opening | Active membership, allowed route, worker lease and retry deadline met. Dial or accept. |
| Opening | Transport verified | Proving | Pin and protocol match. Exchange fresh handshake proofs. |
| Proving | Mutual ready | Ready | Both proofs and `READY` agree on the current roster, scope and session. Start reconciliation. |
| Opening, Proving, Ready | Transient loss | Backoff | Fence the session. Retain durable progress. Schedule one retry if eligible. |
| Opening, Proving, Ready, Backoff | Yield | Offline | Route change, worker handoff or job end. Release the lease and close the old transport. |
| Offline, Opening, Proving, Ready, Backoff | Disconnect | Paused | Save the user's pause. Suppress scheduled reconnects. |
| Paused | Resume | Offline | Clear the pause. Recheck eligibility. |
| Offline, Opening, Proving, Ready, Backoff, Paused | Trust failure | Blocked | Stop data and automatic retries. Preserve any user pause. |
| Blocked | Repair | Offline | Require verified repair or compatible upgrade. Honor a saved pause before dialing. |
| Offline, Opening, Proving, Ready, Backoff, Paused, Blocked | Revoke | Closed | Fence both channels, end peer grants and invalidate timers. |

**Scheduling defaults to test.** Use monotonic time for elapsed deadlines. Give opening and proof 15 seconds each. After 30 seconds of silence send a heartbeat and allow 15 seconds for a response. A silent peer is unavailable. A healthy heartbeat does not prove transfer progress. After 60 seconds without requested data or a progress response, end the stalled exchange and compare fresh summaries. Long local checks report bounded progress. Do not restart the deadline for repeated identical progress.

**Crossing a boundary.** Leaving Ready ends the replication session and interrupts transfers from this source. Revocation takes priority over ordinary loss. Close the affected link and replication key even if they were waiting. If a user pauses during a repair, keep the pause flag until explicit resume. A new Ready event wakes a waiting exchange. If a local repair finishes while the channel is already ready, request a fresh handshake so the exchange cannot miss its wake-up.

Use jitter between half and all of `min(60 seconds, 2^attempt seconds)`, starting at attempt zero. Reset after a successful exchange or 60 healthy seconds. A new viable route may wake a wait once. Keep one timer per owner and key. Recompute waits after restart. Never turn a clock change into proof of freshness.

**Handoff.** On background entry release the foreground lease and close live viewing. Schedule bounded sync only for enabled peers. Use up to the existing four-minute background budget, ending earlier on job cancellation, no eligible work or system limits. Persist each completed unit as it finishes. A background failure yields to the scheduler. On foreground return fence the job and take a new lease. A late job completion cannot clear the new lease. On process start restore pause and repair decisions, discard sockets and timers, and begin eligible links offline. A paused, blocked or closed link stays that way.

### 3. Library replication

Key by library, peer link and replica pair. Keep the last verified cut and time separately from this round. All network events require a ready sync session. A verified local transaction can survive a disconnect. A stale worker cannot publish a staged view.

| From | Event | To | Guard and effect |
|---|---|---|---|
| Waiting | Ready | Comparing | Recover the import receipt, staged manifest and local tail. Compare scope, generations and coverage. |
| Comparing | Baseline needed | Inventory | First join, certified rebuild or missing log range. Preserve unsent work. Capture cuts and enable tail tracking together. |
| Comparing, Inventory | Plan verified | Staging | Both agree on the same import or checkpoint. Resume only matching verified pages. |
| Staging | Pages complete | Validating | Check manifest, identities, references, logical digest and legacy isolation in a shadow view. |
| Validating | Publish | Comparing | Recheck authority, plan and source revision. Commit view switch, translated tail, maps, coverage and receipt together. Announce the baseline. |
| Comparing | Offers verified | CatchingUp | Compatible baseline and common prefixes. Freeze the target cut and request missing ranges in both directions. |
| CatchingUp | Gap | CatchingUp | Stage within quota and request parents. Advance only committed prefixes. |
| CatchingUp | Range unavailable | Inventory | Verify `NEED_BASE`. Retain edits and request a certified checkpoint. |
| CatchingUp | Covered | Verifying | All target dependencies covered locally. Compare barriers at the frozen cut, even for an empty exchange. |
| Verifying | Match | Current | Verify peer barrier and confirmation for this round. Save the cut and verification time. |
| Current | More work | Comparing | Local write, peer offer or periodic check starts another round. |
| Comparing, Inventory, Staging, Validating, CatchingUp, Verifying, Current | Session ends | Waiting | Keep verified partial work. Discard round receipts that were never committed. |
| Comparing, Inventory, Staging, Validating, CatchingUp, Verifying, Current | Unsafe | Blocked | Storage failure, fork, restore suspicion, unsupported data or failed isolation. Record the reason and repair requirement. |
| Blocked | Repaired | Waiting | Verify the specific fix. Reauthenticate and compare before continuing. |
| Waiting, Comparing, Inventory, Staging, Validating, CatchingUp, Verifying, Current, Blocked | Revoke | Closed | End this peer's work. Preserve already published history and isolate its unpublished staging. |

**Concurrent edits.** Set a durable dirty marker whenever local coverage advances. Queue peer hints during a round. On match, compare the saved cut with current coverage in the same transaction. If either side has more work, take the next round immediately without displaying a false idle state. A lost hint is repaired by exchanging summaries every 60 seconds while ready in front, and on every reconnect. Conflicts with preserved alternatives can match and still need user review.

**Crash and repair.** Resume nonterminal rounds from Waiting. A saved publication receipt rules out a second import. Reuse cuts and verified pages only under the same authorized plan. If one peer has published and the other has not, finish the pending plan using its saved manifest before ordinary exchange. A digest mismatch triggers one local rebuild and comparison at the same cut. Continued disagreement blocks publication. A changed scope fences the old round and requires new agreement. A restored replica starts a new generation under Part 1 recovery.

### 4. Attachments

Key by library, object ID and expected digest. Track references separately from the bytes. Select one authorized source at a time. A verified local copy can satisfy several references after individual access checks.

| From | Event | To | Guard and effect |
|---|---|---|---|
| Known | Needed | Queued | A current shared reference needs local bytes. Check available space and policy. |
| Queued | Source ready | Receiving | Verify the manifest and source. Request missing ranges only. |
| Receiving | Chunk | Receiving | Verify the range and persist bytes before recording it as staged. |
| Receiving | Complete | Checking | All ranges present. Verify full length and digest. |
| Checking | Verified | Available | Recheck rights and a live reference. Publish immutable bytes before marking the object available. |
| Receiving, Checking | Interrupted | Queued | Keep verified ranges for the same manifest. Recheck them after restart. |
| Queued, Receiving, Checking | Failed | Unavailable | Record missing source, size limit, corruption or storage pressure. Isolate suspect bytes. |
| Unavailable | Retry | Queued | Source, space or policy changed, or user requested retry. Never reuse corrupt ranges. |
| Available | Bytes lost | Queued | Keep the message visible with a placeholder. |
| Known, Queued, Receiving, Checking, Unavailable, Available | Last reference gone | Detached | Cancel requests and fence late publication. Respect local recovery and active run references before cleanup. |

On restart, verify any bytes published before a crash but missing their database receipt. A receipt without valid bytes needs recovery. A source losing access interrupts its transfer even if another member can supply the file. Recheck rights before switching. Detaching ends this reference lifecycle. A new reference starts at Known. File status does not advance chat coverage. A large change carried as an object still blocks its own origin until applied.

### 5. Live execution

Sync never feeds events into the host's command queue. Use the separate [live protocol](CONNECTED_NODES.md). Local work uses the same host decisions without a network requirement. Remote work needs current directional rights, a verified home, a valid project mapping when required and a ready live channel. A viewer may subscribe with read access alone. Refresh a missing event sequence from a host snapshot.

#### Requester

Key by home, chat and request ID. Bind the payload digest before sending. Watching is independent of sending. A person can open a second screen without creating a request.

| From | Event | To | Guard and effect |
|---|---|---|---|
| Draft | Send | Submitted | Explicit user action. Save the ID and payload binding before the first dispatch. |
| Submitted | Accepted | Tracking | Save the matching host receipt and queue or run ID. |
| Submitted | Rejected | Rejected | Host proves refusal before acceptance. Keep the draft. |
| Submitted, Tracking | Lost evidence | Unknown | Lost reply, restart or stale live view. Keep last known facts. Query the same host. |
| Unknown | Located | Tracking | Verified active request and matching payload. Resume watching. |
| Unknown | Refusal proven | Rejected | Host supplies a durable rejection for this request. |
| Tracking | Stop | StopPending | Send a targeted Stop for the known run. Keep local Stop on the host available. |
| StopPending | Lost evidence | StopPending | Display **Stop not confirmed**. Query that run when authorized. |
| Submitted, Tracking, Unknown, StopPending | Final proof | Finished | Record the verified outcome for this request. A normal completion may win the Stop race. |

After 15 seconds without a submission or Stop receipt, take Lost evidence. A Stop receipt alone keeps StopPending until the host reports a terminal result. If the host still reports running, keep showing the pending intent and allow explicit targeted Stop again. A lost watch with no pending request simply becomes history only. Missing or expired evidence is never permission to resubmit. A user can explicitly start a separate chat with a warning under Part 1.

#### Host

Key by authenticated caller and request ID. Keep the chat, payload digest, queue and run binding in the acceptance record. Terminal results include completed, failed and stopped. A durable rejection has no run.

| From | Event | To | Guard and effect |
|---|---|---|---|
| New | Reject | Rejected | Record refusal for an authenticated request that fails policy. |
| New | Accept | Queued | Validate once and atomically reserve the request, queue entry and run ID before replying. |
| Queued | Dispatch | Running | Recheck policy, ownership and queue order. Save the dispatch claim before invoking the engine. |
| Running | Ask | Awaiting | Persist one approval ID with its run, target, action digest and deadline. |
| Awaiting | Decision | Running | First valid answer wins. Recheck rights before action. Denial or expiry grants no action. |
| Queued, Running, Awaiting, Reconciling | Stop | Stopping | Match the run. Close its tool gate and cancel pending approvals before interrupting known work. |
| Running, Awaiting | Worker lost | Reconciling | Freeze tool dispatch and check the original runtime. Never launch a replacement on uncertainty. |
| Reconciling | Still active | Running | Prove the original worker and current rights. Restore its sequence. |
| Reconciling | Still waiting | Awaiting | Prove the same pending approval is valid and unanswered. |
| Running, Awaiting, Stopping, Reconciling, Queued | Final | Terminal | Require host evidence, including safe pre-dispatch failure or cancellation. Save outcome and final history once. |

Return the recorded result for a duplicate with the same binding. Refuse changed content. Keep an ID tombstone if details expire. Recheck queued work after restart. A dispatch claim with no proven outcome enters Reconciling. Stopping survives a restart with the gate closed. An unreachable worker stays uncertain.

The host sets the approval and target deadlines using its local policy. An expired approval takes Decision as a denial. If the deadline cannot be verified after a reboot, expire it. The tool gateway checks the exact approval and open gate together when admitting a call. Stop fences new calls even if an answer was accepted a moment earlier. An already dispatched side effect may still finish.

A host may continue when only a viewer disconnects. On loss of a required target, suspend that action until its deadline, then report unavailable or unknown depending on dispatch evidence. Never replay a tool call. Revoking a required grant closes the affected gate immediately and follows targeted Stop for affected work. Local independent runs continue.

### What to show and test

Show the most actionable issue first for each peer. Keep the last match time, file counts, conflicts and live outcome separate. Never promise a background completion time. Show a standalone library normally when no peer exists.

| Trace | Observable result |
|---|---|
| PC has projects and pins. Empty phone scans. Reverse the starting data and repeat. | Same shared records after both matches. Each host retains its own folders. No live rights granted. |
| Cancel while the PC's activation reply is delayed. | The old attempt stays closed. New access requires a new admission. |
| Background transfer yields to foreground. Old job reports success after a new session starts. | The old callback cannot publish, update progress or cancel the replacement. |
| Both sides write while one publishes, then the other restarts. | Resume the original plan, import each tail once and compare the later cut. |
| Phone matches PC A, PC B sleeps, two files missing. | **Last synced with A** plus **B offline** and **2 files pending**. Text remains usable. |
| Delete the last reference during verification. Late completion arrives. | No file becomes available through the removed reference. Keep any separate recovery copy. |
| A user sends once, loses the receipt and reopens on another screen. | Query the same host. One acceptance at most. Never start another run from history. |
| Two approval answers race Stop, then a delayed Stop arrives during another run. | At most one answer recorded. No new tool after the gate closes. The new run is untouched. |

**First implementation slice.** [SyncJoin](../../core/src/main/kotlin/dev/androidagent/core/SyncJoin.kt) and its [JVM tests](../../core/src/test/kotlin/dev/androidagent/core/SyncJoinTest.kt) cover enrollment decisions only. The tests use a fake clock, two in-memory journals and a record of requested writes. The JSON snapshots simulate restart and are local test data. The network format remains separate.

After a disconnect, a fresh status query can authorize one retry of a saved decision. Ignore delayed duplicate receipts. If the PC can verify the original signed proposal and fresh proof but has no binding for its unused invitation, invalidate the invitation before reporting absence. Without that proof, disclose nothing. Missing evidence after commitment blocks automatic recovery.

**Storage slice.** The [shared journal tests](../../store-testkit/src/main/kotlin/dev/androidagent/store/testkit/SyncJoinStoreContract.kt) open two SQLite databases per backend. Drop each of the six messages after commit, close and reopen both databases and recover their journals. A lost first prepare requires a fresh scan. The other five cases finish with the saved binding. A failed reservation or activation rolls back both the roster change and the journal step. Removing a member while another admission is pending invalidates the older proposal. Keep that attempt available for explicit repair.

**Signed admission.** [JoinIdentity](../../core/src/main/kotlin/dev/androidagent/core/JoinIdentity.kt) uses [Authlete CBOR](https://github.com/authlete/cbor) to build the untagged Sign1 array and [signature input](https://www.rfc-editor.org/rfc/rfc9052.html#section-4.4). The key ID is SHA-256 of the public key in DER SubjectPublicKeyInfo format. The verifier rebuilds the expected envelope and accepts only the exact encoding with a valid 64-byte signature. Local JSON uses padded Base64 for binary values.

1. Keep the QR offer in memory until the pinned exchange identifies both devices. Check the ticket before reserving the invitation for a peer. Build the expected proposal locally. Never accept a peer's copy as the source of trust.
2. Hash the fixed CBOR array in `Proposal.payload`. Sign a two-item array with the role string and that digest for each of PHONE, PC and ROSTER. Save the verified proposal before the first prepare. Only the PC saves a ticket hash. Clear it on consumption or closure.
3. For each request, receipt, status response and notice receipt, sign an array with the purpose string, proposal digest and the receiver's 32-byte challenge. Check the proof against the original entry. Compare that entire entry again in the transaction. Rotate the challenge on a state change, reply or retry. After reconnect, use the current challenge to sign the saved decision again.

These checks assume trusted local storage and an independently verified roster. They cannot detect replacement of an entire database. The roster digest still needs a verified chain. Platform key storage, the pinned QR exchange and the network adapter remain open. Keep the old link and the paused experiment isolated. Validate process death, real QR flows and upgrades on devices before release.
