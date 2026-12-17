# One Mike library across devices

Design proposal · 17 December 2026 · Identity, ownership and shared data

[Current behavior](FULL_SYNC_MAP.md) · [Live control](CONNECTED_NODES.md) · [Development plan](../PLAN.md)

This contract describes a target. Existing builds still use the history link and a separate live connection. The names below describe records and rules. They do not fix a network format.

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

**Next contract.** Define version negotiation, proof of origin, snapshots and incremental delivery, gap repair, acknowledgements, relay and safe restart. Keep the paused library experiment out of the protocol baseline.
