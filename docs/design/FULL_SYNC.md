# One Mike library across devices

Design proposal · 17 December 2026 · Part 1, identity and ownership

[Current behavior](FULL_SYNC_MAP.md) · [Live control](CONNECTED_NODES.md) · [Development plan](../PLAN.md)

This contract describes a target. Existing builds still use the history link and a separate live connection. The names below describe records and rules. They do not fix a network format.

## The promise

Open Mike on either device and start working. To connect, choose **Connect a device** on the PC and scan its QR in Mike on Android. The PC shows the scope before it displays the code. The phone shows the peer bound to that code and the same scope as part of joining. The join screen makes clear that history, projects, pins, drafts, memory, portable preferences and attachments will be shared. Live control and account use stay separate. One scan covers the whole shared library. Either side can already have years of work.

After joining, pin a chat on Windows and see the same pin on Android without sending a message. Create an empty project on the phone and see it on Windows. Open a PC chat on the phone while the PC is asleep and read the last copy. Save a draft there. When the PC returns, send to the original host. The draft never submits itself.

Both devices have a complete local working store. Opening Mike, reading history and starting local chats require neither an online peer nor a provider account on another device. A particular engine can still need its own sign-in and network.

## One person and one library

- **Person.** The person controlling the installations owns the library. No cloud account is required. A provider login, an email, a Windows user name or a network address cannot join devices. Switching Codex accounts does not switch libraries. Keep different people's Mike profiles in separate local stores.
- **Device.** A Mike installation in one local profile has a stable `deviceId` bound to protected proof of identity. Reuse the existing node ID when its binding can be established. A UUID alone conveys no trust. A reinstall that loses the proof is a new device. A rename or route change keeps the same ID.
- **Library.** A standalone profile has a private namespace. On first join, create one fresh shared `libraryId` for the two private namespaces, independent of which was used first. Neither private store wins. Keep a durable import map. A new installation joining an existing shared library uses that library's ID.
- **Membership.** For the current one-phone and many-PC topology, the phone records membership changes in order and relays approved history between PCs. It coordinates admission and removal. It has no special right to edit content or take over a run. Each PC can keep editing and running its own work while the phone is offline. New member admission and PC-to-PC delivery wait for it. A PC can stop sharing locally at any time.
- **Trust.** A direct connection is between two installations. A joining device shares the library with all its current members, including its history and future updates. Show the device list and the effect of adding a PC on the join screen. A newly saved SSH host, nearby machine or old pairing never joins silently. Only authenticated members of that same library may receive relayed records. No relay of live grants, approvals or commands.

### Decide the destination before sharing content

| Phone | PC | Result |
|---|---|---|
| Private, empty or populated | Private, empty or populated | New shared library. Import both, including writes made during join. |
| Shared | Private | Join the existing library with its member list. Import the PC's local work once. |
| Already paired in the same library | Same verified member | Resume or repair this link. No new library, new identities or duplicate import. |
| Private replacement phone | PC still in a shared library | Recover explicitly from a chosen trusted copy. A normal scan cannot take over the old roster. |
| Different shared libraries | Different shared libraries | Keep both intact. No silent library merge or automatic bridge. |
| Legacy history only | Legacy or older build | Keep the old scope until both support the upgrade and the person accepts it. Show limited sync. |

The device showing the QR is always Windows in this version. The library may have started on either side. Android still dials out by pinned TLS, directly or through an approved SSH tunnel. There is no incoming phone listener.

## Identity contract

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

## Who can change what

| Data | Writer | What other devices receive |
|---|---|---|
| Project, chat title, membership in a project, pins, order and archive | Any current member, including offline edits | Shared records, with revisions and conflict history. A move changes organization only. |
| Chat home and native thread | The creating host claims the chat once. Existing imports need evidence. | Home device ID or an explicit unresolved state. Native bindings and parked threads remain at home. |
| Submitted turns and run results | The chat host accepts requests, serializes them and records final results. | Stable chat and message IDs, final history and status. A live viewer can also see partial output with a grant. |
| Corrections to saved text | A member may submit a revision under the editing rules. | A correction preserves the original. Editing history cannot rerun a tool, change an approval or rewrite provider state. |
| Shared memory and portable preferences | Members within the accepted scope | Profile entries and an explicit allowlist of fields. Preserve divergent profiles for review before using them in prompts. Never silently truncate. |
| Drafts, read position and unread intent | Each device writes its own draft and read position. Manual unread is a user action. | Separate draft versions, read progress and manual unread intent. Never replace text under the cursor. A shared draft needs an explicit Send. |
| Attachments | A member publishes a reference. An authorized member with verified bytes may serve it. | Name, size, digest and availability. A missing file does not hide its message. |
| Folder mapping, account, permission, local logs, queue and automation | The device that owns the resource | Only needed availability and status through the appropriate channel. Never copy local paths, vaults, prompts awaiting approval or executable queues as library facts. |

**Example.** A project named Garden has ID P. Windows maps P to a local working folder. A phone can rename P and pin one of its chats without access to that folder. A second PC can map P to its own folder. The existing chat still runs on its original PC. The second PC can read its history. It cannot send a live turn through the phone as a shortcut around host permissions. Removing P leaves the chats ungrouped and the folders intact.

## A join that can resume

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

### Rules for existing data

1. Preserve stable Mike IDs for matching records. Compare immutable evidence. For two unrelated private sources, a matching string alone is insufficient. Isolate contradictions without overwriting either source. Keep old non-UUID IDs under a typed legacy alias.
2. Import authored project records, including empty ones. Keep local mounts on the owning device. Match across devices only with a known common identity or a reviewed mapping. Identical folder names and salted display hints do not prove a match.
3. Import real local pins once. Keep Windows order where available. Append other positive pins in stable target-ID order for the first merge. Missing legacy pins carry no unpin intent. Do not import phone hints back from Windows. Preserve unresolved project and thread shortcuts locally.
4. Preserve existing parent edges. Hold a missing reference until its parent arrives or report it as unresolved. Never invent a parent from a title. Retain both local drafts. Keep existing hidden entries local.
5. Reject mixed-mode forwarding. Before the first new library record enters a store exported to old peers, isolate old exports by their original scope or pause those links with a clear warning. Never feed shared rows into the unrestricted legacy message queue. Old clients cannot erase fields they do not understand.

## Execution authority

The viewing device, chat host and tool target may be different. Apply these rules in order.

1. **Unconfirmed submission.** Check the same request on its recorded host when reachable. Keep the outcome unknown if evidence is missing or expired. Never submit elsewhere on timeout. Reusing an ID with different content is a conflict.
2. **Unknown or conflicting home.** Show history and drafts. Record the conflict. An imported transcript, a provider sign-in and a matching folder are insufficient proof. Prefer a verified existing host binding or proof from the original local runtime. Two competing claims stay unresolved.
3. **Known local home.** Use the local queue and local policy. The host can keep working offline. A missing required folder blocks that run. Never silently use another directory.
4. **Known remote home.** Send only to that authenticated active member, with an explicit directional grant and a valid host-side project mapping when required. Recheck the target's permissions at execution and after approval. Neither a sync key nor an SSH fallback can replace a denied grant.
5. **Unavailable home.** Keep the history and draft. Offer **Continue as a new chat here** with a new ID, a link back to the source and a clear warning that a previous run may still be active. Carry selected history only. Do not carry a pending command, tool approval, credential or live run. The original chat never changes owner automatically.

Legacy SSH sessions keep their existing route on the originating installation. A copy on another device has history only until an explicit owner is established. A member may ask for a new chat on a remote host. Only that host creates its authoritative ID and records the request outcome. Offline work can start immediately as a new local chat.

## Deletion, leaving and recovery

- **Hide here** changes only this device. **Archive** is shared and reversible. **Delete everywhere** is an explicit, confirmed library action. It creates a durable deletion record. An old replay cannot recreate the same ID. Retain conflicting offline edits separately for recovery. A deletion is never a Stop command.
- While work is active or its outcome is unknown, show deletion as pending on the host. Defer private file cleanup until work is safe and references are gone. Never delete mapped project files. Retain deletion markers until all current replicas have covered them, or require a new snapshot from peers older than the retained history.
- **Disconnect** pauses transport. **Remove device** ends that membership and its live access. Invalidate the local link immediately, cancel affected work under the existing host rules and reject further writes from that membership. A removed member's unsent changes require a reviewed import. Already accepted history retains its author. Existing copies do not vanish.
- Revocation takes effect locally as soon as known. An offline PC cannot know a remote decision instantly. Before resuming, verify the current roster and deny stale sessions. A PC that leaves while offline must refuse the old link locally. Other members show removal pending until the phone learns it.
- **Lost phone or identity proof.** Preserve remaining stores. On a trusted surviving device, offer an explicit recovery into a fresh library with a replacement phone. Warn about missing offline changes. Re-admit other devices individually. Never inherit grants. An unreachable old installation may retain data. A new roster cannot remotely erase it.
- **Database restore with valid identity.** Register a new replica generation and inventory against a known current member before sharing. Do not reuse numeric checkpoints or republish stale records as new edits. If freshness cannot be established, stay in local recovery mode.

## Review cases for the next stage

| Scenario | Required outcome |
|---|---|
| Phone first, PC first, or populated on both sides | Same membership rules. Both sets of chats survive. Same names alone never collapse two projects. |
| QR replay, lost receipt, crash at each durable step, cancellation followed by delayed success | One admission at most. No content before mutual activation. A cancelled attempt stays closed. |
| Offline pin and edit during import, then restart | Keep edits made after the cut. Reapplying a batch creates no duplicate rows or pins. |
| Two PCs with one phone, plus a legacy peer | Relay only inside the approved library. Preserve authorship. The legacy peer receives no new library record. |
| PC unavailable after Send, another screen opens the chat | No second run. Query the original request when reachable. A new local chat has a separate identity. |
| Remove and rejoin, stale backup, conflicting home or lost phone | Old grants and positions remain invalid. Preserve history and resolve ambiguity explicitly. |

### Example trace

1. Android already has chat A in project P. Windows has chat B in project Q. Both projects are named Garden. Neither profile has joined a library.
2. After one scan the two stores agree on library L. The two project IDs survive. Android still owns A. Windows still owns B. Each list shows both projects with the host label to distinguish them.
3. The phone goes offline. Windows unpins A and the phone renames P. These edits affect different records. After reconnect both lists show the rename and the unpin. Neither chat changes host.
4. Windows submits a turn to A with permission. The phone accepts it and the reply is lost. Windows records the unknown outcome and queries the phone with the original request ID. A history update alone never submits a second turn.

**Next contract.** Define the portable record fields and merge rules. Specify how to prove origin, negotiate versions, move from a consistent inventory to live updates, recover from log replacement and test both directions. Keep the paused library experiment out of the protocol baseline.
