# Hey Mike phone UI inventory, for the Mike Desktop contract and port

Source: branch `feat/mike-desktop` at `373d9676`, read only. Paths are relative to
the repository root. "VM" = `app/src/main/java/dev/androidagent/app/AgentViewModel.kt`.
"Models" = `app/.../ui/AgentUiModels.kt`. "UNSURE" marks a call I could not settle
from the code alone.

Class names used below:

- **N, node state / node intent**: true for the Mike node whoever looks, meaningful to a remote viewer.
- **P, phone platform**: exists only on an Android phone.
- **V, view state / view-only intent**: belongs to one screen.

---

## 0. Headline numbers

| Item | N | P | V | Total |
|---|---|---|---|---|
| `AgentUiState` fields | 57 | 24 | 28 (3 of them dead) | 109 |
| Public `AgentViewModel` functions | 61 | 33 | 11 | 105 |
| Calls that bypass the VM (`MainActivity` to `graph`) | 6 | 7 | 0 | 13 |
| Calls that bypass the VM (composables to `graph` via `LocalContext`) | 9 | 3+ | 0 | 12+ |

UI lines (`app/.../ui` 18,945 lines in 46 Kotlin files + 1 Java file of 13 lines; `app/.../panels` 1,756 lines):

| Port difficulty | Files | Lines |
|---|---|---|
| Direct (same code compiles in Compose Multiplatform, CMP) | 21 | 4,977 |
| Small changes | 12 | 6,438 |
| Partial rewrite | 7 | 4,994 |
| Not applicable on desktop | 6 `ui` + 6 `panels` + `CodeLanguages.java` | 2,536 + 1,756 + 13 |

Pure logic that can move to a shared JVM module unchanged (or nearly): about 1,500 lines (section 3.3).

---

## 1. State

### 1.1 How the state is built (read this first)

- `AgentUiState` is one `MutableStateFlow` in the VM (`mutable`, line 85). It is fed by ~45
  collectors in `init` (lines 104-420) over `graph.*` flows, and by direct `mutable.update`
  in almost every intent.
- It is **open-chat-centric**: `messages`, `runState`, `tokenUsage`, `usageLimits`,
  `selectedModel`, `modelCatalog`, `availableSkills`, `limits`, `attachments`, `fullAccess`,
  `activeEngine` all describe the chat whose id is in the private `current` flow. Only
  `sessions`, `runs`, `queuedTurns`, `childAgents`, `pcThreads`, `compacting`, `pcSyncing`
  etc. are multi-chat. `project()` (line 439) recomputes the per-chat projection on every change.
- State that is **not** in `AgentUiState` but changes what the UI shows (see risks, section 6):
  VM-private `current`, `nextPicks`, `pickedDuringRun`, `engines` (`EngineChoices`),
  `computerCatalogs`, `antigravityUsage*`, `usageByThread`, `awaitingApproval`;
  SharedPreferences `"ui"` (model and effort per engine, default engine, pins, onboarding,
  dismissed update, last open session).
- Three fields are never written anywhere (dead): `toolCards`, `statusCards`, `isLoadingSessions`.
- Almost no state type is `@Serializable` today (only 26 annotations in all of `:core`).

### 1.2 `AgentUiState` fields (Models lines 98-282)

Secret or sensitive marker: **S** = carries a secret or a sensitive value. Module marker:
**[remote]**, **[runtime]**, **[web]**, **[a11y]**, **[app]** = type from that module
(`:a11y`, `:web`, `:runtime` are Android library modules; `:remote` is Android today, JVM in stage 1).

| # | Field | Type | Class | Notes |
|---|---|---|---|---|
| 1 | `sessions` | `List<ChatSession>` | N | Every chat. `ChatSession` holds engine thread ids and parked threads (internal ids, not secrets). |
| 2 | `activeSessionId` | `String?` | V | The open chat. Mirrored to `graph.openChat` and prefs `"session"`. Changing it has node side effects (section 6). |
| 3 | `activeSessionTitle` | `String?` | V | Derived: `PcChats.title(session, binding, pcThreads)`. |
| 4 | `messages` | `List<ChatMessage>` | N | Open chat only. `attachmentPaths` are **local file paths** on the phone. |
| 5 | `toolCards` | `List<ToolStatusCard>` | V | **Dead**: never written. |
| 6 | `statusCards` | `List<AgentStatusCard>` | V | **Dead**: never written. |
| 7 | `attachments` | `List<PendingAttachment>` | V | Composer draft files. Already **copied into the chat folder on the node** (`copyAttachment`), `path` is a local path. Contract needs an "attach file" intent that uploads. |
| 8 | `workspaceFiles` | `List<WorkspaceFileItem>` | N | Chat folder listing, read on demand by `listFiles()`. Relative paths. |
| 9 | `discoveredEndpoints` | `List<AdbEndpoint>` | P | ADB mDNS discovery. |
| 10 | `runState` | `RunState` | N | Open chat's run; falls back to `computerTasks.sourceState`. Holds `pendingApproval` (`EngineEvent.Approval` with a `JsonObject`), `pendingQuestion`, `pendingPanel`, `panelActions`, `stopConfirmed`, `outcomeUnknown`, `limit`. |
| 11 | `runs` | `Map<String, RunState>` | N | Every active run by chat. |
| 12 | `childAgents` | `List<ChildAgentItem>` | N | Built in `:app` from `SessionAgentTask` and **[remote]** `ComputerTask` (`ChildAgents.kt`). |
| 13 | `queuedTurns` | `List<QueuedTurn>` | N | All chats. `imagePaths` are local paths. |
| 14 | `queuePaused` | `Boolean` | N | **Global**, not per chat. Set by Stop. |
| 15 | `tokenUsage` | `TokenUsage?` | N | Open chat's thread (from VM-private `usageByThread`). |
| 16 | `usageLimits` | `List<UsageLimit>` | N | Quota of the open chat's engine (Codex live, Claude/Antigravity possibly a saved reading). |
| 17 | `usageReadAtMillis` | `Long?` | N | Age of a saved quota reading. |
| 18 | `adbStatus` | `AdbStatus` | P | Wireless ADB. |
| 19 | `a11yStatus` | `A11yStatus` **[a11y]** | P | Accessibility service. |
| 20 | `permissions` | `DevicePermissions` | P | Overlay, notifications, install unknown apps, microphone. |
| 21 | `isDefaultAssistant` | `Boolean` | P | Power-button assistant role. |
| 22 | `automations` | `AutomationsStatus` | P | Standing rules overview + notification access + exact alarms. Spec keeps rules on the phone. |
| 23 | `runtimeStatus` | `RuntimeStatus` | N | Codex runtime phase/version. Values are platform-specific (staging on phone). |
| 24 | `codexUpdate` | `CodexUpdateInfo` **[runtime]** | N | Codex binary update info. Platform-specific source. |
| 25 | `networkDiagnostic` | `String?` | P | Explains failures of the phone's CONNECT proxy (`:runtime`). UNSURE whether the desktop has an equivalent. |
| 26 | `accountStatus` | `AccountStatus?` | N, **S** | Codex sign-in. `loginUrl` and `userCode` (device-code sign-in) are short-lived sign-in material: show only on the node that signs in. |
| 27 | `savedAccounts` | `AccountVaultState` | N | Saved Codex accounts: id, label (email), addedAt. No tokens. Email is personal data. |
| 28 | `resetCredits` | `Map<String, ResetCredits>` | N | Banked resets per saved account. |
| 29 | `antigravityResetCredits` | `ResetCredits?` | N | Antigravity (SSH-only engine, desktop non-goal). |
| 30 | `isSwitchingAccount` | `Boolean` | N | A switch is stopping and restarting Codex (node-wide). |
| 31 | `usageWindows` | `UsageWindowsUi` | N | Auto-start of 5-hour windows. `exactAlarms` sub-field is Android. |
| 32 | `availableModels` | `List<String>` | N | Ids of `modelCatalog` (redundant). |
| 33 | `modelCatalog` | `List<AgentModel>` | N | Every engine's models the open chat can pick; depends on where the chat runs. |
| 34 | `antigravityCatalogStatus` | `String?` | N | Status line while listing a computer's Antigravity models. |
| 35 | `availableSkills` | `List<AgentSkill>` | N | Open chat's engine skills. |
| 36 | `availableCommands` | `List<AgentCommand>` | N | Open chat's engine `/` commands (empty for Codex). |
| 37 | `selectedModel` | `String?` | N | Per chat (session.model) else per-engine default from prefs; or a pending next pick. |
| 38 | `selectedReasoningEffort` | `String?` | N | Same as above. |
| 39 | `longContext` | `Boolean` | N | **Global** setting (`graph.longContext`). |
| 40 | `planMode` | `Boolean` | V | **Global composer flag**, not persisted, not per chat. Read at send time into the turn. Contract: a parameter of send/queue. |
| 41 | `fullAccess` | `Boolean` | N | Per chat (`graph.permissions`, Keystore-signed). Spec: changed only on the chat's home node. |
| 42 | `voiceState` | `VoiceState` | P | Realtime voice (desktop non-goal). |
| 43 | `voiceSessionId` | `String?` | P | Chat the voice call records into. |
| 44 | `voiceBrowsing` | `Boolean` | V | Browsing other chats while voice talks. |
| 45 | `voiceTranscript` | `String` | P | Live caption. |
| 46 | `voiceTranscriptRole` | `String?` | P | |
| 47 | `voiceMuted` | `Boolean` | P | |
| 48 | `voiceChildUpdates` | `VoiceChildUpdateState` | P | |
| 49 | `voiceSummon` | `String?` | P | Power-button "Waking Mike" line. |
| 50 | `sendGrants` | `List<SendGrant>` | P | "Always allow" for phone sends (SMS/messaging), Keystore-signed. |
| 51 | `isDrawerOpen` | `Boolean` | V | Opening it triggers `refreshPcThreads` (side effect in a composable). |
| 52 | `isSettingsOpen` | `Boolean` | V | |
| 53 | `isAutomationsOpen` | `Boolean` | V | |
| 54 | `isWorkspaceOpen` | `Boolean` | V | |
| 55 | `browserPage` | `BrowserPageState?` **[web]** | P | Internal WebView page (desktop non-goal). |
| 56 | `browserPageChat` | `String?` | P | |
| 57 | `browserOpenFor` | `String?` | V | Which chat's page fills the screen. |
| 58 | `isLoadingSessions` | `Boolean` | V | **Dead**: never written (read in the drawer). |
| 59 | `isLoadingMessages` | `Boolean` | V | |
| 60 | `isPreparingRuntime` | `Boolean` | V | Loading flag of `prepare()`. |
| 61 | `isDiscoveringAdb` | `Boolean` | P | |
| 62 | `isPairing` | `Boolean` | P | |
| 63 | `pairingError` | `String?` | P | |
| 64 | `isConnecting` | `Boolean` | P | |
| 65 | `isRefreshingAccount` | `Boolean` | V | |
| 66 | `isLoadingModels` | `Boolean` | V | |
| 67 | `isLoadingSkills` | `Boolean` | V | |
| 68 | `isLoadingWorkspace` | `Boolean` | V | |
| 69 | `workspaceError` | `String?` | V | |
| 70 | `errorMessage` | `String?` | V | One global error string. Every refused intent lands here (17 writers). Contract: replace with per-intent "refused + reason". |
| 71 | `infoMessage` | `String?` | V | Snackbar text (24 writers). |
| 72 | `updateStatus` | `UpdateStatus` **[app]** | P | APK self-update; `ReadyToInstall` holds a `File`. |
| 73 | `updateInfo` | `AppUpdateInfo?` **[app]** | P | |
| 74 | `isUpdateBannerVisible` | `Boolean` | P | Dismissal saved in prefs. |
| 75 | `onboarding` | `OnboardingProgress` | P | First launch + consent, stored per device in prefs. The desktop needs its own (per node, never synced). |
| 76 | `computers` | `List<RemoteComputer>` **[remote]** | N, **S** | SSH computers. Holds host, VPN host, port, user name, pinned host key, fingerprint, last folder. No password. Contract should expose label + status only. |
| 77 | `computersUnreadable` | `Boolean` | N | Saved computers failed integrity check. |
| 78 | `defaultComputerId` | `String?` | N | |
| 79 | `computerSetup` | `Map<String, RemoteSetup>` **[remote]** | N | Connect steps per computer (may hold a Tailscale approval URL). |
| 80 | `computerCodexVersions` | `Map<String, CodexComputerVersion>` **[remote]** | N | |
| 81 | `isComputersOpen` | `Boolean` | V | Also set by agent requests and `newProject`. |
| 82 | `folderBrowser` | `FolderBrowserState?` (holds **[remote]** `FolderListing`) | V | Result of a node query held as view state. |
| 83 | `remoteBindings` | `Map<String, RemoteBinding>` **[remote]** | N | Chat to computer + folder (`cwd`) + engine threads. Becomes "home" data in the spec. |
| 84 | `computerClaude` | `Map<String, ComputerClaude>` **[remote]** | N | |
| 85 | `computerClaudeSignIn` | `Map<String, ComputerClaudeSignInState>` **[remote]** | N, **S** | Holds a transient `loginUrl`; no codes. |
| 86 | `computerProjects` | `List<RemoteProject>` **[remote]** | N | |
| 87 | `pcThreads` | `Map<String, List<ComputerConversation>>` **[remote]** | N | Native Codex/Claude conversations on each computer. |
| 88 | `pcThreadErrors` | `Map<String, String>` | N | |
| 89 | `pcThreadNotices` | `Map<String, String>` | N | |
| 90 | `pcSyncing` | `Set<String>` | N | Chat ids whose computer history is being read. |
| 91 | `pcSyncProblems` | `Map<String, String>` | N | |
| 92 | `pcDesktopOpening` | `Set<String>` | N | |
| 93 | `pcBusyChats` | `Set<String>` | N | Conversation held by another client on the computer. |
| 94 | `pcForking` | `Set<String>` | N | |
| 95 | `fileTransfer` | `FileTransfer?` | N | One transfer between computer and phone. |
| 96 | `pcRefreshing` | `Set<String>` | N | |
| 97 | `pins` | `Set<String>` | N | **Stored today as a UI preference on the phone** (prefs `"pins"`). Spec lists "pin" as an intent, so it must become chat metadata. Keys are drawer keys (`"<place>:chat-<id>"`, `"project-..."`), not chat ids. |
| 98 | `pcChatLoading` | `Map<String, String>` | N | Import of a computer conversation in progress. |
| 99 | `compacting` | `Map<String, Long>` | N | Per chat. |
| 100 | `computerProposal` | `ComputerDraft?` | N | An agent request ("add this computer") that opens the sheet. Event-like. `ComputerDraft.password` exists (empty here). |
| 101 | `composerSeeds` | `Map<String, String>` | V | Draft text per chat. **Persisted on the node** (`sessions.saveComposerDraft`) and can be **seeded by the agent** (`ComputerUiRequest.OpenChat`) or by a share. |
| 102 | `composerDraftVersions` | `Map<String, Long>` | V | Advances only on an explicit incoming draft; guards against echo. |
| 103 | `activeEngine` | `EngineKind` | N | Open chat's engine. |
| 104 | `nextEngine` | `EngineKind?` | N | **Lives only in VM memory** (`nextPicks`), lost on process death. |
| 105 | `nextModelPicked` | `Boolean` | N | VM memory (`pickedDuringRun`, `nextPicks`). |
| 106 | `defaultEngine` | `EngineKind` | N | Prefs. |
| 107 | `claude` | `ClaudeUiState` | N (mixed) | `install` is **[runtime]** `ClaudeInstallState` (phone download of the binary: P on desktop); `account` (N, `loginUrl` transient **S**); `busy`; `usageReadAtMillis`; `version`. |
| 108 | `limits` | `ChatLimits` | N | Open chat's limit plan, stop, options (account emails). |
| 109 | `isLimitPlanOpen` | `Boolean` | V | |
| - | `selectedEngine` (getter) | `EngineKind` | N | `nextEngine ?: activeEngine`. |

### 1.3 Nested UI models (Models file and `ChildAgents.kt`, `PcChats.kt`, `ChatLibrary.kt`)

| Model | Fields | Class | Notes |
|---|---|---|---|
| `PendingAttachment` | id, name, path, mimeType, sizeBytes | V | `path` local. |
| `WorkspaceFileItem` | path, sizeBytes, modifiedAt, isDirectory | N | |
| `ToolStatusCard`, `AgentStatusCard`, `AgentCardState` | id, title, detail, state | V | Dead with their fields. |
| `DevicePermissions` | overlay, notifications, installUnknownApps, microphone | P | |
| `LimitOption` | target, provider, account (email), freeAt, current | N | |
| `ChatLimits` | plan, stop, options | N | |
| `ClaudeUiState` | install [runtime], account, busy, usageReadAtMillis, version; `ready` | N/P | See row 107. |
| `ComputerDraft` | id, label, host, vpnHost, port, user, **password**, access [remote], isDefault, proposedByMike | V, **S** | Form state. The password must never enter a shared contract except as a node-local intent payload. |
| `FolderBrowserState` | computerId, listing [remote], loading, error | V | |
| `UsageWindowsUi` / `UsageWindowRow` | enabled, busy, exactAlarms (P), rows(name, engine, line, failing) | N | Rows carry pre-formatted English text built in the VM. |
| `AutomationsStatus` | overview (core), notificationAccess (P), exactAlarms (P); `summary` text | P | |
| `ChildAgentItem` | id, parentSessionId, sessionId, title, task, status, progress, place, result, model, reasoningEffort | N | `place` is formatted text. `from()` reads [remote] `RemoteState`, `ComputerTask`. |
| `PcChatEntry`, `PcProject`, `PcSection`, `LibraryChat` | drawer tree | V (derived from N) | Pure functions of N state. |
| `AgentUiActions` | 120 callbacks | - | See section 2. Two callbacks return values: `ruleEditFields` (list), `onSaveRule` (String?), `onAttachBrowser` (Boolean). |

---

## 2. Intents

### 2.1 How the UI reaches the node today

- `MainActivity.actions()` (lines 268-460) builds `AgentUiActions` from VM functions **and** direct
  `graph` calls. Many callbacks also call `ensureService()` (starts the Android foreground service).
- View flags are flipped with `model.editUi { it.copy(...) }` (public escape hatch on the VM).
- Every node intent acts on the **open chat** (`current.value`) unless it takes an id. There is no
  request id, no accepted/refused reply: failures become `errorMessage` via `task {}` (VM line 2392).
- Several composables reach `AgentApplication.graph` through `LocalContext` (section 2.13).

Count: 105 public VM functions = 61 N + 33 P + 11 V. Public vals `graph`, `updateManager`, `ui` are also exposed and used.

### 2.2 Chats

| Function | Args | What it does | Class |
|---|---|---|---|
| `newChat` | - | Creates a chat on `defaultEngine` and opens it, unless the open chat is still blank (reused). Applies the default permission level (`permissions.startChat`). | N |
| `select` | id | Opens a chat; sets `voiceBrowsing` if voice is on. **Side effects**: the previous chat is deleted if blank (`discardIfUnstarted`), busy check, model refresh, slash catalog load. | V (with N side effects) |
| `rename` | id, title | `chatTitles.rename`. | N |
| `delete` | id | Refused while the chat, its family, its subagents, its computer tasks or its voice call are active; then cancels its queue, forgets its limit plan, deletes. | N |
| `togglePin` | key | Adds/removes a drawer key in prefs. | N (stored as V today) |
| `moveNewChat` | computerId?, path? | Before the first message only: run the open chat on the phone (null) or in a computer folder; resets engine if it cannot run there. | N |
| `openFolderChat` | computerId, path | New chat bound to a computer folder; title = folder; adds a note. Closes sheets. | N |
| `stopSession` | id | `coordinator.stop(id)`; ends voice if that chat is the voice source. Does **not** pause the queue. | N |
| `receiveShare` | text?, uris: `List<Uri>` | New (or blank) chat with the text as draft and up to 10 files attached. Nothing is sent. | P (Android `Uri`) |
| `composerDraftChanged` | id, text | Updates `composerSeeds`; writes the draft to the session store, debounced 150 ms. | V (persisted on N) |

### 2.3 Composer and sending

| Function | Args | What it does | Class |
|---|---|---|---|
| `send` | text, attachments | See rules 2.12 (A). Builds a `QueuedTurn` and `queue.submit`. | N |
| `enqueue` | text, attachments | Queue as a turn of its own after the running one (rules 2.12 B). | N |
| `steer` | text | Into the running turn (rules 2.12 C). | N |
| `addAttachment` | uri: `Uri`, deleteAfter: File?, name? | Copies a content URI into the chat folder (`attachments/<uuid>-name`, 50 MB cap) and adds a `PendingAttachment`. | N (Android signature) |
| `removeAttachment` | id | Drops a pending attachment (file stays on disk). | V |
| `togglePlanMode` | - | Flips the global `planMode`; refused if the selected engine lacks plan mode. | V |
| `compact` | - | Refused while running, in voice, or if unsupported; reopens the saved thread, compacts, writes a note. | N |
| `showStatus` | - | Appends a "note" message with `statusSummary(uiState)` (text built from UI state). | N |

### 2.4 Run control

| Function | Args | What it does | Class |
|---|---|---|---|
| `stop` | - | **Pauses the whole queue first** (`queue.pause()`), cancels a pending assistant-voice start, then stops the voice source (with children) or the open chat (`coordinator.stop`). | N |
| `cancelQueued` | turnId | `queue.cancel`. | N |
| `resumeQueue` | - | `queue.resume` (global). | N |

### 2.5 Approvals, questions and panels (all bypass the VM, `MainActivity` 413-425)

| Callback | Target | What it does | Class |
|---|---|---|---|
| `onApproval(requestId, allow)` | `coordinator.approve` | Allow or deny once. | N |
| `onApproveAlways(requestId, scope)` | `coordinator.approve(id, true, scope)` + `editUi(infoMessage)` | Allow and save a send grant for a contact or app; compares grant count before/after to tell the user. | N (grant is P) |
| `onAnswerQuestion(questionId, answer?)` | `coordinator.answerQuestion` | Option, or null to skip. | N |
| `onAnswerPanel(panelId, button?, values)` | `coordinator.answerPanel` | `show_ui` answer; null button = closed. | N |
| `onPanelAction(panelId, actionId, turnOn)` | `coordinator.runPanelAction` | Runs a tile's tool call at once. | N |
| `onPanelSlider(panelId, sliderId, value)` | `coordinator.runPanelSlider` | Runs a slider's tool call. | N |
| `onRemoveSendGrant(grant)` | `sendGrants.remove` | Settings. | P |
| (typed reply) | `send`/`steer` call `answerRunGate` | A typed message can answer a pending approval or question "by reply" (`coordinator.answerApprovalByReply` / `answerQuestionByReply`). | N |

### 2.6 Models and engines

| Function | Args | What it does | Class |
|---|---|---|---|
| `model` | modelId | Pick a model for the open chat's next message; may move the chat to another engine (rules 2.12 D). | N |
| `reasoningEffort` | value? | Same, for effort; updates a pending next pick if one exists. | N |
| `longContext` | Boolean | Global long-context switch. | N |
| `fullAccess` | Boolean | Open chat's permission level (ASK/FULL); also the level the next new chat starts with. | N |
| `setDefaultEngine` | EngineKind | Default for new chats; the blank open chat follows if not on a computer. | N |
| `useEngine` | EngineKind | Run the open chat on that engine from its next message. **Public but not called by the UI** (only via `setDefaultEngine`). | N |
| `refreshModels` | - | Refreshes catalogs (computer Claude, Antigravity); throttled 30 s; also runs every 60 s while the app is in front. | N |

### 2.7 Usage limits (all act on the open chat, run in `graph.scope`, outlive the screen)

`saveLimitPlan(plan)`, `continueAtReset()`, `cancelLimitWait()`, `continueAfterLimit()`,
`switchAfterLimit(target)`, `dismissLimit()`: all N, all delegate to `graph.limitRecovery`.

### 2.8 Accounts and engine sign-in

| Function | Args | What it does | Class |
|---|---|---|---|
| `prepare` | - | Prepares the Codex runtime, connects, reads account, models, skills, usage. Also "Retry". | N (impl platform-specific) |
| `login` | - | Codex device-code login; opens Settings. | N |
| `logout` | - | Refused during any run or voice; logs out and removes the account from the vault. | N |
| `addAccount` | - | Detaches the live account, new login (rules 2.12 F). | N |
| `switchAccount` | accountId | Activates a saved account (rules 2.12 F). | N |
| `removeAccount` | accountId | Refused for the live one. | N |
| `refreshAccount` | - | Re-reads Codex account + usage; skipped during a switch. Called on every resume. | N |
| `refreshUsage` | - | Re-reads quota of the open chat's engine. | N |
| `setUsageWindows` | Boolean | Auto-start 5-hour windows on/off. | N (Android alarms underneath) |
| `startUsageWindows` | - | Starts `UsageWindowService` (Android foreground service). | N (P implementation) |
| `claudeLogin` | - | `claude auth login`, opens the page in a browser (Android `Intent`). | N |
| `claudeCompleteLogin` | code | Passes the pasted code to the waiting login; never stored. | N, **S** payload |
| `claudeLogout` | - | Refused while a Claude chat runs. | N |
| `downloadClaude` | - | Downloads the pinned Claude Code binary to the phone. | P |
| `cancelClaudeDownload` | - | | P |

### 2.9 Computers (SSH)

| Function | Args | What it does | Class |
|---|---|---|---|
| `openComputers` | - | Opens the sheet. | V |
| `saveComputer` | `ComputerDraft` | Validates, saves (password to Keystore), reconnects. | N, **S** payload (password) |
| `connectComputer` | id | Connect + install Codex if needed; then opens folder browser if the sheet is open. | N |
| `newProject` | id | Opens sheet, connects, then folder pick. | N (+V) |
| `removeComputer` | id | Refused while a chat there runs; **deletes its chats**. | N |
| `setDefaultComputer` | id | | N |
| `reconnectComputer` | id | | N |
| `refreshPcThreads` | - | Lists every computer's conversations (quiet). Triggered by opening the drawer. | N |
| `browseFolder` | id, path | Lists folders into `folderBrowser`. | N (query) |
| `openPcThread` | id, threadId, engine | Imports a native computer conversation as a chat (or opens the chat that follows it). | N |
| `checkPcChatBusy` | chatId | Is the conversation held by another client? | N |
| `forkPcChat` | chatId | Continue in a copy of a Codex conversation. | N |
| `syncPcChat` | chatId | Re-reads a computer Claude session's history. | N |
| `openClaudeDesktop` | chatId | Hands the Claude session to Claude Desktop on the computer. | N |
| `computerClaudeLogin` / `computerClaudeCode(id, code)` / `cancelComputerClaudeLogin` / `checkComputerClaude` | id (+code) | Per-computer Claude sign-in relayed through the phone. | N (code **S**) |
| `openedTailscaleApproval` | id | Remembers that the user opened the approval URL, so `appResumed` reconnects. | V |
| `appResumed` | - | Android resume hook: refresh models, reconnect awaited computers, sync open computer-Claude chat. | P |

### 2.10 Files

| Function | Args | What it does | Class |
|---|---|---|---|
| `listFiles` | - | Walks the open chat's folder (500 files, no hidden folders). | N |
| `resolveWorkspaceFile` | item | Returns a canonical `java.io.File` inside the chat folder (path traversal check). Used to open/share. | N (local only) |
| `onOpenWorkspaceFile` / `onShareWorkspaceFile` | item | `MainActivity`: FileProvider + chooser intent. | P |

### 2.11 Voice, phone setup, automations, onboarding, updates, browser, misc

| Area | Functions | Class |
|---|---|---|
| Voice | `toggleVoice`, `toggleVoiceMute`, `startAssistantVoice(automation?)`, `toggleVoiceChildUpdates`, `refreshAssistantRole` | P (5) |
| Voice view | `browseVoiceChats`, `returnToVoice` | V (2) |
| ADB / permissions | `refreshPermissions`, `discover`, `pair(code, port)`, `capturePairing`, `turnOnWireless(): Boolean`, `connect(port)`, `disconnect`, `forgetPairing`, `letMikeSetUpWireless` (creates a chat and sends a fixed prompt) | P (9) |
| Automations | `refreshAutomations`, `setRuleEnabled(id, on)`, `deleteRule(id)`, `ruleEditFields(id): List`, `saveRuleEdits(id, values): String?`, `runRule(id)` | P (6) |
| Onboarding | `markWelcomed`, `acceptConsent`, `finishOnboarding`, `withdrawConsent` (stops runs and voice, signs out of both engines) | P (4) (desktop needs its own per-node copy) |
| App updates | `checkForUpdates(manual)`, `downloadUpdate`, `installUpdate`, `openInstallPermission`, `dismissUpdateBanner` | P (5) |
| Browser | `openBrowser` (V); `browserHost.takeControl/giveBack/closeByUser/toggleLayout/attach/detach` called directly from `MainActivity` | V (1) + P (6 bypass) |
| Misc | `editUi(change)`, `error(message)` | V (2) |
| Settings intents (Android screens) | `onOpenWirelessSettings`, `onOpenAccessibilitySettings`, `onOpenAssistantSettings`, `onOpenNotificationAccess`, `onOpenExactAlarmSettings`, `onOpenAppInfo`, `onOpenOverlayPermission`, `onOpenNotificationSettings`, `onShareText`, `onOpenUrl`, `onAttach`, `onAttachPhoto`, `onTakePhoto` | P (MainActivity only) |

### 2.12 Rules a contract must keep

**A. `send` (VM 1178-1204)**
1. Refused while the chat is compacting.
2. Without attachments, the text is first offered to a pending approval or question as a typed reply (`answerRunGate`). If that answers a *delegated* gate, the text is also appended as a user message.
3. Refused while computer history sync or a Claude Desktop handoff runs for that chat.
4. In the chat that holds a live voice call, text is typed into the call; attachments are refused.
5. The turn is captured **at the tap**: engine (`nextPicks` or the chat's), model, effort, `planMode`, a `$skill` prefix. Plan mode with no model is refused.
6. For a computer chat on Claude, the session is re-read; if another writer holds it the draft is restored and the send is refused.
7. A pending other-engine pick is applied (chat moves engine) before the turn.
8. Non-image files of a computer chat are uploaded to the computer first; a failure keeps the attachments and refuses. Images ride as `imagePaths`.
9. On any refusal the text goes back into the composer **only if the user has not typed something new** (`restoreDraft`).

**B. `enqueue` (VM 1212-1237)**: never joins the running turn; keeps the model, effort, engine and attachments picked now; it reads `queue.pauses` at the tap, so a Stop pressed while the turn is being prepared holds it too. Same refusals as send (compacting, sync, voice).

**C. Steer vs queue (composer `ChatComposer.kt` 165-319, VM `steer` 1457)**
- The composer offers Steer by default while this chat's own run is shown; it forces Queue when there are attachments, when the run is still `STARTING`, or when the engine has no steer (`deliveryOf`). The choice resets to Steer when the run ends. **This decision lives in the composable.**
- `steer` first tries the typed-reply gate; if the chat has no own run (for example it is idle while a subagent works) it becomes a `send`.
- "Active" for the composer is `chatRunView(state).statusLine` = the open chat's own, non-delegated run, and not a voice chat. A run of another chat shows a status row with its own Stop instead.
- Send is disabled while loading, stopping, voice stopping, compacting; Queue stays enabled while the run stops.
- Built-in slash commands (`/new /compact /plan /model /rename /status /limits`) are run by the composer, not sent; engine commands without arguments are sent at once as `/<name>`; engine commands are allowed only between turns.

**D. Model / engine change during a run (VM 2104-2127, 572-662)**
- Same-engine pick during a run: saved for the next message at once; the running turn keeps its model (`pickedDuringRun` shows "next message").
- Other-engine pick: stored as a `NextPick` **in VM memory**; the chat moves when it is free **and** has nothing queued (`queue.ifIdle`); queued turns keep the engine they were queued with. Picking back the chat's own engine while a move is pending also waits.
- `changeEngine` is refused while the chat runs and during its voice call; checks the engine can run there (computer-only Antigravity, Claude set up on that phone or computer); turns plan mode off if unsupported; writes a "Switched to ..." note; also sets the default engine for new chats.
- Refused while compacting.

**E. Stop**: `stop()` pauses the **global** queue before stopping; the user must `resumeQueue`. `stopSession(id)` does not pause. Coordinator Stop revokes new tool calls first, then interrupts; `RunState.stopConfirmed=false` / `outcomeUnknown` report what could not be confirmed. Stop from a voice chat stops the voice source and its children.

**F. Account changes**: refused during any run or voice; take a lock (`accountChange`), pause the queue, stop the Codex app-server, swap, resume the queue only if it was not paused before. Chats are untouched; only quota changes.

**G. Destructive or gated**: `delete` (runs, children, computer tasks, voice), `removeComputer` (running chat; deletes its chats), `claudeLogout` (running Claude chat), `logout` (any run), ADB pair/connect/disconnect/forget (any run), `letMikeSetUpWireless` (any run).

**H. Blank chats**: a chat with no messages, no thread, no parent, no draft is deleted when the user leaves it or at app start (`discardIfUnstarted`). `newChat` and `receiveShare` reuse it.

**I. Agent-driven UI**: `graph.computerRequests` (add a computer, open a chat with a draft) and `graph.agentOpenRequests` (open a chat) change view state from the node. A contract needs a "node asks the UI" channel.

### 2.13 Composables that call the node directly

| File | Calls | Class |
|---|---|---|
| `MemorySettings.kt` 72-145 | `graph.userMemory.state/setEnabled/write/clear/setAutoLearn/setNightlyHour/restoreBackup`, `graph.memoryConsolidation.busy/nextRunAtMillis/rearm/startNow` | N (scheduling P) |
| `AccountConnectionsSettings.kt` 38-57 | `graph.accountConnections.state/refresh/setEnabled` | N |
| `ConnectedAppsSettings.kt` 49-250 | `graph.connectedApps.view/store.grants/history/refresh/...`, `packageManager.getApplicationIcon` | P |
| `AgentSettings.kt` 362-367 | `context.startActivity(SavedPanelsActivity.intent(...))` | P |
| `MainActivity` | `graph.voice.level` (sphere), `LocalRemoteMedia provides graph.remoteMedia` (computer media loader) | P / N |

---

## 3. UI files

### 3.1 `app/src/main/java/dev/androidagent/app/ui/` (46 Kotlin files, 18,945 lines, + `CodeLanguages.java` 13)

Difficulty: **D** direct, **S** small changes, **R** partial rewrite, **NA** not applicable on desktop.
Android dependencies listed are those that do not exist in CMP desktop or behave differently.

| File | Lines | What it draws | Android-specific dependencies | Port |
|---|---|---|---|---|
| AccountConnectionsSettings.kt | 119 | Settings page: Gmail and other connectors of the AI accounts, read only, per provider toggles | `LocalContext` -> `AgentApplication.graph` | S (data-only `AccountConnectionsPage` exists) |
| AccountSwitcher.kt | 124 | Saved Codex accounts list, tap to make live | none | D |
| AgentControls.kt | 200 | `StatusDot`, readiness colour/word, `LoadingButtonContent`, `SettingsHubRow` | none | D |
| AgentOrb.kt | 202 | Canvas orb that breathes by run phase | none | D |
| AgentPanelCard.kt | 805 | `show_ui` panel above composer: text, status rows, fields, toggles, choices, sliders, action tiles, embedded settings controls, add-computer form | `KeyboardType`, `animationsEnabled()` (Android setting), embeds phone settings controls | S |
| AgentPulse.kt | 616 | Pulse/gear/tool-motion animation (`AgentPulse` has **no caller**) + `animationsEnabled()` used app-wide | `android.provider.Settings.Global.ANIMATOR_DURATION_SCALE`, `LocalContext` | S (expect/actual for `animationsEnabled`) |
| AgentSettings.kt | 1474 | Settings sheet: hub + 19 detail pages (runtime, accounts, Claude, usage windows, screen control, floating stop, wireless ADB, notifications, install updates, microphone, model, workspace, usage, updates, send approvals, assistant, standing rules, memory, privacy, connected apps, account connections) | `androidx.activity.compose.BackHandler`, `ModalBottomSheet`, `LocalUriHandler`, `startActivity`, `BuildConfig` | R (most pages are phone-only; desktop needs a different subset) |
| AgentUiModels.kt | 610 | State, actions, setup-signal helpers | types from `:runtime`, `:a11y`, `:remote`, `:web`, `app.update` | R (replaced by contract) |
| AndroidAgentScreen.kt | 1486 | Theme, root screen (drawer, scaffold, top/bottom bars, sheets, onboarding), chat list (scroll follow, jump button), banners (error, setup, update, PC busy, Claude strip, loading), `SessionRow` (pin/rename/copy id/delete), `MessageBubble`, `ApprovalCard`, `ExpiredPanelReceipt` | `imePadding`, `WindowInsets.safeDrawing/statusBars`, `ModalNavigationDrawer`, `LocalClipboardManager`, long-press menus | R (root layout differs; bubbles/cards/banners port with small changes) |
| ApprovalSummary.kt | 215 | Pure: approval event to title/summary/command text | none | D (shared logic) |
| AutomationStrip.kt | 238 | Rules strip with chips (**no caller found**) | none | NA (phone feature) |
| AutomationsSheet.kt | 775 | Standing rules list, rule detail, editor (time, days, fields) | `BackHandler`, `ModalBottomSheet` | NA (rules stay on phone; small changes if ever needed) |
| BrowserPanel.kt | 287 | Internal browser page card and full-screen page; take/give control | `AndroidView` + `:web` `BrowserFrame` (WebView), `BackHandler`, lifecycle observer | NA |
| ChatComposer.kt | 1397 | Composer: field with RTL marks, attach menu (file/photo/camera), steer/queue choice, Stop/Send/Steer/Queue/Voice button, queued turns, slash menu, skills sheet, model/permission/plan/limit/context chips, command notes | `navigationBarsPadding`, photo/camera actions, imports `app.ChatEngines` | S (attach via file dialog/drag-drop, no voice; logic should move out) |
| ChatLibrary.kt | 49 | Pure: flat chat list filters (place, project, search, pins) | none | D (shared logic) |
| ChatLibraryDrawer.kt | 827 | Chat library: device rail (everything/phone/pinned/computers), search, day groups, projects tree, new chat, footer links | `imePadding`, [remote] types | S (becomes the desktop side pane) |
| ChatRows.kt | 367 | Pure: message folding into rows, copy texts, workflow suggestion, tool labels, RTL helpers, `chatRunView`, expired panel note | none | D (shared logic) |
| ChatTopBar.kt | 478 | Top bar (title, place line, subagents, status orb with quota ring, new chat) and status sheet (phone control backends, usage, reset credits, account switcher) | `ModalBottomSheet`, `navigationBarsPadding`; content is phone-control heavy | S |
| ChildAgents.kt | 187 | `ChildAgentItem` model + subagent card, parent banner, voice banner, subagents sheet | [remote] `ComputerTask`, `RemoteState` | S (`from()` moves to node) |
| ClaudeSetup.kt | 259 | Provider choice, Claude download + sign-in card, stage logic | [runtime] `ClaudeInstallState`, `LocalUriHandler` | R (desktop uses the official `claude`, no download) |
| CodeLanguages.java | 13 | Prism4j bundle for Markwon syntax highlight | Prism4j annotation processing | NA |
| CompactAndContext.kt | 365 | Compacting card, context chip and menu, `/context` gauge card; pure `compactedNote`, `parseContextUsage`, `formatTokens` (VM uses `compactedNote`) | none | D |
| ComposerCommands.kt | 156 | Pure: slash command model, matching, model labels, `statusSummary` (VM uses it) | none | D (shared logic) |
| ComputerClaudeSetup.kt | 111 | Per-computer Claude sign-in block | [remote] types | D (once `:remote` is JVM) |
| ComputersSheet.kt | 780 | SSH computers: list, add/edit form (password, access), setup steps Windows/Ubuntu, setup progress, folder picker | `BackHandler`, `LocalClipboardManager`, `ModalBottomSheet`, [remote] | S (feature is later for desktop) |
| ConnectedAppsSettings.kt | 380 | Android apps connected to Mike (connect-host) | `packageManager` icons, lifecycle observer, `graph` | NA |
| DeviceActions.kt | 161 | Folded "N actions on your phone" row with steps | none | D |
| DrawerMotion.kt | 94 | Pushes the chat aside as the drawer opens | `DrawerState` | D (likely unused on desktop) |
| InlineMedia.kt | 423 | Images (single, grid, zoom), videos (thumbnail, player), media still on a computer (load, save) | Coil 2 `SubcomposeAsyncImage`, `VideoView` via `AndroidView`, `MediaMetadataRetriever`, `Toast`, `Uri` | R |
| LimitRecoveryUi.kt | 513 | Limit card (continue at reset/now, switch target), limit chip, limit plan sheet | `ModalBottomSheet` | D |
| LiveCardView.kt | 581 | Live cards in replies: values, inputs (slider, stepper, number, choice), bars, charts, per-card RTL | `LocalClipboardManager` | D |
| MemorySettings.kt | 421 | Memory page: on/off, edit profile, clear, auto-learn, nightly hour, run now, backups | `graph` via `LocalContext`, `MemoryConsolidationAlarm` | S (`MemorySettingsPage` takes params) |
| MessageActions.kt | 125 | Long-press menu: copy, select text, copy whole reply | `LocalClipboardManager` | D (desktop: add right-click) |
| ModelMenu.kt | 292 | Model menu (both engines, effort, long context, Claude setup link), permission menu | [runtime] `ClaudeInstallPhase` import | S |
| NewChatPlace.kt | 242 | "Where Mike works" picker for a blank chat: phone, recent projects, choose folder | [remote] `RemoteBinding` | S |
| OnboardingFlow.kt | 593 | Welcome, consent, sign-in, screen access, handover; wireless setup dialog; shared buttons and `ConsentStatements` | `BackHandler`, `LocalUriHandler` | R (desktop onboarding differs; consent text reusable) |
| PanelActionTiles.kt | 405 | Action tile grid, running ring, call caption | `LocalHapticFeedback` (no-op on desktop) | D |
| PcChats.kt | 114 | Pure: computer sections, projects, followed threads, path keys | [remote] types | D (shared logic once `:remote` is JVM) |
| PcDrawerSection.kt | 168 | Drawer helpers: problem card, Tailscale approval card, section label (`QuietRow` has no caller) | none | D |
| QuestionCard.kt | 119 | `ask_user` card: options, skip, type hint | none | D |
| RemoteActivity.kt | 396 | Computer activity group (commands, files, thinking) + pure step parsing | none | D |
| RichMessage.kt | 149 | Assistant Markdown (tables, strikethrough, code highlight, links) and live-card split | **Markwon** in an Android `TextView` via `AndroidView`, `TEXT_DIRECTION_ANY_RTL`, `Intent` for links | R (needs a CMP Markdown renderer) |
| TransferBanner.kt | 202 | File transfer progress banner | none | D |
| UsageMeter.kt | 310 | Usage window rows, quota bar/ring, reset credits (`UsageMeter` composable has **no caller**) | none | D |
| VoiceMode.kt | 481 | Voice screen layer, captions, mute/end, child updates | `Build.VERSION` (blur) | NA (voice is a non-goal) |
| VoiceSphere.kt | 375 | Voice sphere canvas and flight from the button | `android.graphics.Paint` (native canvas) | NA |
| WorkspaceFiles.kt | 274 | Chat folder sheet: your files vs agent files, open, share; pure listing/kind/mime | `android.text.format.DateUtils` | S |

### 3.2 `app/.../panels/` and other UI-bearing files in `:app`

| File | Lines | What it draws | Port |
|---|---|---|---|
| panels/SavedPanelsActivity.kt | 450 | Compose activity listing saved panels, approve/remove | NA (saved panels stay on phone in release 1) |
| panels/SavedPanelSurfaces.kt | 635 | Floating cards (`:overlay`), ongoing notifications, alarms, action receiver | NA |
| panels/SavedPanelWidget.kt | 332 | Home-screen widget (`RemoteViews`) | NA |
| panels/PanelOpenActivity.kt | 157 | Opens URLs/apps/camera for panel actions; `AlertDialog`, `EditText` | NA |
| panels/KeystoreSavedPanelVault.kt | 117 | No UI; Keystore vault | NA |
| panels/PanelGrantAccess.kt | 65 | No UI; Android settings intents | NA |
| MainActivity.kt | 550 | Host: pickers, camera, permissions, intents, wiring of all callbacks | NA (desktop `main` replaces it; its wiring is the contract to copy) |
| assist/AssistantPanelView.kt | 335 | Assistant overlay panel (Android Views) | NA |
| assist/EdgeGlowView.kt | 249 | Edge glow while listening (Android View) | NA |
| assist/AgentVoiceInteractionSessionService.kt | 425 | Assistant session; reads `graph` directly | NA |
| widget/UsageWidget.kt | 273 | Usage widget (`RemoteViews`) | NA |
| QuestionNotifier.kt / SessionNotifier.kt | 224 / 346 | Notifications for questions and finished chats; pure `QuestionNotices`, `SessionNotices` | Logic shareable; desktop needs OS notifications |
| `:overlay` module (not in `:app`) | - | Floating Stop card and states | NA |

### 3.3 Pure logic that can move to a shared JVM module unchanged

| Code | Where | Depends on |
|---|---|---|
| `chatRows`, `chatListRows`, `turnCopyTexts`, `offersWorkflowSuggestion`, `toolStepLabel`, RTL helpers (`containsRtl`, `endsRtl`, `withRtlLines`, `rtlLineStarts`, `keepListsTogether`, `bindNumbersToLabels`), `chatRunView`, `voiceHere`, `expiredPanelNote` | ChatRows.kt (367) | `:core` |
| `ChatLibrary.chats/projects` | ChatLibrary.kt (49) | `:core`, [remote] |
| `PcChats.*` | PcChats.kt (114) | `:core`, [remote] |
| `ApprovalSummary`, `summary()` | ApprovalSummary.kt (215) | `:core`, kotlinx.serialization JSON |
| `ComposerCommand`, `menuQuery`, `exactCommand`, `draftAfterPicking`, `withSkill`, `modelLabel`, `statusSummary`, `engineCommands` | ComposerCommands.kt (156) | `:core`, `AgentUiState` (to be replaced by contract types) |
| `deliveryOf`, `composerAction`, `queuedTurnDetail` | ChatComposer.kt 163-192, 744 | `:core` |
| `activityStep`, `activityHeader`, `shortCommand` | RemoteActivity.kt 88-240 | `:core` |
| `compactedNote`, `parseContextUsage`, `contextFill`, `formatTokens`, `elapsedLabel` | CompactAndContext.kt | `:core` |
| `workspaceListing`, `kindOf`, `displayName`, `mimeTypeFor`, `isAgentFile` | WorkspaceFiles.kt 78-131 | none |
| `phoneControl`, `adbFix`, `remoteFolderLabel` | ChatTopBar.kt 100-151, 236 | `:core` (phone concepts) |
| `modelGroups`, `effortLabel`, `shortModelName`, `modelTitle`, `effectiveEffort`, `offersClaudeSetup` | ModelMenu.kt 67-110 | `:core` |
| `claudeStage`, `claudeSummary`, `providerName`, `megabytes` | ClaudeSetup.kt 73-117 | [runtime] types |
| `resetClock`, `limitTimeLeft`, `LimitOption.title` | LimitRecoveryUi.kt 112-140 | `java.time` |
| `ChildAgentItem` + `from()` | ChildAgents.kt 33-78 | `:core`, [remote] |
| `ModelChoice`, `EngineChoices`, `ChatEngines` | app/EngineChoices.kt (134, not UI) | `:core` |
| `QuestionNotices`, `SessionNotices` | QuestionNotifier.kt, SessionNotifier.kt | `:core` |
| `setupSignals`, `onboardingStep`, `setupRows` | Models 557-580 | `:core` (phone signals) |

Unit tests already cover most of these (`app/src/test/.../ui/*Test.kt`: ChatRows, ChatRunView, ChatLibrary, PcChats, ComposerCommands, SteerQueueComposer, ApprovalSummary, CompactAndContext, ModelMenu, RemoteActivity, WorkspaceFiles, UsageMeter, ClaudeSetup, ChatTopBar, AgentTypography, BrowserPanel, MemorySettings, VoiceSummon, ExpiredPanelNote) and move with them.

### 3.4 CMP notes (verify against the chosen CMP version)

- `androidx.activity.compose.BackHandler` is Android-only; CMP has its own back-handler API whose name changed across releases (PredictiveBackHandler, later NavigationBackHandler). UNSURE which applies to 1.8.0; desktop sheets may simply close on Escape.
- CMP 1.8.2 dropped the implicit `material-icons-core` dependency; the phone uses `material-icons-extended`, so the desktop must add the icons library explicitly.
- Coil 2 (`io.coil-kt:coil-compose:2.7.0`) is Android-only; Coil 3 is multiplatform (not checked here). Markwon has no CMP equivalent.
- `collectAsStateWithLifecycle`, `imePadding`, `navigationBarsPadding`, `statusBarsPadding`, `WindowInsets.safeDrawing` should be checked one by one; on desktop most are no-ops or absent. UNSURE.

---

## 4. Look

### 4.1 Theme

- Defined in `AndroidAgentScreen.kt` 177-249: `AgentDarkColors = darkColorScheme(...)` and `agentTypography()`, wrapped by `AndroidAgentTheme`. Also used by `SavedPanelsActivity` and the instrumented UI tests.
- **Dark only.** There is no light scheme, no `isSystemInDarkTheme`, no dynamic colour. `MainActivity` forces black system bars; `res/values/styles.xml` sets the window theme (`#171817` bars).
- Scheme colours: primary `#F4F4F4` / on `#111111`; primaryContainer `#252525`; secondary `#83D9CA` (teal accent) / on `#003731`; secondaryContainer `#174E47`; background `#000000`; surface `#202020`; surfaceVariant `#303030`; onSurfaceVariant `#AAAAAA`; tertiaryContainer `#1E3A34` / on `#CDEFE5`; outlineVariant `#3A3A3A`; error `#FFB4AB`; errorContainer `#2B1D1B`.
- **Most colour is outside the scheme**: 195 `Color(0x...)` literals (102 distinct) in 26 UI files, usually as private file constants (e.g. `ChatLibraryDrawer` `LibraryGround #141413`, `LibraryAmber #E8C9A0`, `LibraryTeal #7FC8B6`; composer `FieldBorder #5C5C5C`, `FullAccessInk #F2B34C`; status `ReadyTeal #83D9CA`, `WorkingBlue #69A7FF`, `BlockedAmber #F6B86A`; quota `#22C55E/#F59E0B/#EF4444`; voice `#2F80ED`). Heaviest: AndroidAgentScreen 30, ChatComposer 18, OnboardingFlow 13, ChatTopBar 12, ChatLibraryDrawer 12, ChildAgents 11. A shared look needs these lifted into named tokens.
- Markdown colours are Android ARGB ints in `RichMessage.kt` 145-149.
- Typography: Material 3 defaults with bodyLarge 17/27 sp, bodyMedium 14/21 sp, labelLarge 14 sp SemiBold, and **every style `textDirection = TextDirection.Content`**. System sans font; `FontFamily.Serif` for computer monograms and `Monospace` for captions in the drawer. Many call sites override `fontSize` directly.
- Shapes: no `Shapes` in the theme. Literal `RoundedCornerShape`: 16 dp (29 uses), 12 (17), 20 (16), 18 (13), 14 (13), 10 (9), 24 (6), 28 (4: panels), 26 (composer field). Bubbles 20 dp.
- Spacing: literal dp. Chat list padding 20/24, rows spaced 22 dp; composer 12/6/10; sheets 16-20 horizontal; drawer width max 360 dp.
- Icons: `material-icons-extended` (`Icons.Outlined.*`, `Icons.AutoMirrored.*`). Vector drawables in `res/drawable`: `ic_agent*.xml` (agent and working frames, used by notifications/overlay), launcher foreground and monochrome, widget backgrounds.
- App-drawn graphics: `AgentOrb` (status orb), `AgentPulse` (unused), `VoiceSphere`, quota ring in the top bar, `QuotaRing`/`QuotaBar`, `RunningRing` on panel tiles, `LiveChart`/`StackedBar` in live cards, compacting bar, `DrawerMotion` push, `EdgeGlowView` (Android View). Animations honour `animationsEnabled()` (Android animator scale).

### 4.2 Strings and translations

- All UI text is **hard-coded English** in Kotlin (composables and the VM). The VM writes English notes into chat history (`note()`: engine switch, compaction, computer chats) and English `infoMessage` / `errorMessage` text.
- `res/values` has 11 strings only (`entry_strings.xml` 2, `panel_strings.xml` 6, `widget_strings.xml` 3), used by the manifest, widgets and panels.
- **No translation exists** (no `values-iw`/`values-he`/other). Code comments say so ("the app ships no translations").

### 4.3 Right to left today

- `android:supportsRtl="true"`: on a Hebrew phone the whole layout mirrors (system locale).
- Text direction follows **content**, not locale: typography `TextDirection.Content`; user bubbles and the composer field add a right-to-left mark before every line that holds a Hebrew/Arabic letter (`withRtlLines`, `RtlLines` VisualTransformation, `RLM = U+200F`); Markdown uses `TextView.TEXT_DIRECTION_ANY_RTL` (per paragraph, any RTL letter wins).
- Markdown pre-processing for Hebrew: `bindNumbersToLabels` (no-break space between a Hebrew word and a following number) and `keepListsTogether`.
- Per-content `LayoutDirection` flips: live cards (`cardIsRtl`), expired panel receipts, panel action tiles (directional icons mirror), the "jump to latest" button side (`endsRtl`), drawer push direction.
- A desktop port must keep the content-direction rules (they are in shared pure helpers) and replace the TextView-based Markdown direction logic.

---

## 5. Features from the user's side

Columns: **D1** = first desktop release (chat app on the computer, no phone link); **Link** = needs the phone link (later stage); **Phone** = phone-only. "Later" = not in release 1 for another reason (spec non-goal or later stage), noted.

| Area | Feature | D1 | Link | Phone | Notes |
|---|---|---|---|---|---|
| Chats | Chat list with day groups, search, show more | x | | | Desktop list gets filters all/this computer/phone/projects/pinned |
| | New chat, reuse of blank chat, blank chats discarded | x | | | |
| | Rename, delete (with guards), copy chat ID | x | | | |
| | Pin chats and projects | x | | | Must become chat metadata |
| | Chats of the phone in the list | | x | | |
| | Subagent cards, subagents sheet, parent chat banner, stop a subagent | x | | | |
| | "Where Mike works" for a blank chat (phone or computer folder) | x (folder on this computer) | x (phone) | | Desktop: pick a folder |
| | Share text/files to Mike, launcher shortcut, Quick Settings tile | | | x | |
| Messages | Markdown with tables, code highlight, links | x | | | New renderer needed |
| | Live cards (`mike-card`) | x | | | |
| | Inline pictures and videos, zoom, play | x | | | |
| | Media still on a computer (load, save) | | | x | Phone-to-SSH feature |
| | Folded device actions row | | x | | Only when a chat used phone tools |
| | Computer activity group (commands, files, thinking) | x | | | |
| | Notes, run details, expired panel receipt, `/context` gauge | x | | | |
| | Copy message, select text, copy whole reply | x | | | |
| | Jump to latest, "Suggest workflows" chip | x | | | |
| Composer | Send, Stop, Steer or Queue while running, queued list, cancel, resume paused queue | x | | | |
| | Attach file | x | | | Drag and drop on desktop |
| | Attach photo / take picture | | | x | |
| | Slash menu: skills, built-in commands, engine commands; skills sheet | x | | | |
| | Model and effort menu (both engines), long context | x | | | |
| | Permission menu (Ask / Full access) | x | | | Full access on phone actions decided on phone (spec) |
| | Plan mode chip | x | | | |
| | Context chip and menu, compact | x | | | |
| | Usage-limit chip, limit card, limit plan sheet (continue, switch account/provider) | x | | | |
| | Rename from composer, `/status` note | x | | | |
| | Voice button | | | x | Voice is a desktop non-goal |
| Run | Working line, compacting card, error banner + retry | x | | | |
| | Approval card (allow, deny) | x | | | |
| | "Always allow" for phone sends | | x | x | Grant stored on phone |
| | Question card (options, skip, typed reply answers) | x | | | |
| | `show_ui` panel: fields, toggles, choices, sliders, action tiles | x | | | Spec allows text fallback until a renderer exists |
| | Panel blocks with phone settings controls | | x | x | |
| | OS notification for questions and finished runs | x | | | Desktop equivalent of phone notifications |
| Top bar | Title, place line, provider name, new chat | x | | | |
| | Status sheet: phone control (Accessibility, ADB) | | x | x | |
| | Status sheet: usage windows, reset credits, refresh usage, account switcher | x | | | |
| Accounts | Codex sign-in (device code), add/switch/remove accounts, logout | x | | | Spec 3a: desktop vault, never touches `~/.codex` login |
| | Claude: download Claude Code | | | x | Desktop uses the official `claude` |
| | Claude sign-in / logout | x | | | Inside `claude`, compliance rules |
| | Default engine | x | | | |
| | Auto-start 5-hour windows | UNSURE | | | Needs a desktop scheduler |
| | Account connections (Gmail etc. from AI accounts) | UNSURE | | | Node feature; not named in spec |
| Computers | SSH computers: add/edit/remove, setup steps, Tailscale approval, folder browser, projects, import native conversations, busy/fork, Claude Desktop handoff, computer Claude sign-in | | | x (Later) | Spec: SSH computers keep working from the phone; desktop node is itself a computer |
| | File transfer banner | | x | | |
| Files | Chat folder files: list, open, share | x | | | Desktop: open in Explorer / default app |
| Browser | Internal browser page, take/give control, layout | | | x | Non-goal (`:web` is WebView) |
| Voice | Voice mode, sphere, captions, mute, child updates, voice chat banner | | | x | Non-goal |
| | Power-button assistant, assistant panel, edge glow | | | x | |
| Settings | Memory (profile, auto-learn, nightly, backups) | x | | | Spec: profile copied between nodes, last write wins |
| | Model page, workspace page, usage page | x | | | |
| | Privacy and consent, withdraw | x | | | Desktop needs its own consent per node |
| | Runtime page (Codex runtime, versions) | x | | | Desktop runtime differs (downloaded package) |
| | App updates | x (own updater) | | | Phone APK updater is phone-only |
| | Screen control, floating Stop, wireless ADB (pair, connect, discover, read code, let Mike set up), notifications, install updates, microphone, assistant role | | | x | |
| | Connected apps (Android apps via connect-host) | | | x | |
| | Ask before sending (send grants) | | | x | |
| | Standing rules (list, detail, edit, run, delete) | | | x (Later from desktop) | Spec: rules stay on phone |
| | Saved panels (activity, widgets, floating cards, notifications) | | | x (Later) | |
| Onboarding | Welcome, consent, sign-in, screen access, handover | partial | | x | Desktop: welcome, consent, sign-in, folder |
| Phone-only surfaces | Usage widget, saved-panel widget, overlay Stop card, IME, notifications with actions | | | x | |

---

## 6. Risks for a shared contract and port

1. **Open-chat-centric state and intents.** About 25 fields and almost every node intent (`send`, `enqueue`, `steer`, `stop`, `model`, `reasoningEffort`, `fullAccess`, `compact`, `showStatus`, limit actions, `moveNewChat`, `listFiles`, `addAttachment`, `togglePlanMode`) act on the VM-private `current` chat with no chat id. Side-by-side chats on the desktop and remote driving need per-chat state and a chat id on every intent.
2. **Node state hidden outside `AgentUiState`.** `nextPicks` and `pickedDuringRun` (pending engine move, VM memory only, lost on process death), `engines` (`EngineChoices`: per-engine model picks and quotas), `computerCatalogs`, `antigravityUsage`, `usageByThread`, prefs `"ui"` (model and effort per engine, default engine, pins, onboarding, last session). These must move into the node before a second UI can see the same truth.
3. **Rules inside composables.** Steer vs queue choice and forcing (`ChatComposer` 230-319), which button shows and when it is enabled, built-in command routing (`/new`, `/model`...), engine-command gating, `answerRunGate` is VM but the delivery decision is UI; `ChatLibraryDrawer` hides chats without messages; `EmptyChatCard` decides the place picker; `AgentPanelCard` holds field values until a button; `AndroidAgentScreen` fires `onRefreshPcThreads` when the drawer opens and clears `infoMessage` after the snackbar; `ChatTopBar` computes phone control from raw ADB/a11y state. A second UI would re-implement and drift.
4. **Calls that bypass the VM.** Approvals, questions, panels, panel tiles/sliders, send grants and the browser go from `MainActivity` straight to `graph.coordinator`, `graph.sendGrants`, `graph.browserHost`. Memory, account connections and connected apps composables pull `AgentApplication.graph` through `LocalContext`. `MainActivity` also feeds `graph.voice.level` and `graph.remoteMedia` into the tree. The contract has to own all of them.
5. **No intent ids, no structured results.** Intents are fire-and-forget; refusals are `check()` messages written to one global `errorMessage`; some calls return synchronously (`saveRuleEdits: String?`, `ruleEditFields: List`, `turnOnWireless: Boolean`, `onAttachBrowser: Boolean`). The spec's caller-made id with accepted/refused reply does not exist anywhere yet.
6. **Platform and module types in state and intents.** [remote] `RemoteComputer` (host, user, host key), `RemoteBinding` (paths), `RemoteSetup`, `ComputerConversation`; [runtime] `ClaudeInstallState`, `CodexUpdateInfo`; [web] `BrowserPageState`; [a11y] `A11yStatus`; [app] `UpdateStatus` (holds a `File`); `android.net.Uri` in `addAttachment` and `receiveShare`; `java.io.File` from `resolveWorkspaceFile`. Almost nothing is `@Serializable`; `EngineEvent.Approval.details` is a `JsonObject`.
7. **Local file paths in shared data.** `ChatMessage.attachmentPaths`, `QueuedTurn.imagePaths`, `PendingAttachment.path`, workspace items: meaningful only on the node that holds the files. A remote viewer needs content references (the spec's fetch-by-hash).
8. **Globals that look per chat.** `planMode` (global, unsaved), `queuePaused` (global; Stop pauses every chat's queue), `longContext` (global), `fullAccess` (per chat, but also sets the next chat's default), model pick (per chat in the session and per engine in prefs).
9. **Selecting a chat has node side effects.** `select`/`current` change deletes the previous blank chat, checks computer busy state, refreshes models, loads skills. A remote viewer opening a chat must not delete anything on the home node.
10. **Secrets near the UI.** `ComputerDraft.password` (form state, passed in `saveComputer`), Codex `AccountStatus.userCode`/`loginUrl`, Claude and computer-Claude pasted codes (`claudeCompleteLogin`, `computerClaudeCode`), saved account emails, SSH host/user/host key in `computers`. The contract must mark these node-local.
11. **Rendering stack.** Assistant Markdown is Markwon in an Android `TextView` (with its own RTL rule), media uses Coil 2 and `VideoView`. These are the most visible pieces and need a rewrite, not a port.
12. **Look is not tokenised.** Dark scheme only; 195 hard-coded colours across 26 files; shapes and spacing are literals. Matching the phone on the desktop means extracting tokens first, or copying constants by hand.
13. **English text built in the node.** Notes appended to chats, usage-window lines, limit option labels, `AutomationsStatus.summary`, `statusSummary`, info and error strings are produced in the VM or `:core` in English. Fine for one language today, but they will travel in the contract as text.
14. **Agent-driven UI.** `graph.computerRequests` and `graph.agentOpenRequests` open sheets and chats and seed drafts; voice opens chats too. The contract needs a "node asks the UI" event stream, and a rule for which of several UIs reacts.
15. **Several holders of the same state outside the VM.** Assistant session (`AgentVoiceInteractionSessionService` reads `graph`), widgets, saved-panel surfaces, overlay, notifiers each read `graph` directly. Not a desktop problem, but stage 3 must leave them working.
16. **Dead and unused code to drop before defining the contract**: fields `toolCards`, `statusCards`, `isLoadingSessions`; composables `AgentPulse`, `AutomationStrip`, `UsageMeter`, `QuietRow`; VM `useEngine` is public but only used internally.
