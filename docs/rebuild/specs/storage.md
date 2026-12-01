# storage

## Purpose

Adapt owner-provided schemas and stores to app-private records and workspace files. Own migration order, transactions, scoped file access, staging and diagnostic storage. Depend on `contracts`. Keep feature semantics and validators in their owners. `app` binds typed owner stores to storage rather than passing raw DB access to features. (`workspace/src/main/java/dev/androidagent/workspace/LocalSessionStore.kt:40-63,132-199,215-249`, `docs/rebuild/03-inventory.md:211-234`.)

## Public API

```kotlin
interface Migration {
    val toVersion: Int
    fun apply(schema: MigrationEditor)
}

sealed interface StorageState {
    data object Opening : StorageState
    data object Ready : StorageState
    data class Recovery(val reason: AppFailure) : StorageState
}

interface RecordStore {
    val state: StateFlow<StorageState>
    fun <T> observe(query: RecordQuery<T>): Flow<T>
    suspend fun commit(batch: RecordBatch): Outcome<CommitReceipt>
}

interface WorkspaceFiles {
    suspend fun open(access: FileAccess, ref: FileRef): Outcome<ScopedRead>
    suspend fun stage(access: FileAccess, request: PublishRequest): Outcome<StagedFile>
    suspend fun publish(file: StagedFile, digest: ContentDigest): Outcome<FileRef>
    suspend fun abort(file: StagedFile)
    suspend fun seed(workspace: WorkspaceRef): Outcome<SeedReceipt>
}

interface FileOperations {
    val transfers: StateFlow<List<TransferView>>
    val tools: List<ToolContribution>
    suspend fun copy(request: ScopedCopy): Outcome<TransferReceipt>
    suspend fun cancel(id: TransferId): Outcome<Unit>
    suspend fun view(request: ScopedMediaOpen): Outcome<MediaRef>
}

interface TrustRecordBackend {
    suspend fun read(record: TrustRecordId): Outcome<CheckedTrustRecord?>
    suspend fun write(record: ReviewedTrustWrite): Outcome<Unit>
    suspend fun revoke(record: TrustRecordId): Outcome<Unit>
}
```

`RecordBatch` binds revision checks, domain records, queue and journal mutations in one transaction. Each feature owns what may enter a batch. `FileAccess` is a scoped grant derived by the owner. File refs are opaque across process, chat, provider and notification boundaries. Stage and publish under the same verified destination root. On provider-backed files without atomic rename semantics, report the actual guarantee and fail a path that requires atomic replacement unless it can provide it. (`docs/rebuild/07-constraints.md:64-71,124`, `docs/ARCHITECTURE.md:941-1028`.)

The memory owner keeps one phone profile under `$HOME/memory/`: `profile.md`, `state.json` for settings, watermark and last run, and up to five rolling snapshots in `backups/`. Every write is redacted for secrets, limited to 8,000 characters and replaced atomically, and a non-blank previous text is backed up first. Usage caches may carry an optional reset bank per account or computer. **Assumption:** any profile revision API belongs to the rebuild design. (`core/src/main/kotlin/dev/androidagent/core/UserMemoryStore.kt:37-53,76-96,148-163,293-353`, `core/src/main/kotlin/dev/androidagent/core/AccountUsageBook.kt:55-80`.)

## States and events

| Record or file | Behavior |
| --- | --- |
| Fresh or compatible DB | Validate schema and apply ordered idempotent migrations in transactions. Publish Ready after success. |
| Newer schema | Open readable compatible data in recovery/read-only mode, or surface unreadable recovery. Preserve original bytes. |
| Accepted write | Commit related records with scoped revision and stable ID. Notify readers after commit. Duplicate ID returns the existing receipt. |
| File transfer | Resolve canonical source and destination, restrict size and grant, write a temporary sibling, verify hash and atomically publish if eligible. Require explicit replace. Clean the temp file on abort/restart. |
| Folder/reference access | Check canonical containment and symlinks at actual open. Use scoped Android document/media access. Chat attachment references alone grant no read. |
| Workspace seed | Install managed instructions, eleven bundled skill families, sidecars and preference defaults from bundled assets. Discover assets automatically. Keep user edits separate. Match native skill directories and use engine-discovered catalogs. |
| Trust write or revoke | Authenticate the trusted review and namespace. Seal records with an authenticated revision. Revoke using authority outside the attacker-writable store, invalidating authentic old snapshots. |
| Memory profile | Off keeps the text and sends nothing. Save, Clear and Restore each keep one backup, with the oldest dropped after five. The learn watermark advances only after a successful run. |

Artifacts include attachments, media cache and dev-only delta staging. Provide `copy_file` and `show_media` through the gateway. Copy between chat, shared phone storage and computers through injected file-place adapters. Load remote media on demand, support preview/export/share with scoped URI grants, and report size and duration where the format provides them. Use a transfer view with phase, bytes, speed, remaining time and final result. Keep copy and install separate. `runtime` verifies update candidates and `device` checks the OS install flow. Browser file selection stages only chat-contained approved files and hands off via one-shot URI. (`workspace/src/main/java/dev/androidagent/workspace/WorkspaceSeeder.kt:133-203`, `docs/ARCHITECTURE.md:941-1028,1755-1824,2230-2306`, `docs/rebuild/05-product-spec.md:157-163`, `docs/rebuild/07-constraints.md:16,71`.)

## Errors, threading and persistence

Run DB and file operations on I/O. Serialize commits, bound readers, use fine-grained record streams and close handles on cancellation. Keep no state change visible before commit or publication. Define safe migration error, stale revision, invalid path, permission loss, already exists, invalid hash and I/O failure. Do not expose raw filesystem names in shared errors.

Keep DB, workspaces, engine staging, trust records and credentials per app identity. Keep cloud backup off, and exclude sign-ins and device-bound secrets from device transfer, as listed below. Store durable state and trace with size limits. Traces contain normalized events and redacted details. Keep engine-owned auth files separate from transcript/workspace seed. Preserve old supported schemas and leave recovery records in place on downgrade. `TrustRecordBackend` runs in the trusted sandbox alongside keys. A file seal cannot prevent replay or misuse if a shell can call the signer. Treat isolation and recovery tests as gates. (`app/src/main/AndroidManifest.xml:69`, `app/src/main/java/dev/androidagent/app/KeystorePermissionStore.kt:90-125`, `docs/rebuild/07-constraints.md:64-71,124`.)

Keep the memory profile and its backups app-private. They move to a new phone with device transfer and are migrated from current Mike, like the other user records below. They never cross to the temporary-ID app. Today the current app's transfer rules exclude only the Claude paths, so the profile can already move, and so can the Codex sign-in. Read old usage files without a bank field and keep old task receipt spellings. (`app/src/main/AndroidManifest.xml:69`, `app/src/main/res/xml/data_extraction_rules.xml:14-19`, [P22](../05-product-spec.md#p22-personal-memory-across-chats).)

## Migration and device transfer

The final release updates current Mike in place, so its private files are already there at first start. Every store below is read, migrated or kept on purpose. `$HOME` is `filesDir/runtime/home`. Paths and owners are in [03 Persistence](../03-inventory.md#persistence) and [03 Fixed preference keys](../03-inventory.md#fixed-preference-keys).

Plans: **Keep** means the file stays in its format and the new reader opens it. **Migrate** means it is converted once at first start, and the old file is kept read-only until the owner confirms the release (F06). **Drop** means it is deleted after the update. Device transfer: **Move** means the file goes to a new phone, and **Stay** means it is excluded and recreated there. Where a file has no version field, M01 records the shape the reader detects, and the new app writes a `schemaVersion` on its first write.

| Store | Plan | Device transfer | Version and notes |
| --- | --- | --- | --- |
| `sessions.db`: chats, messages, queue, drafts, child tasks | Migrate | Move | SQLite schema 9 (`workspace/src/main/java/dev/androidagent/workspace/LocalSessionStore.kt:214`). Engine thread IDs move too. On a new phone a phone Codex or Claude thread may be missing, so the next message starts a new native thread with bounded history from Mike's transcript, without duplicating context. |
| `filesDir/sessions/<id>/workspace/`, traces, attachments | Keep | Move | Plain files. Trace size limits apply. |
| `$HOME/preferences.json`, `quick-actions/`, user skill folders | Keep | Move | Open JSON, migrated today by `WorkspaceSeeder`. Bundled skills are reinstalled from the APK. |
| `$HOME/knowledge/`, `$HOME/workflows/`, workflow definitions | Migrate | Move | Legacy recipes go through the legacy reader in E05. |
| `$HOME/automations/`, `journal.json`, `automation-places.json`, `automation_chats` prefs | Migrate | Move | Rules arrive on a new phone switched off until the user reviews them, because sources and grants differ there. The journal keeps rate limits. |
| `$HOME/memory/` profile, `state.json` and five backups | Keep | Move | `state.json` holds the switches and hour (`core/src/main/kotlin/dev/androidagent/core/UserMemoryStore.kt:37-53,368`). |
| `ui` prefs: model picks, default engine, pins, last chat, onboarding, consent, dismissed update | Migrate | Move | Into the Settings registry. Consent version 2 carries over. On a new phone the onboarding shows the permission steps again. |
| `account_connections/enabled`, `connected-app-history` prefs | Migrate | Move | Grants themselves are below. |
| `runtime/accounts/accounts.json` (account list and active ID) | Keep | Move | Accounts show as signed out on a new phone. |
| `runtime/accounts/*.auth.json`, `$HOME/.codex/auth.json` | Keep | **Stay** | Codex sign-in tokens (`core/src/main/kotlin/dev/androidagent/core/CodexAccountVault.kt:157,197`). Exclude these files only. The rest of `$HOME/.codex`, including native rollouts and `config.toml`, moves. |
| `runtime/usage-windows/.codex` | Keep | **Stay** | Side Codex home with its own sign-in (`app/src/main/java/dev/androidagent/app/UsageWindowKeeper.kt:106`). |
| `runtime/claude-home`, `claude-tmp`, `claude-update-probe`, `runtime/claude` | Keep | **Stay** | Already excluded today (`app/src/main/res/xml/data_extraction_rules.xml:14-19`). |
| Usage caches: `runtime/accounts/usage.json`, `usage-windows.json`, `claude-usage.json`, `antigravity-usage.json`, `limit-recovery.json` | Keep | Move | Readings show as stale on a new phone until refreshed. Window opt-ins stay off there until sign-in. |
| `remote/computers.bin` (Keystore-sealed) | Migrate: split | Host records move; secrets **Stay** | Split into a transferable record (name, user, ports, LAN and VPN addresses, projects, pinned host keys, default, chat bindings) and device-bound secrets (SSH password, desktop host pairing key). The sealed file cannot decrypt on a new phone (`app/src/main/java/dev/androidagent/app/AgentApplication.kt:114-117`). |
| `runtime/claude-computers/` bridge scratch and sync ledgers | Keep | Move | Ledgers keep native message sync. Scratch is rebuilt. |
| `chat_permissions`, `send_grants` (sealed) | Migrate | Move, fail closed | On a new phone they cannot decrypt, so every chat falls back to Ask first and grants must be given again (link X01 in 09). |
| `saved_panels`, `saved_panel_state` (sealed), `saved_panel_widgets` | Migrate | Move, confirm again | On a new phone each panel asks the user to confirm its spec once, then it is sealed with the new key. Widgets must be placed again. |
| `noBackupFilesDir/connected-app-grants.bin`, provider ledgers | Keep | Stay (by location) | `noBackupFilesDir` never moves (`app/src/main/java/dev/androidagent/app/ConnectedAppsController.kt:15`, `connect-sdk/src/main/java/dev/heymike/connect/MikeConnectService.kt:17`). Providers are approved again on a new phone. |
| `kadb_identity`, `adb_transport` prefs | Keep | **Stay** | ADB pairing key (`adb/src/main/kotlin/dev/androidagent/adb/AndroidAdbTransport.kt:786-788`). Pair again on a new phone. |
| `runtime/package`, `runtime/tmp`, `cacert.pem`, `codex-update-check.json` | Drop | Stay | Rebuilt from the APK at first start. |
| `transfer-cache/v1`, cache dirs, `saved-panels` scratch | Drop | Stay | Temporary. |
| WebView data and cookies | Drop | Stay | Website sign-ins are device-bound. Check that the WebView folder is excluded. |
| Android-owned grants: Accessibility, keyboard, notification access, assistant role, overlay, exact alarms | Kept by Android on update if the component names stay | Not transferred | See [Component names](../10-build-plan.md#stable-android-component-names). |

**Restored on a new phone.** Keep a device marker and every device-bound secret in `noBackupFilesDir`, which Android never transfers. New sign-in material is written there too, so no exclude list has to stay in step with new files. At start, a missing or foreign marker means a restore. The app keeps the moved records, shows accounts and computers as needing sign-in, asks for the Android grants again, and never fails on a record it cannot decrypt.

**Assumptions.** Device transfer for a sideloaded app is not proved. A07 checks it on two phones, and M04 is the fallback export. Cloud backup stays off unless the owner decides otherwise. The current minSdk is 30, and on an Android 11 source phone `allowBackup=false` turns off device transfer too (`app/build.gradle.kts:13`). Raising minSdk to 31 is an open question for the owner.

## Features, constraints and unit tests

P03–P08, P14, P16–P22. Apply 07's app identity, transfer, private data, schema compatibility and pinning rules (`docs/rebuild/07-constraints.md:9,16,64-71,124,136`).

| Unit test | Expected result |
| --- | --- |
| Migrate all supported versions and an incomplete migration fixture | Existing rows and files preserved. Rerun adds each change at most once. |
| Open newer compatible and incompatible SQLite fixtures | Compatible recovery reads work. Unknown records remain intact and no destructive downgrade runs. |
| Inject failure on a message/queue/receipt batch commit | Either all records are visible, or none. Duplicate stable IDs commit once. |
| Try traversal, symlink swap, stale grant and replacement without approval | File open/publish is denied without partial visible data. |
| Interrupt staged copy or reconstruct wrong hash | Destination remains unchanged. Resume only a verified temp input or clean it up. |
| Read a remote image/video and copy across chat, shared phone and computer adapters | Media loads on request. Progress is scoped to the transfer. Verified completion carries destination and byte count. |
| Seed with added and changed skill assets | Every bundled skill installs with sidecars. User-owned data and auth remain intact. |
| Tamper with a trust record and restore an older valid sealed snapshot after revoke | Both fail closed. Unsafe record details do not enter logs. |
| Load a synthetic copy of every current store, in its current and an older format, then run the first-start migration twice | Each Keep and Migrate store reads back with the same content, old copies stay, and the second run changes nothing. A failure stops with a repair state and wipes nothing. |
| Build the device-transfer archive with the local-transport test mode, then restore it with a foreign device marker | No sign-in, SSH secret, ADB key or pairing key is in the archive. After restore, records load, accounts ask for sign-in, sealed grants fall back to Ask first, and nothing crashes. |
| Write a synthetic profile with a fake secret, pass the limit, rewrite six times, then restore | The secret is redacted, an over-limit write fails with no change, five backups remain and Restore backs up the current text first. Port `core/src/test/kotlin/dev/androidagent/core/UserMemoryStoreTest.kt:38-170`. |
