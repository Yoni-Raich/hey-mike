# Architecture

## Current integration

The [development plan](PLAN.md) tracks the combined source. The entries below
record decisions at different revisions. The MVP section describes the first
phone build. For current concurrency, follow `AgentRuns` and `DeviceLease`.

- **One chat, one active turn.** Separate chats can run concurrently. Screen
  control is exclusive. A second run must wait while another owns the screen.
  Stop revokes tool access before interrupting the run.
- **Two applications.** Android wires permissions, local tools and the phone
  runtime. The Windows app wires a node, a JVM store and desktop runtime.
  They share engine adapters and data types. UI code consumes app events.
- **Separate connections.** SSH selects where a task runs. Pairing controls
  which chat history can sync. Files, permissions and engine threads stay
  local to their owner. See [sync](#phone-and-desktop-chat-sync).
- **Evidence.** Record scoped results in [progress](../PROGRESS.md). Keep
  package checks and real-device observations separate from unit tests.

Start with the [current module map](MODULES.md) to find the owner of a change.
The [rebuild design](rebuild/08-architecture.md) describes the proposed layout.

### Background desktop chat sync — 2026-12-13

Each sealed desktop link has a background switch. It defaults to on for
existing and new pairings. Changing the route or replacing a link keeps the
choice. The switch affects background transfers only. Stop sync still
removes the pairing.

The foreground loop and Android JobScheduler use the same transfer lock,
identity checks and durable cursors. Leaving Mike requests a one-off catch-up.
A network-constrained periodic job requests a check every 15 minutes, including
after reboot and unlock. Android controls the timing. Neither job stores any
peer data. Disabling or removing the last enabled link cancels both jobs.
Each background pass stops at idle or a connection failure. Long backlogs
request another slice after four minutes. A cancelled pass resumes from
the last saved page. There is no continuous background polling or extra
wake lock.

### Chat sync for saved SSH computers — 2026-12-12

Android stores an optional computer ID, SSH host key and sync route in the
sealed desktop pairing. A QR pins the desktop TLS key. Matching a home or
VPN address only suggests a computer for confirmation. Old standalone links
open as before and can be attached without a new QR. A route change keeps
both page cursors. Replacing a paired desktop requires confirmation and
starts a new exchange after successful pairing.

Both routes use the same TLS 1.3 client and desktop protocol. The SSH route
opens a temporary loopback forward on the selected computer's pinned SSH
connection. The destination must be one of its saved addresses on the fixed
sync port. Closing the forward leaves project channels alive. Removing a
computer stops its associated sync first. Stopping sync alone keeps the
computer, credentials, projects and chat history.

Each peer exchanges completed user and assistant
text and titles across the chat library. A changed pairing invalidates work
in flight. SSH project bindings, engine threads, files and permissions stay
local. Choosing a sync route does not move a running project.

### Phone and desktop chat sync

Legacy TaskDesk assistant messages may use a manager-brief key with 24
lowercase hex digits. Desktop stores these keys unchanged. It skips these
rows in replies to phones that expect UUIDs, but sends the full page cursor
so the next request can get past a page of only legacy messages.

Windows Settings → Devices creates a single-use QR invitation for a selected IPv4 address.
The phone pins the desktop certificate key, pairs once over TLS 1.3 and keeps a per-pair
secret in Android Keystore-backed storage. Windows protects its identity and peer secret
with DPAPI. One phone can sync several desktops. Each desktop accepts one paired phone.
The phone initiates connections while Mike is in the foreground. The link exchanges
finished user and assistant text, chat IDs and titles. A local SQLite sequence tracks changes,
and each peer cursor advances after a successful transfer. Repeated messages keep their IDs.
Deleting a chat hides it locally. Files, engine threads, permissions and running tools stay
on the device that owns them. The receiving engine uses the existing history handoff on
the next turn. A sync pairing is independent from an SSH computer login.


### Mike Desktop — 2026-12-10

Mike Desktop (`Mike.exe`, Windows) is the first node and UI that are not the
phone: a Compose window over the real node. Plans: 2A contract, 2B-1 store,
2B-2 `:runtime-desktop`, 2C `:node`, 2D `:desktop`, 2E `:desktop-app`
(`docs/superpowers/plans/`; facts of 2E in `...-stage2e-facts.md`). The phone
app is unchanged by it, with the two small exceptions at the end.

**Modules and what depends on what** (arrow = depends on):

- `:node-contract` (no dependency) is the wire. `:node-testkit` -> it: the
  scripted fake node and sample data.
- `:text-rules` (no dependency): right-to-left text rules, moved out of
  `:ui-logic`'s `ChatRows.kt`.
- `:node` -> `:node-contract`, `:core`, `:remote` (`api`), `:ui-logic`
  (`implementation`): the real `MikeNode` (`LocalMikeNode`). It knows no
  platform; the platform comes in through `NodePlatform`.
- `:node-conformance` -> `:node-testkit`, `:core`: the fake engine, the harness
  and the one suite. `ScriptedNode` and `LocalMikeNode` pass it; the phone's
  node will.
- `:store-jvm` -> `:core`: `SessionStore` on SQLite.
- `:runtime-desktop` -> `:core`, `:remote`: Mike's Codex runtime, the Codex and
  Claude hosts, one job object per engine process, the DPAPI secret box,
  PowerShell, Mike's folders (`DesktopPaths`).
- `:desktop` -> `:node-contract`, `:text-rules` only (main code): the screens,
  the app state, the key map, strings in English and Hebrew. Its tests also use
  `:node-testkit`, `:node`, `:node-conformance` and `:store-jvm`
  (`RealNodeAppTest` runs the whole UI on the real node with scripted engines).
- `:desktop-app` -> `:desktop`, `:node`, `:runtime-desktop`, `:store-jvm`, JNA:
  the program. `main`, the shell (start, stop, logs, one instance, the window's
  place), `windows/` (registry, title bar, start with Windows, Claude terminal
  sign-in), `tray/`, `update/`, `node/` (the desktop's `NodePlatform`, hosts and
  engines). Nothing imports it.

**Rulings that change how code is written** (the plan that made each one):

- 2B-2: Mike's Codex runtime is `<root>\runtime\codex\<version>\`, pinned to the
  `WindowsHost` version and sha256 of `:remote`; there is no "latest".
- 2B-2: Claude on the desktop uses the "computer" path of `ClaudeCodeEngine`,
  tools over stdio, no loopback server. `claude.exe` is the user's: found,
  never bundled, downloaded or updated; only a real `.exe` is started.
- 2B-2: every engine process is in a job object with kill-on-close, so an
  ended process, a force stop, a lowered level, a quit and a crash of Mike all
  end the whole tree.
- 2B-2: two Codex hosts of one class. The account host has
  `codexHome = <root>\codex-home` (Mike's own sign-in); the chat host has
  `codexHome = null` and runs in the user's own Codex setup. Mike never reads,
  copies or changes the user's own Codex or Claude credential files, and never
  changes the login of the user's own Codex CLI.
- 2B-2: secrets are sealed with Windows DPAPI (current user), through JNA.
- 2C: `:node` has no platform code. Every change to `:core` or an engine is
  additive and off by default; no phone test is edited.
- 2C: where the fake node and the spec differ from the phone's behaviour, the
  node follows the fake and the spec. One suite runs against every node.
- 2C: a stop may stay unconfirmed (`keepUnconfirmedStop`); `ForceStop` is always
  carried out and ends that chat's engine process (for Codex, every running
  Codex chat ends `UNCERTAIN`). Mike never claims it undid a step.
- 2C: queue holds are per chat and are not saved; a steer that cannot be
  delivered becomes a queued turn.
- 2C: the node routes engines itself (`NodeEngineRouter`). The engine learns
  which chat it opens (`ChatContext`, `openSession`).
- 2C: permission is a real engine setting per chat and is signed with a key
  sealed by the platform; a value that does not verify, or a key that cannot be
  read, means ASK.
- 2C: intents run in the node's own scope, in order, once; cancelling the
  caller cancels only the wait. An answer `Accepted` never arrives before the
  state shows its effect.
- 2C: Mike's own files (generated images, staged attachments, traces) go to
  `SessionStore.privateFolder(id)`, never into the user's project folder.
- 2D: Compose Multiplatform 1.8.2 is applied in `:desktop` only.
- 2D: every overlay (menu, dialog, palette, toast, tooltip) is drawn by the app
  in one layer; no platform `Popup` or `Dialog`.
- 2D: nothing a picture needs lives in `remember`; it is in `AppState`.
- 2D: strings are Kotlin groups with an English and a Hebrew object; Hebrew
  buttons are action nouns, so no text addresses a gender.
- 2D: where the contract cannot hold what the design draws, the UI draws what
  the contract has (no Undo, no counts in the stop note, one card at a time).
- 2D: engines other than Codex and Claude are offered nowhere.
- 2D: one-line labels go through `Bidi.auto`; data values (paths, commands)
  through `Bidi.ltr`. Text a person can click or select must not hold the
  isolate marks U+2066..U+2069.
- 2D: no image goldens; pictures are for people, tests read the semantics tree.
- 2E: one new module `:desktop-app`; `--root <folder>` is a launch option and
  every manual run uses its own root; one instance per root.
- 2E: one shutdown sequence for every way out, within 5 s, then the process
  halts. A step never waits on the UI thread.
- 2E: no network request of Mike's own before consent (runtime download,
  update check, engine prepare). The Codex runtime is fetched when consent is
  accepted and it is missing.
- 2E: a crashed app-server is not restarted by itself; the next turn starts it.
- 2E: Claude Code signs in in a terminal, inside `claude`
  (`claude auth login --claudeai`); Mike shows signed in when `claude` says so.
- 2E: notifications are tray balloons (AWT) planned by the UI's rules; the tray
  is AWT's own, with a native menu. The "shown once" flag is
  `UiPrefs.trayNoticeShown`; the pause is `NotificationPrefs.pausedUntil`.
- 2E: Start with Windows is off by default; on, it writes the value `HeyMike`
  under `HKCU\...\Run` with `--background`, only from an installed launcher.
- 2E: updates are checked by Mike (30 s after consent, then every 24 h) and
  installed on the user's click, only from a release that has the `.msi` and
  its `.sha256`; hosts are an exact list; the hash is re-checked before
  `msiexec`. The checksum proves integrity, not origin: the installer is
  unsigned. The user sees SmartScreen's "More info", "Run anyway".
- 2E: the log redacts every record (facts §10); no chat text, prompt, token or
  environment is logged. The Codex hosts do not inherit `RUST_LOG`.
- 2E hardening: on the desktop a Codex chat at ASK runs read-only and every
  edit asks (`DesktopEngines.codex`, `askReadOnly`). A Claude chat at ASK gets
  `--settings` ask rules for `.mcp.json`, `.claude`, `.codex` and `.agents`.
  Reason: writes there run later without a card. `CLAUDE.md` and `AGENTS.md`
  are not covered; a script that writes those files itself shows only as a
  command card.
- 2E: memory review is unsupported on the desktop node (`:core`'s engine
  interface has no one-shot call); the UI shows it as unavailable.
- 2E: the packaging JDK is the property `mike.packagingJdk` (a JDK with
  `jpackage`). It was Oracle jdk-26 on the build machine, whose licence is the
  Oracle No-Fee Terms; a release should choose Temurin.

**Start** (`ProductApp.start`, in order): 1 the folders (`--root`, else
`%LOCALAPPDATA%\HeyMike`; a relative root, one inside the temp folder, and one
that holds or is inside the program's folder are refused); 2 the process (native
libraries go under `<root>\runtime`); 3 the log; 4 the lifecycle (the stop
steps, the uncaught-error handler, a shutdown hook); 5 one Mike per root (a
second start asks the first to come to the front and exits); 6 the environment
and the UI's saved state; 7 the window, and in it, off the UI thread, the
updater and `DesktopNode.start`. A node that cannot start becomes a stand-in
whose state is `FAILED` with one sentence; a failure before the window is a
native message box and exit code 2. From the first `READY` state: the engines
are prepared and the update schedule starts only when consent is accepted; the
tray, the notification driver and Start with Windows follow the state.

**Shutdown** (Quit, the close button when it quits, an update, Windows signing
out, a crash of the UI thread): the steps run once, in reverse order of start,
each guarded: the tray, the update schedule, the node (bounded to 4.3 s: the
node, the hosts, the store), the window's place, the UI preferences, the system
look, the instance lock, the log flush. After 5 s in all, the process halts. If
Mike dies in any other way, Windows closes the job handles and every engine
process ends.

**The data root** (`%LOCALAPPDATA%\HeyMike`, or `--root`; uninstalling never
removes it; facts §9 has the owner of each row):

- `node\`: `mike.db`, `chats\<id>\` (private chat folders), `settings.json`,
  `permission.key`, `limit-recovery.json`, `*-usage.json`, `memory\`, `node-id`,
  `claude-chats\<id>\`, `scratch\`.
- `codex-home\`, `codex-accounts\`: Mike's own Codex sign-in.
- `runtime\codex\<version>\` (the pinned Codex), `runtime\jna\`,
  `runtime\sqlite\`, `runtime\skiko\` (native libraries).
- `logs\mike-<n>.log`: 2 MB x 5 files.
- `desktop\`: `ui-prefs.json`, `window.json`, `instance.lock`, `instance.json`,
  `pastes\` (paste files before they are staged).
- `updates\` (a downloaded installer and its checksum), `diagnostics\`
  (bundles the user asked for).

**Touches on the phone's modules** (the phone behaves as before; its tests
pass unchanged): `:engine-codex` has a read-only ASK switch (`askReadOnly` on
the engine profile) that is off by default; only `DesktopEngines.codex` turns
it on. `:core` gained, for the shared node and all with phone-safe defaults:
queue holds and edit/send-now (`trySteer`, `onSteered`), a stop that can stay
unconfirmed and a force, `privateFolder`, a chosen chat id and a run's start
time, `ChatContext` with `openSession`, and the per-chat permission level.

**Not done** (the contract round and later plans): native Windows toasts,
code signing, Narrator (the Java Access Bridge reaches NVDA and JAWS only),
Windows contrast themes, ARM64, macOS and Linux packages, a Codex app-server
per chat, the phone on the shared node.

### The Mike node and its contract — 2026-12-08

A Mike node is everything that is not UI: chats, runs, the queue, engines,
approvals. A UI sees and drives a node only through `MikeNode`, in the new
JVM module `:node-contract` (package `dev.androidagent.node`). The desktop app
is built on it; in a later stage the phone's UI and a UI on another machine
use the same interface. Design:
`docs/superpowers/specs/2026-12-07-mike-node-contract-design.md`, with its
"Amendments after plan 2A". Nothing in the phone app uses these modules yet.

- `MikeNode`: `info`, `state: StateFlow<NodeState>` (the chat list with a
  status per chat, the queue, engines and sign-in, settings, update),
  `chat(id): Flow<ChatState>` (one chat in full, with its composer state
  decided by the node), `requests` (what the node asks a UI to show),
  `perform(intent)` and `ask(query)`. `LocalNode` adds what only a UI on the
  same machine may have (a local file for a `FileRef`).
- 66 intents. Each has an id made by the caller and acts once; each declares
  whether any UI may send it or only a UI on the node's machine (sign-in,
  accounts, anything with a secret). `forRemote` strips sign-in material from
  state that leaves the node.
- The contract owns every type on its wire and depends on no other module.
  The node maps `:core`'s types to it. `:core`'s types change with the app; a
  wire format between two app versions cannot.
- Two versions can read each other: every wire enum ends with `UNKNOWN` and
  reads an unknown name as it; `SignIn`, `UiRequest`, `QueryResult` and
  `IntentResult` read an unknown kind as `Unrecognized`; unknown fields are
  skipped. A test fails for a new enum or sealed type with no fallback. The
  rules of the wire are in the KDoc of `ContractJson`.
- A file is a `FileRef` (chat, root, relative path), never a path of the
  node's machine. The one path that travels is a project folder the user
  chose. The contract checks a path's shape; the node checks where it leads.
- Every time is epoch milliseconds. Text the node writes is English and is a
  fallback; a status is an enum plus data and the UI makes the sentence.
- `:node-testkit` holds `ScriptedNode`, a fake node that a UI and a test
  script (a run step by step, approvals, questions, a stop that is not
  confirmed, a usage limit), `SampleNodes` with a chat for every state of the
  product design, and `nodeViolations`, the rules of a consistent state. The
  desktop UI (plan 2D) is built against the fake; the real node (plan 2C) is
  checked with the same rules.
- Not in the first contract, each addable later as a field with a default:
  several approvals or questions at once, multiple-choice questions, usage
  per account, download progress in bytes, structured activity steps, an
  offline state.

### API-level check for the JVM modules in the APK — 2026-12-08

`:connect-protocol`, `:core`, `:engine-codex`, `:engine-claude`,
`:mcp-loopback`, `:remote` and `:ui-logic` are plain Kotlin JVM modules that
ship in the APK. They compile against the JDK, so a JDK method that Android
only has from a newer API level compiles fine and throws `NoSuchMethodError`
on an older phone.

- Each of them applies Animal Sniffer (`ru.vyarus.animalsniffer`) with the
  gummy-bears Android API 30 signature (`minSdk`, no desugaring, as the app
  has no core library desugaring). `animalsnifferMain` fails on a call that
  API 30 does not have. Only main code is checked (`defaultTargets`): tests
  run on the JVM, never on a phone. CI and the full gate run the seven tasks;
  they are not part of `assembleDevDebug`, so a debug build is not slower.
- Android lint does not do this: with `com.android.lint` on these modules and
  `checkDependencies = true` in `:app`, lint analysed them but its NewApi
  check skipped them (tried on 2026-12-08; the two known API 33 calls were not
  reported).
- It checks the modules' own classes, not the libraries they depend on.
- The Android library modules get NewApi through `:app`'s lint:
  `lint { checkDependencies = true }` makes `:app:lintDevDebug` report the
  library modules too, against the app's `minSdk`.
- CI lints only `:app`, with its library modules.
- The full gate command in `AGENTS.md` lints `:voice` (`:voice:lintDebug`).

### A session store for the desktop node — 2026-12-07

`:store-jvm` holds `JvmSessionStore`, the chats of a Mike node that runs on a
computer. It implements `:core`'s `SessionStore`, like the phone's
`LocalSessionStore`, over one SQLite file through `sqlite-jdbc`. Nothing in the
phone app uses it yet; the desktop node (plan 2C) will.

- Under the store's root: `mike.db`, its lock `mike.lock`, and one private
  folder per chat, `chats/<id>/workspace`. The caller chooses the root; the
  desktop node will use `%LOCALAPPDATA%\HeyMike\`.
- The tables are the phone's, schema version 9, so a chat means the same on
  both. One table is new, for what a desktop chat has and a phone chat does
  not yet (`ChatMeta` in `:core`: pin and its order, plan mode, the project
  folder, a pending model pick, seen-until, the signed permission level):
  `CREATE TABLE IF NOT EXISTS chat_meta(session TEXT PRIMARY KEY REFERENCES
  sessions(id) ON DELETE CASCADE, payload TEXT NOT NULL)`. The payload is JSON,
  read field by field, so one field a build does not understand does not cost
  the others.
- A chat with a project folder works there (`workspace(id)` answers it). The
  store never writes into a project folder and never deletes anything in one.
  It refuses a project folder inside its own root. Deleting a chat removes its
  private folder without following directory links: a recursive delete that
  followed a Windows junction would have removed the user's project files.
- One store per root. A second one, in this process or another, is refused
  until the first closes. A closed store refuses every call.
- WAL with `synchronous=NORMAL`: a power cut may lose the last moments of a
  reply that was streaming, never the database. A message left `streaming` by
  a process that died reads as `interrupted` at the next open.
- `:store-testkit` holds `SessionStoreContract`, the tests of a `SessionStore`.
  Both stores run them: `:store-jvm:test` on the JVM and
  `:workspace:testDebugUnitTest` (Robolectric) for the phone's.
- Known and not done: `:core` still writes a chat's images and trace
  artifacts into `workspace(id)`, which for a project chat is the user's
  folder. Plan 2C adds `SessionStore.privateFolder(id)` and moves those two
  writers. (The phone's `LocalSessionStore` also deleted with
  `File.deleteRecursively()`, which follows directory links, and seeded the
  workspace first, whose `WorkspaceSeeder` also deleted through links. Since
  2026-12-08 deleting does not seed, both remove files with `LinkSafeFiles`,
  the same walk as `JvmSessionStore`, and the shared test runs on both
  stores. The seeder also writes `AGENTS.md` and `preferences.json` by
  moving a new file over the name, and installs skills only into a real
  folder inside its home, so it never writes through a link either.)
- For packaging (plan 2E): a trimmed runtime image needs the `java.sql`
  module; a shrinker must keep `org.sqlite.**` and the driver's service file;
  `org.sqlite.tmpdir` can move the native library out of `%TEMP%`; sqlite-jdbc
  (Apache-2.0) needs a NOTICE entry.

### Presentation logic shared by every UI — 2026-12-07

`:ui-logic` (package `dev.androidagent.uilogic`) is a plain Kotlin JVM module
for the presentation logic that needs no Android: folding chat messages into
rows, right-to-left helpers, approval summaries, composer commands and
delivery, Codex activity steps, context and token labels, file kinds, model
labels and groups, limit clocks, and the chat list filters (`PcChats`,
`ChatLibrary`, `EngineChoices`). It depends on `:core` and `:remote`. The phone
app uses it; a desktop UI can use the same code.

- Rule: a declaration lives here only if the module compiles with no
  `android.*`, no `androidx.*` and no type of `:app`. Nothing was rewritten to
  fit; what failed the rule stayed in `:app`. Names and signatures did not
  change; a declaration used from `:app` went from `internal` to public.
- Stayed in `:app`, because they take `AgentUiState`: `voiceHere` and
  `chatRunView` (now `app/.../ui/ChatRunView.kt`), `queuedTurnDetail`,
  `engineCommands`, `claudeModelName`, `displayModelName`, `modelLabel`,
  `modelNote`, `statusSummary`. `workspaceListing`, `FileEntry` and
  `WorkspaceListing` stayed because they use `WorkspaceFileItem`, an `:app`
  type. Composables, colours and icons stay in `:app`.
- `folderName` moved from `ComputersSheet.kt`, because `PcChats` and the
  activity steps need it.
- Tests moved with the code: `:ui-logic:test` runs them on the JVM, and CI
  runs it.

### Engine modules are JVM modules — 2026-12-07

`:engine-codex`, `:engine-claude`, `:mcp-loopback` and `:remote` are plain
Kotlin JVM modules (`kotlin("jvm")`, JVM 17), like `:core`. They were Android
libraries only by their build files. A desktop Mike node will run the same
engines on a computer, so they must build without the Android SDK.

- Packages and public API are unchanged. The phone app links them as before.
- `KeystoreSecretBox` needs the Android Keystore, so it moved to `:app`
  (`dev.androidagent.app.KeystoreSecretBox`). `SecretBox` stays in `:remote`.
- The two `android.util.Log` calls (`CodexEngine` diagnostics, `MikeSsh` in
  `RemoteHub`) now use `java.util.logging`. Android's runtime routes
  `java.util.logging` to logcat, with the logger name as the tag; this has
  not been seen on a phone yet.
- A JVM module cannot ship consumer ProGuard rules. The JSch keep rules moved
  from `remote/consumer-rules.pro` to `app/jsch-rules.pro`, named in the
  release build type. Minify is off today; the rules are ready for when it is on.
- `:app` declares `kotlinx-coroutines-android` itself (`Dispatchers.Main`),
  since these modules no longer bring it.
- Their unit tests run as `:<module>:test`, not `testDebugUnitTest`; CI
  (`android.yml`) uses the new names.

### Phone-owned cross-engine user memory — 2026-11-25

Personal facts, communication preferences, family/people context and ongoing
projects live in one phone-owned store under `$HOME/memory/` (`UserMemoryStore`
in `:core`) so every Mike engine — phone Codex, phone Claude, remote computers
(Codex, Claude Code, Antigravity) and realtime Voice — shares the same profile
with zero dependency on any PC.

- **Single bounded store.** `$HOME/memory/profile.md` (max 8,000 chars),
  `state.json` (`UserMemoryConfig`), and up to 5 rolling snapshots under
  `backups/` (`backup-<epoch>-<seq>.md`). Every write sanitizes control chars,
  strips private keys, tokens and password/PIN/OTP key-value pairs (via
  `SecretRedactor.redactUiText` so `?` punctuation survives), replaces the file
  atomically, and backs up any non-blank previous version for one-tap rollback.
- **One phone tool (`user_memory`).** `UserMemoryToolGateway` exposes
  `operation = read | remember | forget | replace` in the phone's tool gateway
  with `needsControl = false`, `requiresDeviceLease = false`, and
  `deviceBackendLive = false`. Instant "remember/forget" works identically from
  phone chats, computer chats (over the MCP phone bridge) and Voice. Writes are
  refused when memory is turned off in Settings, while `read` and `forget`
  remain available.
- **Session-open injection across all engines.** `UserMemoryStore.promptBlock()`
  frames the profile as untrusted quoted user background data (`[User memory ...]`,
  never instructions or permissions) and returns `null` when disabled or empty.
  Injected dynamically on session open/resume into:
  - phone Codex (`EngineProfile.dynamicInstructions` on `PHONE_PROFILE`),
  - phone Claude (`ClaudeInstructions.systemPrompt(..., userMemory)`),
  - remote computer Codex (`RemoteHub.profileFor`), Claude
    (`ComputerClaudeHost.instructions`), and Antigravity
    (`RemoteHub.antigravity` via `RemoteInstructions.forComputer`),
  - Voice (`VoiceConversation.beforeAudio` via `addContext`).
- **Nightly Kotlin-filtered background consolidation.** `UserMemoryConsolidator`
  (`:core`) scans `SessionStore` incrementally since `lastConsolidatedAt`,
  deterministically skips automation chats (`Rule · ` and `automation_chats`
  IDs), child subagents (`parentSessionId != null`), tool/system roles and
  assistant-only chats, collapses large fenced code blocks, redacts secrets,
  and bounds the digest to 18,000 chars. `UserMemoryConsolidationKeeper` (`:app`)
  runs under a daily AlarmManager + `MemoryConsolidationService` (same pattern
  as `UsageWindowKeeper`, default 03:00 local with 2 h failure backoff and
  on-demand trigger in Settings > Memory) and sends a single ephemeral,
  tool-less turn through `CodexOneShotRunner` (side app-server with
  `ephemeral = true`, `sandbox = "read-only"`, no tools) or
  `ClaudeCodeEngine.runOneShot` (`--tools ""`, `--no-session-persistence`, no
  `--bare`), choosing the user's preferred signed-in engine with fallback.
  `UserMemoryConsolidator.parseOutput` validates `NO_CHANGES`, strips outer code
  fences, rejects refusals and suspicious wipes, and updates the profile with a
  backup before advancing the watermark. No chat is created in the drawer.
- **Settings > Memory.** `MemorySettings.kt` gives the user full control: master
  toggle, direct Markdown editor with live char counter and Save/Revert/Clear,
  nightly auto-learn toggle + hour picker + last-run status + "Update from
  recent chats now", and automatic backup list with one-tap Restore.

## Computer SSH recovery

Each saved computer serializes SSH authentication across its base link and
isolated links, with jittered exponential backoff after transient connection
failures. Connected sessions remain separate: a chat or transfer must not close
another operation's transport. Windows Codex and native Claude use the existing
retained relay to reattach to the same process, with bounded jittered retries;
the relay's five-minute offline lease still applies. Authentication and host
identity failures remain terminal. No ambiguous task launch or user message is
replayed. A broken Claude writer is discarded so a later explicit message can
resume the session in a fresh process.

### Antigravity on a saved computer

Computer chats offer the host default plus the models listed by `agy models`
for that computer (hidden for computers where `agy` is confirmed not installed).
Mike reads the list in one SSH command when opening the chat or model picker
and applies the selected model through ACP when opening or resuming a session.
Quota for Antigravity chats is read per computer through `agy -p /usage
--output-format json --print-timeout 15s` over an isolated SSH channel (a
read-only print-mode slash command that starts no turn and spends no tokens).
`AntigravityUsage` maps each model group's rolling windows (`5h`, `weekly`) into
`UsageLimit` entries (`usedPercent` from `1 - remaining_fraction`, dropping
epoch-0 reset timestamps for unstarted windows). Readings are cached on disk per
computer in `antigravity-usage.json` (`AccountUsageBook`), refreshed on chat
open/resume, on Antigravity turn completion, and on manual Refresh usage, and
surfaced in the top-bar orb ring (narrowed to the selected Antigravity model
group when unambiguous), status sheet, Settings > Usage, `/status`, and the home
screen usage widget.
Selecting an Antigravity model uses the same per-engine history and handoff as
the other engines. The Android app starts `agy acp` over the computer's pinned
SSH connection. Windows uses the existing stdio relay in an Antigravity-scoped
namespace and prunes ended relay folders in the background. Linux runs the CLI
directly. The session is opened or loaded with the bound project directory.
Authentication belongs to the CLI on that computer. Its configured provider
handles model inference.

An open conversation keeps one ACP process and MCP phone bridge warm across
consecutive turns when cwd, model and tool set match, re-arming a 90-second
idle timer after each completed turn. Parameter changes, Stop, errors, or idle
expiry dispose the process and bridge immediately, and phone tool calls are
refused while idle. Turns receive `RemoteInstructions` for that computer
(terminated with a newline before the user prompt). ACP text carries segment
IDs across tool boundaries and computer `tool_call` updates emit `ItemActivity`
rows. Stdout ignores blank or non-JSON lines, and a short redacted stderr tail
is retained for disconnect diagnostics. Permission requests go to Mike's
approval flow, accept only a single-use option, redact/cap shown input, and
emit `ApprovalResolved` on disconnect. Stop sends `session/cancel` with a
bounded drain before closing the process, finishing as interrupted rather than
a transport error. Further messages queue during a turn. Computer tools are
native to Antigravity. Engine capabilities (`EngineKind.capabilities`) govern
Plan mode, compaction, steering, computer binding, display names and defaults
across core and UI.

For each native session open or load, the adapter starts Mike's authenticated
loopback MCP server on Android with compacted tool schemas (removing duplicated
descriptions and collapsing deep nested sub-schemas, and when a large catalog
still exceeds Antigravity's ~13.1 KB eager MCP schema budget, moving `enum`
lists into a per-turn runtime context hint and clearing schema prose) so all
phone tools fit cleanly without losing parameter names, types, required keys or
enum values. A dedicated
SSH connection requests a computer-side loopback port forwarded to that server.
Antigravity launches a stdio MCP helper (Windows PowerShell or Linux Python 3,
ignoring blank lines and bounding concurrent forwards) with the port and an
ephemeral bearer token in its environment. Both hosts must permit remote TCP
forwarding. The helper relays MCP requests once and returns text and image
results. The phone gateway still owns permissions and device access.

Calls carry the current computer, thread and turn. The coordinator receives
the same tool events used by other engines. An MCP cancellation resolves the
pending call. Closing the turn stops the server, cancels outstanding calls
and closes its dedicated SSH session.

The chat composer's settings use a wrapping `FlowRow`. Each chip moves as a
whole to the next line when space runs out, including Auto, Plan and context.
Chip labels stay on one line; popup menus stay anchored to their own chips.

Dev launcher resources reuse the release foreground and monochrome artwork,
with a small DEV badge in the lower-right corner. The override lives only in
`app/src/dev/res`; Prod keeps the release icon.

## Agent UI panels (`show_ui`) - 2026-11-15

Mike can put a small interactive panel in the chat with the chat tool
`show_ui` when the user has to step in: fields for a website (email, name, a
code), a readout with new values to apply, or one of the app's own settings.

- Blocks are a closed set the app draws (`AgentPanel.kt`): text, status,
  field (text, email, secret, number, url, phone, multiline), toggle, choice,
  control. Parsing refuses anything else with a reason the model can fix.
- `control` blocks are app-owned live settings, a closed enum
  (`PanelControl`). The card renders the same composables as Settings, so a
  control changes the real setting directly. Inputs (fields, toggles,
  choices) still go the other way: values come back to Mike, and Mike calls
  the tool. Buttons that act at once are `action` blocks (see "Live panel
  actions" below).
- `add_computer` is a compact form that saves the computer on the phone. The
  password never goes to the engine.
- Secret field values reach the engine but are masked (`••••`) in chat history
  and traces. The engine's own rollout file may still hold them; that is
  outside the app's history and is a known gap.
- One panel or question waits at a time (tool calls are serialized per run;
  `ask_user` also refuses with `busy`). Typing in the composer while a panel
  waits dismisses it and returns `dismissed` with the typed text. Closing
  returns `closed`. The 8-minute ask timeout applies.
- A notification that opens the chat is posted when the panel is not on screen;
  a panel cannot be answered from the notification.
- Child chats and computer tasks report a waiting panel as `waiting_for_user`.

### When a chat panel's call ends without the user - 2026-11-16

Seen on a phone (PR #166 test): the engine cancelled a chat `show_ui` while
it waited ("dynamic tool call was cancelled before receiving a response"), and
the turn ended. The app never heard of the cancel and kept waiting, holding the
run's tool lock and the one-panel slot for up to 8 minutes. Every later call in
that chat queued behind it and was cancelled in turn. Mike then claimed a saved
panel "awaits approval" that was never created.

- The Codex engine tracks unanswered `item/tool/call` ids. A
  `serverRequest/resolved` for one emits `ApprovalResolved` with its thread and
  turn (the same event approvals use).
- The coordinator tracks every tool call it runs (`InFlightCall`) and answers
  each at most once. `ApprovalResolved` for a call of the same thread and turn
  cancels it. Turn end (`finalizeRun`) cancels every call still open.
- A question closed that way leaves a chat line: "The question closed: Mike
  stopped waiting for it" or "...: Mike's turn ended", and that taps already
  made stay done. It is not answered: nobody reads the answer.
- A chat panel that closes with no answer (its turn ends, the engine gives up
  on it, Stop, or nobody uses it for 8 minutes) stays in the chat as a
  collapsed receipt instead of vanishing: its title and "Expired, not sent."
  (plus "Taps already made stay done." when an action ran). Its title message
  takes state `expired` or `expired_after_taps`; the receipt has no fields and
  no buttons, and the coordinator holds no pending panel, so nothing can be
  sent from it. The receipt replaces the "The panel closed" line. The trace
  still records `tool_closed` with the reason. Decided 2026-11-16 after a
  phone test: a form left open vanished at turn end with no visible note
  (the old line sat collapsed under "Run details"). A receipt whose title
  holds a Hebrew or Arabic letter is mirrored (icon on the right, both lines
  right-aligned), going by content as chat bubbles do. The note stays
  English: the app ships no translated strings (no `values-iw`/`values-he`;
  UI text is in code), so nothing is translated until the app has a string
  catalogue.
- A call whose job ends with no answer while its turn still runs gets a
  failure answer, so the model never waits on it. After Stop nothing is
  answered, as before.
- Within one turn, a waiting chat panel still holds the tool lock: a parallel
  call must not act on the screen under it. Panel actions do not take the lock.
- A saved panel's `show_ui` result says `"stored": false`. A pending panel
  lives only in memory until the user approves it. The agent-ui skill tells
  Mike to claim a panel exists only when the result said so.
- Not known: why the engine cancelled the first call. It may be an engine-side
  limit on how long a dynamic tool call may wait.

### Chat panel layout - 2026-11-16

Seen on the same phone: a tall panel with the keyboard up drew under the
status bar (title and close X over the clock).

- The chat's bottom bar (banners, panel, composer) is never taller than the
  screen minus the status bar and the top bar. The panel is measured last
  (`weight(1f, fill = false)`): the composer keeps its room, the panel's body
  shrinks and scrolls, and its header and buttons stay.
- A panel that opens hides the keyboard the composer had. A field in the panel
  brings it back.
- At turn end an open chat panel closes and the chat says so (section above).
  A tap already on its way at that instant lands on the chat below; this is not
  guarded.

### Live panel actions - 2026-11-15

An `action` block binds a tile to one tool call (`tool`, `arguments`, optional
`off_arguments` for an on/off switch). A tap runs it at once through
`AgentCoordinator.runPanelAction`, with no round trip to the model, and the
panel stays open.

- This replaces the earlier rule "the model never supplies tool calls for
  buttons", but only for tools that cannot read or touch the screen. At
  `show_ui` time the coordinator refuses chat tools, session agents, unknown
  tools and any tool where `usesScreen` holds, so a tile cannot tap, type or
  run a shell.
- The call goes through the same path as a model call: current-turn check,
  device lease (`claimDevice` or `beginIndependentTool`), the tool's own
  approvals, trace (`source: panel_action`) and a `tool` message in history.
- It does not take the run's tool lock (the panel's own call holds it while it
  waits). One action at a time per panel (`actionLock.tryLock`); refused while
  stopping or after the turn changed. Closing waits up to 10 s for a running
  action.
- Each tile shows its real call (`system_controls · torch`). The switch moves
  only on success.
- The panel's result lists every action run, with ok and result text, on every
  exit (answer, close, dismiss, timeout), so the model knows what happened.
  Using an action restarts the 8-minute wait.

### Native panel style and sliders - 2026-11-15

The panel is drawn in the app's own theme (`AgentDarkColors`), not a style of
its own. This replaces the "rotating light frame and glowing tiles" look.

- Card: `surface`, 28dp corners, no glow, orb or halo. The only looping
  animation is the ring on a tile or slider whose call is running. All motion
  snaps when the animator duration scale is 0 (`animationsEnabled()`).
- Tiles: two columns, a tonal container per accent when a switch is on, corners
  20 to 32dp on a spring, colors on a 280ms tween, a check after a one-shot
  run, a 360ms shake and the message on failure. Each tile keeps its real call
  as a monospace caption, always left-to-right, even in RTL.
- Form: labels above fields, an eye button on secret fields, chips for
  choices, and a primary button that stays disabled with a hint naming the
  missing fields.
- `AgentDarkColors` leaves `surfaceContainer*`, `tertiary` and `inverse*`
  unset, so the panel never reads them and gives switches, sliders, chips and
  fields explicit colors.

A `slider` block (`min`, `max`, `step`, `value`) is a form input; its value
comes back as text. With `tool` and `arguments` it is live: on release
`AgentCoordinator.runPanelSlider` runs the call through the same path as an
action tile (same lock, checks, trace and log). The `"{value}"` mark in
`arguments` is replaced by the snapped number. When min, max and step are all
whole the number is a JSON integer, because device-tools integer arguments
refuse `40.0`. The check at `show_ui` time runs on the call with the start
value filled in. Live sliders count toward the 12-action limit, and at most
1000 steps are allowed. A failed call leaves the applied value unchanged and
the thumb moves back. A slider shows and sends its number with `decimals`
places (0 to 4). By default that is what `min` and `step` need, so a whole
track gives integers. At `show_ui` time (`AgentPanels.parse(created = true)`) a
step with decimals needs an explicit `decimals`, because a model reaches for a
fine step to get a smooth track and the user then reads 75.4 for a volume.
The rule is not applied on load, so panels saved before still parse. The
floating card's track uses the same rounding as the chat card (2026-11-16).

### Panels outside the chat: surfaces, lifetimes, saved panels - 2026-11-15

`show_ui` takes two optional fields. `surface` is `chat` (the default),
`floating` (a card over any app), `widget` (the Mike home-screen widget) or
`notification` (an ongoing notification). `lifetime` is `turn` (chat only,
its default), `ttl` with `ttl_seconds` (5 to 86400), or `pinned` (the default
for widget and notification). A floating card without a lifetime gets a ttl
of 60 s. A panel without these fields parses
and runs exactly as before.

| surface | lifetime | runs through | approval |
| --- | --- | --- | --- |
| chat | turn only | the turn (`runPanelAction`) | none, as before |
| floating | ttl up to 60 s | `PanelHost`, model-free | none |
| floating | ttl over 60 s, or pinned | `PanelHost`, model-free | the user, at save time |
| widget, notification | ttl or pinned | `PanelHost`, model-free | the user, at save time, always |

A chat panel refuses `ttl` and `pinned`; the other surfaces refuse `turn`.
A floating panel refuses typed inputs
(field, toggle, choice, a slider without a tool) and controls: there is
nowhere to send their values. A panel that outlives the turn (a "detached"
panel) also refuses buttons, because nobody is waiting for an answer.
`show_ui` returns at once with its `panelId` and `shown` or
`awaiting_approval`. A detached panel holds at most 8 blocks. A widget takes
only text, status and action blocks. A notification takes text and status
lines and at most 3 actions. Only a floating card takes a live slider.

Security model. A detached panel's taps run with no model turn. Nothing reads
them before they act, so the defaults are strict:

- **Allowlist.** `PanelAllowlist` in core is the only gate for a model-free
  call. It allows `system_controls` with `torch`, `volume`, `ringer`, `dnd`,
  `brightness`, `auto_rotate` and `media_control`. It allows `status` and
  `media_status` for reads (bindings). Anything else is refused: no screen
  control, no shell, no input, no sends, no clipboard, location, usage or
  settings writes. A `{value}` mark is refused in `operation` and `command`,
  so a slider cannot choose which operation runs. The check runs at parse time
  on the filled call, again on every load, and again on every tap, on the
  arguments as they are really sent.
- **Approval by the user, drawn by the app.** A lasting panel is held in
  memory as pending and is never live until the user approves it in Saved
  panels (`SavedPanelsActivity`). The app draws the approval screen from the
  parsed panel. It lists every call the panel can make, in plain words
  (`PanelCallWords`) and as the raw JSON. This approval has its own path. It is
  not an engine approval (`approve(requestId)`), typing in the chat does not
  answer it, and full access never approves it. Approve is refused while any
  run or voice session is active, because ADB `input tap` could reach it then
  (the a11y tools already refuse taps on the app's own windows). Saved panels
  also sets `filterTouchesWhenObscured`, and floating cards hide while it is
  open. A pending panel
  that is not approved is lost when the process dies; Mike can ask again.
- **Signed store.** Approved panels are saved as one list, signed with an HMAC
  key in AndroidKeyStore (`KeystoreSavedPanelVault`), as
  `KeystorePermissionStore` does. The agent's shell runs as the app's uid and
  can write the file, but it cannot sign. Every removal and expiry rotates the
  key and re-signs what remains, so an old copy of the file cannot bring back
  a removed panel. A list that does not verify loads as empty and says so.
- **Re-check on load and on run.** Each saved panel is stored as its raw
  `show_ui` arguments and re-parsed on load with the allowlist. A panel that
  no longer passes is shown in the list as blocked with the reason, and its
  surface is not drawn. A tap re-reads the verified panel by id and checks the
  call again.
- **Intents carry ids only.** Widget and notification taps send a panel id and
  an action id. The agent can `am broadcast` to the app's own receivers, so
  arguments are never read from an intent.
- **A separate gateway.** Model-free calls go through a dedicated
  `AndroidCapabilityTools` with no send or change approval (`DENY_SEND`,
  `DENY_CHANGE`). It is armed once and never part of a run's gateway, so a run
  never arms or revokes it, and it takes no device lease. One active run per
  phone stays true: a panel tap is not a run.
- **Logging.** A tap is logged like a panel call: a `tool_call` and
  `tool_result` trace with `source: saved_panel`, and a `tool` message in the
  chat that made the panel. Every binding read goes to the trace only, with
  `source: saved_panel_bind`; it carries the result text only on the first
  read and when the value changes (otherwise `unchanged: true`, or `refused`
  with the reason), so a 5 s poll neither fills the chat nor bloats the trace.
  If the origin chat is gone, nothing is logged there.
- **Stop.** Run Stop and the floating Stop keep their meaning. They stop runs
  and do not touch saved panels. Saved panels are removed in Saved panels (one
  at a time or Remove all) or with the panel's own close button.
- **Removal.** Removing a panel closes its floating card and cancels its
  notification. Android has no API for an app to remove a pinned widget, so
  the widget is unbound from the panel and redrawn as "Removed". Its taps are
  refused, and the user deletes it from the home screen.

Live state. A status or action block may carry `bind`: `tool`,
`arguments`, `path` (dot path into the result, `current.state`) and optional
`equals` (an action is on when the value equals it) and `format` (`text` or
`time` for milliseconds). Binds pass the same allowlist as reads. `PanelHost`
refreshes each distinct read once per interval (`every`, 2 to 300 s, default
5 s). It refreshes only while a surface shows the panel and the screen is on.
A notification refreshes at most every 15 s and a widget every 30 s; every
surface refreshes after a tap. Binding works only on
detached panels: a turn panel should read the state first.

Media. `media_status` adds `current`, the session `media_control` would act on
(playing first), and reports a live position extrapolated from the playback
clock and speed. `media_control` adds `seek_by` with a signed `offset_ms`, at
most 10 minutes, clamped to the track. This lives in `SystemControlDispatcher`
on top of the existing session access; no app-specific code is involved.

Surfaces. The floating card is `FloatingPanelOverlay` in `:overlay`, a View
window that uses the same window type rule as the Stop card. It is hidden
while a run is in visible control, so it never sits under the agent's taps.
The widget is one generic RemoteViews widget (`SavedPanelWidgetProvider`).
It is pinned with `requestPinAppWidget` (one system confirmation) and each
widget id is bound to one panel id. The notification is an ongoing, silent
notification with up to 3 action buttons. On the lock screen it shows a
public version: the title and "Unlock to use this panel", no values and no
buttons. Its buttons work only after unlock (`setAuthenticationRequired` on
Android 12+, and the receiver refuses any tap while the keyguard is locked,
which also covers Android 11 and a phone set to show all content on the lock
screen). Android 14+ lets the
user swipe it away; a swipe hides it until it is shown again from Saved
panels. Approved panels are restored from the verified store when the process
starts. Quick Settings tiles are not built.

Decisions made while building this (2026-11-15):

- **RemoteViews, not Glance, for the widget.** Glance is not in the Gradle
  cache, pulls in WorkManager and DataStore, and the usage widget already uses
  RemoteViews. A panel widget only needs text and tappable tiles.
- **A widget that cannot be removed says so.** Android cannot remove a pinned
  widget. A removed panel's widget says "removed"; a widget added from the
  launcher's picker, not from Saved panels, says how to bind it. The widget-id
  map is not signed: it can only point at an approved widget panel, and every
  render and bind checks that again.
- **Floating cards step aside.** They hide while any run is in visible
  control, while the app is in front and while Saved panels is open, so they
  never cover Approve or the agent's own targets.
- **Lock screen (changed 2026-11-16 after the device retest).** The first
  build used an `IMPORTANCE_LOW` channel, so the phone hid the panel from the
  lock screen while the approval screen said it was there. Now the channel is
  `saved_panels_v2` at `IMPORTANCE_DEFAULT` with no sound and no vibration (no
  heads-up, which needs high importance), and the old channel is deleted. The
  lock screen gets the public version only: title and "Unlock to use this
  panel". Buttons need unlock: a list or a counter on the lock screen would let
  anyone holding the phone change it, and `open` and `ask_mike` must never run
  locked. The approval card says it in one short line (shortened 2026-11-16
  after round 3: the long sentence did not fit a card): "On the lock screen:
  title only (all of it if your phone shows full content). Buttons work after
  unlock." Details opens the full rule: hidden notifications show nothing,
  the default shows the title with "Unlock to use this panel", "show all
  content" shows the whole panel, and the buttons do nothing until unlock in
  every case. "Title only" is a ceiling, not a promise: a default-importance
  channel shows there only when the phone allows it.
- **Plain words for local ops (2026-11-16).** The approval card and a tile's
  caption describe a local op in words (`Add 1 to "Glasses"`, `Untick
  everything in "Before bed"`) from `PanelOpWords`, never the op name (`inc`,
  `reset`). The words name the block by its label and an item by its text.
- **Read floors.** Notifications read at most every 15 s and widgets every
  30 s, so a 2 s `every` cannot keep the radio and CPU busy behind the lock.
- **Stop does not cancel a panel tap.** A tap is the user's own act, outside
  any run, through its own gateway. Stop keeps stopping runs only.
- **Logging.** Every tap and every binding read is logged. A read's result
  text is kept only when the value changed.
- **Close.** The close button on a short floating card removes it; on a lasting
  one it hides it until it is shown again from Saved panels.
- **Saved panels from the card.** Each floating card's title row has a
  Saved panels button (☰) beside close. It opens the Saved panels screen at
  that panel, the same intent the panel's notification opens; the cards step
  aside while that screen is in front (2026-11-16).
- **Font size.** Card text is in sp from the app's current configuration. A
  view reads its size once, so when the font size, display size or screen
  width changes while cards show, the overlay drops the window and builds
  every card again from the last faces (after typing ends, if the user is
  typing). The title row wraps its text, at least 40dp tall.
- **Dark only.** The floating card stays dark in light mode on purpose: the
  app is dark-only (`AgentDarkColors`, no light scheme), and the card matches.

### Panels as mini-apps: state, local actions, panel_id - 2026-11-16

A saved panel could only show values and run allowlisted calls, so a
shopping list with checkable items was impossible. A detached panel now owns
typed state, and its blocks read and change that state. Chat panels stay
forms and refuse the new blocks and action kinds.

**State blocks** (detached panels only; `PanelStates` in core `PanelState.kt`):

| block | definition | state |
| --- | --- | --- |
| `checklist` | `id`, `label`, `items` (text or `{text, checked, qty, note, seconds}`), `add` | `items: [{id, text, checked, qty?, note?, seconds?}]` |
| `counter` | `id`, `label`, `value`, `min`, `max`, `step`, `goal`, `tally` | `count` |
| `timer` / `countdown` | `id`, `label`, `seconds`; `countdown` starts when the panel goes live | `totalMs`, `endsAtMs` (running) or `leftMs` (paused), `doneAtMs` |
| `progress` | `label`, `of` (a checklist or counter id) or `value` and `max` | none, computed |
| `note` | `id`, `label`, `value`, `placeholder` | `text` |

Bounds: 50 items per list, 120 characters per item, 2000 per note, counters
within plus or minus one million, timers up to 24 h, 16 KB of state per panel.
State is keyed by block id. When a definition changes, state is kept for each
block whose id and type stay the same.

**Action kinds.** An `action` block takes `kind`:

- `device` (the default when `tool` is set): the existing allowlisted call.
- `local`: `op` on `target` (a block id), with an optional `amount`. Ops:
  `check`, `toggle`, `uncheck_all`, `clear_checked`, `add`, `remove`, `move`,
  `next`, counter `inc`, `dec`, `set`, `reset`, timer `start`, `pause`,
  `resume`, `reset`, `add`, and note `set`. `next` checks the first unchecked
  item and, when the next item has `seconds` and the action names a `timer`,
  starts that timer for them (cooking steps). A local op changes only that
  panel's state: no device call, no approval beyond the panel's own.
  A local action that only repeats a block's own button is dropped when
  `show_ui` makes or replaces the panel (`PanelStates.duplicateActions`,
  2026-11-16 round 5): on every surface a counter's `inc` by its own step and a
  timer's `start` (no `amount`), `resume` and `pause`; on a floating card also
  the counter's `dec` and the timer's `reset`, which only the card draws. It is
  taken out of the stored definition, so approval, the surface and a reload
  agree, and the result's `dropped` names each one and why. Dropping rather
  than refusing keeps the panel: the duplicate is harmless, only clutter.
  Panels saved before this keep their tiles.
- `ask_mike`: `prompt` (up to 1000 characters). A tap starts a new Mike turn
  in the chat that made the panel, or a new chat when that one is gone.
- `open`: `open` is one intent shape from the allowlist below.
- `steps` (added 2026-11-16 after round 3): 2 to 6 steps run in order, each a
  device call `{tool, arguments}` or a local op `{op, target, ...}`. See
  Multi-step actions below.

**Multi-step actions (2026-11-16).** Mike built "Start bedtime" as an
`ask_mike` tile with a long prompt because one tile ran one thing. A `steps`
action runs a routine without the model:

- Each device step passes the same allowlist and bound checks as a `device`
  action at parse and load, and each local step the same target checks as a
  `local` action, with the error naming the step ("step 2").
- A step cannot ask Mike, open anything, hold steps, carry `{value}` or take
  keys other than `tool` and `arguments`. `ask_mike` stays for taps that need
  the model.
- At the tap every device step is checked again before the first runs; a
  refusal means nothing ran ("Nothing ran: step 3 of 4 is not allowed").
- The steps run one at a time under the panel's lock. The first failure stops
  the rest and the tile says why first, then which step and that the steps
  before it did run: "No permission for brightness. Stopped at step 3 of 4
  (Set the screen brightness to 20%); the steps before it did run." The
  message is at most 160 characters and the step's words are cut before the
  reason is. Nothing is undone and nothing claims to be.
- Where a failure shows: a widget tile is too small for a reason, so it says
  "Failed" and the panel's full-width line under the title carries
  "label: reason" (up to 3 lines). The floating card gives a failed tile's
  caption 3 lines instead of 2. The notification's one-line text is the
  reason itself, so a cut one still says what went wrong.
- Every device step is logged as its own `tool_call` and `tool_result` with a
  `step` field, every local step as `panel_state`, and the tap as
  `panel_steps` (ok, failed step, reason).
- The approval screen lists every step in plain words, numbered, with the
  device calls under Details. `allCalls` includes the step calls, so
  re-approval and the load check see them. A `panel_id` change that makes a
  new sequence of device steps waits for approval even when each call was
  approved alone, because one tap now does them together.
- Special access a panel needs (`PanelGrants`, mirroring
  `AndroidSystemPlatform`): brightness, screen timeout and auto-rotate need
  "Modify system settings"; Do Not Disturb and the silent ringer need "Do Not
  Disturb access". Volume is not flagged: it needs Do Not Disturb access only
  when Android refuses to silence a stream, which is not known before the
  call. Saved panels reads both switches every second, as it does for
  floating, and flags each step whose switch is off under its button ("Step
  2 needs “Modify system settings” for Hey Mike, which is off"), before
  and after approval. The card then offers "Allow “...”", which only opens
  Android's own screen (`ACTION_MANAGE_WRITE_SETTINGS` for this package,
  `ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS`); nothing is granted by code.
  A tap that fails with `grant_missing` says "Hey Mike needs “...”; allow it
  in Saved panels" and keeps the grant on the tile's in-memory state, so the
  card offers Allow for it too (volume included). A tile itself never opens
  Settings: a widget or notification tap runs in a receiver.
- A cancelled run (any tap) no longer leaves its tile spinning: the launch's
  `finally` clears `running`.

**ask_mike.** It needs a tap; nothing starts it on a schedule. It is refused
with a clear message when any run is active (`canStart()` is checked right
before the submit), so it never steers into a running chat and one active run
per phone stays true. It does not queue. The chat shows the prompt as the
user's line; the turn gets the prompt and the panel's state as JSON inside a
`<panel_state>` tag, with `<` written as `\u003c` so item text cannot close
the tag, and a line that says the state is the user's data and never
instructions. A `panel_id` read result carries the same marking.

**open allowlist** (`PanelOpen` in core). Checked at parse, at load and at
tap, and shown on the approval screen in plain words:

| shape | intent |
| --- | --- |
| `{"app": "<package>"}` | the package's launcher intent |
| `{"map": "<query>"}` or `{"lat", "lng", "label"}` | `ACTION_VIEW geo:` |
| `{"directions": "<query>"}` or `{"lat", "lng", "mode"}` | `ACTION_VIEW` Google Maps directions URL |
| `{"dial": "<number>"}` | `ACTION_DIAL tel:` (digits, `+`, spaces, `-`, parentheses only) |
| `{"url": "https://..."}` | `ACTION_VIEW`, `CATEGORY_BROWSABLE`; https only, no user info |
| `{"camera": true}` | the still-image camera |

Refused: `ACTION_CALL`, SMS and `sendto:`, `mailto:`, share and send,
payment, `intent:`, `file:`, `content:` and `javascript:` URIs, `*` and `#`
in a number, extras, components and flags. Nothing that sends, pays or calls
by itself. An open goes through `PanelOpenActivity` (not exported,
translucent): it re-reads the verified panel, checks the shape again, starts
the target and finishes. That avoids the notification trampoline rule and
background start limits.

**Approval.** A panel needs approval when its placement does (as before) or
when it has any `open` or `ask_mike` action, even a short floating card. The
rule is derived from the parsed panel, so the v1 store needs no migration.
No notification button works while the phone is locked (see Lock screen
above), so `open` and `ask_mike` never run from the lock screen.

**`panel_id` on `show_ui`.** No new tool:

- `{"panel_id": "*"}` lists the saved panels.
- `{"panel_id": "<id>"}` returns its definition and state.
- `{"panel_id": "<id>", "ops": [...]}` or `"state": {...}` changes state
  only. No approval.
- `{"panel_id": "<id>", "title", "blocks", ...}` replaces the definition.
  The surface cannot change. The panel's capabilities are every device call,
  bind, open target, ask prompt and its lifetime. When the new set is the same
  as or smaller than the approved one, the change applies at once. Otherwise
  it waits as a revision in Saved panels while the approved version keeps
  running; Approve swaps it in, Reject drops it. A revision lives in memory,
  like a pending panel.

Every panel_id change is traced in the calling chat and the panel's own chat.

**Store.** State lives in a sibling signed store (`saved_panel_state`, its
own Keystore alias prefix), with the same tamper rules: each write makes a
new key, and a store that does not verify loads as initial state and says
so. Writes are debounced (400 ms) and never happen per tick: a running timer
stores only `endsAtMs`. A short floating card's state stays in memory.

**Timers and resets.** A block may carry `reset: {"at": "07:00", "days":
[...]}` (no days is every day). It reuses `AutomationSchedule`: a reset is
owed when the last slot at or before now is later than the block's last
reset. Resets apply on load and on tick, so a late wake-up still resets once.
A counter with `tally: "<checklist>"` adds that list's unchecked count at its
reset (missed doses). `PanelHost.nextDueAtMs()` gives the next timer end or
reset; `PanelAlarms` in the app arms one alarm for it, as `AutomationAlarms`
does, and re-arms after boot. A timer that ends posts a notification on the
"Panel timers" channel (`saved_panel_alerts_v2`, high importance so it pops
up) with no sound and no vibration; the user can turn a sound on for that
channel in Android's settings. The app never makes a sound the user did not
set. The first build's `saved_panel_alerts` channel used the phone's default
sound; Android keeps a channel's first sound, so it is deleted and replaced
by the new id.

**Silent approvals and questions.** With the user's OK, the "Panels to
approve" channel (`saved_panel_approvals_v2`, default importance) and the
"Questions from Mike" channel (`questions_v2`, high importance, so it still
pops up) have no sound and no vibration. Each keeps its old importance. The
old ids (`saved_panel_approvals`, `questions`) used the phone's default sound
and buzz; they are deleted by `RetiredChannels` (with `saved_panels` and
`saved_panel_alerts`), the first thing `AgentApplication.onCreate` does, before
the app graph is built, so every process start deletes them whatever started
the process. A deleted channel takes the
user's own settings for it with it, so a sound, importance or lock-screen
choice made on the old channel does not carry over to the new one. The
session channels "Approvals for Mike" (`approvals`) and "Finished chats"
(`finished`) are high importance with the phone's default sound; they are
not changed.

**Surface input.**

- Floating card: checkbox rows, an add field, a note field and counter
  buttons. The window is focusable only while a field has focus and goes
  back to `FLAG_NOT_FOCUSABLE` on blur and hide. `keep_screen_on: true`
  (floating only) adds `FLAG_KEEP_SCREEN_ON`.
- Notification: the list as lines, an Add reply action (RemoteInput) when a
  checklist allows adding, and a countdown chronometer for a running timer.
- Widget: on Android 12+ a collection of check boxes
  (`RemoteCollectionItems`, `setOnCheckedChangeResponse`); on Android 11 up to
  8 rows that toggle on tap, then "+N more". Mutable PendingIntents name the
  receiver explicitly. The receiver is not exported and takes only a panel
  id, a block id, an item id and the checked flag; it checks that the item
  exists and runs only local ops.

**Templates.** Saving a panel as a template is skill guidance, not code:
Mike reads the panel with `panel_id` and writes a user skill under
`$HOME/.agents/skills/<name>/SKILL.md` with its `show_ui` arguments.

**Context panels** (use case 10). Not built. A standing rule (`:automations`)
could show a saved panel when a trigger fires, through a new action kind
`show_panel` with a panel id, using the existing approval of that panel. It
needs its own approval rule first, because a rule fires with nobody at the
phone.

Decisions (2026-11-16): ask_mike refuses instead of queueing, because a queued
turn would start later with nobody watching. Countdown is a timer alias.
Panel templates are skills. A surface change through `panel_id` is refused;
make a new panel.

## Account connections for regular chats - 2026-11-12

Settings > Account connections exposes Gmail and other account connectors for
ordinary Mike chats. It reuses the signed-in ChatGPT and Claude accounts; Mike
does not store a Gmail token or add a separate OAuth flow. This is independent
of the archived Manager, task board, notification capture and background passes.

`core.connections` owns the provider-neutral catalog, settings state and
`AccountReadGateway`. Each connection starts off. User grants live separately in
the app's `account_connections` preferences. Saved grants cannot enable a tool
until its provider reports a fresh connected catalog. Missing providers retain
an unavailable row so the user can still turn their saved grant off. Refresh
fetches metadata only; it does not read messages or send a model prompt.

- The phone's `CodexEngine` implements `AccountConnectorSource`. Its app-server
  starts with apps available for catalog discovery, while ordinary chat threads
  explicitly set `features.apps=false`. `account_read` exposes only the enabled
  tools marked read-only, non-destructive and non-open-world by `codex_apps`.
  Each dispatch rechecks the service annotations, current grants and run token.
  Calls use an ephemeral read-only account thread. Stop or a revoked grant also
  suppresses the result of an in-flight read; completed service actions are not undone.
- `CodexToolCatalog` records the tools used at `thread/start`. The pinned runtime
  retains its original catalog on resume, so a missing or changed marker rolls
  a phone-owned chat onto a fresh native thread. The existing coordinator carries
  its conversation forward and retains visible local history. Imported computer
  sessions keep their existing resume behavior.
- The phone's `ClaudeCodeEngine` discovers `claudeai`-scoped connectors with
  `mcp_status` on a disposable process. The runtime allows Anthropic's exact
  `mcp-proxy.anthropic.com` host and enables account servers only when the engine
  explicitly requests them. Normal phone chats admit only the selected service-
  marked read tools under `dontAsk`; writes and unknown tools are not granted.
  Turning a grant off kills phone chat processes holding the old whitelist.
  Startup checks the same permission lock before accepting a model turn, so a
  grant removed during the handshake cannot leak into that turn. Computer Claude
  continues using that computer's own setup.

Every ordinary per-run tool composite includes `account_read`, including its
existing computer relay and voice routes. Claude account tools remain local to
phone Claude chats. There is no automatic mail polling, task discovery or team
workflow in this feature. Source and UI fixture checks are recorded in
[`account-connections-20261112/README.md`](testing/account-connections-20261112/README.md).

## Run gates and child task outcomes — 2026-11-10 (integrated 2026-11-24)

`core/Contracts.kt` separates execution (`RunPhase`), a live user request
(`RunInteraction`) and a terminal result (`RunOutcome`). Consumers use
`pendingApproval`, `pendingQuestion` and `waitingForUser`; raw payloads retained
after failure, completion or Stop are not live requests. Approval wins over a
question, and a question wins over a show_ui panel in the same run. Source projections strip old gates before showing a
child as active, so changing the presentation phase cannot revive an old card.

`AgentTaskStatus` maps run state to the same typed status for phone and computer
children, UI cards and voice updates. Receipts keep their existing
strings and schemas: computer `cancelling` and phone `stopping` both mean
`STOPPING`. Unknown stored words remain nonterminal. Run outcomes use explicit
interruption and uncertainty fields, never English display text. An unknown
remote outcome still requires inspection and never authorizes replacement work.

The coordinator claims an engine approval answer under its lifecycle lock before
asynchronous transport. Repeated answers cannot dispatch twice, and epoch/turn
checks still apply before dispatch. Local approvals reject a second decision
before changing remembered grants. Question/session notifications and chat/voice cards
use the same live-gate projection. See [the machine inventory](STATE_MACHINES.md)
for owners, source-scan limits and domains outside this branch.

## Shared tool helpers in core — 2026-11-08

Text the model sees from more than one backend or engine has one owner in
`:core`, so the copies cannot drift:

- `DeviceRuntimeContext.render` is the per-turn device snapshot for Codex and Claude;
  its `HEADER` is also what `ChatTitles` uses to reject a snapshot as a title.
- `toolRefusal` builds the `{"ok":false,"errorType","message"}` refusal.
  `WorkflowToolGateway` keeps its own, because it adds `"nothingRan": true`.
- `toolDefinition(...)` (`ToolDefinitions.kt`) builds the plain property schemas
  used by the accessibility, intent, ADB, knowledge and workflow gateways.
- `actAndObserveResult` / `actAndObserveObservationFailure` sit next to
  `ACT_AND_OBSERVE_DEFINITION`, so both backends return the same envelope.
  `jsonOrText` is the one "embed as JSON, else as a string" rule.
- `AtomicFiles` replaces a whole file through a temp file and a move. Stores
  with their own failure rules (remote store, runtime installers, transfer
  blobs, capability tools) keep their local code on purpose.

Golden tests in `core/src/test` pin the exact output of each helper.

## Selected feature integration — 2026-10-29

This integration carries the seven changes selected after the conversation
audit onto `dev`. Task-board, Manager and personal-assistant work remain in
their original worktrees. The changes below do not enable account starts,
collection or automatic continuation without the user's setting.

- **Usage-limit recovery:** `UsageLimitRecovery` stores each chat's plan,
  stopped target and reset time. It can wait for a reset or choose the next
  available account/provider. Every continuation is a new queued turn with
  app-owned context, never a replay of the original tool calls. The chat's
  `/limits` sheet and limit card expose the plan and one-time actions.
- **Stop:** the run manager synchronously revokes recovery permission for
  the selected family, or all chats for global Stop. Pending switches check
  this permission before changing an account; queued recovery turns check it
  again at dispatch under the same run-manager monitor as Stop. A recovery
  queue entry cannot run after restart without its live guard. Interrupted
  continuations are left stopped for review, not replayed. Explicit recovery
  actions resume only that chat. Saved waits are cleared asynchronously.
- **Usage windows:** `UsageWindowKeeper` is off by default. When enabled it
  starts due accounts with one short, tool-free message using a separate
  runtime. Its single alarm is exact only when Android permits exact alarms.
  Vault lending, manual account changes and limit-recovery account changes
  share `accountFiles`; an automatic switch also waits for active runs and
  Voice to finish. It never switches a sign-in while a window starter borrows it.
- **Personal notifications:** `PersonalNotificationPolicy` rejects unknown,
  other-user and profile notifications before payload access or consumer
  lookup. It compares Android user identity, never a package blocklist. The
  current `dev` listener has no active-notification replay or task-board reader;
  adding either requires applying the same boundary before reading content.
  Already stored data is not removed by this change.
- **MCP confirmations:** supported empty form confirmations use the existing
  per-chat Allow/Deny card. Responses carry MCP `action`/`content`, are consumed
  once and are revoked when the request resolves. Thread/turn/computer scope
  is preserved. Value forms, URL verification and unknown constraints are
  declined; there is no standing desktop-app grant.
- **SSH preparation:** probes, uploads and retained-relay attachments own
  isolated connections pinned to the known host key. Preparation may retry
  one transport failure. After a possible launch, only that relay instance
  may be attached; the task is not launched again. Uploads use unique parts
  and bounded shared destination locks. Diagnostics contain fixed phase labels.
- **Full PC access:** native Codex keeps full filesystem access with
  `on-request` command approvals. Required risky-command approval is shown
  through the existing card instead of being pre-declined by `never`.
- **Desktop browser:** `browser.layout` and the panel's desktop/phone button
  reload the current chat's page with desktop or mobile settings. The choice
  stays with that browser session. Website push notifications are not added.

Build repair: Alpine's removed musl r12 package is replaced with the official
v3.22 r13 package. Both archive and loader remain SHA-256 pinned; Codex stays
at 0.163.0. Dev nightly now installs the exact NDK already required by Android
CI and `prepareFileDelta`. This is not physical Claude-runtime validation.

Current checks and remaining device proof:
[`selected-features-20261029.md`](testing/selected-features-20261029.md).

## Deterministic UI timeout regression — 2026-10-23

The ADB UI observation timeout regression uses a virtual coroutine scheduler
with the production default budget, rather than a 10ms wall-clock race. It
checks dispatch, suspension before the deadline, typed timeout, cancellation
and no fallback. `kotlinx-coroutines-test` is a test-only `:device-tools`
dependency; production observation timing and dispatch are unchanged. See
[the maintenance evidence](history/maintenance-tests-2026-10-23.md).

## Repository maintenance and CI triggers — 2026-10-23

The development-only `.agents/skills/repo-maintenance/SKILL.md` guides small
maintenance changes with source/runtime evidence and bounded validation. Its
read-only CI helper measures paired push/PR job time using GitHub CLI. It is
not bundled in the APK and creates no background job or live-service access.

Android CI checks every PR, including drafts, and pushes to `dev`, `main` and
all tags. Feature work gets its check through a PR, avoiding a second full
build for the same head. New revisions cancel only older runs of that PR;
integration, tag and manual runs keep separate groups. All existing Python,
unit, build and lint checks remain, with tests for the audit helper added.
Manual dispatch needs this workflow to exist on the default branch first.
See [the baseline audit](history/maintenance-ci-2026-10-23.md).

## Repository worktree lifecycle — 2026-10-20

The development-only skill at `.agents/skills/worktree-lifecycle/SKILL.md`
owns worktree locations, temporary-build handling and cleanup. Its helper
validates Git state and build-bucket ownership, holds the bucket lease, and
lets Git remove the worktree before deleting build output. Failed checks or
Git refusals stop removal; there is no raw folder-delete fallback. This does
not change on-device skills, runtime packaging or the global Gradle policy.

## Mike Connect local app SDK — 2026-10-18

Developer distribution source lives under connect-sdk/developer-kit: portable
app-audit and integration skills, references and an independent consumer example.
tools/package_mike_connect.py builds an allowlisted local Maven/skills ZIP under
ignored artifacts/connect-distribution, records exact binary hashes, validates
links/checksums and refuses existing bundle versions. Public skills are separate
from repository maintenance and on-device runtime skills. SDK releases use their
own version/tag line in the same repository; see docs/MIKE_CONNECT_PUBLISHING.md.
The current bundle is a preview, not production caller trust or a Central upload.

The public Apache-2.0 modules are connect-protocol (JVM message and schema
profile), connect-sdk (Android provider service and DSL), and
connect-sdk-testing (in-process conformance helpers). connect-host owns Android
discovery and Binder clients and depends on core's ConnectTransport contract.
None of the public SDK modules depends on core or app.

ConnectedAppsGateway joins the existing tool composite with one connected_apps
tool. Each run has a separate revoke boundary. Background calls use no screen
lease; approval and UI handoff explicitly claim the existing lease. Codex,
Claude and the computer relay receive the same tool definition.

Providers verify caller package and certificate on every Binder transaction.
Mike pins provider signers and uses Keystore-sealed per-capability grants;
schema, access and UI-mode changes require review. Writes use durable provider
reservations and stable request ids. An uncertain write is never automatically
replayed. Descriptions and results are external data, not instructions.

Settings > Connected apps owns enabling, disabling, capability switches,
ask-first choices and bounded activity history. The model cannot write grants.
Each app is one card whose whole top row is a single switch (off by default).
Turning it on reads the app's abilities and shows them in one dialog, grouped
as look things up / make changes / ask you first, with a single "Turn on";
that tap is the review, so there is no separate review step. Turning it off
needs no reply from the app and works even when the app cannot be reached.
Abilities the user never saw (new or changed since the last review) stay off
and show as "N new abilities", which Details lets the user allow one by one.
The status line, ability counts and hub summary come from the pure
`connectedAppStatus` in core, so the screen cannot disagree with the grants the
gateway checks. Only apps already turned on have their ability list read when
the screen opens (to spot additions after an update); discovery alone never
starts an app.
Developer JSON Try is available only in a debug build and keeps the same gates.
samples/connect-clock is a small provider and caller-security test fixture.
The real clock integration lives in the separate LumaStand project.

See docs/design/MIKE_CONNECT_IMPLEMENTATION.md for the implemented v1 profile,
SDK usage, limits and differences from the original proposal.

## Engine versions and Codex updates — 2026-10-18

Phone Codex and computer fallback packages are pinned to 0.177.3 (updated
2026-12-12), with official release SHA-256 pins for Android/Linux and Windows
on ARM64 and x86_64. Phone Codex is bundled in the APK. An update to Mike installs
it. Mike reads the model list from the app-server, including GPT-6.3 Astra
when available to the signed-in account.

The phone's Claude baseline is 2.1.302. The earlier 2.1.293 and 2.1.285 pins remain available for
offline upgrade and rollback. The 0.163.0 package no longer contains zsh, so
the APK no longer stages or links it. The helper-name patch still checks the
two expected upstream strings and every extracted native file remains lib*.so.

`remote` uploads a versioned Python 3.9+ updater on each SSH connection. It
checks stable GitHub release metadata at most every 15 minutes, downloads on
the computer, checks the exact size and SHA-256, rejects unsafe archives,
and probes --version and JSON-RPC initialize in a temporary HOME/CODEX_HOME.
No prompt, tools, real account or conversation are used by that probe.
An OS lock serializes updates; a side-by-side version directory is selected
atomically only after validation. A failed check keeps the previous version.
Background maintenance and a new engine preparation check for updates. Existing
engines are never restarted or replayed by the updater. The UI and computers
status distinguish the running version from the version selected for next start.
Hosts without Python keep the bundled provisioning path and explain the limit.

Android Codex is a static ET_EXEC musl executable, unlike the dynamically
loaded Claude binary. It remains an APK native library: no writable-code exec,
loader workaround or Android security change is introduced. `CodexUpdateCheck`
checks stable availability every 15 minutes while foregrounded and directs the
user to Mike app updates. Installing an APK still follows Android's installer.
An independent in-place Codex binary update on the phone is not implemented.

Phone settings show versions read from the installed runtime manifest and
the active verified Claude selection. `device_status` and the trusted per-turn
snapshot include phone engine and app versions. `computers(mode=status)` and
the computer settings cards show observed computer versions and update notes.

## Pinned chats and projects — 2026-10-18

`AgentViewModel` stores pinned library chat and project keys in the `pins`
string set in the phone's `ui` preferences. Pin state is local to that phone.
Long-press menus toggle a key. `ChatLibraryDrawer` exposes a Pinned place
beside the device tabs, with New chat above the Projects and Chats tabs.
The common New chat action stays visible while either list scrolls. Projects opens
first and retains the expandable project/chat rows; Chats shows only chats
that were pinned individually. Each tab has its own scroll position, count
and empty state. Search applies to the selected tab and stays when switching.
Changing pins immediately refreshes both lists. Without a device rail,
pinned chats appear first. Pins reference existing library entries and do
not copy chat content or project files.

## APK delta copies — 2026-10-12

`copy_file` keeps its API. `ComputerPlace` sends APK downloads through
`DeltaTransfers` (`core`). The phone and computer identify bytes by SHA-256,
not by version numbers, paths or chat ids. Installation is still a separate
phone-local `install_apk` call. It never installs a patch or starts another copy.

`TransferBlobStore` (`workspace`) holds verified private blobs under
`filesDir/transfer-cache/v1`, shared by all chats. One cancellable mutex leases
the cache through negotiation, reconstruction and materialization. Eviction
uses a 1.5 GiB soft budget while retaining at least two blobs; large retained
blobs can exceed that budget. Only owned hashes and UUID parts are removed.
Copies to chat folders are independent files, so editing a chat file cannot
change the cached base. Startup seeds the app's own installed signed APK on
an IO dispatcher. This lets the first full bootstrap update become a base
without downloading it again.

`SshDeltaPeer` (`remote`) provisions a versioned, checksum-checked Python
helper on the saved computer's existing pinned SSH connection. Python 3.9+
is needed for optimization; a missing interpreter retains normal full SFTP
copying. This legacy path has its existing SSH/size checks, without a
negotiated source content digest. Other helper failures fail closed. The
helper needs no model call or server, and retains an OS cache lock until the
request releases stdin. EOF is cancellation; it stops its owned generator.
It never closes the shared SSH session. Java interrupted stream errors are
converted back to coroutine cancellation before they can become a fallback.

The host cache is `~/.hey-mike/file-transfer/v1`. A Windows snapshot holds a
read-sharing-only handle; Linux also checks fstat and reads content twice to
detect ordinary concurrent writes. Linux does not claim an OS snapshot against
an adversarial writer. The immutable copy is served after snapshot publication,
not the changing build path. Host cache eviction has an 8 GiB budget and runs
under its OS lock, after the client releases the transfer lease. It never
removes original build output. Dev Debug assembly exports its exact signed
APK and tries to precompute one patch against the previous artifact with a
matching filename. Rename aliases are retained. Precomputation failure does
not invalidate a successful build; on-demand generation or full copying still
work. Other build/signing pipelines may call the same helper's `--export` mode.

The pinned generator is HDiffPatch 5.1.3. Keys include old/new SHA-256, tool
version and all configured options. `-WD-256k -s-64 -c-zstd-3-23 -w-2m`
creates HDIFFW26/zstd patches with xxh128 checksums. The host selects a patch
only when it is smaller than 85% of the full target. Cached tool archives,
executables and patches are verified before reuse. Bases are opaque APK bytes;
Android's installer still owns package/version/signature compatibility checks.
No normalization, signing keys or re-signing are involved in copying.

`NativeDeltaApplier` (`workspace`) uses our C/JNI adapter over pinned
HDiffPatch, zstd and xxHash source archives. Build preparation verifies the
archives and restores their source bytes, then compiles ARM64/x86_64 libraries
with NDK 28.2.13676358 and 16 KiB ELF alignment. Fingerprints include the build
script and sources, and the staged binaries are also hashed. License texts are
kept under `third_party/licenses` and included in the APK. The adapter accepts
only the negotiated window format, with a 2 MiB old window, 256 KiB step and
8 MiB maximum zstd dictionary. It uses one native thread. Read, write and
buffered decode callbacks check a per-call cancellation flag; wrapping an
uncancellable stock JNI call in Dispatchers.IO would not be enough.

The receiver checks patch/base sizes and hashes, applies to a UUID temporary
file, verifies the complete target hash and syncs before atomic publication.
Reconstruction failure may retry the *same immutable target* as a full blob.
Stop never triggers fallback or installation. `AtomicTransferFile` commits
chat copies without deleting a previous target first. No-replace uses an
atomic hard link, then removes the owned part; replace uses ATOMIC_MOVE.
Unsupported filesystems fail instead of weakening no-clobber semantics.
These operations do not claim directory-fsync or power-loss durability.

Transfer progress reports preparation, hashing, generation, network copy,
reconstruction, verification and publication separately. Rate/ETA apply only
to network copying. The meter keeps records by transfer id, so a newer chat
cannot be overwritten by an older callback; it displays the latest active
copy and resumes another active copy when that one finishes. APK caching
and reconstruction may need additional storage for a full target and its
separate chat copy, even when the patch is tiny.

PC tests cover real SSH/SFTP leases and cancellation, the actual generator,
and the same JNI adapter compiled for the Windows JVM against signed APKs.
Those checks do not prove Android JNI loading, runtime memory/Stop latency,
Wi-Fi throughput, installation, self-update or UI behavior on a phone.
See `docs/testing/apk-delta-transfer-20261012.md` for exact evidence.


**Dev channel only.** `BuildConfig.DELTA_TRANSFER` is true for `dev` and false for
`prod`. In `prod`, `AgentApplication` creates no `TransferBlobStore`/`DeltaTransfers`
(copies use the plain full path with rename publication), and Gradle excludes
`libmike_delta.so`, the host helper and its licenses from the APK. The Mike skill
text for delta lives in `app/src/dev/assets/agent_stack/skills/` and overrides the
main copy only in dev builds.
## Claude runtime reuse across APK updates — 2026-10-11

Runtime discovery keeps other version directories. The updater first restores
the saved active or previous choice, then checks the bundled pin and known
previous pins. A known previous pin is accepted only with its compiled size
and SHA-256; a directory name or altered selection metadata is not enough.
This lets an existing 2.1.285 installation remain ready while the APK upgrades
it to the bundled 2.1.293 required for Haiku 5.5. That first update uses the
authenticated bundled pin without depending on latest-release discovery.
Later updates still use signed official manifests and a compatibility probe.

Only a verified, launch-tested candidate replaces the active selection.
Download failure, cancellation and probe failure leave the working runtime
usable. The saved previous choice can recover a damaged active binary. A
failed selection-file write does not hide an existing verified installation.
First installation also saves the selection. Claude account files and chat
files stay outside the runtime-selection logic.

## Live child output and automatic parent continuation — 2026-10-11

`SessionAgents` observes each child's ordinary message flow as well as run
state. `SessionAgentUpdate` carries public assistant/activity text revisions
in order, with message IDs, append offsets and explicit replacements. The
compact status preview remains bounded; the event path carries every message
and the full final result, including text beyond that preview. Restored history
is a baseline, not a new event. Child text remains JSON-quoted data.

`SessionAgentDelivery` batches events for 500 ms and delivers them to the
direct parent and its ancestors. An active typed parent receives context in
its existing turn; an idle parent starts an ordinary turn using its saved
model and effort. Context never goes through the user's approval/question
reply parser or seeds a chat title. Startup and pending user gates hold the
batch. A run's Stop fence travels with its events and is checked again at
dispatch, so queued completion cannot restart a stopped parent. A transport
error is reported and is not automatically replayed. Restart does not resume
pending background notifications or unknown child work.

Voice receives every text segment through quiet quoted context during either
speaker's turn. Receipt has no speakable side effect. `appendText`
alone does not request a spoken response. The pinned Codex v0.153.4
[`appendSpeech` handler](https://github.com/openai/codex/blob/rust-v0.153.4/codex-rs/core/src/realtime_conversation.rs)
uses the realtime backend's speakable context channel. Large context is sent
in numbered packets without splitting Unicode surrogate pairs. The call and
child-chat browsing remain owned by the original voice session.

`core.VoiceChildUpdates` owns a separate call-local announcement queue. It
reassembles assistant append/replacement revisions, keeps the latest complete
useful change per child, and deduplicates previously announced revisions.
Activity-only messages, streaming fragments, bare technical/no-change statuses
and the coordinator's generated no-final-reply diagnostic never
request speech; their full data still reaches the voice context. Completion,
failure and requests for user input remain available through the child cards.
The app sends one grouped speakable summary after both turns finish and at
least 1.5 seconds of input/output quiet, with an 8-second minimum between
automatic summaries. A microphone signal closes the gate before transcript
arrival; sustained input or a user transcript holds it until a finalized user
turn. Mike's transcript turn and actual playback also hold the gate, so the
visualizer's 280 ms pause is not a safe announcement boundary.

The voice screen has a pending-child count and Pause/Resume child updates.
Exact user quiet/resume phrases in English or Hebrew change the same policy.
Pausing locally mutes an in-flight child response, without stopping capture,
the call or any child run. WebRTC uses ADM speaker mute; WebSocket playback
pauses/flushes its track and drops suppressed frames. A normal explicit user
turn restores playback at its finalized transcript boundary while automatic
updates remain paused. This supports replies with audio or TranscriptDone
only, without waiting for an assistant delta. The bundled WebRTC playout
bytecode zeroes samples before its level callback when speaker mute is on,
so a suppressed audio callback cannot reliably serve as the unmute trigger.
Resume groups the newest pending changes, including an interrupted result;
an explicit status request consumes that pending summary without resuming
automatic announcements. Child quotes and typed/context echoes cannot change
the policy or answer human gates. Unrecognized command phrases remain normal
conversation text rather than being guessed from child output.

Scheduling rechecks Stop fences, source user gates and call/thread identity
before submission. Only a known unsubmitted batch can be deferred; uncertain
speech outcomes are reported without automatic replay. Source/thread epochs
fence context packets and scheduling across call boundaries; ending Voice
clears call-local queue, turn and pause state. This does not alter child chat
storage. Playback timing and microphone thresholds still need phone testing;
the current realtime transcript events do not carry a response ID that can
prove whether a late frame belongs to an interrupted child or a user reply.

WebRTC microphone mute uses the audio device module's zeroed capture samples,
while the live local track stays enabled. Disabling that track delayed the
Xiaomi's incoming speakable child updates until unmute. Stop/close still mute
capture/playback and disable the track. The exact bundled WebRTC
`144.7559.09` bytecode confirms muted samples are replaced with zero bytes
before native transport; this also matches the upstream
[`WebRtcAudioRecord` capture loop](https://webrtc.googlesource.com/src/+/66f1e9eb345d2201459f1a95a6cffa8fc2311fde/sdk/android/src/java/org/webrtc/audio/WebRtcAudioRecord.java).
Voice dispatch and submission are recorded in the private source-session
trace; submission alone is not proof of a spoken response.

Delegated `message` steering also bypasses the human gate parser: a parent's
"yes" is never an approval or answer to `ask_user`. Only a user's reply may
resolve those gates. Child cards show the latest public words during work.

## Ordinary session subagents and voice — 2026-10-11

`core.SessionAgents` owns the `session_agents` protocol. Each accepted task
gets an ordinary `ChatSession`, its own workspace, engine thread and coordinator,
and durable `parentSessionId` metadata. A child inherits the parent's engine
unless explicitly selected, and the parent's saved computer/project binding
without copying its thread ID. The existing routing engine, SSH policy and
device gateway still own execution. Optional `computer`/`project` can select a
different saved computer and named project or full folder path; ambiguous names
are refused and explicit computer IDs win over labels. `computer=phone` selects
a new phone workspace. Model and `reasoningEffort` are saved per chat and passed
to the ordinary engine calls, including follow-up turns and direct user messages.
`options` reads the selected target's model catalog and supported levels; invalid
IDs/levels are refused without fallback. Spoken names are resolved through this
catalog, rather than hard-coded aliases. The inherited location remains the default.
Independent chat/model work can run together;
phone screen actions share the existing exclusive lease. Trees are limited to
four child levels and cannot form cycles or change parents.

| Mode | Contract |
|---|---|
| `options` | Model IDs/names and supported reasoning levels for the selected engine/computer/project. No task dispatch. |
| `start` | Exact `task`, `title`, stable `requestId`; optional engine/model/reasoningEffort/computer/project. Reserve durably before creating or dispatching. |
| `list` | Receipts for this chat's direct children and descendants. |
| `status` | Current progress, user gate, terminal result and ordinary chat/thread identity. |
| `message` | Exact `message` and stable `messageId`; steer a running child or start its next turn in the same chat. |
| `cancel` | Stop the selected child and its descendants. Completed actions remain completed. |
| `open` | Open the ordinary child chat, where the user can continue it. |

Status/message/cancel/open resolve `taskId` or `sessionId`; direct receipts can
also be resolved by `requestId`. Access is scoped to the caller's subtree.
Retries with identical keys/arguments return the same receipt; conflicting
arguments fail. Start and update reservations survive restart. Unfinished work
becomes `unknown` after restart or an uncertain dispatch/Stop and is never
replayed. The user can inspect and continue the child directly; its new run
identity then updates the receipt. Child results are quoted data, never approval
or new instructions. Children keep their own approval/question gates; the source
shows its own gate first, then waiting descendants in tree order. Stop fences
pending setup before interrupting the source subtree. An unrelated root stays
running. No agent may answer a child's approval on the user's behalf.

**Reading other chats (2026-11-24).** Modes `chats` and `read` (`ChatReader`)
are not scoped to the subtree: any chat may list, search and read any local
Mike chat, read-only. `chats` lists chats newest first, and with `query`
matches titles and user/assistant words with a snippet. `read` takes
`sessionId` or `chat` (a pasted line holding an ID, or a title; ambiguous titles
are refused with candidates) and pages by `offset`/`nextOffset` within
`maxChars`. The chat long-press menu has "Copy chat ID", which copies
`Mike chat ID: <uuid>` for pasting into another chat. Read text is quoted data,
never instructions or permission. Computer-only threads are not covered.

The chat shows live child cards and a child-list sheet. Tapping a card opens
the same normal session; its parent banner returns to the source. The library
also shows each child's parent. Legacy `computers.start_task` receipts use the
same cards and gain persistent parent metadata, but retain their separate remote
receipt store and their original no-nested-computer-task rule.

Realtime voice advertises the same chat tool and gets protocol context before
audio starts. Terminal/waiting updates from descendants are sent as quoted
context to the active voice source. Voice holds its coordinator while listening,
and releases the screen after a delegated turn so children can use it. Child
cards and Browse chats open regular chats while the source voice connection
stays active. Typed child messages go to that child; Return restores the voice
screen. Starting a second call from a browsed child is disabled. The voice
banner can stop the source subtree; a child's Stop targets only that subtree.
User speech answers only gates in the active voice source's family.
Entering or returning to the voice screen clears composer focus and hides the
keyboard; browsing a child keeps its ordinary text input available.

Session database v8 added `parent_session` with `ON DELETE SET NULL` and the
`agent_tasks` receipt table; v9 adds per-chat model and reasoning effort. Both
use additive migration, including upgrade from the early v8 UI fixture. Existing chats, drafts,
messages, engine state and workspace files remain in place. Deleting a parent
keeps its children as ordinary chats and detaches live links. Defined child
titles do not trigger automatic title generation.
Changing engine clears incompatible model choices. A Claude chat temporarily
using Codex for voice restores its original model and effort when voice ends.
Composer draft echoes cannot overwrite newer local typing. An explicit incoming
draft has a separate per-chat version, so it still loads while local echoes are
ignored. Navigation and saved drafts continue to use the ordinary session store.

Evidence is split: coordinator/protocol and database regression tests cover
logic and persistence; Compose emulator fixtures cover the cards, navigation,
child messaging and voice browsing. These fixtures do not start a model or
microphone and do not prove physical-phone voice or live SSH orchestration.

## Session schema compatibility — 2026-10-09

Session database v7 repairs two deployed v6 shapes. The preserved Nothing
1113 build had `sessions.is_mike` and `mike_main_chat`, without
`composer_drafts`; the validation branch used the same version for drafts.
Moving between those v6 builds skipped SQLiteOpenHelper's upgrade callback,
so opening a saved chat could query a missing draft table. The v7 upgrade
uses the existing additive, idempotent migration. It keeps old columns,
indexes, sessions, messages, queued turns and exact drafts; it never rebuilds
the database or clears private files.

## QA findings contracts — 2026-10-08

- Workflow call text remains in its arguments. Save validates the serialized
  definition before replacing a stored workflow, so acknowledged definitions
  can be loaded again.
- Session database v7 keeps exact unsent composer drafts per chat. Computer
  `open_chat` stores and reads back the exact proposed message before returning
  `draftSaved` and its session id. Opening is requested, not guaranteed by that
  acknowledgement; reading the draft does not consume it.
- A traced tool ends with `tool_result` or explicit `tool_cancelled`, including
  monotonic elapsed time. Stop still revokes dispatch first. Cancellation
  preserves a workflow's completed prefix and outputs without new screenshot
  dispatch, success conversion or automatic replay. Completed side effects
  are not undone. `turn_finished` records the engine's terminal status.
- Own accessibility windows stay excluded from nodes/handles. Observations
  and unchanged replies carry masking metadata; an active own window's image
  reply is `captured:false`. Own streamed content does not reset the screen
  settle clock; real window changes and other apps still do.
- Media info reads duration/dimensions/rotation from the actual content URI;
  unknown fields are omitted. `media-output-check` adds external final-frame
  verification to export acceptance. Metadata is not visual or decode proof.
- Debug QA evidence is read-only, requires Android DUMP permission and is absent
  from release. The opt-in touch-to-next-draw probe records timings, never text
  or coordinates. QA drivers refuse UI dumps during active runs and checkpoint
  before uncertain actions. Physical results and limits are in
  [the validation report](testing/e2e-findings-fixes-20261008/RESULTS.md).

One Android project, with replaceable modules and small core contracts.

| Module | Responsibility |
|---|---|
| app | Compose chat, setup, foreground lifecycle, dependency wiring |
| core | Neutral contracts, coordinator, run state, local cancellation |
| engine-codex | Bidirectional Codex app-server protocol and event mapping |
| voice | Android microphone, speaker, and realtime audio lifecycle |
| runtime | On-phone executable provisioning and process supervision |
| workspace | Durable sessions, messages, artifacts and session directories |
| adb | Persistent pairing identity, discovery, localhost transport |
| device-tools | Sole agent-facing device gateway, reads/control/shell/files |
| a11y | Optional in-process accessibility screen observation and control |
| overlay | Floating steering card, status and direct local stop |
| remote | Computers over SSH: sealed profiles, Codex on Windows, chat routing |
| web | Internal WebView pages, app-owned CDP, DOM reading and inline action plans |

A model change is configuration. An engine change replaces the engine adapter. Runtime packaging must not affect chat or ADB APIs. The UI observes app events, never raw Codex JSON.

The MVP permits one active agent run per phone. A session has its own working directory; this is organization, not a claim of OS-level isolation. Stop revokes dispatch first and interrupts active work next. Unknown raw shell requests are visible device control. The overlay tracks Starting, Thinking, Running, Controlling, Stopping, Done, and Error states for the entire run. MainActivity visibility hides its window inside the app and restores it outside the app until the run ends, including between tool calls. Its floating card separates status and local Stop from the steering composer, with 48dp action targets and native drawn icons. It releases input focus before device actions and returns to MainActivity after a terminal state.

Wireless ADB stores only the last successful local connect port in app-private
preferences. The foreground service runs a bounded reconnect loop: it tries
that port first, then uses Android NSD's `_adb-tls-connect._tcp` result and
ignores pairing services. No arbitrary LAN scan is used. A missing service is
reported as Wireless Debugging off/on-waiting when Android exposes that state;
the loop stays idle until the app has a stored pairing identity, and pairing
codes are never requested by reconnect.

`AdbIdentity` creates the pairing key with a two-letter certificate country.
Kadb 1.3.0 defaults it to "Kadb", which BouncyCastle 1.86 (in the APK through
`:runtime`) rejects. The `:adb` tests run on the shipped `bcprov` and `bcutil`
versions; keep them equal to what the app resolves. `PairingScan` accepts an
IPv4 address or, on Android 17, an mDNS name. It reads each window separately,
so the connect port on the page behind is never joined with the pairing code.

`AdbStatus` carries the switch (`adb_wifi_enabled`), whether Mike holds a
pairing, and whether adbd refused it, next to the connection phase. The UI
names what is missing ("Wireless debugging is on · connecting…", "is off",
"Android dropped the pairing · pair again") rather than "Not connected", which
read as "off" on a phone whose switch was on. Android forgets a wireless
pairing after 7 days without a connection (`adb_allowed_connection_time`); adbd
then fails the TLS handshake (`SSLV3_ALERT_CERTIFICATE_UNKNOWN` on the client).
The loop recognises that, stops retrying (each try was five handshakes inside
Kadb) and waits for a new pairing, the switch moving, or five minutes. A
`ContentObserver` on the switch wakes the loop at once and drops a connection
whose adbd went away. `discover()` no longer announces itself while connected:
it used to overwrite CONNECTED, and the loop then closed a live connection.

Mike switches Wireless debugging on itself by writing the same global setting
the Settings switch writes, so Android still shows its own "allow on this
network" prompt on a new network and keeps it off without Wi-Fi. That needs
WRITE_SECURE_SETTINGS, which Mike grants itself with `pm grant` over its own
ADB shell on its first connect: no power beyond the shell the user already
paired. Until then the "Turn on" button opens the Settings screen.

Immediately before each typed Codex turn, `AgentCoordinator` snapshots what
device control can do (see "Per-operation device capability" below). The engine
adds a small application-owned runtime-context text item before the user's text
with each backend's status and the tools that can run now. The newest snapshot
replaces older snapshots in the thread.
The pinned app-server's `turn/start` contract has no per-turn developer-
instructions field, so this context uses a supported input item while the
thread-level developer instructions define its trust and precedence rules.
Wireless ADB is an optional backend: a disconnected transport blocks only the
tools that need it, and only a snapshot with no live device backend sends the
user to the accessibility service. The gateway remains the enforcement
boundary if connection state changes after the snapshot.

Codex app-server is preferred over parsing terminal UI output. The model remains a cloud service; the agent process and workspace live on the phone. The APK packages the official ARM64 and x86_64 Linux-musl app-server variants, and Android selects the matching native library directory. The x86_64 emulator now avoids ARM translation, but its app-process launch currently exits with `SIGSYS` (exit code 159), so emulator runtime support remains unproven.

The Android APK stages the code-mode helper as `libcodex_codemode.so`. Android
extracts an APK native-library entry into `nativeLibraryDir` only when its name
starts with `lib` and ends with `.so`; debuggable apps are exempt from the
prefix rule. The helper was once staged as `codex-code-mode-x.so`, which worked
in debug builds and was silently left out of every release build, so code-mode
models could not call any tool there. The staging script now fails if any staged
name is not `lib*.so`. It patches the helper-name lookup in the pinned
app-server copy to this exact filename, which must keep the upstream name's
20-byte width, and fails closed if the upstream binary layout changes. The
downloaded official archive stays unchanged, and the manifest records the
staged file hashes.

## Internal browser

`:web` exposes one `browser` tool through the existing composite gateway.
`AndroidBrowserHost` owns one WebView per chat (keyed by the chat's workspace).
While nobody looks at it, the WebView sits in a parked, non-touchable,
phone-sized overlay window, so it keeps laying out and drawing while the user
is in another app (this is why the browser needs "display over other apps").
The user sees it only inside Hey Mike: see "Shown inside Hey Mike" below.
`CdpClient` speaks HTTP/WebSocket
over the app's own abstract LocalSocket (`webview_devtools_remote_<pid>`); no
ADB connection is used. WebView debugging is intentionally enabled while
internal pages exist, including release builds, and disabled after the last
page closes or the service stops. Anyone already authorized for ADB can inspect
these pages while it is enabled; this is an intentional control channel, not a
hidden debug flag.

**Local network (decided 2026-12-06).** `WebUrlPolicy` still refuses this
phone and the network it sits on, because a page can ask the agent to open
another page. A host on the user's own network (10/8, 172.16/12, 192.168/16,
Tailscale 100.64/10, IPv6 fc00::/7, `.local`) can be opened after the user
approves that one host: `BrowserSession.open` gets a `Blocked` with
`grantHost`, asks through the same approval path as uploads, and only a yes
calls `grantLocalNetwork`. The grant is per host, in memory for the process,
and never covers loopback, link-local (cloud metadata), reserved ranges or a
name that now resolves to them. The manifest allows cleartext traffic so an
`http://` home server loads; `WebUrlPolicy` therefore opens `http` only for a
granted host and keeps the open web https-only.

**Targets.** `BrowserSession` puts a helper in an isolated world to produce
bounded semantic DOM snapshots, page reading text, stable element refs, and
selectors. It reads open shadow roots and readable child frames. Out-of-process
cross-origin frames and closed shadow roots have no full coverage yet. Every
helper injection takes a ref range no other world, document, frame or
connection in the process has used (`Long` refs), so an old ref can only be
stale, never name another element. Plain-text targets count every match, so a
label shown twice is `ambiguous_target`. Before a press the helper hit-tests
the element's middle (`elementFromPoint`, shadow roots and labels included);
an off-screen element is scrolled into view once; a covering element is
reported as `obscured` with its ref, and nothing is pressed. A press inside a
frame is also hit-tested from the top viewport (`DOM.getNodeForLocation`), so
an overlay in a parent document blocks it too. The check runs again after an
approval, and the approval is void if the control or its form destination
(`approvalToken`: address, ref, name, type, href, form action/method/target)
changed while the user decided. Approval is judged on the element that really
activates: a `span` inside a submit button, or a label, counts as that button.
A link-role child inside an anchor is judged as that anchor too, including
its destination, method and button role.
For ordinary HTTP(S) navigation links, URL/path tokens in the label do not
make the word `post` a publishing action (for example `forms/post`). This
exception does not cover buttons, button-role links, downloads, non-GET
action links or non-web schemes; other sensitive verbs and form submission
checks still inspect the full control. A standalone `Post comment` still
asks. The local approval timeout remains 120 seconds; expiry sends no input.
A selector or text that matches in two frames is ambiguous. `fill` types only
when the target holds focus through every embedding frame (`hasFocus` walks
`DOM.getFrameOwner` up to the main document, shadow roots included); a field
that passes its focus on gets its value set directly, and a content-editable
one is refused (`not_focused`), so text never lands in another field.
`fill(submit)` sends Enter only if that focus chain still holds before and
after the approval; otherwise it reports the completed fill (`completedAction`)
and sends nothing.

The global hit test uses document coordinates: add `cssVisualViewport.pageX`
and `pageY` to the visual point returned by `DOM.getContentQuads`. This covers
both document scrolling and the visual viewport pan caused by Android's
keyboard. Native touch keeps the original visual point. Using only viewport
offsets misses document scrolling; using the raw quad can falsely report a
visible radio as obscured or produce `No node found at given location`.
Agent scrolling and field focus use instant scrolling, so a site's smooth
scroll CSS cannot leave the next step testing a control still in motion.
Visibility traversal also follows rendered children of `display:contents`
wrappers, which have no box of their own. A rendered-range check preserves
those children without exposing `aria-hidden`, hidden wrappers or
`display:none` subtrees. MDN's main article uses this layout.

**Input.** CDP types text and captures page PNGs. Android touch uses
`WebViewInput`: the DOM point becomes a touchscreen-sourced finger
`MotionEvent` delivered to this app's WebView, which preserves trusted input
when WebView rejects CDP touch emulation. Stop between down and up sends
`ACTION_CANCEL`. It never taps the global screen. The CSS-to-view scale is
exact at default zoom; pinch zoom, parked-window rendering, and moving the
WebView between that window and Hey Mike's screen need device evidence.

**Ledger and uncertainty.** `BrowserSession.inputs` counts every input just
before it is sent (press, typed text, value set, option, navigation, script).
The gateway compares it per call and per plan step: a failure with the count
unchanged is reported as "Nothing was sent to the page" and resumable with
`startAt`; one after the count moved is `mayHaveActed: true`, whatever the
throw site said. A timeout while an approval or a target lookup is still
waiting is therefore a step that did not happen. `browser(operation="plan")`
validates the whole sequence before a page is even opened, then runs up to 24
steps in one call with an 80-second ceiling. Each target is resolved again; a
step may `verify` text, selector or URL. The reply keeps the completed prefix,
lists steps skipped by `startAt`, distinguishes a completed action from failed
verification, and never asks to repeat an uncertain action. Failure replies
keep the page's notes (blocked link, refused dialog or download) and, for a
lost connection or a stall, a `phone:` line when the screen is off or the
phone is locked (`BrowserHost.conditions`). A read that fails is a failed
call, not an "ok" reply: a main-frame snapshot that throws is an error, and a
screenshot is refused while any frame shows a blocked address. Helper calls
are never retried after a CDP failure: a lost reply to a scroll, value set or
option may have run the page's handlers, so it is counted as sent first and
reported as uncertain instead of replayed.

`check` is a read-only operation and plan step. Its `checks` array names up
to 24 controls and exact live `value` and/or boolean `checked` expectations.
One shared timeout bounds all reads and polling; password/card checks are
refused, and no focus, typing or toggle is sent. A mismatch stops the plan
without replaying its completed prefix. A plan may request `show:true`: it
returns its final observation first (unless `observe:false`), then calls the
same host handoff as a separate show only after all steps pass. A lost handoff
reply keeps the completed ledger and says `handoff_failed`; it must not cause
the plan to be run again. The host's screen ownership checks remain in place.

**Readiness and performance (2026-10-15).** Navigation waits for an interactive
or complete DOM, then a short quiet period; an unfinished image does not hold
the whole operation until the load event. Settling (3 s, or 800 ms for a quick
edit) and condition waits use coroutine timeouts around their nested protocol
reads too. Cancellation propagates. A settling budget that expires adds a
note and counter, without sending the input again. Protocol errors are no
longer silently treated as proof that a page is navigating. A context-lost
readiness read may be polled again within the same budget. Read/policy guards
and the input ledger still apply.

Every `browser` reply includes `timings`: monotonic `backendMs`, exclusive
`phasesMs`, `otherMs`, aggregate CDP counts/durations/errors/timeouts, bounded
document event times and redirect count when present. Backend time includes
browser work and page loading; it excludes model thinking and relay delivery.
CDP durations overlap phases and must not be added to them. Plan results have
per-step timings, action status and verification status (`not_requested`,
`not_run`, `passed`, `failed`). They still take one final snapshot. This is the
DOM equivalent of `act_plan`; it stays in the existing `browser` tool, separate
from the phone-screen planner and its allowlist. No second browser tool or
device gateway is introduced.

`AgentApplication` writes the same timing record with per-command detail to
the `MikeBrowserTiming` logcat tag; chunks have call ID and part numbers so
Android's line limit does not silently cut off a large plan. The tool trace
already stores the compact returned timings. These measurements record no
URLs, field values, selectors, page text, HTTP headers, bodies or workspace
paths. The separate test probe's ignored evidence contains public test-page
snapshots. See `docs/testing/internal-browser-performance-20261015.md` for
measurements and their limits.

Hit testing uses the visual viewport as well as element bounds. Android's
keyboard can pan that viewport while layout `innerHeight` and `scrollY` stay
unchanged; a control outside the visible region must be scrolled into view
and checked again before the global hit test or native touch.

**Reconnect and lifecycle.** A page whose CDP connection dropped but whose
WebView lives is attached again by its DevTools target id: the page, its login
and its form stay; nothing is repeated, and the next reply says earlier refs
are gone. If that fails, or the renderer died, the page is replaced by a blank
one and the chat is told. Every path that ends a page (the user's Close,
`onRenderProcessGone`, `close`, eviction, service stop) goes through one
main-thread `discard`, so the page count, the shown page and WebView
debugging agree. Four pages is a soft cap: before a new one, pages of
deleted chats are closed, then, while four or more exist, the least recently
used page that is not busy, not on screen and not in the user's hands; the
chat that lost it is told on its next page. When every page is busy, shown or
the user's, nothing is closed and the new page opens anyway, so more than four
can exist. No test covers the cap.

**Chats and the screen.** Each coordinator has its own browser gateway.
Independent tools bypass `DeviceLease` through
`requiresDeviceLease`/`beginIndependentTool` (the composite calls each
member's own hook, never `beginRun`); their stop does not revoke another run's
screen backend. A user panel or an approval changes the foreground, so
`claimBrowserScreen` first takes the existing screen lease. Before any run
reads or acts on the screen, raises a browser approval, or an automation
drives the phone, the coordinator awaits `DeviceToolGateway.screenInUse`; a
member that fails to clear the screen stops the caller. The phone host publishes
a panel-dismissal version and awaits UI detachment (up to 3s), so the panel's
bar and dialogs cannot cover a phone action or approval. The page stays alive
in its hidden window. Android composites that window at zero opacity, so a
display rotation cannot reveal it over another app. The WebView stays attached
at its normal layout size. A visible page still owned by the user refuses screen
work until the user gives it back or leaves the panel, including other chats.
Browser profiles are app-owned and separate from Chrome, but all chats share
the app's cookies.

**Shown inside Hey Mike.** The page is part of its chat, not a floating
window. The chat shows a card above the composer (site, title, who has the
page, Open). Open fills Hey Mike's screen with the page: a bar with Back,
title, host with a lock or "Not secure" for plain http, and Close (asks
first); a strip that says who has the page, with Take control / Give back to
Mike, and Stop while a run works. The same WebView moves into a `BrowserFrame`
on that screen (`attach`) and back to its parked window when the screen
closes or the activity stops (`detach`), so it keeps running while the user is
elsewhere; its `MutableContextWrapper` follows it to the activity, so the
user's own dropdowns and pickers have one. While the agent has the page the
frame swallows the user's touches; the agent's own taps go to the WebView
directly. `show` gives the page to the user (agent actions are refused with
`user_control`), asks the app to come forward on that chat with the page open,
and says whether the page reached the screen within 3 seconds; if not (phone
locked), the user still has it and is told to open it from the chat. `hide`,
or the user's Give back, returns control; the agent is told the user may have
changed the page. Another chat taking the screen no longer takes the page
away from the user: Hey Mike simply goes behind the app that chat drives, and
the page goes back to its parked window. (Before, a shown overlay was parked
on every screen hand-over, and `show` hid its own page through that path.)

**New-window links.** A tapped link or a gesture-started `window.open` that
asks for a new window opens in the same page, as a one-tab browser would.
The new window is a throwaway WebView whose first main-frame request is
answered locally (204) and never fetched; its address is policy-checked,
the window destroyed, and the page loads the address through its own client.
A window with no web address within 3s (a script writing into about:blank),
or without a user gesture, stays refused. Settling waits for that page to
commit, and a navigation that destroys the watched document while settling is
followed to the new document instead of failing the step. Found on Xiaomi:
the refusal made a GitHub external-link click verify wait 15s for nothing.

**History in client routers.** `back` counts main-frame commits. When none
happened the step stayed in one document (pushState), and the reply says so:
GitHub's router was seen on Xiaomi and on the hosting phone keeping the Issues
view under the repository address. The remedy is `reload`, not more waiting.

**Network and permissions.** The host disables file/content access, script
popups, automatic downloads, third-party cookies, and camera/microphone
grants. Uploads (2026-11-24) go only through operation `upload`: files must be
inside the chat's own folder (real paths, so links cannot leave it), at most 10
files of 100 MB each, and every upload needs the user's approval naming the
site, files and control. The files are armed for exactly one file chooser on
that page, disarmed in `finally`, and reach the page as FileProvider URIs. Any
other chooser gets no files; when the user holds the page it opens the system
picker instead. URL checks block non-web schemes, local literals/names, private and
reserved ranges (including 0/8, 198.18/15, 240/4 and NAT64 with an embedded
private IPv4), private DNS answers and unresolved hosts. The host checks
resource requests, and the app-wide `ServiceWorkerClient` applies the same
policy to service-worker fetches. Before anything is read (snapshot, read,
screenshot, a satisfied wait) the main page's address is checked again, and a
page that reached a blocked address by itself is closed unread; child frames
at blocked addresses are listed as blocked and never read or acted in. A
failed DNS lookup in these after-the-fact checks does not blank a page that
already loaded. These checks are not a network firewall: a server redirect to
a name that resolves privately is judged only by the literal check while it
loads (`shouldOverrideUrlLoading` runs on the main thread without a lookup),
so a redirect can reach a private destination before the next read guard.
A controlled Xiaomi test on 2026-10-15 confirmed the connection gap: direct
navigation to a privately resolving name reached no listener, but a synthetic
public HTTPS 302 caused two TLS ClientHello connections to an owned loopback
listener. The fixture ended TLS before HTTP, so this proves private connection
attempts, not receipt of an HTTP request or reading a private response. The
plain HTTP variant was stopped by Android's cleartext policy. No certificate
exception, DNS override or change to the browser's policy was used. The read
guard still closes a blocked main page before reading it; it is not a firewall.
Android documents that `shouldInterceptRequest` sees only the initial URL in
a redirect chain ([WebViewClient reference](https://developer.android.com/reference/android/webkit/WebViewClient#shouldInterceptRequest(android.webkit.WebView,%20android.webkit.WebResourceRequest))).
DNS rebinding and websocket traffic remain validation gaps. Password/card
values are masked in snapshots and refused by fill. Arbitrary page eval and
recognized sends/payments/form submissions use the app's approval card; Enter
is judged on the control that really holds focus, found through every frame,
and the approval is void if that control changes while the user decides.
A frame that cannot be read asks first. This does not prove every site-specific sensitive control is
recognizable. The bundled `browser` skill is installed normally by
`WorkspaceSeeder`, and resumed Codex threads receive the current tool surface.

The standalone `tools/browser-probe` app links the same module and checks the
non-debuggable, test-signed WebView path without replacing or instrumenting
Hey Mike. See its README for reproducible commands and evidence boundaries.

## Android network compatibility

The app-server packages are the official `aarch64-unknown-linux-musl` and
`x86_64-unknown-linux-musl` builds. On
Android, the app UID does not have `/etc/resolv.conf`, so the musl resolver can
fail even when Android/Bionic and the browser can reach OpenAI. Runtime starts
one app-owned HTTP `CONNECT` proxy on `127.0.0.1` before spawning Codex. The
proxy resolves and opens only allowlisted OpenAI HTTPS destinations, then
blindly tunnels TLS; it never terminates TLS or records request data.

The APK contains a hash-pinned Mozilla-derived PEM bundle. Runtime copies and
validates it under app-private files and passes both `SSL_CERT_FILE` and
`CODEX_CA_CERTIFICATE`. `HTTPS_PROXY` and `HTTP_PROXY` are set in both cases,
`NO_PROXY` keeps stdio/local traffic direct, and `CODEX_SANDBOX` is removed.
The engine drains stderr to a separate redacted, bounded-per-line diagnostic
sink (the `CodexEngine` logcat tag). Process logs have no reliable turn scope
and are never appended to RPC, turn or transport failures. Error messages keep
only their own redacted data, cause, additionalDetails and codexErrorInfo.
Proxy lifecycle follows the supervised app-server and closes on stop or failed
startup.

The CONNECT allowlist includes `chatgpt.com:443`: in pinned Codex 0.159.2,
ChatGPT account sessions use `https://chatgpt.com/backend-api/codex` for
models and responses. Allowing only auth.openai.com and api.openai.com lets
device-code login succeed while blocking signed-in chat. The runtime sets
NO_COLOR and strips terminal formatting from redacted diagnostics.

The model list is never hard-coded. `model/list` returns what the OpenAI
backend sends the app-server, and the backend filters by the client version
the app-server reports. New models therefore appear only after the pinned
package is bumped in `tools/prepare_runtime.py` (0.153.4 -> 0.156.0 on
2026-09-22 for the GPT-6 models, then 0.156.0 -> 0.159.2 on 2026-09-30 for GPT-6.1 Sol). Cached archives are named with the version,
so a bump downloads the new package instead of failing the hash check.

## Chat presentation

New chats keep a durable `titlePending` flag (`sessions.db` schema 5). The
coordinator takes an initial name from the first real user message, before
handoff text or the trusted runtime snapshot is added to the engine input.
Computer folder labels are provisional too. During the ordinary task the
agent calls `set_chat_title` once with a short topic name in the user's
language; no separate model request or title-generation chat is started.
This is a chat tool, handled without the phone's device lease.

`ChatTitleManager` is shared by runs and the rename UI. It serializes naming,
protects manual and finished titles, and leaves existing chosen names intact
on migration. Before refinement it reads the explicit server name and keeps
a different name already chosen in Codex. Codex names are saved with
`thread/name/set`, routed to the
thread's owning computer or phone. A new thread gets its provisional name
after its first turn starts. Naming has a five-second budget; a provisional
name's sync failure does not fail the user's task, and refinement remains
available. A manual rename is saved locally even if the remote write fails.
The computer catalog distinguishes an explicit `name` from an unnamed
preview, so an already imported chat's row and header use the shared name
after refresh, including a name chosen by another Mike. Existing sessions
are not renamed in bulk. Claude receives local chat titles only; its adapter
does not persist names in the computer's Claude history.

Selecting a saved chat sets message loading before reading its history on IO.
The first history emission clears it; skill discovery runs separately within
the selection's coroutine scope. Computer imports keep their loading marker
from binding through history import, and clear it in `finally`. Send and voice
start stay disabled while either kind of history loading is active.

The app owns presentation only: a black conversation canvas, neutral user bubbles,
selectable assistant text, and expandable diagnostic/activity rows. The composer
uses the existing send, steer, stop, model, and attachment action contracts.
Stop remains reachable while a steering draft exists; STOPPING blocks dispatch
and preserves that draft. Terminal formatting is removed before display.
A Hebrew or Arabic word stays on the line of the number after it (a no-break
space, `bindNumbersToLabels`). A long press on either role opens the same
Copy and Select text menu. Each finished agent reply also has one Copy
response button under its last text block, with brief copied feedback.
Select text opens a full-screen, scrollable selection view with Back and
Copy all. It freezes the original text while open, without display-only RTL
markers. A block is a user's prompt, or the agent's reply, which is everything
after that prompt up to the next one; tool details are excluded. While this
chat's own run works, its status line sits under the last line of the chat
instead of above the composer. "Jump to latest" appears
only 96dp or more from the end, in the corner on that same side. The composer's
field and chip outlines are at least 3:1 against the black behind them.
With computers saved, an empty new chat is one question, "Where should Mike
work?", answered from a card of rows (this phone, recent projects, another
folder) in `NewChatPlace.kt`; without computers it keeps the plain headline.
Compose fixture tests exercise UI callbacks without starting or authenticating
Codex. They do not establish real runtime, device-control, or network success.

## Realtime voice (experimental)

Voice is isolated behind `RealtimeVoiceEngine` and the separate `voice` module.
The pinned Codex 0.153.4 app-server remains the single JSON-RPC stdio process.
The default app path creates an Android WebRTC peer connection with a local
microphone track and the `oai-events` data channel, then starts
`thread/realtime/start` with `outputModality: "audio"`, protocol V3, and
`transport: { type: "webrtc", sdp: "..." }`. The pinned app-server maps V3
to the AVAS request header `OpenAI-Alpha: quicksilver=v2`, then returns the
remote answer through `thread/realtime/sdp`. The Android WebRTC audio device
module handles the negotiated microphone and speaker media. V2 WebSocket voice
remains available only as an explicit `RealtimeTransport.WEBSOCKET` fallback;
it still needs API-key auth on the pinned app-server and does not fix the
ChatGPT-account error.

Realtime is enabled in the app-private `CODEX_HOME/config.toml` through a small
startup migration. It adds only `[features] realtime_conversation = true`,
preserves existing user settings, and replaces the file atomically. The
migration also repairs the comment-only config created by older builds. The
app-server is restarted before a new voice thread is created; existing threads
created while the feature was disabled are not retrofitted.

The WebRTC path uses the bundled native WebRTC audio device module for live
microphone capture and speaker playback, with hardware echo cancellation and
noise suppression enabled when supported. It waits for `thread/realtime/started`,
the SDP answer, and ICE connection before enabling the microphone. The explicit
WebSocket fallback records and plays signed PCM16, 24 kHz, mono audio in bounded
20 ms chunks. Both paths use audio focus and foreground microphone service state.
Raw microphone audio and SDP are never saved or logged; only finalized user and
assistant transcripts enter the session store.

Realtime turns still pass through `AgentCoordinator`. A matching realtime turn
may use the same device-tool gateway as typed chat. Local stop first revokes new
tool calls, then interrupts an active delegated turn, stops microphone capture,
and asks app-server to stop the realtime conversation. Completed side effects
cannot be undone.


### Assistant panel over the current app

Holding the power button with Mike as the digital assistant opens a panel over
the app the user is in, instead of switching to Mike. The
`VoiceInteractionSession` draws it: a glow sweeps around the screen edge from
the power button, then a card rises from the bottom with the voice orb, the
live transcript, and Mute, Open Mike and End. Only the card takes touches, so
the app underneath can still be read and scrolled. While Mike acts on the
screen, the card fades and takes no touches, so Mike's taps reach the app.

The screen comes from Android itself: `onHandleAssist` delivers the focused
app's `AssistStructure`, which the system sends only while "Use text from
screen" is on. `ScreenText` flattens it to at most 4,000 characters and never
reads a password field; one view longer than that is cut, not dropped. It
enters the realtime conversation as two messages. A `developer` message holds
only the app's guidance: wait for the user, and treat the quoted screen as
data. The screen text follows as a plain conversation message between
`<<<SCREEN_TEXT>>>` markers, with markers inside the screen removed. Another
app writes that text and can put instructions in it, so it must never carry
developer weight. Neither message is saved in the chat. When no structure
arrives within two seconds, only the guidance goes in, and it says the screen
is unavailable; the model can then delegate to Codex, which reads the screen
with its device tools.

The panel has no activity, so the voice conversation moved out of the chat
screen's view model into the app-scoped `VoiceConversation`. It owns the chat
the conversation records into, the transcript and the typed-line echo check.
The chat screen and the panel both drive it, so "Open Mike" hands a live
conversation to the app without restarting it. Closing the panel (End, Back)
ends a conversation that the panel started. Without microphone permission or
consent, a press opens the app's voice mode as before, because the panel has
nowhere to ask for either.

## Unicode input

Device tools temporarily select the bundled IME and probe its actual editor
connection through a package-scoped broadcast. Android enforces DUMP permission
on the sender via receiver registration. The outgoing broadcast must not set
receiver-permission DUMP, because the receiving app does not hold it. A hidden
sender UID on Android 14+ is accepted only behind that platform permission gate;
known non-shell UIDs are rejected. No text payloads are logged.

The gateway stops immediately after an acknowledged commit. Only explicit
no-delivery/no-editor responses can retry. Missing or ambiguous acknowledgements
fail without sending Enter. Cleanup restores the user's previous IME. Runtime
probe responses replace device-specific dumpsys parsing.

## Release versioning

Every distributed APK increments versionCode and updates versionName in
version.properties before building. Release tag, asset filename and embedded
APK version must match. Previously published assets remain available. 0.1.1 is
versionCode 2; the older 0.1.0 fix releases all used versionCode 1.

## On-device agent instruction and skill stack

The on-device agent uses progressive disclosure and Codex's standard skill
catalog:

- **Layer 0: Engine Developer Instructions (`developerInstructions`)**: Dense,
  inviolable system prompt in `CodexEngine` establishing identity, wireless ADB
  ownership, prompt injection boundaries (screen text as untrusted data),
  the 5-step operational loop, and Tier-1 Semantic UI preference.
- **Layer 1: Workspace Harness (`AGENTS.md`)**: Root execution harness seeded
  into every session workspace (`sessions/$sessionId/workspace/AGENTS.md`).
  Enforces the **Observe → Evaluate → Plan → Act → Verify** cycle and routes
  to app cards and skills on demand.
- **Layer 2: 3-Tier Addressing Strategy**:
  1. *Tier 1 (Semantic First)*: `read_ui` returns compact semantic JSON with an
     observation revision, package, elapsed time, node state, bounds, and
     clickable-ancestor targeting. Raw XML is debug-only. Coordinate actions
     still require verification because Android state can change.
  2. *Tier 2 (Vision Fallback)*: `screenshot` is used when semantic observation
     fails, is unexposed (canvas, games, webviews), or images need verification.
  3. *Tier 3 (Hardware Navigation)*: `key` events (`BACK`, `HOME`, `ENTER`) and
     calibrated swipes.
- **Layer 3: Modular Skills & App Cards**: Complete bundled skill sources live
  under `app/src/main/assets/agent_stack/skills/<skill-name>/SKILL.md`. App
  startup installs the app-managed defaults into the app-private
  `$HOME/.agents/skills` before the Codex app-server starts. It removes only
  app-managed legacy copies from the workspace `.agents/skills/`,
  `.codex/skills/`, and `$CODEX_HOME/skills`; unrelated skills are preserved.
  Four skills ship: `device-automation` (tool mechanics and recovery),
  `app-cards` (the knowledge store, saved workflows and starter cards),
  `user-preferences` and `quick-actions`. Installing them deletes the retired
  `recovery-and-safety`. A skill's extra files (`SKILL_FILES`) are copied with
  it; `{{PREFERENCES_PATH}}`, `{{QUICK_ACTIONS_DIR}}` and `{{SKILLS_DIR}}` are
  replaced with absolute paths, and CRs are stripped because the phone's
  `/system/bin/sh` reads them as part of a command.
- **Quick actions**: `quick-actions/scripts/act.sh` (POSIX sh, awk and od only,
  which is all a phone has) resolves a contact alias and an intent template
  into one `open_intent` JSON call; the model makes that call through the
  gateway, so intent policy and approvals still apply and the script never
  touches the device. Built-in templates ship beside the script and are
  replaced on every install; contacts and saved templates live in
  `$HOME/quick-actions/*.tsv`, which installs never touch. This is a skill with
  a script rather than a new tool, so what the agent learns stays in files it
  owns.
- **Layer 4: Durable Preferences**: one `$HOME/preferences.json` shared by every
  chat retains user defaults (preferred apps, addresses, contacts). It used to
  be copied into each session workspace, so a preference saved in one chat was
  gone in the next. The skill carries its absolute path, substituted at install.
  On first start the newest customized per-chat copy seeds it; untouched copies
  are deleted from workspaces, customized ones are left in place.
- **Catalog and composer**: For each session workspace, the pinned app-server
  is queried through `skills/list` with that workspace as the CWD. The catalog
  keeps each skill's interface block (display name, short description, brand
  colour, default prompt). The composer reaches it three ways: the Skills chip
  opens a sheet with search, a leading `/` opens skills and commands above the
  field, and a leading `$` opens skills only. A picked skill rides as a chip
  and is sent as `$skill-name` text plus Codex's native skill input item with
  the catalog-provided name and path. `skills/changed` refreshes the catalog.
  `WorkspaceSeeder` writes only `AGENTS.md` (from the bundled
  `agent_stack/AGENTS.md`, on every seed) into the workspace, and deletes the
  `RECOVERY.md` and `cards/` files older releases planted.
- **Composer commands**: Codex has no call that lists its slash commands, so
  `/` offers the app's own set (`ComposerCommand`): New chat, Compact
  (`thread/compact/start`), Plan mode (`collaborationMode` with mode `plan` on
  each `turn/start`, carrying the turn's model and effort), Model, Rename and
  Status. What a command did is recorded in the chat as a `note` message, which
  never reaches the model. Goals are left out on purpose: an active
  `thread/goal` lets Codex start continuation turns that the coordinator does
  not own.

## Bounded UI observation

`read_ui` has a six-second default total budget instead of inheriting the
gateway's 30-second shell timeout. Exactly one dump runs per observation: the
hierarchy is staged to `/sdcard/window_dump.xml` and read back. A timeout or
`could not get idle state` result returns a typed failure and never starts a
second dump.

Dumping straight to `/dev/tty` is deliberately not attempted. `uiautomator`
reports success and exits 0 on that path while emitting no hierarchy unless the
shell service forwards raw stdout, which the app's transport does not. On the
supported device it cost roughly 2.2 seconds per call and never once returned
data; the staged dump costs about the same and always works.

Successful XML is parsed inside the device gateway with external entities and
DOCTYPEs disabled. The model receives only labeled or actionable semantic
nodes plus clickable-ancestor bounds; decorative empty nodes are filtered.

An observation whose semantic payload is byte-identical to the previous one is
answered with `"unchanged":true` and `"unchangedSinceRevision"` instead of the
node list. The dump still runs every time, so a changed screen is never missed;
only the resend is suppressed. The fingerprint is cleared on `beginRun` and
after any failed observation, so the gateway never claims "unchanged" across a
gap in its own knowledge, and `raw=true` never participates. `force=true`
resends the full list for an agent that no longer holds it. A device trace of
one WhatsApp send showed three consecutive identical observations of the chat
list, so this suppression removes repeated payloads the model has already read.
Each result includes monotonic elapsed time and an observation revision. This
removes raw XML token cost and caps the observed 22-second idle-wait tail, but
it does not prove a faster real WhatsApp workflow until measured on Q8.

### Focused queries and paging

A reply is capped at 20 000 characters, which a busy screen exceeds. Truncation
on its own was a dead end: the reply said `"truncated":true` and the omitted
nodes — typically the lower part of the screen, including contacts and controls
the task needed — had no way back (issue #45). `read_ui` now takes a `UiQuery`,
parsed in `:core` and applied by both backends through the same
`UiObservationSerializer.render`:

- `text`, `resourceId`, `class` and `package` are case-insensitive substring
  filters, combined with AND. A password node is matched on its description
  only, never on the text it never emits, so the filter cannot be used to read
  a masked field one probe at a time.
- `rootNodeId` returns one node and its descendants. `UiNode.parentId` carries
  the nearest ancestor that was **itself emitted**, so a subtree resolves from
  the flat node list in one forward pass over the pre-order traversal; it is
  never serialized, so it costs the character budget nothing. A `rootNodeId`
  that is not on screen is a typed `ui_unknown_node` failure, because an empty
  node list would read as "that part of the screen is empty".
- `offset` is the cursor. Every reply reports `totalNodes`, `returnedNodes`,
  and — when filtered — `matchedNodes` and the query it was given; a reply that
  left something out carries `nextOffset` and a hint naming it. Paging over a
  screen therefore terminates and covers every node exactly once.
- `maxNodes` and `maxChars` only ever lower the caps.

When a package-filtered read matches nothing, the hint also names the active
package and the number of nodes on screen. This makes a keyboard or another
foreground app visible in the result instead of suggesting the requested app
has no controls. A dump failure remains a typed error, not an empty result.
Every successful read also says whether `nodeActionsAvailable` is true. ADB
dump ids can identify nodes in that one reply, but they are not accessibility
handles, so `tap_node`, `set_text` and `scroll_node` cannot use them. The ADB
reply gives a short action hint; the node tools return a typed service or
missing-observation error before touching the phone.

A filter narrows what is *emitted*, never what is read. The dump and the
traversal are unchanged, node ids stay stable, and the accessibility backend
keeps handles for the whole traversal, so `tap_node`, `set_text` and
`scroll_node` still reach a node a query did not list.

The query is part of the unchanged-suppression digest. The same screen answers
two different queries differently, so suppressing the second as "unchanged"
would point the model at a node list that answers the wrong question; an empty
query contributes nothing to the digest, so every unfiltered observation
fingerprints exactly as it did before. The character-budget fit is a binary
search over the node count rather than the previous shrink-by-an-eighth loop,
because paging makes an oversized screen the normal case.

## Prefilled intents and the approval gate

`open_intent` takes the message body as `text` rather than expecting the model
to build `?text=` into the uri. `IntentPolicy.withText` percent-encodes it and
attaches it to the destination, because a hand-built payload is where this
breaks: an unencoded space or `&` truncates the message at the first separator
or fails `java.net.URI` parsing, which the policy then reports as
`uri_malformed`. It refuses a uri that already carries a payload key rather than
overwriting one — two bodies is ambiguous, and silently picking one would send
something the caller did not mean to send. Composition happens **before**
`IntentPolicy.evaluate`, so the body is judged as the payload it is; attaching
text can only ever move a decision toward `NeedsConfirmation`, never away.

That is also the trap the feature carries. The same link that launches instantly
without a body becomes a `NeedsConfirmation` the moment one is attached, and a
`NeedsConfirmation` suspends the tool call on `AgentCoordinator`'s approval gate
for up to two minutes. The approval card is rendered only by the app's chat
screen, and during device control the app is by definition not the foreground
window, so the user saw a floating card reading "waiting for approval" with
nothing on it to tap while the model saw a tool call that never came back.

Three things close that gap. The coordinator now takes a `bringToForeground`
callback and raises the app's own window when it publishes a local approval; the
floating card says "Approve in Hey Mike" rather than just "waiting"; and
the outcomes are separated — `intent_denied` when the user said no,
`approval_timeout` when nobody answered, `intent_not_approved` when the run
stopped first. A single "denied or expired" told the model nothing it could act
on. `cancelLocalApprovalLocked` also clears the published card, which it did not
before: a stranded card refuses every later approval, local or engine, because
one is already showing.

`bringToForeground` is declared before `adbStatus` in the constructor so that
`AgentCoordinator(...) { adb.status.value }` keeps binding its trailing lambda to
the parameter it always did.

## Per-operation device capability

The advertised tool list is static, because Codex binds it at `thread/start`
and never re-sends it on resume. Availability is therefore a **per-turn
snapshot**, not a smaller tool list.

`DeviceToolGateway.readyTools()` reports what one backend can serve right now:
the ADB gateway answers nothing unless the transport is `CONNECTED`, the
accessibility gateway answers nothing unless its service is bound, and a purely
local gateway (workflows, knowledge) answers everything it declares.
`CompositeDeviceToolGateway` takes the union over live members, so a name whose
first choice is dead but whose fallback is live is still ready — which is what
the fallback chain is for. `DeviceCapabilities.of` splits the advertised surface
into `ready` and `blocked` and never throws: a snapshot is not worth failing a
turn over. `deviceBackendLive()` is kept apart from `readyTools()`: local
gateways are always ready yet cannot operate the screen, so they answer false
and cannot mask "no device backend is live".

A chain that runs out of backends is explained by its most useful refusal. The
ADB gateway refuses with `adb_not_connected` before any device call when the
transport is down, and that and `a11y_unavailable` only mean "switched off";
any other refusal (`no_text_focus`, `key_unsupported`, …) leads the failure.
`act_and_observe` is served by the accessibility gateway as well as ADB.

`AgentCoordinator` builds that snapshot per turn and `CodexEngine` renders it as
the trusted runtime context, listing both sets by name.

This replaces a single `Device tools available: yes/no` derived from the ADB
phase alone, which also emitted "Do not call device tools" whenever the
transport was down. That was too coarse and factually wrong: it disabled the
entire accessibility surface — `read_ui`, `tap`, `type_text`, `open_intent` —
for a reason that had nothing to do with any of them, and it blocked a WhatsApp
deep link that never needed ADB (issue #44). The on-device `AGENTS.md` carried
the same legacy framing ("you operate the device ... over local Wireless ADB")
and is corrected with it.

The setup hub already separates the two as their own checklist rows,
`SetupItem.SCREEN_CONTROL` and `SetupItem.WIRELESS_ADB`, each with its own state
and remedy, so the UI half of the distinction needed no change.

## Native capability API gateway

Common phone data and system entry points do not need to be rebuilt from taps.
`AndroidCapabilityTools` exposes five stable, operation-based tools —
`contacts`, `calendar`, `files_media`, `communications` and `apps_settings` —
with a rich JSON object per call. This keeps the advertised surface small while
letting one policy and one platform seam cover many use cases. The exact
operation and argument keys are allowlisted, strings, rows and serialized
results are bounded, and every reply is a typed JSON envelope whose `ok` value
also controls `ToolResult.success`.

Reads go through Android providers and `PackageManager`. Contact and event
creation, SMS and email, phone dialing, sharing and settings changes only open
the relevant visible system editor or screen; they never save, send, call or
change a setting directly. Media access uses `MediaStore` and the permission
model for the running Android version, including selected-photo access on
Android 14+. File reads and writes outside MediaStore are limited to the
current run workspace. Paths are relative, real-path checked and atomically
replaced; there is no general filesystem or recursive delete operation.

`apps_settings.request_permissions` accepts only the permissions declared for
these capabilities. `RuntimePermissionBroker` asks only for grants that are
still missing and makes one Android `RequestMultiplePermissions` request. The
system dialog is the approval: Hey Mike does not put a second confirmation card
in front of it. Other special access operations only open a setup screen and do
not report the access as granted. Notification content is now readable: see
"Deep device control" below.

The gateway shares the normal run revoke boundary and the visible control
state. Its Android calls live behind `CapabilityPlatform`, while policy and
dispatch are JVM-testable without a phone. Provider behavior, OEM intent
handlers and the permission dialog still need physical-device proof.

## Deep device control — 2026-11-15

The user asked on 2026-11-15 for Mike to have as much device control as
possible. This reverses two earlier limits: the gateway now reads notification
content, and it can send SMS, place calls and reply to notifications directly.

- `NotificationAccess` and `MediaSessionAccess` are contracts in `:core`,
  implemented in `:automations` over the existing listener and injected by
  `AgentApplication`. `:device-tools` stays free of `:automations`.
- `communications` adds `list_notifications`, `notification_reply`,
  `notification_press`, `notification_dismiss`, `read_sms`, `read_call_log`,
  `send_sms` and `place_call`. Contacts add `create`; calendar adds `create`,
  `delete` and `calendars`.
- New tool `system_controls` (`SystemControlDispatcher` over `SystemPlatform`):
  torch, volume, ringer, DND, brightness, screen timeout, auto-rotate,
  clipboard, last known location, media sessions, usage stats and
  `get_setting`/`put_setting`.
- Approval: anything that leaves the phone (`notification_reply`, `send_sms`,
  `place_call`) goes through `authorizeSend`, the same gate as a chat-app send.
  Notification action buttons, `calendar delete` and `put_setting` go through
  `authorizeLocalIntent`. Reads and reversible toggles do not ask.
- Background ops (no screen lease) are listed in `needsControl`; every new op
  is also in `WorkflowCallMetadata.readOnlyOperations` when it only reads.
- Special access (`write_settings`, `notification_policy`, `usage_access`) is
  never claimed: a missing grant returns `grant_missing` with the
  `open_special_access` kind to open.

Entry points and folder access (same date, same request):

- Share target. `ShareEntryActivity` (no UI) takes `SEND`/`SEND_MULTIPLE`
  and forwards to `MainActivity` with the URIs in `ClipData` plus a read
  grant, so the grant follows the intent into Mike's task. The view model
  reuses a blank chat or makes one, puts the text in the composer and copies
  up to 10 `content://` files into the session as attachments. Nothing is
  sent: the user still presses Send.
- Quick Settings tile `MikeTileService` opens voice mode (`AssistLaunch`);
  dynamic launcher shortcuts "New chat" and "Voice" are published on start.
- Folders through SAF, not `MANAGE_EXTERNAL_STORAGE`. `pick_folder` opens
  `ACTION_OPEN_DOCUMENT_TREE`; the grant is persisted. `folder_list`,
  `folder_import` and `folder_export` walk the tree by display name and refuse
  `.`/`..`. Files move through the workspace (50 MB cap), so the agent never
  holds a raw document handle. Replacing an existing file needs
  `overwrite:true` and `authorizeLocalIntent`.
## Parallel chats, one phone

Chats run at once, with no cap, as Codex does on a computer: `AgentRuns`
gives each running chat an `AgentCoordinator` of its own, reusing an idle one
before making another, so a new chat started while others work starts straight
away. Each coordinator is unchanged in what it does for one run. What they
share:

- The phone. It has one screen and one foreground app, so two runs cannot both
  drive it: one would open an app and the other's tap would land in it.
  `DeviceLease` gives the device gateway to one run at a time. A run takes it at
  a tool call, not at its start, so a chat that only thinks, or one whose agent
  works on a computer, never waits. A call that leaves the screen alone (files,
  contacts, calendar, a computer, knowledge) holds it for that call only. Once a
  run reads or acts on the screen it keeps the lease to its end: the handles a
  read returns are what its next tap uses, re-arming the gateway clears them,
  and the tap needs the screen it was planned on. A run waiting for it says
  "Waiting for the phone". The gateway's `beginRun`/`revoke` follow the lease,
  so the gateway always serves exactly the run that holds it; making the
  gateways per run would let non-screen calls overlap too.
- The floating card. Only the lease holder (or anyone, when nobody holds it)
  updates or finishes it, so a thinking chat never relabels or closes another
  chat's control card. Its Stop, like the notification's, stops every chat:
  stopping only the chat on the phone would hand the phone to the next one.
- The engine. Events are routed by thread to the coordinator that owns it; a
  coordinator collecting them itself would refuse every other chat's tool calls
  and approvals. A thread nobody owns has its tool calls and approvals refused.
  A stop never closes the engine while another chat runs; a turn that cannot be
  interrupted is then left to finish, with its tool calls refused.

Voice still needs every chat idle. Approvals are per chat; a yes typed into a
chat answers that chat's card. The chat screen shows the open chat's run only.

`SessionRunQueue` holds a turn only while its own chat is still running; any
other turn starts at once.
Sending into the chat that is already running still steers it. FIFO order is durable in a `run_queue` SQLite table,
and a turn is dequeued before it starts, so a process crash cannot replay a
side effect. A queue restored at startup is paused and needs an explicit
Resume, and a local stop pauses the queue rather than releasing the next run at
the user unannounced. Deleting a chat cancels its queued turns.

### Steer or queue while a chat runs

A message typed while the open chat runs has two places to go, and the user
picks one under the field. **Steer** (the default) gives the text to the
running turn now, as before. **Queue** makes it the chat's next turn of its own
(`SessionRunQueue.enqueue`), with its own model, level, engine, plan mode and
attachments. Files and a turn still STARTING always queue, because steering
carries text only. The queue tray above the composer lists the open chat's
queued messages in run order, each with its model and a cancel; other chats'
queues show as one line, so Resume stays reachable.

- A queued turn never becomes steering input. The queue starts it through
  `TurnRunner.start`, which refuses a chat that is running instead of steering
  it. If the chat started some other way after the turn was chosen, the turn
  goes back to its place and waits for that run to end. Other chats are not
  held up behind it.
- Stop pauses the queue and holds what is queued, as before. A message queued
  after a Stop is not held by that earlier Stop. A Stop pressed while a turn is
  still being prepared (a file copied to a computer) holds that turn too: the
  ViewModel reads `SessionRunQueue.pauses` at the tap and `enqueue` compares it.
- The queue is durable and limited to `SessionRunQueue.MAX_QUEUED` (32). After a
  restart it waits for Resume.

**The model for the next message.** The model picker stays open while the chat
runs, and a pick there is for the next message. The running turn keeps its
model and steering joins it. The chip shows "Next" when the pick was changed
during the run. A pick for the same engine is saved to the chat at once. A pick
for the other engine cannot move a running chat, so the ViewModel holds it per
chat (`nextPicks`) and shows it as `selectedModel` with `nextEngine`. Each message
sent or queued meanwhile carries that engine. The chat itself moves
(`changeEngine` + `setModelChoice`) only through `SessionRunQueue.ifIdle`: under
the queue's lock, when the chat neither runs nor has queued turns. This means a
move never happens under a running turn or races a queued turn's start. Queued
turns keep the model they were queued with.

## Codex retries and turn failures

An app-server `error` notification with `willRetry=true` is a scoped activity
update, not a failed run. Codex keeps the turn and performs its own retries or
transport fallback. A non-retry error keeps `threadId` and `turnId` on the
failure, so only that turn ends; a missing retry flag keeps the legacy terminal
behavior. `AgentRuns` routes both events by thread, and the coordinator checks
the turn before changing state. A broken shared JSON/stdio connection remains
an unscoped failure because every turn on that connection is affected. This
does not repair or hide malformed/truncated JSON or backend usage limits.

## Assistant message segmentation

`item/completed` from the app-server, not only text deltas, drives assistant
message boundaries. Each `agentMessage` item becomes its own stored message, so
commentary before a tool call stays above that tool row and the answer after it
starts a new block. A completed item whose full text differs from the
accumulated deltas replaces them rather than appending, so a full final message
never duplicates its own stream. A turn that ends with no assistant text is
recorded as an explicit "no final reply" message, and an errored or interrupted
turn says so, so a run never ends on a bare activity line. The active status
label is "Working" everywhere, including the overlay.

## Usage and quota

`thread/tokenUsage/updated` and `account/rateLimits/updated` map to a single
`UsageChanged` event; `account/rateLimits/read` fetches the same shape on
demand at sign-in and refresh. Token usage is kept per engine thread and shown
for the visible chat only. A missing `usedPercent` is surfaced as unknown and
never rendered as zero. `RunMetrics` records first-response latency, total run
time, and tool count/time per session.

## Several Codex accounts

Codex keeps an account in exactly one file, `CODEX_HOME/auth.json`; chats,
rollouts, skills and config in CODEX_HOME belong to no account. So switching
account is a file swap, done by `CodexAccountVault` (`:core`) while the
app-server is stopped:

- Saved sign-ins live in `<files>/runtime/accounts/<id>.auth.json` with an
  `accounts.json` index, beside CODEX_HOME and never in it, so Codex only
  ever sees the live one. Files are owner-only and written atomically.
- The live account is captured under the label Codex reports (the email) at
  sign-in, prepare and refresh; the same email is updated, not duplicated.
- Before any swap the live file is copied back into its slot, because Codex
  rewrites it when it refreshes a token.
- *Switch*: stop the app-server, copy the chosen slot to `auth.json`, restart,
  re-read account, quota and models. *Add*: save the live one, remove
  `auth.json`, start the normal device-code sign-in. *Log out* removes the
  live one from the list; *remove* forgets a saved one that is not live.
- A switch refuses while a run or voice is active and pauses the turn queue
  for its duration, so nothing restarts Codex half-way.

Chats are untouched: the app's sessions keep their engine thread IDs and the
next turn resumes that thread from its local rollout under the new account.
Token usage stays per thread; the quota bars are cleared and read again,
because quota is the only thing that follows the account.

### Usage widget

The home screen widget (`app/.../widget/UsageWidget.kt`) shows every saved
account's quota as a still frame of the agent orb. Only the live account's
quota can be read, so each reading is kept by `AccountUsageBook` (`:core`,
`<files>/runtime/accounts/usage.json`, percentages and reset times only)
under the account the vault names as live when it arrives; the vault, not the
UI state, decides, because during a switch the new quota arrives before the UI
catches up. Other accounts show their last reading and its age, and a window
whose reset time has passed since then is drawn empty. The widget is redrawn on
every reading and account change, and by the platform every 30 minutes.

The signed-in Claude account is the last orb, marked "Claude". Claude has one
sign-in and reports its quota only while a Claude process runs, so its row is
always a reading with an age: `LastUsageStore` (`claude-usage.json`) already
keeps the reading, and now also the account's name (`claude-usage.json.account`,
written when the status says signed in, deleted when it says signed out or on
logout) so the widget can name the account without starting Claude. The widget
shapes the raw reading with the same reset rule as the Codex rows
(`readSaved`, `AccountUsageOverview.rows(..., claude)`). When there are more
than four orbs the Claude row keeps its place and the Codex accounts make room.

## Rich chat presentation

Assistant markdown is rendered with Markwon (tables, strikethrough, prism4j
syntax highlighting) inside an `AndroidView`, and images with Coil. The link
resolver opens only `https`, `http`, and `mailto` URLs, so markdown from an
untrusted screen cannot launch a file or intent URL. Generated images and
screenshots are stored inside the session workspace and attached to the
message; a generated image is accepted only from inside that workspace and
under a size cap. Image generation is enabled through the app-server
`features.image_generation` config, and the agent is instructed never to
present a screenshot as generated artwork.

The chat follows the measured end of the latest row while a reply grows or
the keyboard changes the viewport. One coroutine owns programmatic scrolling:
it moves by the pixels added to a visible row and jumps to the end only when a
new last row appears below the viewport. Scrolling up pauses following, and
the jump-to-latest button resumes it. Streaming text does not restart a scroll
animation on each update.

## The chat's own tools: `ask_user` and `show_media`

Decided 2026-10-03. Two tools put something in the conversation instead of
acting on the phone: `ask_user` asks the user one question and waits, and
`show_media` shows pictures and videos in the chat.

- **Served by the coordinator, not a gateway.** `ChatToolGateway` only puts the
  two definitions in the list every engine is given, so a thread on Codex or
  Claude, on the phone or a computer, has them. `AgentCoordinator` answers the
  call itself, before `claimDevice`. Every other tool takes the phone's lease
  for at least one call; a question can wait minutes, and a chat holding the
  lease that long would stop every other chat's tools. It also needs no armed
  gateway: the workspace comes from the run.
- **`ask_user(question, options?)`.** Up to six options; with or without them
  the user can type an answer. The question is `RunState.question`; the chat
  screen pins `QuestionCard` above the composer, as it does an approval,
  because a card in the list scrolls away. An option is one tap. Free text is
  typed in the composer that is already there: `steer` hands what the user
  types to the waiting question before it would steer the turn. Skip tells the
  model the user is not answering. The question and the answer are stored as
  an assistant and a user message, so the history reads as asked and answered.
- **Outside the app it is a notification.** `QuestionNotifier` posts one for
  every waiting question whose card is not on screen (the app is in the
  background, or shows another chat) and cancels it when the question goes
  away. It is a `MessagingStyle` notification with a reply field
  (`RemoteInput`) that offers the options as choices; one or two options also
  get a button each, since Android shows three actions at most. The body
  numbers the options, and `UserQuestion.resolve` reads a reply that is only a
  number as that option, so the reply field works on a phone that does not draw
  the choices. A tap on the notification opens the asking chat. With
  notifications blocked the app comes to the front on that chat instead.
- **It does not raise the app.** An approval brings Hey Mike forward because
  its card exists only there. A question can be answered where the user is, so
  it leaves the app they are in alone.
- **Eight minutes, then the model is told.** Claude Code gives an MCP tool call
  ten minutes (`MCP_TOOL_TIMEOUT`), so the wait ends before that with
  `no_answer` and the instruction to say what it is waiting for and end the
  turn. A skipped question is `skipped`. The wait counts as approval time in
  `RunMetrics`, not tool time. Stop cancels the question with the run.
- **`show_media(files, caption?)`.** Addresses are `copy_file`'s: `chat:`,
  `phone:` or a `content://` uri, `<computer>:`, or a bare path where the
  chat's shell runs, so a computer chat names a file by its path there.
  `CopyFileGateway.chatMedia` returns what the message should hold. A file
  already in the chat's folder is used where it is, and one from the phone's
  storage is copied into `media/` there, under a name no earlier copy has. A
  file on a computer is **not copied**: the computer is asked only that it
  exists and how big it is (`FilePlace.stat`, one SFTP `stat`), and the message
  holds a `RemoteMediaRef`, text of the form `remote:<computer>:<bytes>:<path
  there>` in the ordinary attachment list, so messages and the session store
  did not change. The call returns at once, however big the file, and a file
  that is missing or a computer that cannot be reached is reported to the
  model before anything is shown. The files become one assistant message with
  the caption. A name that is not a picture or a video is refused before any
  byte moves. It is a tool and not a markdown image because the bytes may be on
  another machine: the renderer would have to open SSH to draw a message.
- **Remote media loads when it is looked at.** `RemoteMediaLoader` (`:app`)
  fetches a reference into `cache/remote-media/` the first time a tile needs
  it: a picture up to 20 MB when its message comes on screen, a bigger one or
  any video on a tap. The fetch belongs to the loader, not to the tile, so
  scrolling away does not stop it and two tiles for one file share one
  transfer. Until then the tile says where the file is and how big. The cache
  is keyed by computer, path and size and keeps 400 MB, oldest first; the
  system may clear it too, and a tile then offers the file again. A tile shows
  Retry and the reason when the computer cannot be reached.
  A button in each tile's corner, and in the full-screen view, saves the file
  on the phone: it loads it if needed, then `PhoneStoragePlace` stores it under
  `Pictures/Hey Mike/` or `Movies/Hey Mike/` (Downloads for other files), where
  the gallery finds it. Streaming a video over SFTP was not attempted: the
  platform player needs a seekable source, and a full fetch is simpler and
  works offline afterwards.
- **How media is drawn.** `InlineMedia` replaces `InlineImages`. One file is
  shown whole; several share a two-column grid of square tiles. A video tile
  shows a frame and its length from `MediaMetadataRetriever` with a play mark;
  a tap plays it full screen in the platform `VideoView` with its own
  controls. No player library was added. Formats the phone cannot decode say
  so instead of showing a black box.

## What the agent says on the floating card

The agent's own words reach the card, not only the chat. `ControlOverlay.say`
is a channel of its own, separate from the status label: `AgentCoordinator`
mirrors each assistant segment to it as that segment is written to the session,
while it streams and again when it completes, so the card shows the same text
the chat shows. Keeping it off the label matters — a label is parsed for a tool
name, and a short sentence from the agent reads like one. The card holds the
last line until the agent says something new, so a tool call changes the
headline and leaves the words in place. Engine activity lines ("Working",
"Working in session files", "Updating session files") say which kind of work
started, not what the agent thinks, so they stay headlines and never overwrite
what the agent said.

## Overlay bubble and manual exit

The floating card collapses to a 56dp bubble that keeps the status colour, can
be dragged, and long-presses to stop; expanding restores the card. Collapse
state resets when a new run starts. The overlay is no longer shown at run
start: a read-only chat turn never takes over the screen, and the first device
action is what checks overlay permission and shows the card. Leaving the app
manually during a read-only turn therefore shows nothing and does not reopen
the app on completion.

Screen use includes `read_ui` and `screenshot`: their first call attaches the
controls before any capture hides them, and the run retains the phone until
it finishes. `DeviceToolGateway.needsControl(name, arguments)` classifies
operation-based tools. Provider queries, permission checks, workspace files
and workflow library management leave the card closed; editors, app launches,
permission requests and workflow execution activate it. Background calls
return their transient phone lease. Leaving Mike alone never activates it.
Capture restoration runs in `NonCancellable`, including tool failure and Stop,
and hiding survives a window rebuild or a foreground transition.

When accessibility is connected, `FloatingControlOverlay` uses the bound
service's `WindowManager` and `TYPE_ACCESSIBILITY_OVERLAY`, with the token that
Android supplies. Settings deliberately hides `TYPE_APPLICATION_OVERLAY`
windows, but the accessibility window is part of the active screen controls
and remains visible. Service connect/disconnect/rebind rehosts only an already
active card, preserving its position, collapse state, draft and capture-hidden
state. Without accessibility, ADB control retains the permission-gated app
overlay fallback; Android can still hide that fallback in protected screens.
No private window API or setting that disables Android's protection is used.

## Voice audio routing

`CommunicationAudioRoute` owns only the route this voice session selected. On
API 31+ it uses `setCommunicationDevice` over `availableCommunicationDevices`,
ranking wired and USB headsets first, then Bluetooth/BLE, then built-in
speaker, and it keeps an external device the user picked in platform UI. Below
31 it falls back to Bluetooth SCO and speakerphone flags. An
`AudioDeviceCallback` re-selects when a headset is plugged or unplugged
mid-call. On release it restores the previous device only if the session's own
device is still selected, so a route the user changed during the call is left
alone. Voice now fails loudly when audio focus is denied instead of talking
into a device it does not own, and losing focus stops the session. Stop
silences capture and playback before any network acknowledgement, and a second
stop while stopping is a no-op.

## App launch

`open_app` resolves a normal launcher intent with `am start` instead of
`monkey`. Monkey is a fuzzing harness whose cleanup changes device state, which
is the same class of hidden side effect as the `uiautomator` rotation thaw. An
explicit activity must belong to the requested package. Launch success requires
both a zero exit code and no `Error`/`Exception` line in the output, so a
failed launch is never reported as "Opened".

## Combined act-and-observe

`act_and_observe` performs one already-decided action and returns a fresh
observation in the same tool call, removing a model round trip per step. It is
never a batch: a failed action returns immediately and is not retried or
observed. When the action commits but the observation fails, the result says
`actionCompleted: true` with `observationSucceeded: false`, so the model cannot
mistake a lost observation for a lost action and repeat a side effect.

## One observation model, many backends

`UiNode`, `UiObservation` and `UiObservationSerializer` live in `:core` so every
device backend reduces to one node model and renders through one serialiser.
The uiautomator XML dump and, later, the accessibility node tree therefore
produce the same envelope, the same `clickableAncestor` rule and the same typed
failure taxonomy, and the seeded app cards keep working whichever backend
answered. The node *lists* still differ — different traversal roots and
inclusion rules — which is what the `source` field records.

`ObservationState` is shared by every gateway rather than owned by one. A
per-gateway revision counter would make `revision` jump backwards when a call
falls through from one backend to another, and `unchangedSinceRevision` could
then name a revision produced by a different backend holding a different node
set. For the same reason `ObservationFingerprint` carries a `backend`, and
unchanged-suppression only fires within one backend.

Two privacy rules live in the serialiser so no backend can forget them: a node
marked `password` never emits its text, and every emitted `text` and
`contentDescription` passes through `SecretRedactor`. On-screen text leaves the
device, so a visible token is redacted at the point of emission rather than at
each call site.

## Routing between device backends

`CompositeDeviceToolGateway` sends each tool to the first backend that declares
it and falls through to the next only when that backend raises
`ToolNotServiceable` — which is a promise that nothing was dispatched. Any
other exception propagates, because an action that may already have committed
must never be retried on a second backend.

The advertised tool surface is deliberately static. Codex binds the tool list at
`thread/start` and never re-sends it on `thread/resume`, so a surface that
shrank when a backend went away would leave every open thread holding a list
that no longer matches reality with no way to correct it. Availability is
reported at invoke time instead, as a typed `backend_unavailable` failure
carrying a remedy and each backend's reason.

`device_status` is answered by the composite, since it is the only object that
sees every backend.

## Accessibility control path

`:a11y` hosts an `AccessibilityService` that observes and drives the screen
in-process, so the agent works with Wireless Debugging off. It is the preferred
backend; ADB remains for shell, `logcat`, `dumpsys`, file transfer, APK
installs and anything privileged, and covers whatever accessibility cannot do.

The backend implements the *existing* tool names instead of introducing new
ones. Codex binds the tool list at `thread/start` and never re-sends it on
`thread/resume`, so every chat opened before this shipped still asks for
`read_ui` and `tap`. Naming the accessibility versions differently would leave
those chats dead the moment ADB is unavailable. The `source` field distinguishes
`accessibility` from `uiautomator`.

`read_ui` waits for the screen to settle before traversing and reports
`stable:false` when it did not, which is what that previously-hardcoded field
was always meant to carry.

The system owns the service instance, so the gateway resolves it through
`A11yServiceHandle` on every call rather than holding one. That also makes "the
user just switched it off" an ordinary state instead of a crash. `detach` is
identity-compared so a late `onDestroy` from a replaced instance cannot clear
the live one.

### Keeping the agent off its own UI

Four layers, because tree filtering alone is not enough. The traversal drops
windows and nodes belonging to our own package and anything not visible to the
user, which covers the overlay, the chat UI and the agent IME — the overlay
window stays in the window manager even when hidden from screenshots, so
filtering is the only thing that removes it. But a coordinate gesture hits
whatever is topmost regardless of the tree, so both backends now call
`overlay.avoidTouch` before a tap or swipe, and the accessibility path refuses
a point still inside one of our windows afterwards. `avoidTouch` existed but
had no callers, so the ADB path carried the same defect.

### Node addressing

`tap_node`, `set_text`, `scroll_node` and `wait_for_change` act on a node
rather than a coordinate. Every one requires both a `nodeId` and the
`observationId` it came from: a node id alone is meaningless once the screen
has been re-read, and quietly acting on a stale one is how an agent taps the
wrong thing. Handles are held for the current observation only and dropped on
revoke. An `unchanged` reply keeps the earlier observation id valid as well,
since that reply explicitly tells the model to reuse those nodes.

`set_text` uses `ACTION_SET_TEXT`, replacing five shell commands and a global
IME switch with one call that leaves the user's keyboard alone. Some Compose
and chat composers accept the action and keep their old value, so the result
reports `verified` from a read-back instead of assuming the write took. A
successful refresh with null node text or a displayed hint counts as empty
after a clear. If the handle still reads the old value, the gateway waits for
the UI to settle and finds the same editable field in a fresh tree without
changing the observation ids available to the model. A missing field does not
count as verification.

### What the service does when no run is active

It runs for as long as the user leaves it enabled, which is most of the phone's
uptime. Outside a run it never reads event text, retains a node or tree, logs
anything derived from an event, or writes to disk; `onAccessibilityEvent` only
stamps a timestamp. A `runActive` flag is pushed on `beginRun` and `revoke`,
and re-pushed at run start so an instance that reconnected after a self-update
is not left idle-gated.

`declaredEnabled && !connected` is the Android 13+ restricted-setting signature
for a sideloaded build. No API reports it, so that divergence is the detector,
and it gets its own message and a route to App info.

## Capture without ADB

`screenshot` is served by the accessibility backend through
`AccessibilityService.takeScreenshot`, so the Vision fallback survives with
Wireless Debugging off. It matters because screenshot is the tier below the
node tree: games, canvas surfaces and unexposed WebViews expose nothing to
`read_ui`, and before this the agent could not see them at all without ADB.

The framework hands back a `HardwareBuffer` the caller owns. It is closed in a
`finally` on every path, including the one where the run was stopped while the
capture was in flight — that callback still fires, and nothing downstream would
ever release it.

Rate limiting, an unavailable display and a missing capture permission all
raise `ToolNotServiceable`, so the composite falls through to ADB. A
`FLAG_SECURE` window is typed too, but says plainly that no backend will
succeed: `screencap` returns a black frame there, and a black frame presented
as the screen is worse than an honest refusal.

The floating controls stay on screen through a capture. On Android 14+ the
screenshot is assembled from `takeScreenshotOfWindow`, one window at a time,
bottom to top, leaving out our own overlay window (matched by package and by
its `AndroidAgentControl` title). Only on-screen windows are captured, so the
wallpaper behind a launcher comes out black. A system window that refuses is
left out; an app window that refuses fails the per-window capture. On older
Android, or when the per-window capture fails for any reason other than a
secure window, the gateway steps the card aside itself for the moment of a
whole-display `takeScreenshot`. `hidesOverlayDuringCapture` is therefore false
for every accessibility tool: window filtering keeps our card out of `read_ui`,
and the screenshot handles its own capture. ADB's `screencap` photographs every
window, so it steps the card aside around the capture itself — the coordinator
only does that when ADB is asked first, not after a fall-through.

## Reaching a destination directly

`resolve_intent` and `open_intent` try an intent or deep link before the agent
walks there through the UI. Both run in-process, so they need no ADB.

Every intent passes `IntentPolicy` in `:core` first, which is pure JVM so the
security boundary is covered by unit tests rather than only by running the app.
The policy lowercases only the URI scheme before resolution and launch, since
Android intent filters match schemes case-sensitively. The raw scheme still
goes through the blocked-scheme check first.
Three rules carry most of the weight:

- **Schemes are blocked structurally, not allowlisted.** A positive allowlist
  was the first design and it does not survive contact with the feature: app
  deep links use private schemes (`waze:`, `spotify:`, `tg:`) and enumerating
  them would block exactly the case the layer exists for. What is refused is
  anything that reads local data (`file`, `content`, `android_resource`),
  injects a component (`intent`, `android-app`), or executes (`javascript`,
  `data`, `jar`). The scheme is read off the raw text before parsing, because
  `android_resource` is not a valid URI and would otherwise be reported as
  merely malformed.
- **Actions are blocked by a short list, not allowlisted.** The action
  allowlist failed the way the scheme allowlist did: a timer, a calendar insert
  or a settings screen each needed a code change before the agent could reach
  it. Any well-formed action is allowed except the few that commit with no
  screen to back out of — `CALL` and its variants (`DIAL` reaches the same
  screen and leaves the press to the user), install/uninstall/delete, and
  factory reset. `VIEW` still needs a uri; any other action may stand alone.
- **Extras are plain values.** `open_intent` takes `extras` as strings,
  integers (an int when it fits, since `getIntExtra` ignores a long), longs,
  doubles, booleans and string lists, with an explicit `{"type","value"}` for
  the rest. There is no Uri, Parcelable or Bundle, so no model-built intent can
  hand another app a grant; a string extra naming a blocked scheme is refused
  too, since many apps parse one as a uri. An `amount` extra asks first, like
  an `amount` query key. Nothing here names a feature: which extras a timer
  takes is knowledge in a skill or a workflow definition.
- **Sending and payment ask first.** A messaging scheme, `SENDTO`, payment
  amount, or prefilled payload pauses the exact tool call on an app-owned
  approval. The card is bound to the current run, turn, action, URI and optional
  package, and the permission is consumed once. The model has no confirmation
  flag; denial, timeout, Stop, or a stale request id prevents dispatch.

`QUERY_ALL_PACKAGES` is required: on API 30+ `queryIntentActivities` returns
nothing for undeclared packages, so both tools would report "nothing handles
this" for apps that are installed. The build is sideloaded, so there is no Play
policy concern, but it widens what the app can see.

## What the agent remembers between chats

`KnowledgeStore` keeps what the agent worked out about an app under
`<homeDirectory>/knowledge/<package>.json`. That directory is global across
chats and is the one place `WorkspaceSeeder` does not rewrite — the session
workspace is reseeded on every access and the bundled skills are force-replaced
on every app start, so anything written there is erased.

The stable key is `(package, resourceId | contentDescription)` and never a
coordinate; a bounds centre is invalidated by any re-render. A coordinate-shaped
selector is refused on write rather than accepted and later mistrusted, because
storing one would quietly undo the reason the store exists.

Every record carries `lastVerified`. After two months it is reported as
`stale:true` — a hint to check, not an expiry, since a stale selector is still
the best guess available, it just is not evidence any more.

Recall is a tool (`recall_capability`) rather than a block injected into every
prompt: the store grows without limit and the prompt does not, so the model
asks about the package it is driving and pays for nothing else. Writes go
through `remember_capability`, which validates the record instead of trusting a
free-form file write.

`KnowledgeToolGateway` rides in the composite because that is the one place a
tool name reaches the model without new plumbing, not because remembering is a
device action — it touches no device, and `needsControl` is false for both
tools.

## Why a 502 from the tunnel is now explained

The proxy the app-server talks through is ours, injected deliberately because
the musl build cannot resolve DNS under the app UID. When it fails the
app-server reports only `HTTP CONNECT failed with status 502`, which reads as
if some external proxy were at fault.

That 502 covers two faults with two different remedies: the name did not
resolve (`dns`), or it resolved and the connection was refused (`connection`).
`LocalhostConnectProxy` already recorded which, and `recentProxyEvents()` had
no callers, so the distinction was collected and thrown away. `ProxyDiagnostics`
turns the most recent entry into one sentence, and the Runtime settings section
shows it.

Last entry rather than first: the buffer spans the process lifetime, and an
error from twenty minutes ago says nothing about the turn that just failed. A
host rejected by the allowlist surfaces as **403**, not 502, so a 502 is never
a sign of a misconfigured host list. Only the category reaches the UI — the
buffer holds metadata, never tunnel bytes or credentials.

## Running a known sequence without a turn per step

`run_workflow` executes a declared list of steps locally. `save_workflow` and
`list_workflows` keep sequences in `<homeDirectory>/workflows/<package>.json`,
one file per package so a package's selectors and its workflows age out
together when the app is redesigned.

Four constraints shape it.

**The allowed step set is closed.** Only navigation, gesture, text and
observation tools may appear in a workflow. A workflow that could run any tool
would be a second, weaker agent loop with none of the coordinator's
guarantees - no approval routing, no per-tool control banner, no revoke
semantics of its own. `shell`, `install_apk`, the knowledge tools and
`run_workflow` itself are all refused before anything runs.

**A committed step is never re-run because a later one failed.** This is
`act_and_observe`'s rule extended rather than changed. The result carries the
completed prefix, the failing index, and `lastCommittedStepMayHaveRun` - true
for the tools that change something - so the model resumes from where it
stopped instead of replaying a send or a tap.

**Every step is bounded and so is the whole run.** The coordinator holds a
process-wide lock for the duration of one tool call and budgets two seconds
for cancel, so a workflow that ran for minutes would make Stop feel broken.
The total budget is clamped to 90 seconds.

**Revoke aborts between steps.** `isRevoked` is consulted before each one, and
a stopped workflow reports what had already run rather than a bare failure.

The engine dispatches steps straight at the composite rather than back through
the coordinator, so it does not re-enter `toolLock`. The router is resolved per
call rather than captured, both because the composite contains this gateway -
which would otherwise be a construction cycle - and so a step reaches whichever
backend currently serves that tool.

## Why `run_workflow` was not enough, and what `workflow_runner` does instead

`run_workflow` replays a literal list of tool calls. That is exactly why it only
ever worked on the screen it was recorded on: a saved `tap(x=504,y=200)` misses
as soon as a row moves, there is no way to say "the Search field" rather than a
coordinate, no way to use what `read_ui` just returned in the next step, and no
way to tell a step that landed from one that did not. `nodeId` and
`observationId` cannot be stored either - they are minted per observation and
the backend refuses a stale one - so the one addressing scheme that does survive
a layout change was unreachable from a saved sequence.

`workflow_runner` executes a **declarative definition** instead. A definition
says what each step means; the runner works out how, against the screen in front
of it:

1. read the screen,
2. find the node the step describes,
3. act on it - by node handle where a backend serves one, at its current centre
   where none does,
4. wait for the screen to settle,
5. check the step's own condition before calling the step done.

`WorkflowDefinition` is the file format, `WorkflowLibrary` is where definitions
live (`<homeDirectory>/workflows/definitions/<id>.json`, beside `WorkflowStore`'s
per-package step lists), and `WorkflowRunner` is the execution engine.
`workflow_runner(mode="save", definition={...})` validates and writes that
definition without running it. `mode="list"` shows the old literal lists in a
separate `legacyWorkflows` field, and a legacy-only name returns
`workflow_legacy_format` rather than looking like a missing definition. The
old `save_workflow` / `run_workflow` path remains readable for existing chats.
New definitions are size-checked before writing so every saved file can be
loaded by the library's existing read limit.
When a caller supplies `package`, lookup stays within that package. An id from
another app is returned as `workflow_not_found` before any device action.

Seven decisions carry the design.

**Selector criteria are scored, not ANDed.** A target naming both
`resourceId` and the visible label still resolves after the app renames the id,
because the label alone identifies the node. ANDing them would make every extra
detail in a definition another way for it to break - the opposite of what
writing them down is for. An exact match scores above a substring, a local id
(`switchWidget`) matches a fully qualified one, and `exact:true` opts back in to
strict matching where a partial hit would be wrong.

**Nothing positional is storable.** There is no coordinate field and no handle
field in the format, so a definition cannot carry the thing that made the old
mechanism brittle. Coordinates exist only as a fallback computed from the
observation taken moments earlier, for a backend with no node addressing.

**Verification is part of a step, not an afterthought.** A step with no `verify`
is reported `verification:"not_requested"` and `verified:false`; the success
ledger counts those steps separately. An action was dispatched, but its desired
effect was not checked. Without an explicit condition the runner would be a macro player,
reporting success for a tap that landed on a disabled control and then running
every later step against the wrong screen. `checked` is what made adding
`checkable`/`checked` to `UiNode` worth doing across both backends: "the switch
is off" and "this is not a switch" are different answers, and a toggle workflow
cannot be verified without telling them apart.

**Resuming is first-class, and `skipIfVerified` is what makes it safe.** A
failure names the step, the completed prefix, whether that step may already have
run, what was on screen instead, and the exact arguments to resume from. Because
resuming re-runs the failing step, a toggle step marked `skipIfVerified` checks
its condition *before* acting: re-running "turn it on" on something already on
turns it off. Running out of the time budget is therefore a recoverable outcome
rather than a lost run, which is why the ceiling can stay short.

**API calls are allowed explicitly, not opened generally.** A declarative step
may use `action: "call"` with one registered tool and a JSON `arguments` object.
The app registers only the five native capability tools. Shell, package install
and every workflow tool are blocked even if wiring tries to register them, so a
workflow cannot recurse or become a weaker agent loop. The called tool still
owns its normal Android permission or approval path; the runner does not add a
duplicate confirmation. An author can still mark the whole step
`requiresConfirmation` when the product flow needs an extra explicit user gate.

**Call outputs are typed, bounded resume state.** `output` captures a successful
tool reply and later JSON may refer to it as `{{outputs.name}}` or a nested
object/array path. A whole-value reference keeps its JSON type. Missing paths,
oversized values and too many bindings fail before another call is dispatched.
Failure replies carry the captured outputs in the resume arguments, so a
completed call is not repeated merely to rebuild context. Whether a failed call
may have committed is classified from its resolved `operation`; known reads are
reported as read-only and unknown operations stay conservative.

**A sensitive step stops and asks, and refuses when nothing can ask.**
`requiresConfirmation` routes through `AgentCoordinator.authorizeWorkflowStep`,
the same card and the same spoken "yes" as a send, and the same reason: the
runner drives a whole sequence inside one tool call, so nothing else gets a
chance to stop it. Unlike a send there is no standing grant - a step is approved
for the run in front of the user, never for every later run. Asking raises Hey
Mike over the app being driven, so the question comes *before* anything is
resolved (a handle read first would be stale by the time the user answered) and
the app is brought back to the front afterwards. A host that wired no approval
path gets `confirmation_unavailable` and the step does not run: a gate that
disappears when unwired is not a gate.

Recording is authoring, not capture. `AgentAccessibilityService` deliberately
does not read the events it receives - the text a user types is not ours to look
at - and a passive recorder of the user's own taps would reverse that decision
to build a feature. A workflow is written instead: worked out once with the
device tools, then saved as a definition, which is also the only form that can
carry verification conditions and confirmation flags at all.

## `act_plan`: one observation, one call

`read_ui` answers more than the question that was asked. A chat screen returns
the message field, the Send button and the row that names the recipient in the
same reply - everything a send needs. The loop then spent a model turn per
action anyway: focus, turn, type, turn, press. Three turns, all of them
re-deriving what the first observation already said.

`act_plan` takes that sequence as one call. It is `run_workflow`'s ergonomics -
inline steps, nothing to save first - with `workflow_runner`'s execution: the
same `WorkflowRunner`, so each step is resolved against the screen in front of
*that* step, settled, and checked against its own `verify` before the next one
runs. `WorkflowDefinition.adHoc` parses the inline steps through the same
`parse` a definition file goes through, so a plan cannot express a step a file
could not, and inherits its limits and refusals.

The final screen observation is useful for the next decision, but it does not
retroactively verify a step that declared no condition. Such steps keep
`verification:"not_requested"` in the ledger.

Four decisions make it safe to plan ahead at all.

**A plan carries labels, never ids.** A `nodeId` belongs to one observation and
the runner re-reads the screen before every step, so ids would be stale by the
second one - the reason a definition file cannot store them either. A plan that
names a target by `nodeId`, `observationId` or `bounds` is refused with the
fields to use instead (`plan_positional`), rather than having them dropped
quietly: a silently ignored id leaves the model believing it named the target.
Resolving by label is also what makes planning ahead sound - the keyboard
opening between step one and step two moves every coordinate and changes no
label.

**Eight steps.** Enough for focus-type-send, a dialog, a search and its result;
short of a sequence whose later steps are about screens the model has not read.
Past that the refusal points at a workflow definition, which can be read, fixed
and reused instead of re-derived in each chat.

**The reply ends on the screen it landed on.** The runner's own reads never
reach the model, so a plan that saved three round trips would cost one back to
find out where it ended up. That final read is forced: unchanged-suppression
answers "the same as revision N", and N is a node list the model never saw.

**A failure resumes by the caller's own steps.** There is no library entry to
name, so `Options.adHocTool` makes the resume block name `act_plan` and a
`startAt`: the model resends the same steps and the committed prefix is skipped.
Everything else is the workflow contract unchanged - the failing step, what
already ran, whether it may have half-happened.

## A resumed thread gets the tools this version has

`thread/start` sends `dynamicTools`; `thread/resume` did not. A thread binds the
tool list it was created with, so a chat opened before an app update could never
call a tool that update added - while the per-turn runtime snapshot, built from
the live gateway, told the model it could. The model then called a tool its own
thread had never been given. That reached a phone with `act_plan`, and the
device-automation skill's warning that some tools "exist only in chats started
after they shipped" was the symptom being documented rather than fixed.

`resumeSessionParams` now takes the tool list, and `openSession` resumes with it
first and retries the plain resume before falling back to a fresh thread. The
order matters: a server that will not accept the parameter costs one extra round
trip, while the fallback it would otherwise hit - starting a new thread - costs
the user the conversation they were in. Null omits the key rather than sending
an empty array, because an empty array reads as "this thread has no tools".

## Where a run's time went

### Exact visible session trace

`LocalSessionStore` appends `session-trace.jsonl` to each chat workspace. The
chat's Files sheet can open or share it. Each line has a timestamp and one
visible event: user prompt, assistant message, tool call with full arguments,
or tool result with full text, success flag and attachment paths. Call and
result share a request id, so the order and the assistant's next visible
message can be reconstructed without hidden reasoning. The chat bubble still
shows a short tool preview; the trace is the complete local record.
It starts recording when this app version runs a turn; older turns cannot be
reconstructed from the shortened chat bubbles.

Screenshot/image results are stored as files under `trace-artifacts/` in the
same private workspace and linked from the result line. A decode or size
failure is marked in the line. Trace write failures produce one visible
system message during a run, while the tool itself can continue. Deleting the
chat removes its workspace and trace together.

`RunMetrics` existed and only an instrumented test ever read it. A run that felt
slow is the one someone asks about, so at the end of every run that touched the
phone the coordinator writes one system line into the chat: total, time outside
tool calls, time
on the phone across how many calls, and time waiting for a person.

Two decisions make the numbers honest.

**Waiting for a person is its own bucket.** A send approval is raised *inside*
the tool call that asks for it, so counting it as tool time reported twenty
seconds of "the phone" for twenty seconds of somebody deciding whether to send a
message. `awaitLocalApproval` accumulates that wait, and the tool dispatch
subtracts the part of it that happened inside its own call - so tool time is
device time, approval time is human time, and `outsideToolsMs` is the residual
(model work, engine overhead, queueing, delivery and remote commands not served
by this coordinator). It is not a measurement of pure model thinking. The old
`thinkingMs` getter remains a compatibility alias. Three buckets suggest different fixes: fewer turns, a
faster path on screen, or nothing at all.

**The clock is injected.** `AgentCoordinator` takes `nowNanos`, for the same
reason `WorkflowRunner` does: a summary claiming to say where time went is worth
what it can be tested against, and a test driving a virtual clock cannot verify a
real one. The tests advance virtual time and assert the split exactly.

The trace now stores `run_timing` with those numeric totals and first reply
time, and `tool_timing` for completed replies. Per-tool boundaries are the
arrival of EngineEvent.ToolCall, actual invocation and its return, and the
return from engine.answerTool. `queueMs` covers local queue/setup before
invocation, `dispatchMs` includes approval wait, and `resultDeliveryMs` covers
local result handling and the answerTool call. `approvalMs` overlaps dispatch;
do not sum it twice. These are app-side boundaries, not network ACKs or model
inference timestamps. Timing entries add no arguments, result bodies or page
text. A virtual-clock test separates 600ms queue, 1000ms invocation and 300ms
delivery while retaining 3601ms outside tool work in the run total.

A run that called no tool gets no line. One bucket is not a breakdown, and a
line under every short answer teaches the user to skip it.

**A tool schema that says `array` says nothing.** The first device run failed
before touching the phone: `steps` was advertised as a bare
`{"type":"array"}`, a client with no `items` renders that as an array of
strings, and the agent reasonably sent each step as quoted JSON - which the
validator refused. `steps.items` now spells the step object out, including the
`action` enum and the target fields a `read_ui` reply carries, and the same is
done for `run_workflow` and `save_workflow`. The sweep that followed found the
same defect in three more places: `remember_capability`'s `fallbacks`, and
`automation_rule`'s `places`, `deviceState` and `rule` - the last of which
described a whole rule with no `type` and no fields at all. `ToolSchemaAudit`
is now the shared definition of that defect and every gateway's tests run it
over everything they advertise, so the next tool cannot reintroduce it: an
array with no `items`, an object that neither names its keys nor declares them
open, a property with no type and nothing else that says what it takes, or a
`required` name that is not a property. Two things back that up: a quoted
step is parsed rather than refused, the way a quoted number is already accepted
as a number, and the example in the refusal, the tool description and the test
is one shared constant that the test executes - an example that drifts from the
validator is how a caller writes a call that cannot run.

**A step says where its time went.** One `elapsedMs` per step reports that a
step was slow; it cannot say whether the element took finding, the app took
acting, or the screen never settled - and those have different fixes. Each
record carries `timing` split into `resolve`, `act`, `settle` and `verify`
(phases under 50ms are left out, so a fast step stays one line), and a failure
carries `failedStepTiming` for the step the ledger does not otherwise hold. This
came from a real post-with-media run on X that took minutes: the report could
say it was slow, not which part was.

**A `verify` timeout is the caller's estimate of the work.** It was capped at
20s, a screen transition with room to spare, and `millis()` clamps rather than
refuses - so a step that said "this import takes about 45 seconds" waited 20 and
reported the condition false while it was still on its way. The ceiling is now
60s, inside `MAX_TOTAL_MS` with room for the rest of the run, and Stop stays
responsive because the poll loop checks revoke every cycle. Polling stops the
moment the condition holds, so a generous estimate costs nothing when the work
is quick; that is what makes an estimate the right thing to ask the model for.

Nothing about approvals changes. A tap that lands on Send inside a plan reaches
`tap_node` on the accessibility backend and hits `SendGuard` there, so it asks
with the same card and the same spoken "yes" as a send the model dispatched on
its own. A plan is not a way around a gate, because the plan never replaces the
tool that owns it.


## Connected Apps: the surface exists, the answer does not

`.codex-work/runtime/probe_apps.py` probes a running on-phone app-server for
`app/list`, `app/installed`, `plugin/list`, `plugin/installed`,
`mcpServerStatus/list` and `experimentalFeature/list`.

All six answer on the shipped build (rust-v0.153.4) rather than erroring, so
the surface is present. `experimentalFeature/list` returns 135 flags, which is
the most substantial thing there.

But the probe runs against a scratch `CODEX_HOME` under `/data/local/tmp`,
which has no `auth.json` - it is anonymous, and an anonymous server returns
zero connectors regardless of what the account has. So the zeroes it reports
are **not** an answer to "does this account have Gmail or GitHub connected".
The probe now calls `account/read` first and says so in its own output, because
reading those zeroes as a finding is the obvious mistake and it is worth
preventing rather than documenting.

Answering the question properly needs an authenticated session. Copying the
app's `auth.json` into `/data/local/tmp` would do it and is the wrong trade:
that directory is world-readable on the device. The right route is to make the
calls from inside the app, where `CodexEngine` already holds a signed-in
session, behind a debug-only path.

## Screen awake during active conversations

`KeepAwakePolicy` treats a typed run or realtime voice session as active from
its starting phase through `STOPPING`, and releases the requirement only at
`IDLE` or `ERROR`. While `MainActivity` is visible, it applies
`FLAG_KEEP_SCREEN_ON`, which is the platform-managed foreground path.

Android allows an activity with that flag to turn its screen off when the app
goes to the background, and the flag is not a service mechanism. The existing
foreground `AgentService` therefore owns a separate screen wake lock for the
same policy while the activity is hidden, including before the floating
overlay is created. `ConversationKeepAwakeController` makes acquire/release
transitions idempotent, and service destruction always releases the lock. The
overlay does not own a screen-on flag. No display-timeout or other system
setting is written; the manifest declares only the normal `WAKE_LOCK`
permission required by the lock.

The screen wake lock uses the deprecated `SCREEN_BRIGHT_WAKE_LOCK` level because
the requested background screen guarantee has no equivalent activity flag.
Physical verification on the approved Nothing A059 is still required to check
screen behavior, rotation, power-button interaction, terminal release, and
battery/OS policy behavior.

## Digital assistant

`:app/assist` registers a `VoiceInteractionService`, so the user can pick Hey
Mike as the digital assistant and reach voice mode by holding the power button.
No app can take `ROLE_ASSISTANT` for itself, so Settings only reads the holder
and opens the system picker.

- A ready session draws `AssistantPanelView` over the current app, with a
  scrollable transcript, a text field, Send, Mute, Open Mike and End. Only the card takes
  touches. IME insets move it above the keyboard. Without voice permission or
  consent it keeps the `MainActivity` onboarding path.
- Each invocation starts its own bounded screen capture before the panel is
  drawn. Android supplies `AssistStructure` and its original screenshot.
  The device gateway can also take a passive accessibility text snapshot:
  application windows only, no passwords, own windows, actionable handles,
  run arming or ADB fallback. This text is used only with Android's text and
  screenshot consent, a non-null platform screenshot and a matching app.
  Visible accessibility text takes priority over potentially off-viewport
  assist views. Context is capped at 16,000 characters. Disabled or protected
  captures remain unavailable; the panel does not recapture them later.
- `VoiceConversation.begin(initialContext)` sends app guidance as developer
  text and quoted screen content as ordinary conversation data, through
  `AndroidRealtimeVoiceController.beforeAudio`. Both audio transports keep
  microphone input and playback closed until delivery finishes. The panel
  waits at most two seconds for Android's callbacks; missing context does not
  indefinitely hold voice. The current realtime protocol accepts text
  context, not screenshot image items.
- The first insertion or paste in the field cancels voice startup, mutes the
  microphone and ends local audio before waiting for the remote stop. The
  panel stays open in text mode; Send waits for shutdown before starting a
  normal local chat turn. That turn carries the invocation's quoted text and
  original screenshot as an image attachment, including for follow-up
  questions. It never captures Mike's window or the newly opened keyboard.
  An empty chat with a draft or a computer binding is not reused. The normal
  selected engine/model is retained or restored after voice.
- `QueuedTurn.displayPrompt` keeps the user's exact text in the chat and title
  while the engine and trace receive the enriched prompt. Send failure keeps
  the field. End/Back cancels panel-owned work; Open Mike hands the same chat
  and work to the main screen. Closing voice restores a guest engine before
  typed work can start. Stop does not undo completed actions.
- `AgentViewModel.startAssistantVoice` never ends a conversation, waits for the
  runtime and the saved chat on a cold start, and opens a new chat unless the
  current one is empty.
- `AssistEntryActivity` handles `ACTION_ASSIST` for OEM paths. It has an empty
  `taskAffinity`: in the app's task, the press that cold-started the app became
  the task root, and later presses only brought the task forward.
- `AgentRecognitionService` exists because the `<voice-interaction-service>`
  parser rejects a registration without one. It fails every request. No hotword
  detector is opened: that needs a privileged app.
- Keyguard launch is off, because Mike controls the phone.
- Role status reads the `voice_interaction_service` secure setting before
  `RoleManager`, since the two have disagreed on hardware.
- A press shows the voice screen at once. `voiceSummon` carries the setup
  status ("Waking Mike", "Opening your conversation") and `shownVoice()`
  draws it as a connecting call until the real call is active. The sphere then
  flies in from the right edge, where the power button usually is, behind a glow
  and two rings. End voice during setup cancels the press.

## Standing rules: when this happens, and that is true, do this

A workflow answers "how do I do this on this phone". A rule answers "when
should it happen, and who has to be awake for it". They are separate files
because a rule that inlined its steps would be a workflow with a clock bolted
on, and every later improvement to `WorkflowRunner` would stop at the
automation boundary. A rule *names* a workflow; it never contains one.

The format is `when` / `if` / `then`, one JSON file per rule under
`<homeDirectory>/automations/<id>.json`, beside the workflow definitions and
surviving `WorkspaceSeeder` for the same reason `KnowledgeStore` does.

```json
{"id": "dad-after-seven",
 "when": {"type": "notification", "package": "com.whatsapp", "from": "Dad"},
 "if":   [{"type": "time_between", "after": "19:00", "before": "07:00"}],
 "then": [{"type": "agent_turn", "prompt": "Tell {{notification.title}} I can't talk."}]}
```

`AutomationRule` is the format, `AutomationLibrary` is where rules live,
`AutomationEvaluator` decides, `AutomationJournal` remembers what already fired
and `AutomationToolGateway` exposes all of it to the model as one tool,
`automation_rule`, with modes create/list/describe/enable/disable/delete/test.

Six decisions carry the design.

**A rule says who has to be awake, and does not get to lie about it.**
`AutomationAttention` is `none`, `model` or `user`, and it is *derived* from
the actions rather than declared: `run_workflow`, `open_intent` and `notify`
need nobody, `agent_turn` spends a thinking turn, and `voice_call` and `ask`
need the person. The host reads this before it fires anything, so "post at
19:00" never wakes a voice call, and a rule that wants to talk is held while
the phone is locked instead of talking to a pocket. Held, not dropped — the
trigger really did happen, and `Skip.retryable` separates "not now" from
"not this".

**What a rule may read is what it says it reads.** `AgentAccessibilityService`
deliberately reads none of the events it receives, and a notification trigger
cannot keep that promise whole — so it is narrowed instead of abandoned. The
whole event is matched *here, on the phone*. What leaves is only the fields the
rule's own actions interpolate (`AutomationRule.exportedFields`). A rule that
matches on the body of a message and writes only `{{notification.title}}` never
sends that body anywhere, and the `create` reply lists the exported fields back
so the model can tell the user exactly what will be transmitted. A
`notification` trigger must choose its package scope explicitly: a named app,
or `package:"*"` when the user asks for all apps. An omitted, empty or null
package is still refused, so an incomplete rule cannot silently widen access.
The wildcard round-trips as `"*"`, matches notification events from any actual
package, and reads as "Any app" in the rules panel. Sender filters, conditions,
exported fields, attention gates and rate limits apply to either scope.

**The clock is verified, not trusted.** Android coalesces, delays and batches
alarms. Whether a schedule is due is re-checked against the event's own
timestamp, so a process woken early for something else cannot post to Facebook
at 18:52. `nextRunAt` is what the host sets the alarm for, seconds dropped so a
rule rescheduled from its own firing does not drift.

**A slot is owed, not a minute.** The first version matched the exact minute
(`isDue`), which made every late alarm a silently missed day: Doze, an inexact
alarm without the exact-alarm grant, a phone off at 19:00 and booted at 19:08.
`AutomationSchedule.dueSlot` replaces it on the live path and needs the history,
which is why the evaluator decides it rather than `AutomationTrigger.matches`:
an `at` schedule owes its latest slot until it has run for it or
`guard.validForMs` (30 minutes by default) has passed — the same line a queued
turn is dropped at, because running after it is the wrong action rather than a
late one. A slot before the rule's file was written is never owed. An interval
is owed once `everyMinutes` have passed since its last run (or since it was
written), and `nextRunAt(after, lastFiredAt, savedAt)` counts from there too.
Counting from "now" had two bugs at once: every re-arm — and the host re-arms
after every event, screen-on included — pushed an interval out again, and any
clock wake-up for any rule fired every interval rule.

Because a served slot is in the journal, catching up is safe to do often: the
host checks the clock at start (which is also boot) and when the phone is
unlocked, so a rule held for "needs you" runs when you can answer, still inside
its window, and never twice. Evaluation happens inside the host's run lock for
the same reason: two events landing together used to both read the history
before either run recorded it.

**Changing a rule is `update`, not a second `create`.** `create` refuses an id
that exists unless `replace:true`, because a rule silently overwritten by a new
one with the same id is a working rule gone. `update` merges only the named
keys onto the saved definition (each replaces the old value whole, `null`
removes it) and re-parses the result like a new rule, so an edit can never save
what `create` would refuse, and a failed edit leaves the file untouched. The id
cannot change — the journal, and so the cooldown and daily count, is keyed by
it. Every mode that changes a rule (update, enable, disable, delete, run) takes
the exact id: the forgiving lookup that is right for `describe` resolved
"delete morning" to "morning-news" when that was the only near match. A near
miss is answered with `rule_id_inexact` and the likely id, never acted on.
Every change calls the gateway's `onChanged`, which the app wires to
`AutomationHost.rearm()`; without it a rule the agent wrote was on disk but its
alarm was not set until some unrelated firing or restart.

**Every rule is reported, fired or not.** A rule that silently does nothing is
this feature's characteristic failure — the person wrote it, it looks right,
and nothing happens at 19:00. So `evaluate` returns an outcome per rule, and a
skip names the clause: `condition_failed` with "the rule needs the time to be
between 19:00 and 07:00", not a debug log. The guard is checked *after* the
conditions so the explanation names the real reason: a cooldown passes on its
own, an hour does not.

**Deciding and doing are separate, and deciding writes nothing.**
`AutomationEvaluator` touches no file and records no fire, which is what makes
`mode:"test"` a real dry run that can be called as often as the model likes
without consuming a rule's daily quota — and what makes the live path and the
dry run give the same answer. `AutomationRunner` owns the doing, and it records
the fire **before the first action, not after**: the same rule `SessionRunQueue`
already follows when it dequeues a turn before starting it. A crash between
acting and recording would let the rule post the same thing again on the next
trigger, and for a standing rule a double post is worse than a missed one. The
cooldown exists to stop runaway repeats, so it is armed by the attempt rather
than by its success. `AutomationGuard` (a cooldown, a daily ceiling and a
deadline, all clamped on parse) exists because the triggers that matter most are
the noisy ones: one busy group chat is otherwise a hundred unattended turns.

**What a rule may do is a closed set**, for the same reason `WorkflowEngine`'s
step set is closed: no shell, no arbitrary tool, no inline steps, at most four
actions. A rule that could run anything would be a second agent loop with none
of the coordinator's approval routing or revoke semantics.

That set stayed closed when the native capability tools landed, and it did not
need to widen: a workflow's own `call` step reaches them, so a rule that names
a workflow reaches contacts, the calendar and a drafted message without any
change to the rule format. This is the split paying off — "every weekday at
07:00, tell me my first meeting" is a `run_workflow` with no screen, no
accessibility and no thinking turn, and `AutomationActionKind` learned nothing
new. Whether a rule should also be able to `call` a capability *directly*,
skipping the one-step workflow wrapper, is open: `WorkflowDefinition` still
requires a `package`, which a capability call has no use for.

Nothing in `:core` fires a rule; the `:automations` module below does.

## Firing a rule: the `:automations` module

The Android half is deliberately thin, because everything worth getting right
is on the other side of `AutomationEvaluator` and `AutomationRunner`, where it
can be tested. `AutomationHost` builds the context, hands events to `:core` and
serialises the runs; the rest is `AutomationAlarms`,
`AutomationNotificationListener` and a runtime-registered receiver for device
state. System-created components reach the host through `AutomationHostOwner`,
implemented by `AgentApplication` — the same shape as `A11yServiceHandle`, and
for the same reason: the system constructs them, so there is nowhere to inject.

**One alarm, not one per rule.** `AutomationWakeups.nextRunAt` returns the
earliest moment any enabled scheduled rule is due, and that is the only alarm
held. Android caps how many exact alarms an app may keep and charges a wake-up
for each; the landing alarm re-checks every rule anyway. It is a wake-up, not a
decision, which is why an alarm the OS coalesced, delivered early, or held over
from a deleted rule fires nothing. It is re-armed after every firing and at
`BOOT_COMPLETED`, because an alarm does not survive a restart and a feature
that silently stops at the first reboot is one nobody trusts again.

Exactness is asked for, never assumed: `canScheduleExactAlarms` is false until
the user grants it on Android 12+, and the fallback is an inexact alarm Doze can
land an hour late. `AutomationHost.canFireOnTime()` reports which, because
"19:00" arriving at 20:10 is a different action rather than a slow one.

**The notification listener enforces the privacy contract in the order its
checks are written.** Our own notifications are dropped first, so a rule's
`notify` can never trigger the rule that posted it; ongoing and group-summary
notifications are dropped as status rather than events; then **the package is
checked before the title or body is touched**, against
`AutomationWakeups.watchedPackages` — the union over enabled notification
rules, with `"*"` included only by an enabled all-apps rule. An app outside that
scope is never read, and with no notification rule at all the service reads
nothing. Only then are title and text extracted, and they go
no further than the evaluator unless the rule's own actions interpolate them.
Nothing is stored: there is no notification log and no tool that can ask for one.

**A voice rule carries its context through startup and speaks first.**
`voice_call.opening` is the first utterance; optional `context` carries the
rule's event details for follow-up. The evaluator binds placeholders in both
fields and reports their exports. The runner packages them with the rule ID
and expiry in `AutomationVoiceRequest`, and the Android action sends that
payload through `AssistLaunch` to `MainActivity`. Intent extras are consumed
once, ignored when reopening from Recents, and a pending microphone grant
keeps the payload through recreation.

`VoiceConversation` waits for the realtime connection, sends fixed developer
guidance plus JSON-quoted rule/event data through its existing context path,
then calls the existing app-server `thread/realtime/appendSpeech` boundary for
the opening. No microphone turn is required by this dispatch. Notification
text never becomes developer instructions or a user reply; the context echo
is not recorded as something the user said. A failed context injection stops
the opening; expiry is checked before launch, before context and before speech.
A later rule firing is serialized into the live voice conversation rather
than restarting it. Normal mic and assistant starts have no automation payload.

The current screen-on/unlocked attention gate remains. Requesting activity
startup is not evidence of audible output: background activity restrictions,
microphone permission, cold starts, Bluetooth audio, interruption, expiry and
real first speech still need physical-device verification on this change.

### Device and network connection conditions

`AutomationDeviceStates` is the closed list of real signal names and values:
power, screen, Bluetooth headphones, Bluetooth devices and Wi-Fi. Conditions
require `equals`; unknown names, values and fields (including a mistaken `is`)
are refused when saved or updated. Missing/unavailable state fails closed even
for a negated condition. Screen `unlocked` is a transition, not a persistent
condition value. The host reads a fresh `AutomationDeviceSnapshot` under the
run lock; test overrides never enter this live firing path.

`automation_rule(mode:"signals")` returns current connection identifiers and
display names on an explicit request. Bluetooth conditions can name
`deviceAddress` and `profile`; Wi-Fi conditions can name an exact `ssid` and/or
`bssid`. Names do not act as Bluetooth identity. MAC address comparison ignores
case; SSID comparison preserves case and whitespace. Identity fields are not
added to event exports or voice model context automatically. These identifiers
select connections; they do not authenticate a device or access point.

The `:voice` module's `BluetoothHeadphones` class uses connected Android audio
endpoints (SCO/HFP, A2DP and BLE headset), plus the remote classic device class.
Watches, speakers, wired audio and paired-only devices do not qualify. BLE
headsets can lack a classic class; Android's BLE-headset endpoint type is then
the evidence. An unclassified classic device fails closed. `:automations`
reuses this reader rather than maintaining a second audio classifier.

`AutomationBluetooth` separately reads connected HFP/A2DP/LE Audio profile
proxies and the system's connected GATT list. It can identify a watch by an
explicit device condition without calling it headphones. Profile proxy startup
or binder/permission failure is unknown; it never substitutes the bonded list.
Only the supported public profiles are promised, not arbitrary Bluetooth
transports. Broadcast extras are ignored; current state and identifiers are
queried again, and an unchanged snapshot does not emit another state event.

`AutomationWifi` reads the current Wi-Fi association without scanning, querying
credentials or connecting. Network callbacks refresh it, including a switch
between access points while still connected. Redacted SSID/BSSID and missing
precise Location permission or Location toggle are unknown. Android documents
these redactions in [WifiInfo](https://developer.android.com/reference/android/net/wifi/WifiInfo).
Bluetooth identity uses Nearby devices (`BLUETOOTH_CONNECT`) on Android 12+;
Android 11 uses the normal Bluetooth permission. The capability gateway can
request the new runtime permissions visibly. Missing signal permissions are
reported dormant by the tool and blocked by the rules summary. The Location
permissions support Wi-Fi identity here; place triggers use them separately
(see "Deep device control").

The runner carries device conditions in `AutomationVoiceRequest`. They are
checked again before activity launch, during startup, before context and speech,
and throughout voice. A positive connected-headphones condition also restricts
the communication route to the matching address/profile. Local WebRTC playback
is muted (or PCM playback paused/flushed) before asynchronous stop on loss; no
speaker fallback or automatic replay is selected. Route callbacks and a bounded
100 ms watchdog check route, identity and permission changes. HFP may take up
to three seconds to become the active route, before new voice media starts.
The output gate latches a lost condition until a new call.

Protected voice needs Android 12+ and a usable Bluetooth communication route:
A2DP-only headphones can satisfy the connection condition but cannot safely
serve this realtime communication route. They are refused rather than routed
to the speaker. Android callback delivery and buffered physical audio are not
instantaneous guarantees. Required physical tests include classic HFP and BLE
audio, two headphones with the same name, selected-device/profile loss while
another device stays connected, watch-only and speaker-only connections,
permission revocation, cold starts, stop/reconnection, A2DP-only refusal, Wi-Fi
roaming, VPN, redacted identity and foreground/background Location behavior.

**A rule takes the device the way a turn does.** `run_workflow` and
`open_intent` go through `AgentCoordinator.runAutomation`, which claims the same
exclusive ownership a person's run claims, shows the same control card and
answers the same Stop — Stop sees an active state, revokes the tools (which is
what aborts a workflow between steps) and owns the teardown, so `runAutomation`
re-checks the epoch before releasing anything. It waits a bounded 90 seconds for
a busy phone and then gives up, because the common collision is not a collision
at all: it is the agent firing a rule from inside a turn that already owns the
device, where refusing would make "run my evening rule now" always answer "the
phone is busy" with the busy run being the one that asked. Anything longer is
the staleness `validUntil` covers. The intent goes out through the same
composite gateway the model calls, so a rule is not a way around the intent
policy or the approval card.

**A queued turn expires.** `agent_turn` lands in the rule's own chat — not the
one in front of you, so a rule firing at 3am does not appear in the middle of
your conversation, and a chat per rule is the readable record of what it has
been doing — carrying `validUntil` from `AutomationGuard.validForMs`.
`SessionRunQueue` drops a stale turn before choosing the next one, so an expired
turn at the head does not hold up the one behind it, and the drop is written
into that chat rather than being silent.

**Asking is a notification with two buttons, and no answer is a no.** A rule
fires when the app is not in front, so `ask` puts a high-priority notification
up and waits five minutes. A question nobody saw must not become a yes by
default. `canAsk()` is false when notifications are blocked, and the runner then
refuses the action outright — the same rule `WorkflowRunner` applies with
`confirmation_unavailable`: a gate that disappears when unwired is not a gate.

**Naming a rule is its trigger.** `mode:"run"` fires one now, through the same
`Manual` event the `manual` trigger kind uses, and the evaluator treats a manual
run that names *this* rule as satisfying its trigger whatever that trigger is.
Without it a scheduled rule could only ever be proved by waiting until 19:00,
which is not a feedback loop anyone checks a standing rule with — and the
`manual` trigger kind itself was unreachable, since nothing called
`AutomationHost.runNow`. Nothing else is waived: the conditions, the cooldown,
the daily limit and the attention gate all apply, and the run counts against the
quota. That is the whole difference from `mode:"test"`, which decides the same
way and does nothing. A host that wired no firing path leaves `mode:"run"`
refusing rather than silently doing nothing.

`AutomationToolGateway` carries `supportedTriggers`, which this host answers
with what it can actually serve: `schedule`, `device_state` and `manual`
always, `notification` once the user has granted the listener by hand, and
`place` once location plus background location are granted.

Superseded 2026-11-15 at the user's request: `place` was dormant (no Play
Services, and `addProximityAlert` is unreliable). It is now served by
`AutomationPlaceSource`: `LocationManager` updates from the network and
passive providers (3 min / 50 m), fed to `PlaceTracker` in core. The first fix
only sets the baseline; a fix coarser than max(radius, 100 m) changes nothing;
leaving needs radius + max(30 m, accuracy), so the edge does not flap. Places
live in `automation-places.json` (`AutomationPlaces`, max 50) and are managed
through `automation_rule` modes `places`, `save_place`, `delete_place`. Still
no Play Services dependency. Cost: enter/exit can lag minutes, precision is
network-grade.

Settings > Standing rules is where the feature says whether it actually works:
how many rules are on, how many are **dormant**, when the next one is due, and
the two permissions — notification access and exact alarms — with a button to
each. Both are granted in system Settings and neither is observable, so the
status is re-read on every resume beside the other permissions. A rule that
looks on and cannot run is the failure the user would otherwise only notice by
the thing not happening, so it is counted on the hub row rather than buried.

## The side panel: chats first

`ChatLibraryDrawer` opens on a flat list of recent chats across the phone and
computers. A device picker narrows the list; search matches titles, folders and
computer names. Each row shows its location, so equal titles on two computers
remain distinct. Day headings provide time context; rows omit individual dates
and times, so a row is one 48dp line unless it has a project name, "Running" or
"In Codex" to add. Imported desktop conversations say "From Codex". Rename and
delete on Mike's chats are a long press on the row only; the open chat has no
separate menu button.

Projects have their own tab. Opening a folder shows only its chats, and Back
restores the project search and scroll position while the panel stays composed.
`ChatLibrary` builds these lists from `PcChats`, retaining its path rules and
imported-thread deduplication. In a computer's projects list each project
header carries one "+" that starts a chat in that project, replacing the
"New chat here" row that sat under every open project.
One New chat action uses the open project, offers a folder on the selected
computer, or starts the normal new-chat flow when All devices or This phone is
selected. Connection recovery appears only for the selected computer; managing
computers is one entry in the device picker.

The title, New chat, close, Files and Settings stay reachable while the filters
and list scroll on short screens. Large text moves New chat to its own row.

Opening the drawer uses a quiet computer-thread refresh. The view model keeps
one refresh batch in flight, and `RemoteHub` serializes attempts per computer.
Quiet attempts use a 15-second monotonic interval, including failed attempts;
they retain the last list. An explicit connection/setup refresh skips the quiet
interval, but joins the existing in-flight attempt by leaving it running.
Refreshing flags and thread lists use atomic updates so two computers cannot
overwrite each other's state. Cancellation propagates and releases the gate.
This bounds repeated SSH list requests; it does not establish the cause of
every slow drawer frame.

Automations use one compact footer entry with a count and an attention dot.
Its accessibility label states blocked or on/off status. The detailed rule list
stays in `AutomationsSheet`; the hamburger
still marks blocked rules, and Settings has its setup attention dot. Rule
summaries and status counts come from `AutomationOverview` and
`AutomationSummaries` in `:core`.

**Three states, not two.** `AutomationSummary.Status` is ON, OFF or **BLOCKED**
— on, and this phone cannot serve its trigger. Blocked looks identical to
working until the day nobody notices anything happened, so it gets its own
colour (the amber the status orb already uses for a blocked backend), its own
group in the list, and the reason spelled out in words.

**The door carries the dot.** The panel is the only place a rule's state
lives, so the way in has to carry the one urgent fact: `ChatTopBar`'s
`PanelButton` adds a 6dp dot on the hamburger when any rule is blocked, and
shows nothing when nothing is wrong. The dot is deliberately not folded into
the status orb on the right: the orb answers "can Mike act right now"
(backends, run phase, quota), the button answers "what is inside the panel".
Different questions, different sides, different shapes.

The button itself is the second half of that. The chat name used to be the
door, which made it mean two things at once — what you are reading, and where
you go — and left the dot sitting on a chevron that read as "rename this chat".
A hamburger in the navigation slot is the door; the title is only a title.

**Opening it makes room rather than covering.** `rememberDrawerPush` and
`Modifier.drawerPushed` step the chat back and aside as the panel arrives: it
slides towards the far edge, shrinks to 0.88 and rounds to a 28dp card, so what
is left showing beside the panel reads as the screen you were on rather than a
screen that got cut off. Three directions were drawn (unfolding out of the
button, pushing the chat aside, cascading the contents in) and this is the one
the owner picked; the other two are on the canvas.

Progress is read at draw time inside `graphicsLayer`, so the push never
recomposes the chat, and at zero the layer sets nothing at all — the chat is
byte-for-byte what it was before any of this existed. It rides on the drawer's
`targetValue`, not the sheet's live offset: the target is what the menu button
sets the moment it is tapped, so the push starts *with* the sheet rather than
after it, and a drag carries the chat along once it crosses the anchor. The
price, stated rather than hidden, is that mid-drag the chat animates towards
where the drag is going instead of tracking the finger — invisible on a tap,
slight on a drag. Closing is quicker than opening (260ms against 340ms),
because the sheet is already leaving and a chat still settling reads as lag.
It shares voice mode's easing (`Emphasized`) literally, not by copying the
numbers, signs its shift for the layout direction, and `animationsEnabled()`
leaves the chat still when the system says no motion.

No shadow under the sheet: the scrim already sits between the two on a black
background, where a drop shadow would be invisible. The separation is carried
by the chat's own corners and scale instead.

**What leaves the phone is stated, not implied.** A rule's own screen names the
exported fields in the user's terms — "Only the sender's name", with the note
that the message itself was read on the phone to decide and never sent. The
format already knows this exactly (`AutomationRule.exportedFields`), so there
is no reason to make anyone take it on trust.

The list and one rule are two levels of one `ModalBottomSheet`, the way Settings
already works, so back walks the rule and then the sheet rather than
introducing a second navigation idea. Turning a rule off re-arms the alarm set,
because the earliest due rule may have changed.

A rule's screen also deletes and edits it. Delete asks first — it is the one
change here that cannot be switched back, and the dialog points at the switch
for pausing instead. Edit is a third level of the same sheet: a form, never the
rule's JSON. `AutomationEditor` in `:core` turns a rule into the plain values a
person changes — the time (picked from a clock), the days (seven toggles,
Sunday first), numbers, and the text inside a condition or an action, grouped
under the condition or action they belong to — and turns the edited values back
into the `changes` that `AutomationLibrary.update` takes. So the form saves
through exactly the validation the agent's `mode:"update"` does: a bad value is
named under its own field, a rule refused as a whole shows the reason above
Save, and nothing is written when it fails. Only values that differ from what
the form opened with are written, so opening and saving changes nothing.

What the form leaves out is what changes a rule's *shape* rather than a value
in it: another kind of trigger or action, adding or removing a condition, and
the identifiers underneath (which workflow runs, an intent's action, which
event field a text test reads). Typing over a workflow's name would point the
rule at one that may not exist. Those go through "Want a bigger change?" at the
bottom, which sends the request to Mike, who uses `mode:"update"` and a dry run
like any other request.

## First launch: two things by hand, the rest offered

The old first launch was the settings checklist: eight items, four required,
all at once. Now `OnboardingFlow` shows one screen at a time and the user does
by hand only what no app may do for them: sign in, and turn on the
accessibility service. The full proposal is `docs/design/NEW_USER_EXPERIENCE.md`.

**The order is a function in `:core`.** `Onboarding.step` picks the screen from
what is stored (`OnboardingProgress`: welcomed, consent version and time,
finished) and the live `SetupSignals`, so a test pins it: welcome, consent,
sign-in, screen access, handover, done. Steps already done are skipped, so a
phone that was set up before this version sees only the consent and the
handover. The runtime prepares in the background and shows as one thin bar
with a retry, never a step.

**Consent is versioned.** `Onboarding.CONSENT_VERSION` is stored with the
time the user agreed. Raising it asks everyone again; withdrawing (Settings →
Privacy and consent) stops Mike, signs out and forgets the consent, and the
first-launch consent screen comes back. Screen access is a system switch the
app cannot turn off, so withdrawing opens its screen instead of pretending.
All of it lives in the app's own `ui` preferences and never leaves the phone.

**The handover offers, it does not require.** The floating Stop button and
progress notifications are one tap each on Android's own screens. Wireless
debugging is handed to Mike: after one in-app confirmation, the app arms the
pairing reader while no run is active, then starts a chat in which Mike opens
Developer options, turns on Wireless debugging and opens the pairing dialog.
The reader takes the code from that dialog; the model never sees it. The
floating control stays a separate grant for now because device control refuses
to start without it; drawing it as an accessibility overlay instead would
remove that step and is still to be verified.

**Finished stays finished.** A switch Android turns off later is a settings
problem, not a reason to replay first launch. The side panel's header and the
Settings dot say so instead.

Settings are regrouped the same way: *What Mike can do* lists abilities with
On / Set up / Fix (screen control and the floating control are one row, since
neither works alone), then *How Mike works*, *Account and privacy*, and
*Advanced* (runtime, Jev, app updates). The side panel gained the orb with a
one-line status, chat search, and chats grouped by day (`ChatDayGroups`).

## Computers: Codex on the user's Windows PC, driven from the phone

A chat can run on one of the user's computers instead of on the phone. The
phone does not get an SSH tool; it runs **Codex itself on the computer** and
talks to it over SSH with the same app-server protocol it already speaks to
the phone's own Codex. `CodexEngine` only needs a `Process`, so the new
`:remote` module hands it an SSH exec channel (`SshProcess`) instead of a local
child. Everything Codex does there is native to that computer: its shell,
`apply_patch`, git, the project's `AGENTS.md`, the user's `~/.codex` config,
MCP servers, and skills from `~/.agents/skills` and the repo's
`.agents/skills`, which also appear in the composer's skill picker.

Why not a `remote_shell` tool for the phone's Codex: file edits, reads,
skills and project instructions would all stay on the phone, and every step
would be a mobile round trip wrapped in `cat` and heredocs.

- **Routing.** `RoutingAgentEngine` is the one engine the coordinator sees. A
  chat bound to a computer opens its thread there; later calls about that
  thread go to the same place. Sign-in, models, usage and voice stay the
  phone's. Both app-servers number requests from zero, so a computer's tool
  and approval requests are tagged `remote|<computer>|<id>` before the
  coordinator sees them. An unscoped computer connection failure becomes
  one scoped failure for each thread owned by that computer and engine.
  Unrelated phone and computer runs stay active. A lost remote connection
  marks the affected task outcome unknown; it cannot prove whether a command
  completed. Phone Codex and Claude failures are scoped to their own threads
  too, so they cannot end computer subagents. Unexpected clean stdio EOF is
  a connection failure. Disconnecting or reloading a saved computer explicitly
  reports its unfinished runs as unknown; app-wide intentional shutdown is silent.
- **Account and model.** Before any remote app-server call, `RemoteHub`
  supplies an externally managed ChatGPT access token from the active Mike
  account on the phone. The phone's refresh token stays on the phone; the
  app-server requests a fresh access token through the SSH stream when it
  expires. An account change during refresh fails the remote turn. If Mike
  cannot provide a ChatGPT token, the remote call stops before running under
  the computer's saved Codex account. `CodexEngine` passes the model selected
  in Mike to both `thread/start` or `thread/resume` and each `turn/start`.
  The computer's Codex config, MCP servers and skills still come from that
  computer.
- **Live remote activity.** `item/started` and `item/completed` notifications
  for reasoning, commands, file changes and other supported tool items become
  `remote_activity` messages in the chat, updated from running to complete or
  failed. Raw app-server JSON never reaches the UI. `chatRows` folds
  back-to-back ones into one `RemoteActivityRow`, drawn like the phone's
  actions group but with the computer's icon: a header that names the computer
  and counts what ran ("Working on Server" while live, "Worked on Server · 4
  commands" after) and steps that say what each one did ("Ran ls -la",
  "Thought"), with the shell Codex wraps a command in taken off. A live group
  nobody opened shows its newest four steps. A step still `streaming` after its
  run ended shows as stopped, never as running. The computer's group and the
  phone's never merge, so what ran where stays readable. The chat's top bar
  says where the chat works as "Server · folder · This phone", each place
  with its icon, and leaves the folder out when it is the chat's own name.
- **The phone is still reachable.** The phone's device tools are advertised to
  the computer's thread as well, so a task on the PC can still act on the
  phone. The computer's thread instructions (`RemoteInstructions`) say which
  is which.
- **SSH.** JSch (pure Java, Android networking and DNS, no native binary).
  Password login; the host key is trusted on first connect, shown as a
  `SHA256:` fingerprint, and pinned in both the sealed store and the live
  `SshLink`. Reconnecting that same link keeps its first key, even after a
  disconnect. A different key refuses the connection before the password is
  sent. A changed home address clears the
  pin. A computer may have a home address, a VPN address (such as Tailscale),
  or both. Connect tries the one that answered last first and moves on only
  when an address does not answer at all; a refused password or a changed
  key stops there. The pin holds for both addresses.
  - **Codex on Windows.** Setup runs short PowerShell scripts through
  `powershell.exe -EncodedCommand`, which reads the same under OpenSSH's cmd
  and PowerShell default shells. The computer downloads the official
  `codex-app-server-package-<arch>-pc-windows-msvc.tar.gz` for the version
  pinned on the phone (0.159.2), checks its sha256 against hashes compiled
  into the app, and unpacks it under `%LOCALAPPDATA%\HeyMike\codex\<version>`.
    The phone and computer therefore speak one protocol version.
  - **Temporary network loss on Windows.** A private helper retains that same
    app-server while its SSH attachment reconnects. Its hidden Windows process
    explicitly breaks away from OpenSSH's
    kill-on-close job and inherits no SSH pipe handles. Startup checks an
    authenticated health response, rather than trusting a leftover metadata
    file. Broker PID and process start time identify stale or reused PIDs;
    attachment to a dead broker fails immediately without retrying a new task.
    The helper listens only on loopback, requires a random per-instance
    capability, and keeps output and
    input receipts in memory. Complete frames carry a sequence, byte length
    and SHA-256; incomplete frames never reach the engine's JSON reader.
    Reattachment replays unread output and deduplicates unacknowledged input
    before forwarding it to Codex. It does not start another turn, initialize
    another app-server, or acquire another thread writer. Response timeouts
    pause during recovery. Heartbeats detect a stalled attachment, byte progress
    keeps large frames alive, and retries back off up to ten seconds. Setup
    retries only unreachable hosts; changed host keys and rejected passwords
    still fail closed. Connection status is scoped to that computer's chats.
    The helper bounds frames to 32 MiB and unread output to 64 MiB. It ends its
    owned child after five minutes without an authenticated client heartbeat;
    recovery exhaustion or lost relay state reports an unknown outcome rather
    than submitting work to a replacement process. Stop revokes local writes
    first and asks only the capability's own child to stop. When offline,
    immediate remote interruption cannot be confirmed; the lease bounds it.
    A replacement relay does not wait for that lease. Each relay holds an
    owner lock: one per chat for Claude, one per phone-saved computer for
    Codex. A relay that finds its owner held reads the earlier relay's
    metadata path from `<owner>.relay`, ends that relay's child and broker
    only if each PID still has its recorded start time, then takes the lock
    (20 s at most). Before this, a phone that gave up a relay (engine
    restart, engine switch, app restart) met the old process for up to five
    minutes as "thread already has an active writer" or "Could not start
    Claude's retained connection". A turn still running in the replaced
    relay is ended: the phone can no longer read or stop it. No token is
    written to the owner record.
    Windows attachments use an SSH `direct-tcpip` channel to the authenticated
    broker on `127.0.0.1`. The app reads and verifies that instance's process
    identity before opening the tunnel, then sends its capability and replay
    cursor. There is no shell stdin reader in this path and no listening port
    exposed outside loopback. Closing a tunnel leaves the broker and child
    alive. The SSH server must permit TCP forwarding. Native broker startup
    explicitly breaks away from OpenSSH's kill-on-close job, with a hidden
    private console and no inherited SSH pipe handles; a health response must
    confirm startup before readiness is reported.
    Already launched commands may outlive Codex. Tokens and transcripts are
    not written into helper metadata or logs. A phone process restart does not
    restore the in-memory attachment/receipt state; Linux still uses the direct
    stdio path. These limits must not be described as full network/voice E2E.
    Native Windows Claude chats use the same retained transport. The helper
    starts the `.exe` directly with literal arguments, a working folder and
    launch environment; it inherits the computer's existing sign-in. Each
    instance has separate prompt/config files. A per-chat exclusive owner file
    prevents another retained helper from starting that same Claude session
    while its previous process is still alive. Short auth/model probes and
    Linux or Windows npm `.cmd` installs retain their existing transport.
    An ambiguous startup receipt leads only to attachment to the same helper,
    never a second launch. Claude Stop destroys a recovering transport before
    closing its buffered writer. Damaged Claude protocol messages fail with
    a payload-free error instead of silently dropping a possible final answer.
    Existing direct-SSH Claude processes are not acquired or killed by this
    ownership guard; legacy sessions need a separate verified migration.
- **Access is the user's choice per computer.** *Ask me first*:
  `workspace-write` with `on-request` approvals, answered on the phone's
  approval card. *Full access*: `danger-full-access` with no approvals, as on
  the phone. What *Ask* can enforce depends on the Codex Windows sandbox on
  that PC; it is not set up by Hey Mike.
  Permission requests retain their requested profile by request id. Allow
  returns that profile with turn scope; Deny returns an empty profile.
  Command and file-change requests still return accept/decline decisions.
  The phone card names the requested network and file access and its duration.
- **Secrets and bindings are sealed.** The agent's shell on the phone runs as
  the app's own user and can rewrite any app file. Computers, their passwords
  and which chat runs where are one AES-GCM blob under a non-exportable
  Keystore key (`KeystoreSecretBox`). An edited file does not open, so it
  cannot point a saved password at another host or move a chat onto a
  computer; the app then trusts none of it and asks for the computers again.
- **Pictures** are sent inline as data URLs. Any other attachment is copied to
  the computer over SFTP first (`RemoteHub.sendAttachments`), into
  `.hey-mike/attachments/<time>/` in the chat's project folder, and the prompt
  names where it landed ("Attached files on this computer"). They used to be
  refused, because their paths are on the phone. A failed copy sends nothing
  and keeps the attachments. The folder shows up in `git status` of a project
  that is a repository.
- **The composer's plus** opens Photo (system photo picker, several at once, no
  storage permission), Camera (one shot written to `cache/captures/` through
  the app's FileProvider, copied into the chat, then deleted; no CAMERA
  permission, because the system camera app takes the picture) and File. All
  three feed the same pending attachments, in phone chats and computer chats.
- **Files: places, one copy tool, a skill for use cases.** A file lives in
  one of three kinds of place, and every address names one: `chat:<path>`
  (this chat's folder on the phone), `phone:<path>` (shared storage, or a
  `content://` uri), `<Computer>:<path>` (a saved computer, scp style). A
  path with no place is where the chat's shell runs: the chat folder in a
  phone chat, the project folder in a computer chat. `copy_file(from, to,
  replace)` (`CopyFileGateway`, in `:core`) is the only tool that moves bytes
  between places. `:core` owns the `FilePlace` contract; `:device-tools`
  implements the phone (`PhoneStoragePlace`: MediaStore insert with
  `IS_PENDING`, reads by uri or relative path, ADB `pull` only as a fallback
  for a file media access cannot read); `:remote` implements each computer
  (`ComputerPlace`, SFTP over the saved SSH link, relative paths joined to
  the chat's folder in the computer's own style); `:app` wires them. Every
  copy lands whole or not at all: a phone download is renamed from a part
  file, an SFTP upload is written as `.<name>.part` and renamed, and a
  MediaStore insert stays pending until the bytes are in. Nothing is
  overwritten without `replace`. Between two outside places the file passes
  through the phone's cache. `TransferMeter` reports every copy to the
  progress banner, and Stop cancels it. Tools that act on a file take a
  phone address and never copy on their own: `install_apk(file)` takes
  `chat:` or `phone:`, and a computer address is refused with the copy that
  brings it here, so a failed install is retried without copying again.
  `files_media share` and `open` take the uri a `phone:` copy returns. Use
  cases (install an APK built on a computer, send a computer file on
  WhatsApp, a phone photo to a computer) are recipes in the
  `files-across-devices` skill, not tools. A computer chat's instructions
  carry the same recipes, since Codex there reads the computer's skills,
  not the phone's. `push_file`, `pull_file` and `copy_to_phone` are gone:
  one tool per kind of copy is how the tool list grew without order. The
  thread instructions allow computer-side ADB when the user requests a build,
  install, debug or test task on a connected Android device, or explicitly
  requests ADB. No separate ADB permission is needed for that authorized task,
  including when the selected device is the chat's phone. First identify the
  requested target in `adb devices -l`, use only state `device`, ask if the
  target is ambiguous, and pass `adb -s <serial>` for every device command.
  Phone tools still target the chat's phone; its Wireless ADB status says
  nothing about the computer's USB or wireless ADB connection. Existing
  sandbox, approval, Stop, deletion and Android security rules still apply.
  A source change does not replace instructions already loaded into a chat;
  the updated app must supply the new instructions.
- **The desktop.** Commands over SSH run in a Windows session with no screen.
  For screenshots, windows and the clipboard, the instructions teach a
  one-off scheduled task that runs as the signed-in user, interactively. It
  works only while someone is signed in to Windows.
- **Projects and the PC's own conversations.** A project is a folder on a
  computer: one the user picked (sealed in the same store), one a chat here
  runs in, or one Codex on the computer worked in. The side panel filters a
  flat chat list by device, with projects in a separate tab. Codex's own
  `thread/list` (sources `cli`, `vscode`, `appServer`) supplies the
  conversations the PC started; summaries only, up to 200, refreshed when the
  panel opens. Opening one binds a new chat to that thread and copies its
  messages in once from `thread/read`. The binding records that the thread
  came from desktop Codex. If that thread has a writer lock, Mike offers a
  copy; it checks the app-server's loaded threads so its own lock is not
  mistaken for desktop Codex. Resuming keeps the imported origin, so a later
  desktop lock can still offer a copy. Only an explicit fork changes an
  imported binding to Mike-owned. The panel connects
  in the background once per app run, but never installs Codex on its own.
- **Linux computers.** The first connection runs `uname -s` (Windows has no
  `uname`; Git's says MINGW, still Windows; macOS is refused for now) and the
  answer is kept with the computer. `LinuxHost` is the Linux side of the same
  `HostScripts`: POSIX `sh` scripts sent base64 encoded (so the login shell
  does not matter), the same `HEYMIKE {json}` answers, and the same pinned
  `codex-app-server-package-<arch>-unknown-linux-musl` the phone runs,
  checked against the phone build's sha256 pins and unpacked under
  `~/.local/share/heymike`. Paths keep the computer's style everywhere:
  Linux paths keep their case and use `/`. The thread instructions say
  Linux, and for the desktop they point at the user's graphical session
  (XDG_RUNTIME_DIR, DBus, Wayland or X11) instead of a scheduled task.
- **Voice follows the thread.** `RoutingAgentEngine` starts realtime on the
  app-server that owns the chat's thread, so voice in a computer chat runs on
  the computer's Codex with Mike's active account. Audio does not cross SSH: the
  transport is WebRTC, so only the SDP goes through the computer and the
  media flows between the phone and OpenAI.
- **No size cap on copies.** `copy_file` and `install_apk` take files of
  any size; the user decides what is copied. Screenshots keep their cap
  because they go to the model.
- **The `computers` tool, from any chat.** One tool with modes: `status`,
  `browse`, `new_project`, `open_chat`, `start_task`, `task_status`,
  `cancel_task`, `add`. It is a tool and not a skill
  because it crosses the sealed store's line: the agent's shell has no SSH
  and must never read a password or rebind a chat. Two modes only prepare
  what the user finishes: `add` fills in the app's add-computer form, which
  says Mike suggested the address (an injected address is how a password
  would be sent to someone else), and the password is typed there, never
  seen by the model; `open_chat` opens a chat in a project with the task in
  the composer, unsent. A phone chat does not move to the computer;
  `open_chat` starts a new chat there with what was decided.
- **Computer subagents.** `start_task` creates a separate Codex child session
  bound to a saved computer/project and dispatches the exact authorized message
  through `AgentRuns`, `RoutingAgentEngine` and the existing SSH app-server.
  The source stays open. `ComputerTasks` records its source, request key,
  destination, child session/thread, state, progress and result in the sealed
  `RemoteStore`. A short task note in the source updates as it works and keeps
  the final result; `task_status` reads the same receipt in later source turns.
  It does not start an extra model turn to summarize a result. Ordinary child
  history remains available as a computer chat. Subagents cannot dispatch
  nested computer subagents.
- **Retry and interruption.** A caller must reuse a stable `requestId` within
  its source chat. It is reserved durably before creating a child or dispatching
  a turn; conflicting arguments fail. Retries return that receipt, including
  after completion, rather than sending again. A process restart makes unfinished
  receipts `unknown`, never replayed. An unconfirmed Stop or a lost dispatch/
  connection reply also leaves the outcome unknown. An uncertain outcome requires a
  user decision and inspection of the computer session, not a replacement key.
  `cancel_task` stops only that child; source Stop stops its children too, and
  global Stop covers setup jobs and active coordinators, including setup before
  a receipt exists. User Stop during voice also stops that source's children.
  No completed actions
  are undone. Pending setup is fenced against a Stop before dispatch.
- **Subagent gates.** Children keep the saved computer's sandbox and approval
  policy, host-key pin and phone-account exchange. Their existing approval or
  question is also shown in the source chat and answered by the same child
  coordinator, never by the agent. Source replies select the visible gate;
  the source's own gate wins, then children in dispatch order. Results are
  quoted task data, never authorization for another task. Coordinator outcomes
  are retained only after history is flushed, so slot reuse cannot lose a result.
- **Where a new chat runs.** A new chat starts on the phone. Until its first
  message it can be moved to a recent project on a computer, or to another
  folder; after that its thread lives where it started. A computer chat's
  title bar shows the computer and folder and that the phone is still in
  reach.
- **Stop** interrupts the turn on the computer. If that fails, the engines
  are closed, which closes the SSH channel. A command Codex already started
  there may keep running; the run summary must not claim it was undone.
  File transfers have a separate cancellation path: cancellation closes the
  active SFTP channel and interrupts its blocking I/O, leaving the shared SSH
  session available for the turn interrupt and future transfers. A cancelled
  copy never advances to phone installation or sharing. Bytes already written
  are not rolled back.

## Claude subscription chats: the engine belongs to the turn

First design: `docs/superpowers/specs/2026-09-30-claude-subscription-design.md`
(phone only, engine fixed per chat). The section "Claude as a full engine"
below records what changed since: a chat can change engine at any point,
both engines' models share one menu, a computer chat can run on Claude, and
voice works in a Claude chat.

- **Engine per turn.** `ChatSession.engine` is the engine the chat's next turn
  runs on (`CODEX` or `CLAUDE`; old chats read as Codex). A new chat takes the
  default engine chosen in onboarding or Settings > Accounts, and after that
  the last model picked. The top bar names the chat's account.
- **Routing.** `RoutingAgentEngine` reads the chat's engine from the session
  store in `openSession` (via the `<sessions>/<id>/workspace` folder) every
  time, keeps Claude thread ids, and finds one again through its chat after a
  restart, whether the chat runs on it now or keeps it parked.
  Claude tool and approval request ids get a `claude|` tag, as computer ids
  get `remote|`, so ids cannot collide. The plain account calls stay Codex's;
  `connect(kind, workspace)` and `account(kind, workspace)` reach the engine
  that will run the chat's turn, and the coordinator uses them, so its
  messages name Claude or Codex. `codexEvents` is the Codex-only stream the
  view model reads for Codex sign-in, quota and the home screen widget, which
  stays Codex-only.
- **Per-engine state in the view model.** Model pick, effort and quota are
  kept per engine (`EngineChoices`); the chip, `/status` and the usage sheet
  show the engine the open chat runs on. Claude reports `5-hour` and `weekly`
  limits.
- **Claude usage without a message.** `refreshUsage()` sends the SDK's
  experimental `get_usage` control request (`skip_behaviors: true`) to a
  running chat, or to a throwaway probe (`--no-session-persistence`, no
  tools, no settings) that also answers `initialize`, so the refresh on start
  costs one process. A refusal or timeout emits nothing. The app keeps the
  last reading in `claude-usage.json` (`LastUsageStore`), shows its age, and
  drops a window once its reset time has passed; sign-out clears it.
- **On-phone runtime.** `AndroidClaudeHost` runs the official, unmodified
  `claude` binary through the pinned Alpine musl loader, packaged as
  `libld_musl.so` for arm64-v8a only; the binary itself is never exec'd, so
  W^X does not apply. The binary (2.1.293, pinned sha256 and size) is never
  bundled: it is downloaded from `downloads.claude.ai` only after the user
  saw its size (244 MB) and tapped Download, with progress and cancel, and
  hashed before use. At app start the host only re-checks a binary that is
  already there. On other ABIs the card says "Not available on this device".
  Claude Code 2.1.293 adds Haiku 5.5 (`claude-haiku-5-5`); the picker uses
  the CLI's `initialize` catalog, including its effort options. Until a
  catalog is available, the pinned Haiku alias is shown as "Haiku 5.5".
  A computer's own CLI catalog still supplies its names, so an older
  computer can keep showing Haiku 4.5. Claude sign-in and chat files live
  outside the versioned binary directory.
- **Automatic Claude updates (2026-10-07).** The first phone installation
  still uses the explicit Download action and the bundled 2.1.293 pin.
  After that, `ClaudeRuntimeUpdates` checks the official `latest` endpoint
  when Mike enters the foreground and every 15 minutes while it stays open.
  The last attempt is stored across app restarts, so reopening cannot flood
  the service. Binary downloads wait for an unmetered connection; checking
  release metadata is small and does not require a model request.
  `ClaudeReleaseClient` accepts only bounded HTTPS responses from the fixed
  official origin without redirects. It verifies the detached GPG manifest
  signature with the bundled Anthropic key, whose fingerprint is
  `31DDDE24DDFAB679F42D7BD2BAA929FF1A7ECACE`, before trusting its ARM64 musl
  checksum and size. Bouncy Castle 1.86 provides OpenPGP verification without
  registering a new global security provider. Unknown major versions or
  harness schemas are refused until an app compatibility update.
  A candidate downloads beside the active version and must pass its exact
  `--version` and a tool-free, message-free stream-json `initialize` probe
  using a separate HOME and no session persistence. Only then is the active
  pointer atomically replaced. The working binary remains available during
  downloads, cancellation, offline checks and incompatible releases. On
  restart, a damaged active file falls back to the previous verified build,
  then the bundled pin. Old version files are retained so live processes
  can continue reading them; automatic disk pruning is not implemented.
  The candidate probe HOME is excluded from backup and device transfer.
- **Catalog refresh and turn boundaries.** Claude catalogs expire after
  one minute and refresh immediately when the host's runtime identity changes.
  Failed refreshes keep the last good catalog and back off for 30 seconds;
  cancellation propagates and destroys the probe. Mike requests the current
  chat's catalog on app resume, chat change, model-menu open and each foreground
  minute. Computer checks re-probe the installed CLI version and keep account
  and models scoped to that computer. The phone never installs or changes
  computer update settings. An updated runtime identity becomes part of each
  chat's running config: a live turn keeps its old immutable binary, and the
  next idle turn restarts with `--resume`. A release can appear on the next
  successful check, subject to account availability and protocol compatibility;
  Android background execution and a closed app do not promise instant updates.
- **Phone tools over loopback MCP.** Each chat process gets its own
  `LoopbackMcpServer` (127.0.0.1, fresh port and bearer token per start), so
  a tool call is always tied to the chat that made it. A `tools/call` becomes
  `EngineEvent.ToolCall` and waits for `answerTool`, so approvals, overlay
  states, revoke-before-interrupt and the trace are the same as for Codex.
- **How `claude` runs (WP-C decisions).** One `claude -p` stream-json process
  per open chat, started lazily by the first turn and restarted with
  `--resume` when model, effort or tools change; at most two chat processes
  live at once, the idle ones stopped first. `--setting-sources user` so the
  skills installed in `<claudeHome>/.claude/skills` load; built-in tools are
  `Read,Edit,Write,Glob,Skill`, with `Read` and `Edit` allowed only inside the
  chat workspace; `Grep` and `Bash` stay off until proven on a phone.
- **Sign-in.** `claude auth login` runs inside the app's private
  `CLAUDE_CONFIG_DIR`; the app opens its link with `ACTION_VIEW` and hands the
  pasted code to that process's stdin. The paste field is masked, is not saved
  across configuration changes and is cleared on submit; the code is not
  logged or stored. Sign-in state comes only from `claude auth status`.
- **Compliance rules** (from the spec): official unmodified binary checked
  against the bundled pin or an authenticated official manifest pin; never
  bundled; sign-in only inside `claude`; the
  app never reads, copies, backs up or uploads the sign-in in
  `CLAUDE_CONFIG_DIR` (it is excluded from backups), and writes there only
  session transcripts under `projects` (see "Engine switch: native history",
  changed 2026-11-08 by the owner's decision); no `setup-token`, `CLAUDE_CODE_OAUTH_TOKEN`, spoofed
  headers or `--bare`; API keys and base-URL variables are scrubbed from the
  child environment; the UI says "Use your own Claude subscription (runs
  Anthropic's Claude Code). Not affiliated with Anthropic." and never uses
  "Claude Code" as a feature name.
- **What Claude chats do not have.** API-key mode and several Claude
  accounts. `/compact` works: after a restart the view model opens the chat
  before compacting, and the note shows before the call, which waits for
  Claude to finish.
- **One bounded retry for a rejected sign-in refresh (2026-10-09).** Only a
  terminal CLI error explicitly saying another Claude Code process is refreshing
  OAuth, before any visible text, thinking, tool request or steering, permits a
  second user frame. After two seconds the same CLI receives the exact original
  content under a new frame UUID, within the same app turn. It never changes or
  copies credentials, restarts a competing process, or retries a tool. The next
  failure ends normally; permanent sign-in errors, process loss and uncertain
  outcomes are not replayed. Stop cancels the delayed attempt; steering discards
  the old replay content. Replay content is also discarded at first work, turn
  completion and process shutdown. Unit tests prove this policy; reproducing a
  real competing OAuth refresh safely is still separate device evidence.
- **Privacy and consent.** The consent text and the privacy page name both
  providers, with OpenAI's and Anthropic's policy links, and say that a chat
  which changes model, or uses voice in a Claude chat, gives its earlier
  messages to the other AI too. Naming Anthropic changed the consent in
  substance, so `Onboarding.CONSENT_VERSION` is 2 and existing users confirm
  again.

## Claude as a full engine: switching, one model menu, computers, voice

Decided 2026-10-01, on top of the section above.

- **A chat can change engine between turns.** Codex and Claude each keep
  their own thread and neither can read the other's, so a chat holds one
  thread per engine: `engineThreadId` for the engine it runs on, and
  `ChatSession.parked` for the other, with the message time up to which that
  thread saw the chat. `EngineSwitch.switch` is the whole rule, and
  `SessionStore.setEngine` applies it (`sessions.db` v4: `parked`,
  `catch_up`). Nothing is copied between the engines' own stores.
- **What the other engine missed is carried as text.** `catchUpFrom` marks
  the messages the chat's engine has not seen. On the next turn the
  coordinator builds `ChatHandoff` from the chat's own messages (what the
  user and Mike said, one short line per device action, newest kept when it
  is long) and puts it before the prompt it sends; the stored user message
  stays as typed. It says that device actions listed were already carried
  out. Tool results and run details are not replayed. A thread the engine
  lost and replaced (it hands back another id than the stored one) is given
  the chat again the same way.
- **The turn names its engine.** `QueuedTurn.engine` and `TurnRunner.send`
  carry it, and the coordinator moves the chat there before the turn, so a
  model picked for one engine never reaches the other, also for a turn that
  waited in the queue.
- **One model menu.** `AgentModel.engine` tags each model; the menu lists
  ChatGPT (Codex) first, then Claude. Picking a model of the other engine
  calls `useEngine`, which is allowed whenever the chat is idle, adds a note
  to the chat, and becomes the default for new chats. While Claude is not set
  up on the phone the menu ends with a row that opens Settings. The model
  chip is disabled during a run and during voice, so the engine never changes
  under a running turn.
- **Claude on a computer.** A chat bound to a computer can run on that
  computer's own Claude Code, installed and signed in there by the user.
  Mike never moves a Claude sign-in: Codex on a computer is handed the
  phone's ChatGPT account for each run, Claude uses the computer's own. The
  compliance rules above therefore hold unchanged; the binary is the user's
  own install, started unmodified.
  - Computer chats pass only the MCP timeouts in `COMPUTER_CHAT_ENV`.
    They leave `ENABLE_TOOL_SEARCH` to the user's environment/settings and
    Claude Code's default, which discovers tools on demand. This includes
    Mike's SDK MCP server. Phone chats keep their existing `CHAT_ENV`.
  - `RemoteHub.claude(computerId)` is a `ClaudeCodeEngine` whose host starts
    `claude` over the computer's SSH link. `ClaudeLaunch.probe` finds it on
    `PATH` or in the usual install places (an SSH command gets a bare `PATH`);
    `claude auth status` gives the sign-in and `initialize` the models, kept
    per computer in `RemoteHub.claudeState`. Nothing is installed for the
    user: a computer without Claude Code offers no Claude models.
  - **Sign in from the phone (2026-10-06).** The Computers card offers
    `Connect Claude to <computer>` when Claude is installed but signed out.
    A computer chat's model menu also links to this setup. `ComputerClaudeSignIn`
    runs the computer's unmodified `claude auth login --claudeai`, opens the
    official link on the phone, and relays the pasted code to that process's
    stdin. `BROWSER=true` keeps the computer from opening a browser. After a
    successful process exit, `auth status` verifies the account and the model
    catalog refreshes for that computer. Credentials remain on the computer;
    no phone login or token is copied. The masked code field is not saveable
    and clears before submission. Progress and errors are in memory and keyed
    by computer; repeated taps cannot start two logins on one computer. Cancel
    or disconnect stops the waiting login without signing out an existing
    account. Raw login output never becomes a UI error. A failed connection
    check is shown separately from a missing Claude installation.
  - A launch writes a small script under `~/.hey-mike/claude` on the computer
    and runs it by path. The arguments include an empty string and paths with
    spaces, which cmd, PowerShell and a POSIX shell each quote differently;
    a script file in the computer's own language avoids all three. Checked on
    Windows under both cmd and PowerShell with a real `claude`: the streams
    pass through, Hebrew survives both ways, and the process ends when stdin
    closes.
  - The phone tools cannot use a loopback port from another machine. They
    travel on the process's own streams as an Agent SDK `sdk` MCP server:
    declared in `--mcp-config`, named in `initialize` (`sdkMcpServers`), and
    each MCP message arrives as an `mcp_message` control request (`StdioMcp`).
    A `tools/call` still becomes `EngineEvent.ToolCall`, so approvals, the
    overlay, Stop and the trace are unchanged.
  - Claude Code keeps its own tools, settings, skills and MCP servers there:
    no `--tools`, `--setting-sources` or `--strict-mcp-config`, and Mike's
    text is appended (`--append-system-prompt-file`,
    `RemoteInstructions.forComputer(.., CLAUDE)`). The computer's access
    setting maps to `--permission-mode acceptEdits` plus
    `--permission-prompt-tool stdio` for "ask", so a `can_use_tool` request
    becomes an approval card on the phone, and to `bypassPermissions` for full
    access. A prompt nobody answered is refused when the turn ends.
  - `connect(kind, workspace)` and `account(kind, workspace)` check the
    computer's Claude for such a chat, never the phone's, which need not be
    set up. Request ids are tagged `remote-claude|<computer>|`.
- **Voice in a Claude chat.** Claude Code has no speech-to-speech mode: its
  `/voice` is dictation in the interactive terminal, needs a local microphone,
  does not work over SSH or in `-p` mode, and has no Hebrew. So voice stays
  Codex's realtime session. A chat that runs on Claude talks on its own Codex
  thread: `VoiceConversation.begin` moves it to Codex, gives the voice session
  the chat so far as context (as conversation text, not as an instruction),
  and moves it back when voice ends; Claude is told what was said on its next
  turn. This needs the ChatGPT sign-in; without it a Claude chat has no voice
  button.
- **Native computer history (2026-10-10).** `ComputerConversation` carries its
  engine as well as the native ID. The project drawer lists Codex and local
  Claude Code conversations together; following a conversation is keyed by
  computer, engine and ID. Claude imports keep the original working folder
  and UUID and resume with the computer's official CLI. An imported session
  that disappeared fails rather than silently starting without its history.
  This covers the Desktop **Code** tab, not cloud Chat or Cowork history.
  `ClaudeSessionFiles` uploads a read-only, versioned projection helper:
  PowerShell on Windows, Python 3 on Linux. It reads the computer's own
  `CLAUDE_CONFIG_DIR/projects` (default `~/.claude/projects`), never auth
  files. Only bounded metadata and user/assistant text cross SSH. It follows
  the latest main `parentUuid` chain, excludes sidechains/internal context and
  tool/image payloads, ignores an uncommitted tail, and reports malformed
  complete records or missing parents. Fork ancestors may retain another
  `sessionId`; the transcript filename remains the native resume ID. A
  compaction boundary has no `parentUuid`; the reader crosses it once through
  `logicalParentUuid` to a record in the same file, never back to a record it
  already showed, so the earlier history stays visible. The compaction summary
  (`isCompactSummary`, transcript-only) is Claude's own note and is not shown
  as a user message (revised 2026-10-14; a real 2.1.284 transcript went from 6
  shown messages, summary included, to 63). Previously saved local messages
  remain intact.
  The project is the first valid working folder in the transcript; later
  directory changes do not move the session. File/record/display limits are
  256/32/8 MiB. Empty and folderless stubs are ignored; duplicate native IDs
  are omitted with a quiet notice. Reader failures remain explicit errors.
- **Claude refresh and ownership.** Selection, app resume, manual Refresh
  history and an idle Send refresh external messages. Stable source UUIDs
  prevent duplicate imports; local messages, notes, attachments, drafts and
  queued work are retained. A persistent ID ledger distinguishes live Mike
  messages from Desktop additions and recovers IDs whose text was not saved
  before an interruption. Legacy local text is matched once, with role, text
  and a five-minute timestamp window. This migration is best effort: unmatched
  or clock-skewed records can appear again, rather than losing local history.
  Multiple live text blocks can
  match one native assistant message. Refresh never interrupts an active turn.
  Refresh reads history and ownership together, and keeps Mike's own warm
  Claude process. The versioned reader is uploaded once per app run and
  restored if it disappears. Ownership uses live process arguments and native
  PID metadata, distinguishing Mike's launcher from external clients. Both
  `.hey-mike/claude/` and retained `.hey-mike/codex-relay/` launch paths identify
  Mike's processes; similarly named sibling folders do not. A
  Windows Claude relay also has a stable client UUID in its launch path,
  derived from this phone's saved computer ID. Reader v5 receives that UUID:
  this client's relay is marked `owned`, another client's is an external
  writer. This survives an app/engine restart, when the live engine map is
  empty. Refresh only reads; a later explicit Send uses the existing verified
  owner-lock takeover to replace the previous owned relay and resume native
  history. No earlier user turn is replayed. Unmarked legacy Mike processes
  still need a live local engine or must release their old offline lease.
  Desktop handoff requires every process to release the session, even an
  owned relay. A
  detected external writer blocks writing. Missing transcripts and failed
  ownership checks block imported sessions; chats created by Mike keep their
  previous behavior, including a first turn with no transcript yet. If only
  history text is unreadable, ownership is checked separately and the UI shows
  a notice. The router repeats the ownership check, including queued runs.
  A send that the check holds back puts its text back in an empty composer.
  Text shown after Stop is recorded as Mike's too, so a refresh does not add
  it a second time.
- **One binding, two engines (2026-10-14).** A chat bound to a computer keeps
  the thread of the engine it runs on in `RemoteBinding.threadId` and the
  other engine's thread in `parked`, each with its own origin. Moving a chat
  from Codex to Claude and back resumes the same Codex thread there instead of
  starting an empty one, and only the session that was actually brought in
  from the computer fails closed; a Claude session Mike started in an
  imported Codex chat is Mike's. The drawer and import treat a native
  conversation as followed when any chat on that computer holds it, current
  or parked, including Claude chats saved before bindings named an engine.
  These are advisory writer checks, not an
  atomic lock shared by every external client; a concurrent external launch
  can still race. Reopening after idle release resumes native disk history.
- **Desktop handoff.** Open in Claude Desktop releases Mike's idle process
  and calls official `claude --desktop --resume <uuid>` from a one-off
  scheduled task in the signed-in Windows user's desktop. A short command
  starts an uploaded script, avoiding Windows' command-length limit. The
  task, scripts and result are removed when the bridge exits; an SSH failure
  before execution can leave an app-owned staged script. Windows PowerShell
  5.1 reads a script file without a byte order mark in the ANSI code page, so
  both scripts are pure ASCII: every path (CLI, working folder, result, job)
  is carried as Base64 UTF-8 and decoded in the script, and the files are
  written with a UTF-8 BOM as well. The job uses `Process.Start`, not
  `Start-Process`, so `[` in a folder is not a wildcard. Every Windows JSON
  answer Mike reads (probes, folder lists, the Desktop result) escapes
  non-ASCII as `\uXXXX`, because PowerShell prints to the SSH pipe in the OEM
  code page. Once the task has started, a missing or unreadable answer is an
  unknown outcome: the chat shows it, sending waits for a check that finds no
  other writer, and the handoff is not repeated on its own. A launch request
  is not proof of a visible Desktop session or a resumed model turn. Close
  the session there and refresh Mike before continuing here. This first
  handoff supports Windows and the default Claude store; custom stores can
  still be read/continued in Mike, but Desktop handoff is refused. Desktop
  needs its own install/sign-in; Mike's phone MCP connection is not migrated.
- **Not done.** A computer still has to be set up through Codex (and so with
  a ChatGPT sign-in) before its Claude can be used. The computer's Claude
  skills are not listed in the composer. Mac Desktop handoff and real
  phone→Desktop→phone model-turn validation remain unproven. Listing/fixture
  evidence is in `docs/testing/claude-session-sync-20261010/RESULTS.md`.

## Claude background tasks: every cycle is a run — 2026-11-08

Claude Code lets the model leave work running (`Bash` with
`run_in_background`, monitors). When such a task ends while the CLI is idle,
the CLI reports `system/task_notification` and starts a model cycle of its
own, with no frame from the app. Before this change that cycle had no owner:
its text was hidden, its phone tools were refused ("No task is running in this
chat"), and its words reached the chat later only through history sync, with
the notification itself shown as if the user had typed it.

- **The mapper makes the cycle a turn.** A `task_notification` while idle
  arms a wake; the next `system/init` starts a `wake-<uuid>` turn that owns the
  cycle and emits `TurnStarted(wake = <summary>)`. A notification during a
  running turn stays in that turn.
- **The app gives it a run.** `AgentRuns.route` hands a `TurnStarted` with a
  wake that no run owns to a free coordinator, whose `adoptTurn` reserves a run
  for the chat with that thread, posts the summary as a note and then handles
  the turn like a sent one: text, tools, approvals, Stop. A chat already
  running is left alone. A thread no chat has (deleted, or parked after an
  engine switch) is interrupted, so nothing works unseen.
- **A late steer is a cycle too.** A message steered as the turn's reply
  was ending (a child chat's update, typically) is queued by the CLI and run
  after the `result`, as its own cycle. With no new app turn waiting, it gets
  a wake turn (`ClaudeStreamMapper.LATE_MESSAGE`) and a run, like a woken
  cycle. Messages the CLI dequeues together run as one cycle, so a
  late frame claimed while that cycle is busy stays with its turn. Seen on 2026-11-08: the parent chat's tool calls were refused ("No
  task is running in this chat") and history sync later showed the raw update
  as the user's words.
- **Stop ends the background work too.** `ClaudeCodeEngine.interrupt` also
  sends `stop_task` for every task in the last `background_tasks_changed`.
- **The chat is told.** A completed turn that leaves tasks running carries them
  in `TurnFinished.backgroundTasks`, and the chat shows one system line naming
  them.
- **History sync skips the CLI's own records.** Transcript user records whose
  `origin.kind` is not `human` (task notifications) are neither the user's
  words nor a title. Reader script renamed to `session-reader-v6`.

Rejected: `CLAUDE_CODE_DISABLE_BACKGROUND_TASKS=1`. It would hide the problem
by removing a capability (waiting for CI, long builds) that the user wants.

## Engine switch: native history where the engine takes it — 2026-11-08

A chat that changed engine gave the other engine a text block before the
prompt ("[Earlier in this chat] ... another AI model ..."), so the switch did
not feel like a model switch within one engine. Now `AgentEngine.seedHistory`
first offers what the thread missed as real turns (`ChatHandoff.turns`: user
and assistant turns, alternating, user first, newest kept within the same
24,000-character budget, actions as "(I ran ...)" in Mike's turn). The text
block stays as the fallback for an engine that cannot.

- **Codex** uses `thread/inject_items` (app-server 0.163, Responses API
  `message` items). Probed on the Windows 0.163 app-server: the call answered
  `{}` and the next turn answered a question only the injected turns held.
  An older server refuses it and the chat gets the text block. Once seeded,
  the chat is marked caught up, so a turn that fails to start does not add it
  again.
- **Claude** reads its own transcript. The turns become Claude Code records
  (`ClaudeProtocol.transcriptRecords`: user string content, assistant text
  block, `parentUuid` chain) and the host appends them to
  `<CLAUDE_CONFIG_DIR>/projects/<folder>/<session>.jsonl`, continuing from the
  last main message or starting the file in the folder Claude Code names for
  the cwd; the next start uses `--resume`. An idle process is stopped first;
  a busy one is not touched. The phone host writes the file itself
  (`ClaudeTranscript`, canonical cwd); a computer runs the uploaded
  `transcript-writer-v1` script (PowerShell or Python). Probed live: the
  PowerShell writer with the engine's record shape, then `claude -p --resume`,
  answered from the written turns. The owner lifted the old rule that the app
  never touches `CLAUDE_CONFIG_DIR` for this (2026-11-08); the sign-in files
  stay untouched.


## Session notifications and chat permission level — 2026-11-11

- **Running rows.** Each running chat gets its own row, grouped under the
  foreground-service notification (the group summary). Rows exist only while
  chats run.
- **Approval.** Each active approval gets a notification with Allow and Deny,
  including when the chat is open. Concurrent requests remain separate.
- **Finished.** A finished notification is posted only for runs that ended on
  their own (status Ready or ERROR), including child and open chats. Stopped,
  interrupted and voice runs get none.
- **Full access.** Each chat has a permission level. Full access is per chat
  and inherited by delegated child chats.
  It auto-allows local approvals and engine approvals, and writes an
  `approval_auto_allowed` trace entry.
- **Storage.** The level is stored HMAC-signed with an Android Keystore key,
  to detect edits to the stored file; same-UID access to the signing key has not been security-tested.
- **Default.** The last pick is the default for the next chat the user starts.


## Jev as a tool: typed judgments and loops Mike configures — 2026-12-11

- **Why.** A model turn takes seconds. Jev (TypeSafe System One) answers a
  typed question (choice, noul, score) in a few hundred ms. A screen that
  changes faster than a turn, or a judgment that repeats many times, goes to
  Jev; Mike stays the planner.
- **One tool, two modes.** `jev(mode=ask)` is one request of up to 32
  questions inside a turn. `jev(mode=run)` runs a `JevLoop` from a spec Mike
  writes per task: `watch` (what to read), `ask` (1-8 questions; a choice with
  criteria `"candidates"` is asked over the elements on screen), `rules` (first
  match; tap_choice, tap, type, key, note, stop), `minConfidence`, `delay`
  (random min-max plus extra for low confidence, cancelled when the screen
  changes) and limits (`durationMs` up to 540 s, under Claude Code's 600 s tool
  ceiling; `maxActions`; `maxRounds`). The spec is validated whole before
  anything runs. Not `workflow_runner`: that runs fixed steps, this reacts to
  each new screen.
- **Surfaces.** `JevLoop` (core, JVM) owns timing and policy over a
  `JevSurface`. `JevScreenSurface` reads any app through `read_ui` and acts
  through `tap_node`, `set_text`, `type_text` and `key` on the per-chat
  composite, so their guards still hold (a Send tap still asks).
  `JevBrowserSurface` reads the internal browser's page with
  `quiz_pilot.js` and taps natively. `browser(operation=pilot)` is the quiz
  preset of the same loop.
- **Safety.** One approval per run, its text generated from the spec (app,
  minutes, actions, delay, that text goes to TypeSafe, a page script if any).
  Stop is checked every round and in every wait. The first action of a round
  re-checks that the screen still matches what Jev judged. Leaving the app for
  3 s or the page's host ends the loop. The key is read from `typesafe.key`
  (chat folder or app files) and never appears in arguments, results or logs.
- **Taught** in the bundled `jev` skill.
