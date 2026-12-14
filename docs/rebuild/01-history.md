# Hey Mike — Commit History & Feature Evolution

Audited branch `origin/dev` from `1c1465d8` (2026-09-05) through `21ef985b` (2026-11-28).

## Snapshot of `origin/dev`

- **Total commits:** 538 (411 non-merge, 127 merges) at `21ef985b`.
- **Non-merge commits by conventional type:** 142 `feat`, 132 `fix`, 74 `docs`, 21 `chore`, 12 `refactor`, 9 `test`, 7 `ci`, 4 `perf`, 3 `build`, 3 `revert`, 1 `ui`, 1 `style`, 1 `release` (`6b1e2b71`), 1 untyped (`00df26c5`). Counted at `21ef985b`.
- **Module growth:** 8 Gradle modules at bootstrap (`1c1465d8`) to 20 modules at `21ef985b` (`settings.gradle.kts:7-9`).
- **Releases tagged/prepared in history:** v0.1.0–v0.1.2, v0.2.0, v0.2.2, v0.3.0–v0.3.6, v0.5.0, v0.6.0–v0.6.2, v0.7.0–v0.7.3, v0.10.0–v0.10.1, v0.11.0, v0.12.0, v0.13.0, plus v0.14.0 dev-nightly builds (1000+ `versionCode` line).

---

## 1. Timeline by Era

| Era | Dates | Summary of what was added | Key commits |
| --- | --- | --- | --- |
| **1. MVP Bootstrap, Proxy, ADB & First Voice** | 2026-09-05 – 2026-09-07 (v0.1.0–v0.3.6) | 8-module Android Codex app (`:app`, `:core`, `:engine-codex`, `:runtime`, `:workspace`, `:adb`, `:device-tools`, `:overlay`), localhost Bionic CONNECT proxy for musl DNS, bundled code-mode helper binary, Unicode IME, Wireless ADB auto-reconnect, in-app APK updater, `:voice` WebSocket then WebRTC V3 realtime voice, on-device skills + `WorkspaceSeeder`, compact `read_ui`. | `1c1465d8`, `1f93d2da`, `45b0ed8b`, `76dfaec0`, `f7d7e027`, `ab40c716`, `8ff69e17`, `9d50a9b0`, `e50d9063`, `bb9d555a`, `6c3a88ec`, `9f394ada`, `6323819d`, `b318974a`, `00df26c5`, `c633a777`, `83811038`, `febb883d` |
| **2. Accessibility Backend, Intents, Workflows & Public Preview** | 2026-09-07 – 2026-09-10 (v0.4.0–v0.6.2) | Live ADB status/context, Auto-Rotate `uiautomator` thaw fix, Markwon + `SessionRunQueue` + quota + `am start` + `act_and_observe`, `:a11y` no-ADB screen control with shared `UiObservation` and direct node addressing (`tap_node`, `set_text`, `scroll_node`, `wait_for_change`), intent layer + `KnowledgeStore` + a11y screenshots, first literal `run_workflow`, screen keep-awake, public OSS docs & cleanup, Settings hub + self-finding ADB + quota ring, `read_ui` paging (#45), per-op capability reporting (#44). | `005c764a`, `f76a9b9e`, `856a0b5c`, `3b7dc829`, `818a3139`, `a603b9cc`, `545de74b`, `9b715115`, `8ee62705`, `4febec02`, `a8abbd14`, `534882cd`, `e60783ed`, `f4085048`, `1d92cd42`, `8b7d1e09`, `54075d63`, `b432b3ae`, `f0875db6`, `611c2fb3` |
| **3. Rebrand to "Hey Mike", Release-APK Fix, Approvals, Assistant, Capabilities & Rules** | 2026-09-11 – 2026-09-16 (v0.7.0–v0.13.0) | Full-screen voice sphere + floating pill + new composer + per-line RTL, Skills chip + `/` menu + Plan mode + Compact, orb top bar + Workspace files sheet, lint clean, `libcodex_codemode.so` release extraction fix, rename to "Hey Mike", a11y-first prompt refactor + global preferences + `quick-actions`, `SendGuard` + Keystore send grants + voice approval, power-button Digital Assistant, declarative `workflow_runner` + typed intents, AGPL-3.0 relicense, native device capability tools, `:automations` standing rules + side-panel push, `act_plan` + `ToolSchemaAudit` + `thread/resume` `dynamicTools`. | `39c40cff`, `fe6b88d2`, `043fb57f`, `85387ab0`, `11322fe6`, `d2b9d4d8`, `f8e88fa7`, `88e09e01`, `2a3c02a7`, `98230759`, `1642056d`, `1b5918c3`, `ea6f19a7`, `a0bb376c`, `ce3b5020`, `c262d85c`, `a1807e37`, `41243c9c`, `059a2f58`, `e7a4d162`, `29dd3df4`, `2c153063`, `9aa890c2`, `53b2fd38`, `efc5b19e`, `5e71235f` |
| **4. Dev Nightly, Jev Experiment/Revert, Multi-Account & Onboarding** | 2026-09-21 – 2026-09-26 (v0.14.0 prep) | Scheduled dev-nightly channel, premature Jev UI action engine added then reverted, `CodexAccountVault` multi-account switching + home-screen `UsageWidget`, automations edit form + firing reliability, Codex 0.156.0 for GPT-6, step-by-step `OnboardingFlow` + consent + regrouped Settings, floating card Markdown, streaming scroll fix, account-swap stderr crash fix, dated CA bundle, Xiaomi QA hardening + `session-trace.jsonl`, updater signer/package verification + `shell uiautomator` ban. | `652da669`, `de7e901d`, `58e2f240`..`2d47543a`, `ea25af53`, `f04bc20f`, `7717a7ef`, `1f009575`, `fa7a844b`, `16a6222d`, `c4762434`, `c6660501`, `8c59bf38`, `c549f2f3`, `9a642f2b`, `e72caf8d`, `d7848cce`, `6924e985` |
| **5. Remote Computers over SSH, Parallel Uncapped Runs & Claude Engine** | 2026-09-24 – 2026-10-06 | `:remote` SSH Codex on Windows + Ubuntu (LAN + Tailscale VPN, thread writer-lock fork, phone-account token exchange), searchable device-rail chat library, unified `copy_file` across `FilePlace`s, live assistant overlay panel with screen text, real Wireless ADB state + self-granted `WRITE_SECURE_SETTINGS`, Codex 0.159.2, Add context attachments + model menu, uncapped parallel chats (`AgentRuns`) + `DeviceLease`, `:engine-claude` + `:mcp-loopback` + Alpine `libld_musl.so` + mid-chat engine switching + computer Claude + Claude on widget + remote Claude login, `ask_user` + `show_media` + lazy `RemoteMediaLoader`, Codex `willRetry`/error scoping, wildcard notification voice rules + real BT/Wi-Fi matching, shared chat titles. | `5206e6d8`..`d56725ea`, `b3ff2cda`, `e0cef5a0`, `6ed6fff6`, `fbf61449`, `eeb8b49d`, `b99df134`, `de45ee94`, `bfe4dd9d`, `1070d85a`, `6f722705`, `75888d57`, `8757ed8e`, `ab4c0525`, `95b352d8`, `014e1161`..`926828ca`, `ac70cdda`, `b805092e`, `c4f4b024`, `47f72fa3`, `9cd41e33`, `33934b16`, `c35fa525`, `bf7f5bdb` |
| **6. Subagents, Child Chats, Windows Relays, Claude Sync & APK Delta** | 2026-10-07 – 2026-10-15 | Linked computer subagents (`computer_tasks`), Haiku 5.5 + GPG-signed auto-updating Claude runtime, allow computer ADB for device testing, `TYPE_ACCESSIBILITY_OVERLAY` above Settings + arg-aware `needsControl`, Xiaomi E2E/latency/coalesced refresh/Claude auth retry, assistant screen preload + text input, conflicting v6 `sessions.db` repair to v7, ordinary `session_agents` child chats + live parent wake + voice child-update scheduler, dev-only HDiffPatch JNI APK delta transfer + Claude slash commands, Windows breakaway broker + SSH `direct-tcpip` loopback relays + stale-owner takeover, computer Claude tool search enabled, native Claude session sync + Windows Desktop handoff + persistent relay ownership. | `652ee6d9`, `2a209261`, `b49824ea`, `b7a3e9bf`, `ee69f511`, `6f6b3a91`, `20487e33`, `3e7d2bdf`, `ccb348bf`, `d31147af`, `c71efb48`, `ccdcfb06`, `c8be9e60`, `e81300c7`, `c0052f11`, `1d65ca8f`, `2a77e276`, `23e5f878`, `fcf6e401`, `00df8847`, `b38a9af1`, `11780745`, `5b5884aa` |
| **7. Internal Browser (`:web`), Runtime Updaters, Mike Connect SDK & Maintenance** | 2026-10-15 – 2026-10-27 | `:web` internal WebView/CDP browser + in-app `BrowserPanel` + intensive review/timing/hit-test/upload/new-window/router-back fixes, pinned chats & projects tabs, Codex 0.163.0 + computer Codex Python updater + Claude 2.1.302 + engine versions UI, Mike Connect SDK (`connect-protocol`, `connect-sdk`, `connect-sdk-testing`, `connect-host`, `samples:connect-clock`), worktree lifecycle skill + CI deduplication + deterministic timeout tests, simplified message copy & selection, chat context meter + `CLAUDE_CODE_DISABLE_1M_CONTEXT`. | `1611484a`, `c57ec5ce`, `110c5927`, `22825cef`, `9a233b4d`, `4ea778a9`, `a6be3dd5`, `9833bcce`, `d88eddda`, `9fca73d7`, `ee81c74a`, `be3a7dcb`, `47ce4ad2`, `49bf3f85`, `86f9db59`, `5822e6f8`, `7057eb12`, `ff5729f7`, `4cc4b7c2`, `12ca097b`, `8685f2a9`, `b9ea1510` |
| **8. Quota Recovery, Mike Manager Experiment/Revert, Core Dedupe & Permissions** | 2026-10-29 – 2026-11-13 | 7 selected features (auto usage-limit recovery, idle window keeper, `PersonalNotificationPolicy`, MCP confirmations, isolated SSH prep, full PC risky approvals, desktop browser mode); Mike Manager + task board + robot face added then fully reverted to `side/mike-manager`; behavior-preserving core helper dedupe refactor; Claude autonomous background/wake cycles & native history seeding on engine switch; session notifications + Keystore-signed per-chat Full access; standalone Settings > Account connections; dev launcher badge fix. | `b1c49a68`, `6cad930b`, `cc8e7076`, `ba3b6a1f`..`db46812b`, `892c649d`..`4e34b5f0`, `21e74a9c`..`ddc47792`, `a9b5e96d`..`8c2521d9`, `989d5f36`, `5f60a3bd`, `fbe9021f`, `d73de3a7`, `6c3a3482` |
| **9. Deep Device Control, Agent UI Mini-Apps, Steer/Queue & Antigravity** | 2026-11-15 – 2026-11-24 | Deep device control (`system_controls`, SMS/calls/notifications, SAF folders, Share target, QS tile, shortcuts, network-location place triggers); `show_ui` panels → live actions → native restyle + sliders → saved panels (floating card/notification/widget) → mini-apps with signed state & `steps` routines + 6 rounds of QA fixes; composer `FlowRow` wrap; steer-vs-queue + next-message model picker; Antigravity ACP computer engine + SSH MCP bridge + 41-tool schema compaction + warm idle peer reuse + `EngineKind.capabilities` + Antigravity quota usage; Codex 0.171.0; browser file uploads + cross-chat reading. | `3cf03c78`, `e290c36c`, `d7b18f8c`, `ee074efa`, `caf9d1af`, `b65e2136`, `7d12b65c`, `0f922b04`, `de1e14cf`, `65912146`..`44d38f30`, `09671200`, `4fd7f2a7`, `cc69245d`..`060f1edb`, `df447462`, `a077bcb8`, `2bd96635`, `78e2b9f1` |
| **10. Computer Recovery, Reset Banks, User Memory & Run Gates** | 2026-11-27 – 2026-11-28 (dev merges) | Separate live approval/question gates and child outcomes. Safer SSH retry and Claude writer recovery. Codex reset bank display, recorded checks, then refresh for side-start accounts and Antigravity. Phone-owned memory shared across engines. The run-gate merge added blocking panels and notice handling and left the removed Manager `TaskBoard.kt` out. | `7beab8df`, `32f3c671`, `ad765e73`, `6cab3300`, `36e22ce8`, `323fa523`, `21ef985b`, `PROGRESS.md:3-19` |

---

## 2. Feature Area Histories (Clustered by Area)

### 2.1 Core Coordinator, Run Concurrency, Queueing & Steer (`:core`)
- **What it is:** Central orchestrator (`AgentCoordinator`, `AgentRuns`, `DeviceLease`, `SessionRunQueue`, `Contracts`) mediating UI, sessions, engines, tools, approvals, overlays, and Stop.
- **Started:** `1f93d2da` (2026-09-05) with single-active-run state machine and stop-revokes-first rule.
- **Evolution:**
  - `3b7dc829` (2026-09-08): Added `SessionRunQueue` (FIFO per session, pause on Stop/error) and `MessagePart` transcript parts.
  - `818a3139` (2026-09-08): Introduced shared `UiObservation` and `CompositeDeviceToolGateway`.
  - `e0c5957f` (2026-10-01): Added mid-chat `EngineSwitch` and `ChatHandoff` (one thread per engine per chat).
  - `ab4c0525`, `95b352d8` (2026-10-01): Replaced single-run phone lock with uncapped parallel chats (`AgentRuns`) and `DeviceLease` (screen runs keep lease until turn end; non-screen tools hold lease for one call).
  - `ba3b6a1f`..`db46812b` (2026-11-08): Behavior-preserving refactor deduplicating per-turn `DeviceRuntimeContext`, tool refusals/schemas, `AtomicFiles`, and `act_and_observe` envelopes.
  - `3ceb6077` (2026-11-11): Added per-chat `ChatApprovalPolicy` (Normal vs Full access).
  - `09671200` (2026-11-19): Added explicit steer-vs-queue controls while a chat is running plus next-message model selection.
  - `df447462` (2026-11-21): Added `EngineKind.capabilities` to centralize engine feature gates.
  - `7beab8df`, integrated in `21ef985b`: Separated run phase, live user interaction, and outcome. Approval wins over a question, then a blocking panel. Stop and ended runs close those gates. The source chat shows its own live gate first, then its oldest waiting child, and hides child gates while stopping. One approval reply claims the request before sending. A failed send can release the claim if the request is still current. (`docs/ARCHITECTURE.md:710-731`, `core/src/main/kotlin/dev/androidagent/core/AgentRuns.kt:130-151`, `core/src/main/kotlin/dev/androidagent/core/AgentCoordinator.kt:1030-1085`.)
- **Bug fixes:** `e3460b64` (queue stuck paused after Stop), `c57ec5ce` (signal shown browser before screen work), `dd0a12a3` (stop child descendants after completion), `8c2521d9` (recheck run active after approval trace), `48f718f5` (free chat when panel tool call cancelled or turn ends), `286014d7` (single `chatRunView` derivation for Working line and Stop button), `4fd7f2a7` (keep held model pick scoped to its chat and engine).
- **Rewrites / reverts:** Run-concurrency model rewritten once (`ab4c0525` + `95b352d8`); Mike Manager hooks added in `6cad930b` and removed in `5f60a3bd` + `fbe9021f`.

### 2.2 Codex Engine, On-Device Runtime Staging & Local CONNECT Proxy (`:engine-codex`, `:runtime`, `tools/prepare_runtime.py`)
- **What it is:** Bundled OpenAI Codex app-server JSON-RPC engine (`arm64` + `x86_64`), code-mode helper binary, localhost CONNECT proxy for musl DNS, and `tools/prepare_runtime.py` build staging.
- **Started:** `1f93d2da` (2026-09-05).
- **Evolution:**
  - `45b0ed8b` (2026-09-05): Added Bionic localhost HTTP CONNECT proxy so musl-linked Codex resolves DNS through Android's network stack.
  - `76dfaec0` (2026-09-06): Packaged `codex-code-mode-host` helper binary with runtime path patch.
  - `9b715115` (2026-09-08): Added proxy failure diagnostics and redacted tails.
  - `85387ab0` (2026-09-11): Carried skill face, Plan mode, and `/compact` to Codex.
  - `16a6222d` (2026-09-23), `75888d57` (2026-09-30), `86f9db59` (2026-10-18), `a077bcb8` (2026-11-23): Pinned Codex upgrades 0.153.4 → 0.156.0 → 0.159.2 → 0.163.0 → 0.171.0 across phone and remote computers.
  - `5d7cd70f` (2026-11-08): Added native Codex `thread/inject_items` history seeding on engine switch.
  - `ad765e73`: Read optional reset credits on the existing account usage read and update routes. (`engine-codex/src/main/java/dev/androidagent/enginecodex/CodexEngine.kt:183-186,817-819,986-1001`.)
  - `323fa523`: Phone and computer Codex read quoted memory at native thread start, resume, or fork. Phone Codex can also consolidate recent chats through a separate ephemeral, read-only app-server turn with no tools. (`engine-codex/src/main/java/dev/androidagent/enginecodex/CodexEngine.kt:44-58,249-260,1049-1087`, `docs/ARCHITECTURE.md:24-49`.)
- **Bug fixes:** `f7d7e027` (embedded NUL in patched helper path), `6c3a88ec` (enable realtime conversation feature flag), `9f394ada` (fallback to `thread/start` when zero-turn thread lacks rollout `.jsonl`), `88e09e01` (rename helper to `libcodex_codemode.so` so non-debuggable release APKs extract it), `5e71235f` (send `dynamicTools` on `thread/resume`, not just `thread/start`), `9a642f2b` (stderr `InterruptedIOException` crash on account swap), `e72caf8d` (pin CA bundle to dated curl file), `0a1a541d` (name host in proxy denials, drop probe denial), `c4f4b024` (keep `willRetry=true` retries active and scope turn errors), `48f718f5` (handle `serverRequest/resolved` tool cancellation).
- **Rewrites / reverts:** No full rewrite; Jev tool wiring (`58e2f240`) reverted (`ea25af53`), and Manager hooks (`6cad930b`) reverted (`5f60a3bd`).

### 2.3 Claude Engine, Musl Loader, Auto-Updates & MCP Loopback (`:engine-claude`, `:mcp-loopback`, `:runtime`)
- **What it is:** Official Claude Code CLI running in `stream-json` mode on-device via pinned Alpine `libld_musl.so` (avoiding `W^X`) plus `:mcp-loopback` exposing phone tools over localhost MCP, and running remotely over SSH on computers.
- **Started:** `014e1161`..`926828ca` (2026-09-30 – 2026-10-03, PR #99).
- **Evolution:**
  - `0d51166b`, `857c670f`, `0e64e3a3`: Staged Alpine musl loader as `libld_musl.so`, downloaded official Claude binary at runtime, excluded Claude home/binary from Android backups.
  - `a8e31923`: Built `:mcp-loopback` HTTP JSON-RPC MCP server for phone tools.
  - `9e226e26`, `4d93cdda`, `afd21e86`: Added `ClaudeCodeEngine`, unified model menu, and voice compatibility in Claude chats.
  - `f3b4cac7`, `33934b16`: Ran Claude on remote computers and added phone-driven remote Claude login.
  - `2a209261`, `b49824ea`, `86f9db59`: Haiku 5.5 support, GPG-signed automatic runtime/model updater, Claude 2.1.302 bump.
  - `b9ea1510`: Added `CLAUDE_CODE_DISABLE_1M_CONTEXT=1` switch to avoid rapid quota burn.
  - `96bb7fa7`: Added native `.jsonl` transcript seeding when switching from Codex/Antigravity to Claude.
  - `32f3c671`: Detached a broken writer under the write lock. A later explicit message can reconnect and resume the same native session. A possibly delivered message stays out of automatic retry. (`docs/ARCHITECTURE.md:55-65`.)
  - `323fa523`: Added quoted memory to phone and computer Claude prompts when the CLI starts or resumes. Added an optional phone Claude one-shot for memory consolidation, with tools and session persistence off. (`engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngine.kt:328-403,939-953,978-994`, `remote/src/main/kotlin/dev/androidagent/remote/RemoteHub.kt:936`.)
- **Bug fixes:** `938622e0` (start fresh process after `SIGKILL` stop), `10109f42` (show versioned model names), `191fb3b3` (cache verified binary check across app starts), `7e02bd70` → `bd9343a9` (abandoned no-message `get_usage` probe; disabled `ENABLE_CLAUDEAI_MCP_SERVERS`), `20487e33` (bounded single retry for competing OAuth refresh), `abdf907f` (preserve installed runtime versions on merge/upgrade), `1d65ca8f` (keep `ENABLE_TOOL_SEARCH` enabled on computers — cut ~98k to ~30k tokens), `892c649d` (filter Claude internal notifications from synced transcripts), `b8ea37b3` (show/stop autonomous background wake cycles), `db53a0cc` + `4e34b5f0` (late steer race & merged cycle turn ownership), `f129229e` (suppress synthetic `"No response requested."` text), `b1c49a68` (Alpine `musl` r12→r13 pin fix).
- **Rewrites / reverts:** No-message usage probe (`7e02bd70`) replaced same day (`bd9343a9`); "never write to `CLAUDE_CONFIG_DIR`" rule narrowed in `96bb7fa7` to sign-in files only.

### 2.4 Antigravity Engine & ACP / SSH MCP Bridge (`:remote`)
- **What it is:** Computer-only project chat engine driving `agy` over Agent Client Protocol (ACP) via SSH, bridged back to Mike's 42-tool phone catalog through an SSH loopback MCP bridge, with zero-turn quota reading (`21ef985b`, `323fa523`).
- **Started:** `cc69245d` (2026-11-21, PR #168).
- **Evolution:**
  - `cc69245d`, `f8abcddf`, `e83c4797` (2026-11-21): ACP transport over SSH, phone-tool MCP bridge, computer model listing.
  - `df447462` (2026-11-21, PR #169): Unified `EngineKind.capabilities` and reused warm idle ACP peer processes across turns.
  - `78e2b9f1` (2026-11-24, PR #172): Added rolling quota reading via `agy -p /usage --output-format json` (zero token spend) surfaced in top bar, status sheet, Settings, `/status`, and widget.
  - `36e22ce8`: Added banked resets to the same usage read. A successful response without the bank clears its saved reading. The parser has fixtures, and the recorded live reply had an empty bank. (`remote/src/main/kotlin/dev/androidagent/remote/RemoteHub.kt:128-133`, `PROGRESS.md:42-55`.)
  - `323fa523`: Reads quoted phone memory on each ACP prompt, including turns that reuse an idle peer. (`remote/src/main/kotlin/dev/androidagent/remote/RemoteHub.kt:103-113`, `remote/src/main/kotlin/dev/androidagent/remote/AntigravityEngine.kt:315-345,388-420`.)
- **Bug fixes:** `e8264d18` (parse tab-separated `agy models` output), `d0adc1a6` (ACP writeLock deadlock, MCP bridge & UI state hardening), `ba301409` (6-pass schema compaction to fit all 41 phone MCP tools within Antigravity's ~13.1 KB eager schema budget).
- **Rewrites / reverts:** None.

### 2.5 Wireless Self-ADB (`:adb`)
- **What it is:** On-device TLS wireless debugging pairing, mDNS/NSD discovery, and loopback ADB transport (`AdbService`, `AdbTransport`).
- **Started:** `1f93d2da` (2026-09-05).
- **Evolution:**
  - `9d50a9b0` (2026-09-06): Automatic reconnect when port rotates.
  - `005c764a`, `f76a9b9e` (2026-09-07): Live ADB status in top bar and per-turn ADB context.
  - `1d92cd42` (2026-09-09): Self-finding connect via NSD pairing/connect port scan.
  - `56816b83` (2026-09-13): Demoted Wireless ADB from required to optional once Accessibility became primary.
  - `c4762434` (2026-09-23): Guided onboarding where Mike arms the pairing reader before driving Settings so pairing codes never reach the model.
- **Bug fixes:** `1070d85a` (2026-09-30): Fixed `discover()` clobbering `CONNECTED` state, probed real loopback state, and used one-time ADB to self-grant `WRITE_SECURE_SETTINGS` so Mike can re-enable Wireless Debugging in one tap (`adb_wifi_enabled`).
- **Rewrites / reverts:** Demoted from mandatory to optional backend (`a603b9cc`, `56816b83`).

### 2.6 Accessibility Backend & Shared UI Observation (`:a11y`, `:core`)
- **What it is:** Primary no-ADB device control backend (`AgentAccessibilityService`, `A11yDeviceTools`, `NodeTraversal`) sharing `UiObservation` with ADB.
- **Started:** `818a3139`, `a603b9cc`, `545de74b` (2026-09-08, PR #22).
- **Evolution:**
  - `a603b9cc`: Filtered Mike's own windows, avoided touching own bounds, refused coordinate taps when nodes exist.
  - `545de74b`: Direct node addressing (`tap_node`, `set_text` with read-back verification, `scroll_node`, `wait_for_change`) gated on `(observationId, nodeId)`.
  - `9b715115`: Added Android 11+/14+ accessibility screenshot capture (`takeScreenshot` / `takeScreenshotOfWindow` in `fe6b88d2`).
  - `8ee62705`, `4febec02`: Attempted instrumented a11y test; proved `am instrument` force-stops the package and unbinds Accessibility while instrumentation owns the app process (`AGENTS.md:25-26`).
  - `1642056d` (2026-09-13): Made Accessibility the default documented control path.
- **Bug fixes:** `894d0904` (opening an app or link needs no a11y service), `2f83478f` (`open_app` waits for target package to become foreground), `41243c9c` + `287946b0` (promote non-clickable child labels to clickable ancestor), `d7848cce` (verify `set_text` against hint text and read-back), `ee69f511` (`TYPE_ACCESSIBILITY_OVERLAY` keeps floating controls above Settings).
- **Rewrites / reverts:** None (replaced ADB as primary screen backend).

### 2.7 Device Tools, Intents, SendGuard & Deep Device Control (`:device-tools`)
- **What it is:** Sole agent gateway to the phone: screen/ADB tools, `open_app`, `open_intent` + `IntentPolicy`, `SendGuard`, native capability tools (`contacts`, `calendar`, `files_media`, `apps_settings`, `clipboard`, `share`, `device_info`), and deep device control (`system_controls`, SMS, calls, notifications, SAF folders).
- **Started:** `1f93d2da` (2026-09-05).
- **Evolution:**
  - `ab40c716`, `39d4153f` (2026-09-06): Unicode IME readiness probe and restore.
  - `3b7dc829` (2026-09-08): Replaced `monkey` with `am start`; added `act_and_observe`.
  - `9b715115` (2026-09-08): Added `open_intent`, `IntentPolicy`, `QUERY_ALL_PACKAGES`.
  - `ce3b5020` (2026-09-14): Added `SendGuard` (ask before Send, not before opening draft) with Keystore-signed always-allow send grants.
  - `41243c9c` (2026-09-14): Typed intent extras and `FLAG_ACTIVITY_CLEAR_TASK` when extras are supplied.
  - `e7a4d162` (2026-09-15): Added native Android capability tools (`AndroidCapabilityTools`, `CapabilityPolicy`, `RuntimePermissionBroker`).
  - `3cf03c78`, `e290c36c` (2026-11-15, PR #162): Added deep device control — `system_controls` (Wi-Fi/BT/DND/ringer/volume/brightness/torch/media), live notification read/reply/dismiss, direct SMS and phone calls, SAF persistent folder access, Share target, QS tile, launcher shortcuts.
  - `01dbdf67` (2026-11-15): Media seek by offset and active media session name.
- **Bug fixes:** `83811038` → `febb883d` (removed broken `/dev/tty` `uiautomator` shortcut; skipped unchanged observations), `856a0b5c` (stop `uiautomator dump` from enabling Auto-Rotate), `534882cd` (harden local tool approvals), `b432b3ae` (`read_ui` focused queries and paging), `f0875db6` (per-operation capabilities instead of ADB phase), `611c2fb3` (prefilled `open_intent` approval hang), `c262d85c` (return to open chat after send approval via `moveTaskToBack`), `d7848cce` (Xiaomi hardening + `session-trace.jsonl`), `6924e985` (refuse direct `shell uiautomator dump`), `43b2478c` (truthful DND wording).
- **Rewrites / reverts:** Policy against notification reading / direct SMS & calls (`e7a4d162`) was intentionally reversed in `3cf03c78`.

### 2.8 Workflows, `act_plan` & KnowledgeStore (`:core`, `:device-tools`, `:workspace`)
- **What it is:** Multi-step batched device execution and reusable app memory (`KnowledgeStore`, legacy `run_workflow`, declarative `workflow_runner`, ad-hoc `act_plan`).
- **Started:** `9b715115` (2026-09-08, `KnowledgeStore`), `a8abbd14` (2026-09-08, literal `run_workflow`).
- **Evolution:**
  - `41243c9c` (2026-09-14, PR #66): Introduced declarative `workflow_runner` with intents, parameters, and suggestions; removed bundled OEM-specific workflows.
  - `e7a4d162` (2026-09-15): Added `WorkflowCallRegistry` so workflows can invoke native capability tools.
  - `53b2fd38`, `80e6af76`, `efc5b19e` (2026-09-16, PR #72): Added `act_plan` (batched seen-sequence execution in one round-trip), step/run timing breakdowns, and `ToolSchemaAudit`.
- **Bug fixes:** `ccaf4aa6` (stop `KnowledgeStore` refusing ordinary labels as coordinates), `7871dc50` (validate workflows safely before execution), `31ef3905` (retain observations on workflow failure), `aa1de1e9` (spell out `act_plan` step schema — fixed bare array schema).
- **Rewrites / reverts:** Literal `run_workflow` (`a8abbd14`) superseded by declarative `workflow_runner` (`41243c9c`) and `act_plan` (`53b2fd38`).

### 2.9 Standing Rules / Automations (`:automations`, `:core`)
- **What it is:** "When trigger + condition → action" background rules (`AutomationEngine`, `automation_rule`, exact alarms, `NotificationListenerService`, device-state & place triggers, boot receiver).
- **Started:** `29dd3df4`, `2c153063`, `2e12253f`, `bbc83871` (2026-09-15, PR #70).
- **Evolution:**
  - `7717a7ef`, `1f009575` (2026-09-22, PR #79/#81): Added rule edit/delete form (replacing raw JSON), due-slot dedupe, and firing reliability.
  - `47f72fa3`, `9cd41e33` (2026-10-05, PR #112): Wildcard notification voice announcements and real Bluetooth/Wi-Fi connection conditions.
  - `b1c49a68` (2026-10-29, PR #148): Added `PersonalNotificationPolicy` restricting listener processing to the app's own Android user profile.
  - `e290c36c` (2026-11-15, PR #162): Activated `place` triggers using Android `LocationManager` (no Play Services) + saved places.
- **Bug fixes:** `7717a7ef` (alarm re-arm and slot dedupe), `47f72fa3` (wildcard notification matching + voice context).
- **Rewrites / reverts:** Manager automation tie-ins (`6cad930b`) reverted (`5f60a3bd`). The older test notes predate the notification profile unit tests. Doze and reboot still need physical checks (`automations/src/test/kotlin/dev/androidagent/automations/PersonalNotificationPolicyTest.kt:33-93`, `docs/TESTING.md:127-129`).

### 2.10 Floating Overlay & Session/Approval Notifications (`:overlay`, `:app`)
- **What it is:** Visible-control floating status pill/card with local Stop, Markdown status text, saved panel overlay cards, and session/approval/question notifications.
- **Started:** `1f93d2da` (2026-09-05), lifecycle states exposed in `8ff69e17` (2026-09-06).
- **Evolution:**
  - `fe6b88d2` (2026-09-11): Converted floating controls to compact status pill; hid pill from screenshots (or used Android 14+ `takeScreenshotOfWindow`).
  - `ca5a65ff` (2026-09-15), `8c59bf38` (2026-09-23): Showed agent's own words rendered as Markdown on the floating card.
  - `a9b5e96d`, `be34e4d6` (2026-11-11, PR #159): Added Mike notification icons and per-session progress/finished notifications.
  - `de1e14cf`, `707beb5d` (2026-11-16): Rendered saved panels and mini-app blocks on floating overlay cards.
  - `21ef985b`: Session approval actions and question/panel notices now follow the live gate. A retained card cannot open a new reply after Stop or run end. (`app/src/main/java/dev/androidagent/app/SessionNotifier.kt:76-99`, `app/src/main/java/dev/androidagent/app/QuestionNotifier.kt:42-95`, `docs/ARCHITECTURE.md:710-731`.)
- **Bug fixes:** `ca16a4d6` (declare overlay before device gateways), `a0bb376c` (keep approval card visible when app is backgrounded), `ee69f511` (show controls only for screen work via argument-aware `needsControl` and use `TYPE_ACCESSIBILITY_OVERLAY` so card stays above Android Settings), `75bc8d20` + `ca9ba6c5` + `4a109a19` (silent panel/approval channels and delete old channels on every startup due to Android channel immutability), `a189343e` (redraw floating cards on font-scale change).
- **Rewrites / reverts:** Manager notification hooks (`6cad930b`) reverted (`5f60a3bd`).

### 2.11 Realtime Voice & Power-Button Digital Assistant (`:voice`, `:app`)
- **What it is:** Realtime bidirectional voice (`VoiceController`, WebRTC audio transport, full-screen `VoiceSphere`) plus Android Digital Assistant (`VoiceInteractionService` / `AssistEntryActivity`) with live overlay panel and screen-text context.
- **Started:** `bb9d555a` (2026-09-06, WebSocket prototype); rewritten to WebRTC V3 in `00df26c5`, `c633a777` (2026-09-07).
- **Evolution:**
  - `3b7dc829` (2026-09-08): Voice audio routing (speaker/earpiece/Bluetooth).
  - `39c40cff`, `043fb57f` (2026-09-11): Live audio level meter, mic mute, full-screen `VoiceSphere`.
  - `a0bb376c` (2026-09-14): Voice answers for send approvals.
  - `a1807e37` (2026-09-14, PR #62): Hold power button to summon Mike as Android Digital Assistant.
  - `c60d5681` (2026-09-25): Voice mode works in remote computer chats; `afd21e86` (2026-10-01): works in Claude chats.
  - `b99df134`, `de45ee94` (2026-09-28, PR #97), `3e7d2bdf` (2026-10-09, PR #126): Live assistant overlay panel over current app with preloaded quoted `AssistStructure` screen text and typed input fallback.
  - `d31147af`, `c71efb48`, `ccdcfb06` (2026-10-11): Voice orchestrates child chats and announces child updates with quiet-mode respect.
  - `7beab8df`, `21ef985b`: Voice and the Android Assistant use live gates for waiting and replies. (`app/src/main/java/dev/androidagent/app/VoiceConversation.kt:298-315`, `app/src/main/java/dev/androidagent/app/assist/AgentVoiceInteractionSessionService.kt:377-385`, `docs/ARCHITECTURE.md:710-731`.)
  - `323fa523`: Voice sends quoted memory before opening the microphone and offers `user_memory` where phone tools are available. The context itself stays out of the app chat transcript. (`app/src/main/java/dev/androidagent/app/VoiceConversation.kt:161-175,239-259`, `PROGRESS.md:66-81`.)
- **Bug fixes:** `6c3a88ec` (enable realtime flag), `c633a777` (select WebRTC V3 `quicksilver=v2`), `98230759` (voice prompt speaks as Mike), `de45ee94` (quote screen text separately from instructions to prevent prompt injection), `c71efb48` (keep WebRTC audio track enabled while ADM muted so Xiaomi does not stall incoming child speech), `ccdcfb06` (schedule child updates cleanly).
- **Rewrites / reverts:** The voice entry switched from WebSocket (`bb9d555a`) to WebRTC (`00df26c5`). The optional WebSocket controller path remains (`voice/src/main/kotlin/dev/androidagent/voice/AndroidRealtimeVoiceController.kt:126-161,439-452`).

### 2.12 Remote Computers over SSH, Windows Relays & Claude Session Sync (`:remote`)
- **What it is:** Run Codex, Claude, or Antigravity chats on user-owned Windows or Linux PCs over SSH (LAN + Tailscale VPN), browse projects/sessions, exchange phone tokens, sync native Claude sessions, and hand off to Windows Desktop.
- **Started:** `5206e6d8` (2026-09-24, PR #89).
- **Evolution:**
  - `5206e6d8`..`d56725ea` (2026-09-24–25): Windows SSH Codex, guided setup + VPN fallback + default computer, PC projects/conversations, Linux/Ubuntu hosts, `computers` tool.
  - `e0cef5a0` (2026-09-25): Fork a PC Codex conversation when desktop holds `thread-writer-locks/<id>.lock`.
  - `bfe4dd9d` (2026-09-29): Exchange phone Codex account token to PC and show live computer activity.
  - `f3b4cac7`, `33934b16` (2026-10-01, 2026-10-06): Remote Claude Code chats and phone-driven remote Claude OAuth sign-in.
  - `23e5f878`, `fcf6e401`, `00df8847` (2026-10-10–14, PR #127): Native Claude computer session sync and Windows Desktop scheduled-task handoff.
  - `86f9db59` (2026-10-18): Python-based remote Codex runtime updater (`codex_runtime.py`).
  - `b1c49a68` (2026-10-29): Isolated SSH prep connections, full-PC risky command approval prompts, desktop browser mode.
  - `cc69245d`..`78e2b9f1` (2026-11-21–24): Antigravity ACP engine, SSH MCP bridge, warm peers, quota usage.
  - `32f3c671`: Serialized SSH authentication per saved computer, with bounded jittered backoff for transient failures. Retained Windows relays retry attachment to the same process within the five-minute recovery window. A lost relay leaves the outcome unknown and the task is never replayed. Direct Linux paths lack that retention. (`docs/ARCHITECTURE.md:55-65,84-95`, `PROGRESS.md:123-148`.)
  - `323fa523`: Added quoted memory to computer engine prompts and `user_memory` to their phone-tool routes. The profile stays on the phone and its selected context reaches the remote engine. (`remote/src/main/kotlin/dev/androidagent/remote/RemoteHub.kt:103-113,522,936,1069-1079`, `PROGRESS.md:66-81`.)
- **Bug fixes:** `b3ff2cda` + `7440c28e` (Tailscale SSH detection & JSch null `serverVersion` NPE blocking VPN fallback), `ef618dc2` (never silently restart PC chat), `311a91e5` (chat ownership & file readiness), `f0cb4836` (secure reconnects & stoppable SFTP), `b7a3e9bf` (allow ADB for connected-device testing), `20487e33` (coalesce computer refresh), `e81300c7` + `c0052f11` + `2a77e276` (Windows breakaway broker defeating OpenSSH kill-on-close job object, SSH `direct-tcpip` loopback tunnel fixing stdin stall, PID+start-time stale-owner relay takeover), `b38a9af1` + `11780745` + `5b5884aa` (stable client UUID recognizing Mike's own relayed Claude process across restarts, publish relay exit state before waking readers), `892c649d` (strip Claude internal notifications from synced history).
- **Rewrites / reverts:** Windows relay transport rewritten from raw SSH exec stdio (`5206e6d8`) to breakaway broker + SSH `direct-tcpip` loopback tunnel (`e81300c7`, `c0052f11`).

### 2.13 Cross-Device File Transfer (`copy_file`), Media Loading & APK Delta (`:remote`, `:device-tools`, `:app`)
- **What it is:** Unified `copy_file` across `chat:`, `phone:`, and `<computer>:` places; lazy `show_media` / `RemoteMediaLoader`; dev-only HDiffPatch JNI APK delta transfer.
- **Started:** `28dc9303` (2026-09-25, initial `push_file`/`pull_file`).
- **Evolution:**
  - `c4b9f43a`, `66ed8f56`, `eeb8b49d` (2026-09-28, PR #96): Split `install_apk` from copying (so retries never re-transfer 300 MB), staged atomic `.part` files, collapsed `push_file`/`pull_file`/`copy_to_phone` into single `copy_file(from, to, replace)`.
  - `6f722705`, `f7b86841` (2026-09-30): Chat photo/camera/file attachments sent to remote computers over SFTP.
  - `ac70cdda`, `b805092e` (2026-10-03–04, PR #106/#107): `show_media` and lazy on-scroll `RemoteMediaLoader` with Save button.
  - `c8be9e60` (2026-10-12, PR #131): Dev-only APK delta transfer using native HDiffPatch (`libhpatchz`) so dev phone installs transfer only binary diffs.
- **Bug fixes:** `f0cb4836` (stop SFTP without tearing down main SSH session), `71e4d869` (run SSH delta test fixtures via `sh` on Linux CI).
- **Rewrites / reverts:** Replaced 3 separate file transfer tools with unified `copy_file` (`eeb8b49d`).

### 2.14 Subagents & Ordinary Child Chats (`:core`, `:remote`)
- **What it is:** Linked computer subagents (`computer_tasks`) and ordinary child chats (`session_agents`) that run on phone or computers, stream output, wake parents in text or voice, and support cross-chat reading.
- **Started:** `652ee6d9` (2026-10-07, PR #119, computer subagents); `d31147af` (2026-10-11, PR #128, ordinary child chats).
- **Evolution:**
  - `652ee6d9`: Parent chats launch and monitor linked subagents on computers.
  - `d31147af`: `session_agents` creates ordinary visible child chats (phone or computer, Codex or Claude) with parent wake-up and voice orchestration.
  - `2bd96635` (2026-11-24, PR #171): Added `session_agents` modes `chats` and `read` so any chat can search and page through local Mike chats (as untrusted data), plus "Copy chat ID".
  - `7beab8df`, `21ef985b`: Shared `AgentTaskStatus` for phone and computer children. Each keeps its own receipts and status words (`stopping` on phone, `cancelling` on computer). Child summaries use live gates, and an unknown outcome asks for inspection before replacement work. (`docs/ARCHITECTURE.md:710-731`, `core/src/main/kotlin/dev/androidagent/core/AgentTaskStatus.kt:11-51`.)
- **Bug fixes:** `d969f07c` (accurate retry receipt wording), `dd0a12a3` (stop child descendants cleanly), `c71efb48` (stream child output & wake parents in chat and voice), `ccdcfb06` (schedule voice child updates & respect quiet mode).
- **Rewrites / reverts:** None.

### 2.15 Internal WebView / CDP Browser (`:web`)
- **What it is:** Isolated per-chat WebView browser driven via Chrome DevTools Protocol (`AndroidBrowserHost`, `BrowserSession`, `WebToolGateway`, `page_agent.js`, `WebUrlPolicy`, `BrowserPanel`) with URL allow/block SSRF policy, hit-tested clicks, approval tokens, and chat-folder file upload.
- **Started:** `1611484a` (2026-10-15, PR #136).
- **Evolution:**
  - `9a233b4d` (2026-10-15): Moved browser display from floating overlay window into an in-app `BrowserPanel` with parked hidden WebView.
  - `b1c49a68` (2026-10-29): Added desktop-browser user-agent / viewport mode.
  - `2bd96635` (2026-11-24, PR #171): Added `upload` operation arming chat-folder files as one-shot `FileProvider` URIs behind approval.
- **Bug fixes (unusually dense — 8 fixes + 2 perf out of 14 commits):** `c57ec5ce` + `47ce4ad2` (dismiss panel before phone screen work), `110c5927` (obscured-element hit-test, focused `fill`, ambiguous text, frame-scoped approval, blocked-frame reads, `inputs` action ledger, CDP target-id reconnect, 4-page cap, reserved IPv4/NAT64 block), `22825cef` (parent-frame overlay hit-test, nested label/role approval detection, `approvalToken` mutation check, `fill(submit)` frame focus check, no retry of mutating CDP calls), `4ea778a9` (key WebView frame per chat `pageKey`), `a6be3dd5` (bound DOM readiness wait & trace browser plans), `9833bcce` (exclude navigation paths like `/forms/post` from POST approval), `d88eddda` (batch known-form check & show in one plan), `9fca73d7` (align hit-test coordinates with visual viewport/IME pan, disable smooth-scroll race, read `display:contents`), `ee81c74a` (handle `target=_blank` via throwaway WebView and detect SPA `pushState` back), `be3a7dcb` (do not fail sent action when post-nav settle sees replaced document).
- **Rewrites / reverts:** Floating overlay browser (`1611484a`) replaced same day by in-app `BrowserPanel` (`9a233b4d`). Open gap documented in `8713107e` and `docs/ARCHITECTURE.md:1548-1556`: `shouldOverrideUrlLoading` redirect SSRF check cannot block DNS-rebind on main thread.

### 2.16 Agent UI Panels & Mini-Apps (`show_ui`, `:core`, `:overlay`, `:app`)
- **What it is:** Declarative interactive UI panels emitted by the agent (`show_ui`) in chat or saved onto floating overlay cards, ongoing notifications, and home-screen widgets, with live allowlisted tool taps, sliders, signed local state, and multi-step `steps` routines.
- **Started:** `d7b18f8c` (2026-11-15, PR #163).
- **Evolution (rapid 2-day sprint across PRs #163, #164, #166 — 36+ commits):**
  - `d7b18f8c`: Initial `show_ui` chat cards.
  - `ee074efa`: Live panel actions running a tool directly on tap (initial glowing/rotating border theme).
  - `caf9d1af`: Restyled panels in native `AgentDarkColors`.
  - `b65e2136`: Added live slider block.
  - `0f922b04`: Saved panels with app-drawn approval, `filterTouchesWhenObscured`, and Keystore-signed allowlist.
  - `de1e14cf`: Rendered saved panels on floating overlay card, notification, and pinned home-screen widget.
  - `65912146`, `707beb5d`, `6896d573`: Saved-panel signed local state (lists, counters, timers, notes) turning panels into mini-apps.
  - `959767c3`: Multi-step allowlisted `steps` routines stopping at first failure.
  - `21ef985b`: Integrated blocking `show_ui` forms into the live gate after approvals and questions. Panel replies and live form actions require that gate. The saved-panel path keeps its own approval. (`PROGRESS.md:3-19`, `core/src/main/kotlin/dev/androidagent/core/Contracts.kt:629-639`, `core/src/main/kotlin/dev/androidagent/core/AgentCoordinator.kt:694-706,743-747,838-841`, `0f922b04`.)
- **Bug fixes (6 rounds of Xiaomi QA in one day, 2026-11-16):** `de8f4e5b` (log live reads), `b1f054f3` (install missing `agent-ui` skill), `48f718f5` (free chat on cancelled call), `2535f34a` (status bar & IME insets), `b6d33949` (stop resting orb 90fps redraw), `efc71a1f` (tile op/args clarity, drop slider end dot), `8d7ebf2f` (lock-screen wording), `75bc8d20` + `ca9ba6c5` + `4a109a19` (silent notification channels + startup cleanup), `286014d7` (unify Working/Stop state), `cfd9a9be` (unanswered form "Expired, not sent" receipt), `e60bf7e0` (plain-word local op descriptions), `69b0ddd0` (prevent duplicate pinned widgets), `f2602451` (memoize rows & offload widget/notification builds), `9b53f67a` + `028f1e3e` (show step failure reason & missing-permission prompt), `86593cf5` (dedupe redundant tiles), `00a4bb8f` + `9cc58304` (explicit slider `decimals` + long-title wrap), `1611f0ac` (Hebrew RTL expired receipt), `a189343e` (font-scale overlay redraw).
- **Rewrites / reverts:** Glowing panel aesthetic (`ee074efa`) replaced same day by native theme (`caf9d1af`).

### 2.17 Mike Connect SDK & Host (`:connect-protocol`, `:connect-sdk`, `:connect-sdk-testing`, `:connect-host`, `:samples:connect-clock`)
- **What it is:** Apache-2.0 Android Binder MCP protocol/SDK allowing third-party Android apps to expose bounded tools to Mike (`connected_apps` gateway), with publisher pinning, caller certificate verification, durable idempotency ledger, per-function sealed grants, and a one-switch Connected apps settings screen.
- **Started:** `7057eb12` (2026-10-19, PR #141, 5 new modules).
- **Evolution & fixes:** Delivered as one large reviewed PR (`docs/history/2026-10-18-mike-connect-sdk.md:16-22` records pre-merge review fixes for string RPC vs Binder cancel IDs, Parcel size limits, and preserving deny/ask grants across on/off toggle). No post-merge code fixes yet on `origin/dev`; physical cross-UID verification on hardware remained open (`docs/history/2026-10-18-mike-connect-sdk.md:110-115`).

### 2.18 Workspace, `sessions.db` Schema Evolution, Skills & Prompts (`:workspace`, `app/src/main/assets/agent_stack/`)
- **What it is:** App-private SQLite session store (`LocalSessionStore`), chat folders, `WorkspaceSeeder` copying bundled skills (`app/src/main/assets/agent_stack/skills/*/SKILL.md`) to `$HOME/.agents/skills`, global `$HOME/preferences.json`, and `AGENTS.md` prompt instructions.
- **Started:** `1f93d2da` (2026-09-05); skills & seeder in `6323819d` (2026-09-06).
- **Evolution:**
  - `sessions.db` evolved across ~9 schema versions (v1 → v9 as chats gained model, reasoning, remote computer/cwd, engine kind, per-engine threads, pinned state, approval policy, child parent link).
  - `1642056d`, `1b5918c3`, `ea6f19a7`, `d3d47531` (2026-09-13): Consolidated scattered identity/operating prompts into single homes, retired `RECOVERY.md` and `cards/*.md`, moved `preferences.json` from per-session to global `$HOME/preferences.json`, added `quick-actions` skill.
  - `57366631` (2026-09-30): Seeded skills for Claude as well as Codex.
  - `bf7f5bdb` (2026-10-06): Shared topic-based chat naming across Mike and Codex.
  - `323fa523`: Added phone-owned `$HOME/memory/`, with a bounded Markdown profile, state file, and up to five backups. Shipped `AGENTS.md` guides cross-chat facts to `user_memory`. A filtered nightly or manual job learns from recent chats without creating a drawer chat. (`docs/ARCHITECTURE.md:3-53`, `app/src/main/assets/agent_stack/AGENTS.md:65`.)
- **Bug fixes:** `8757ed8e` (open newer `sessions.db` on downgrade instead of crashing), `ccb348bf` (migrate conflicting parallel-branch v6 schemas into v7 by inspecting existing columns), `b1f054f3` (install forgotten `agent-ui` and `media-output-check` skills; added test checking every asset folder is seeded), `8a511307` (normalize CRLF in asset examples).
- **Rewrites / reverts:** Prompt/skill layout refactored in `1b5918c3`–`ea6f19a7`; `WorkspaceSeeder` gained regression check after forgetting new skill folders (`b1f054f3`).

### 2.19 Multi-Account Vault, Quota Meters, Limit Recovery & Account Connections (`:core`, `:app`)
- **What it is:** Multi-account Codex vault using owner-only files and atomic replacement (`core/src/main/kotlin/dev/androidagent/core/CodexAccountVault.kt:160-192`), top-bar quota ring + Settings > Usage + home-screen `UsageWidget` (Codex, Claude, Antigravity), automatic quota-limit account failover (`LimitRecoveryWiring`), idle window keeper (`UsageWindowKeeper`), and Settings > Account connections.
- **Started:** `3b7dc829` (2026-09-08, first quota readout); `8b7d1e09` (2026-09-09, quota ring); `f04bc20f` (2026-09-22, multi-account vault).
- **Evolution:**
  - `c6660501` (2026-09-23): Home-screen `UsageWidget`; `cbfba2ce` (2026-10-01): added Claude; `78e2b9f1` (2026-11-24): added per-computer Antigravity rolling windows.
  - `b1c49a68` (2026-10-29, PR #148): Added automatic limit recovery (switch account & retry on quota hit) and idle window keeper.
  - `d73de3a7` (2026-11-12, PR #161): Extracted standalone Settings > Account connections after reverting Mike Manager.
  - `ad765e73`, `6cab3300`: Added a saved reset bank per Codex account. The chat usage sheet and Settings show the count and expiries. The switcher and widget show the count. A missing bank keeps the old reading and an explicit empty bank clears it. The live desktop read and focused checks were recorded separately. (`core/src/main/kotlin/dev/androidagent/core/AccountUsageBook.kt:55-79`, `PROGRESS.md:21-37`.)
  - `36e22ce8`: Existing usage-window side starts also refresh a non-live Codex account's bank. With the starter off, that account keeps its last saved reading. Antigravity banks are saved per computer. Phone cache evidence exists, with the visible usage UI and a populated live Antigravity bank still unverified. (`app/src/main/java/dev/androidagent/app/UsageWindowKeeper.kt:175-198`, `app/src/main/java/dev/androidagent/app/AgentApplication.kt:187-196`, `PROGRESS.md:38-55`.)
- **Bug fixes:** `9a642f2b` (stderr crash when switching accounts), `096e0392` (label 5-hour window "5-hour", not "Daily"), `48c3909a` (usage bar labels), `7e02bd70` → `bd9343a9` (Claude usage only from live turns).
- **Rewrites / reverts:** Account connections originally lived inside Mike Manager (`6cad930b`), reverted (`5f60a3bd`), then rebuilt standalone (`d73de3a7`).

### 2.20 Chat UI, Library Drawer, Composer, Onboarding & Settings (`:app`)
- **What it is:** Single-activity Jetpack Compose app (`MainActivity`, `AgentViewModel`, `AndroidAgentScreen`, `ChatComposer`, `ChatTopBar`, `ChatLibraryDrawer`, `AgentSettings`, `OnboardingFlow`, `RichMessage`, `ModelMenu`).
- **Started:** `1f93d2da` (2026-09-05).
- **Evolution:**
  - `3b7dc829` (2026-09-08): Markwon Markdown rendering.
  - `8b7d1e09` (2026-09-09): Settings hub replacing early ad-hoc controls.
  - `043fb57f`, `11322fe6`, `d2b9d4d8` (2026-09-11): New composer, `/` skills/commands menu, orb top bar, folded device actions, Workspace files sheet, per-line RTL.
  - `e955d518`, `a6bdb11c`, `9aa890c2` (2026-09-16): Menu button & chat-steps-aside push drawer.
  - `c4762434` (2026-09-23): Step-by-step `OnboardingFlow`, versioned consent, 4-group Settings restructure.
  - `6ed6fff6`, `ad465e45`, `fbf61449`, `61ab5f11`, `669cfa98`, `bc53e204`, `2221b55e` (2026-09-27–10-01): Four sequential redesigns of the chat library drawer (nested → flat searchable → M3 → device rail with project `+` buttons and blank-chat filtering).
  - `69ef0e14`, `3bd72157` (2026-09-30): Compact model chip menu and 3-tile "Add context" sheet.
  - `49bf3f85`, `5822e6f8`, `b2806776` (2026-10-15–19): Pinned chats & projects tabs on the rail.
  - `8685f2a9` (2026-10-24): Simplified copy actions and full-screen text selection.
  - `b9ea1510` (2026-10-27): Chat context-size meter with details & Compact.
  - `be34e4d6` (2026-11-11): Per-chat permission selector.
  - `21ef985b`: Chat cards and child rows use the shared live gate for user actions. (`app/src/main/java/dev/androidagent/app/ui/AndroidAgentScreen.kt:290-291,395-410`, `app/src/main/java/dev/androidagent/app/ui/ChildAgents.kt:46-56,82-86`, `PROGRESS.md:3-10`.)
  - `323fa523`: Added Settings > How Mike works > Memory, with a master switch, Markdown edit/save/revert/clear, nightly switch and hour, status, manual update, and backup restore. Clear and restore ask for confirmation. (`app/src/main/java/dev/androidagent/app/ui/AgentSettings.kt:331-339,549`, `app/src/main/java/dev/androidagent/app/ui/MemorySettings.kt:180-247,258-380`.)
- **Bug fixes:** `c2f1afc5` (escape `U+FEFF` for lint), `c549f2f3` (streaming scroll jumps), `b249f43f` (`TextDirection.Content` on RTL phones), `a46b9bcb` + `c03f6b72` (folded activity & working line stability), `906e5857` + `eb094afe` ("Add a computer" entry), `c35fa525` (loading indicator when opening saved chats), `6f6b3a91` (UI latency fixes), `7d12b65c` (`FlowRow` wrapping composer chips), `2535f34a` (status bar & keyboard insets), `b6d33949` (stop resting orb 90fps redraw), `286014d7` (single Working/Stop state), `f2602451` (memoize chat rows & stop redundant recompositions).
- **Rewrites / reverts:** Chat library drawer rewritten 4 times (`28dc9303` → `6ed6fff6` → `ad465e45` → `fbf61449`); cascade drawer animation (`a6bdb11c`) replaced same day (`9aa890c2`); empty-chat account chips (`4d93cdda`) removed next day (`d474ecf3`); Mike robot top bar (`21e74a9c`..`ddc47792`) reverted (`989d5f36`).

### 2.21 Build, CI, Licensing, In-App Updater & Agent Governance (`.github/`, `tools/`, `.agents/skills/`)
- **What it is:** Gradle build, GitHub Actions CI + dev-nightly builds, in-app GitHub Releases updater, AGPL-3.0 licensing, and agent governance skills (`repo-structure-guard`, `worktree-lifecycle`, `phone-apk-delivery`, `repo-maintenance`, `commit-signoff`).
- **Started:** `1c1465d8` (2026-09-05); updater `e50d9063` (2026-09-06).
- **Evolution:**
  - `f4085048`, `54075d63` (2026-09-09): Public repo readiness & `repo-structure-guard`.
  - `059a2f58` (2026-09-15): Relicensed to AGPL-3.0 with commercial option.
  - `652da669`, `de7e901d` (2026-09-21): Scheduled dev-nightly workflow (versionCode 1000+).
  - `6924e985` (2026-09-26): Hardened updater to check package name, signing cert, and `versionCode`.
  - `ff5729f7`, `4cc4b7c2`, `12ca097b` (2026-10-20–23): Worktree lifecycle skill, deduplicated push+PR CI triggers (eliminated ~38% redundant CI runs, `docs/history/maintenance-ci-2026-10-23.md:28`), deterministic virtual-clock timeout test.
- **Bug fixes:** `f8e88fa7` (clear lint errors), `d91ab410` + `b36ae573` + `26ac80a3` (stop installing removed Android SDK `tools` package), `d2dfc2b2` + `6c3a3482` (distinguish dev launcher icon with small DEV badge), `cc8e7076` (raise dev versionCode above existing nightly installs).

---

## 3. Churn Table — Where the Design Hurt Most

Counts use the 405 non-merge commits reachable from `3a6143a1`, including root `1c1465d8`. Module and file counts use changed paths. Feature rows group overlapping work. **Churn = `fix` + `refactor` + `perf` + `revert`** (a commit touching multiple areas/modules is counted in each).

### 3.1 Churn by Feature Area

| Feature Area | Total | `feat` | `fix` | `refactor` | `perf` | `revert` | Churn | Churn / Total | Why it hurt |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| **Core coordinator, runs & contracts** | 143 | 76 | 49 | 8 | 1 | 2 | **60** | 42% | Every new engine, tool, concurrency rule, and UI state mutated `AgentCoordinator` and `Contracts` directly; retrofitting parallel runs, engine switching, and approvals caused race bugs. |
| **Chat UI, drawer & settings** | 139 | 83 | 45 | 2 | 1 | 3 | **51** | 37% | `AgentViewModel` and `AndroidAgentScreen` absorbed every feature's state; drawer redesigned 4 times; split state derivations caused mismatched Working/Stop indicators and 90fps idle jank. |
| **Codex engine & runtime** | 64 | 28 | 23 | 3 | 1 | 2 | **29** | 45% | Undocumented app-server behaviors (missing rollout, static `dynamicTools` on resume, `willRetry`, stderr interruption, helper binary patching for release APKs). |
| **Remote computers & SSH** | 70 | 35 | 23 | 4 | 0 | 1 | **28** | 40% | Windows OpenSSH job-object kills, SSH stdin stalls, PowerShell code pages, Tailscale SSH interception, stale relay ownership, and cross-restart process tracking. |
| **Claude engine & MCP loopback** | 48 | 22 | 22 | 1 | 0 | 1 | **24** | 50% | `SIGKILL` stop races, null `get_usage`, autonomous background wake cycles, late-steer turn ownership, competing OAuth refresh, synthetic `"No response requested."` output, token/quota overhead. |
| **Agent UI panels & mini-apps** | 46 | 19 | 21 | 0 | 1 | 0 | **22** | 48% | Shipped 4 layers in 2 days (chat cards → live taps → 3 OS surfaces → stateful mini-apps), triggering 6 rapid QA fix rounds on Xiaomi (channels, insets, RTL, decimals, permissions, redraws). |
| **Build, CI, tooling & release** | 55 | 21 | 18 | 0 | 2 | 0 | **20** | 36% | Binary staging/patching (`lib*.so`), pinned CA/musl upstream drift, Android SDK `tools` removal, dev/prod `versionCode` collisions, flaky real-time test, duplicate CI runs. |
| **Device tools, intents & workflows** | 34 | 13 | 11 | 6 | 1 | 1 | **19** | 56% | OEM variance (Auto-Rotate thaw, warm-task intent extras, view IDs), `read_ui` truncation, approval-return focus loss, and tool-gateway refactoring across ADB/a11y/intents. |
| **Accessibility backend** | 28 | 10 | 13 | 3 | 0 | 1 | **17** | 61% | Highest fix ratio among core modules: silent `ACTION_SET_TEXT` no-ops, non-clickable child labels, Settings hiding overlays, `open_app` timing, Android 13+ restricted settings, instrumentation blindness. |
| **Internal browser (`:web`)** | 14 | 4 | 8 | 0 | 2 | 0 | **10** | **71%** | Highest churn ratio in the repo: WebView/CDP hit-testing vs IME viewport, obscured covers, cross-frame approvals, SPA `pushState`, `target=_blank`, action uncertainty ledger, overlay→panel rewrite. |
| **Runtime staging, proxy & updates** | 25 | 11 | 10 | 0 | 0 | 0 | **10** | 40% | Release APK extraction (`lib*.so`), musl DNS proxy denials, CA bundle & Alpine package drift, Claude binary cache/upgrade safety. |
| **Workspace, sessions & memory** | 33 | 21 | 7 | 2 | 0 | 1 | **10** | 30% | Parallel branches collided on `sessions.db` v6; downgrade crashes; forgotten skill folder registrations; CRLF line endings. |
| **Floating overlay & notifications** | 20 | 12 | 5 | 0 | 0 | 1 | **6** | 30% | Settings hiding `TYPE_APPLICATION_OVERLAY`, immutable Android notification channels, font-scale redraws, hiding from screenshots. |
| **Voice & Digital Assistant** | 16 | 7 | 5 | 0 | 0 | 1 | **6** | 38% | WebSocket → WebRTC V3 rewrite, Xiaomi muted-track audio stall, untrusted `AssistStructure` quoting, child-update voice scheduling. |
| **Antigravity engine & ACP** | 9 | 4 | 3 | 1 | 0 | 0 | **4** | 44% | 13.1 KB eager MCP schema limit, tab-separated model CLI output, ACP `writeLock` deadlock, cold-start latency fixed via warm peers. |
| **Mike Manager (reverted)** | 10 | 4 | 2 | 0 | 0 | 2 | **4** | 40% | Large cross-cutting addition (9,299 lines, 70 files) touched core/UI/app globally and had to be completely backed out + cleaned up. |
| **Jev UI engine (reverted)** | 6 | 3 | 2 | 0 | 0 | 1 | **3** | 50% | Prematurely merged directly onto `dev`, then reverted. |

### 3.2 Churn by Gradle Module

| Module | Total | `feat` | `fix` | `refactor` | `perf` | `revert` | Churn |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `:app` | 215 | 111 | 78 | 5 | 4 | 3 | **90** |
| `:core` | 143 | 76 | 49 | 8 | 1 | 2 | **60** |
| `:remote` | 70 | 35 | 23 | 4 | 0 | 1 | **28** |
| `:engine-codex` | 53 | 26 | 19 | 2 | 1 | 2 | **24** |
| `:device-tools` | 34 | 13 | 11 | 6 | 1 | 1 | **19** |
| `tools/` | 32 | 11 | 16 | 0 | 2 | 0 | **18** |
| `:a11y` | 28 | 10 | 13 | 3 | 0 | 1 | **17** |
| `:engine-claude` | 30 | 14 | 14 | 1 | 0 | 1 | **16** |
| `:workspace` | 33 | 21 | 7 | 2 | 0 | 1 | **10** |
| `:web` | 14 | 4 | 8 | 0 | 2 | 0 | **10** |
| `:runtime` | 21 | 10 | 9 | 0 | 0 | 0 | **9** |
| `:overlay` | 20 | 12 | 5 | 0 | 0 | 1 | **6** |
| `:voice` | 12 | 6 | 4 | 0 | 0 | 0 | **4** |
| `:automations` | 11 | 9 | 1 | 0 | 0 | 1 | **2** |
| `:adb` | 6 | 4 | 1 | 0 | 0 | 0 | **1** |
| `:mcp-loopback`, `:connect-*`, `:samples:connect-clock` | 1 each | 1 each | 0 | 0 | 0 | 0 | **0** |

### 3.3 Top 15 Hotspot Code Files (God-Object & Coupling Map)

Excluding documentation (`PROGRESS.md`, `docs/ARCHITECTURE.md`, `CHANGELOG.md`, `README.md`) and `version.properties`:

| Rank | File | Total commits | Churn (`fix+ref+perf+rev`) | Architectural bottleneck revealed |
| --- | --- | ---: | ---: | --- |
| 1 | `app/.../AgentViewModel.kt` | **90** | **25** (21 fix, 2 ref, 2 rev) | God ViewModel: every feature added fields, state derivations, and callbacks here. |
| 2 | `core/.../AgentCoordinator.kt` | **65** | **24** (18 fix, 3 ref, 1 perf, 2 rev) | God Coordinator: runs, approvals, handoffs, panels, subagents, and recovery converged in one class. |
| 3 | `core/.../Contracts.kt` | **59** | **22** (17 fix, 2 ref, 1 perf, 2 rev) | Monolithic shared DTO/event file touched by nearly every PR. |
| 4 | `engine-codex/.../CodexEngine.kt` | **50** | **22** (18 fix, 2 ref, 1 perf, 1 rev) | Protocol quirks + runtime lifecycle + tool registration packed into one engine file. |
| 5 | `app/.../AgentApplication.kt` | **73** | **19** (13 fix, 3 ref, 1 perf, 2 rev) | Manual DI graph: every module addition required rewiring construction order here (even overlay-before-gateway bugs, `ca16a4d6`). |
| 6 | `app/.../ui/AndroidAgentScreen.kt` | **65** | **17** (15 fix, 1 perf, 1 rev) | Monolithic root screen handling chat, panels, approvals, browser, drawers, and voice transitions. |
| 7 | `a11y/.../A11yDeviceTools.kt` | **26** | **16** (12 fix, 3 ref, 1 rev) | Android accessibility API quirks and OEM workarounds accumulated incrementally. |
| 8 | `device-tools/.../AndroidDeviceTools.kt` | **24** | **15** (7 fix, 6 ref, 1 perf, 1 rev) | ADB + intent + workflow + safety guards repeatedly refactored as backends evolved. |
| 9 | `remote/.../RemoteHub.kt` | **38** | **14** (13 fix, 1 ref) | Single hub mixing SSH transport, relays, Codex/Claude/Antigravity lifecycles, token exchange, and usage polling. |
| 10 | `app/.../ui/AgentUiModels.kt` | **66** | **13** (10 fix, 1 ref, 2 rev) | Flat UI state snapshot extended by every feature PR. |
| 11 | `app/.../MainActivity.kt` | **62** | **13** (11 fix, 2 rev) | Activity intents, permissions, share targets, assistant entry, shortcuts, and overlays all wired directly here. |
| 12 | `app/src/main/assets/agent_stack/AGENTS.md` | **30** | **11** (6 fix, 2 ref, 2 perf, 1 rev) | Prompt text drifted against code capabilities whenever tools changed. |
| 13 | `engine-claude/.../ClaudeCodeEngine.kt` | **22** | **11** (10 fix, 1 rev) | Stream-json cycle lifecycle, background wakes, steering, and process restart races. |
| 14 | `remote/.../RoutingAgentEngine.kt` | **26** | **10** (9 fix, 1 rev) | Engine/location routing logic grew ad-hoc branches per engine until `EngineKind.capabilities` (`df447462`). |
| 15 | `app/src/main/assets/agent_stack/skills/device-automation/SKILL.md` | **21** | **10** (8 fix, 1 ref, 1 perf) | Agent skill instructions repeatedly patched after real-phone device-control failures. |

Also notable for extreme churn density: `core/.../UiObservation.kt` (9 churn / 12 total = 75%), `web/.../BrowserSession.kt` (7 churn / 10 total = 70%), `app/.../ui/ChatLibraryDrawer.kt` (8 churn / 19 total = 42%), and `app/.../ui/AgentSettings.kt` (26 total commits — nearly every feature appended its own settings block).

---

## 4. Reverted, Abandoned, or Superseded Work

### 4.1 Whole-Feature Reverts

| Feature | Added in | Reverted in | Why (from commit messages / docs) |
| --- | --- | --- | --- |
| **Jev local UI action engine** | `58e2f240`, `6081782e`, `9bf37672`, `287946b0`, `2d47543a` (2026-09-21–22) | `ea25af53` / PR #86 (2026-09-23) | Merged prematurely onto `dev`; commit message states it did not belong on `dev` yet and belonged back on its review PR (#78). |
| **Mike Manager / Task Board / Personal Assistant & Robot Top Bar** | `6cad930b` / PR #149 (2026-10-29, 9,299 insertions across 70 files) + `21e74a9c`, `bfff1793`, `ddc47792` / PR #157 (2026-11-08–09) | `989d5f36`, `5f60a3bd`, `fbe9021f`, `c73cc8ff` / PR #160 (2026-11-12, 9,290+ deletions) | Owner decided to move Mike Manager and its robot top bar off `dev` onto `side/mike-manager` so regular Mike stays clean (`c73cc8ff`, `PROGRESS.md`). Only regular Account connections were re-introduced standalone (`d73de3a7` / PR #161). |

### 4.2 Abandoned or Superseded Designs Inside Surviving Features

| Old design | Introduced | Replaced / dropped in | Why |
| --- | --- | --- | --- |
| WebSocket realtime voice transport | `bb9d555a` (2026-09-06) | `00df26c5`, `c633a777` (2026-09-07) | WebRTC V3 (`quicksilver=v2`) became the default entry. The optional WebSocket path remains. See §2.11. |
| `uiautomator dump /dev/tty` fast path | `83811038` (2026-09-07) | `febb883d` (2026-09-07) | Exited 0 with empty stdout after ~2.2s on real Android devices, breaking `read_ui`. |
| `monkey` for launching apps | `1f93d2da` (2026-09-05) | `3b7dc829` (2026-09-08) | `monkey` had side effects and unreliable launch behavior; replaced by explicit `am start` / launcher intents. |
| Hard-coded `/` slash-skill suggestion list | `b318974a` (2026-09-06) | `c4e39905`, `11322fe6` (2026-09-07–11) | Drifted from installed skills; replaced by engine `skills/list` catalog + dynamic `/` & `$` menu (`AGENTS.md:18`). |
| Bundled `RECOVERY.md`, `cards/*.md`, per-session `preferences.json` | `6323819d` (2026-09-06) | `1642056d`, `1b5918c3`, `ea6f19a7` (2026-09-13) | Fragmented prompt instructions caused contradictions (e.g., telling agent it needed ADB when a11y was active); replaced by single-home `AGENTS.md`, global `$HOME/preferences.json`, and 3 clean skills. |
| Bundled OEM workflows (`wireless-debugging`, `airplane-mode`) | PR #66 draft (2026-09-14) | Removed inside `41243c9c` (2026-09-14) | OEM Settings view IDs differ across phones (`android:id/input` on Xiaomi vs `android:id/search_src_text` on AOSP), so hard-coded UI workflows broke across devices. |
| Literal step-list `run_workflow` / `save_workflow` | `a8abbd14` (2026-09-08) | `41243c9c` (2026-09-14), `53b2fd38` (2026-09-16) | Brittle compared to declarative `workflow_runner` (with intents/params) and ad-hoc `act_plan`; retained only as legacy fallback. |
| Drawer staggered cascade animation | `a6bdb11c` (2026-09-16) | `9aa890c2` (2026-09-16) | Replaced same day with chat-steps-aside push transition. |
| Nested PC/project drawer → flat list → M3 list | `28dc9303` → `6ed6fff6` → `ad465e45` | `fbf61449` (2026-09-28) | Iterated 4 times to handle phone + multiple computers + pinned tabs cleanly via a left device rail. |
| Separate `push_file`, `pull_file`, `copy_to_phone` tools + `install_apk` auto-copying | `28dc9303`, `c4b9f43a` | `66ed8f56`, `eeb8b49d` (2026-09-28) | Retrying `install_apk` re-copied 300 MB over SSH; 3 overlapping tools confused the model; replaced by one `copy_file(from, to, replace)` across `FilePlace`s. |
| Raw SSH exec stdio relay on Windows | `5206e6d8` (2026-09-24) | `e81300c7`, `c0052f11` (2026-10-14) | Windows OpenSSH kill-on-close job object terminated relays and exec stdin stalled; replaced by breakaway broker + SSH `direct-tcpip` loopback tunnel. |
| Single-chat-at-a-time phone run cap | `1f93d2da` (2026-09-05) | `ab4c0525`, `95b352d8` (2026-10-01) | Blocked computer/background chats unnecessarily; replaced by uncapped `AgentRuns` + screen-only `DeviceLease`. |
| No-message Claude `get_usage` probe | `7e02bd70` (2026-09-30) | `bd9343a9` (2026-09-30) | Device test proved Claude CLI returns `rate_limits: null` until a real turn runs; usage now updates passively from live chats. |
| Empty-chat engine/account toggle chips | `4d93cdda` (2026-09-30) | `d474ecf3` (2026-10-01) | Redundant once Codex and Claude models shared the single model picker menu (`afd21e86`). |
| Text-summary-only `ChatHandoff` on engine switch | `e0c5957f` (2026-10-01) | `5d7cd70f`, `96bb7fa7` (2026-11-08) | Upgraded to native history seeding (`thread/inject_items` for Codex, `.jsonl` transcript append for Claude), keeping text summary as fallback. |
| Floating overlay window for internal browser | `1611484a` (2026-10-15) | `9a233b4d` (2026-10-15) | Moved the user-facing browser to an in-app `BrowserPanel`. Background hosting still uses an overlay window when available (`web/src/main/kotlin/dev/androidagent/web/AndroidBrowserHost.kt:164-237`). |
| Glowing/rotating border look for `show_ui` panels | `ee074efa` (2026-11-15) | `caf9d1af` (2026-11-15) | Replaced same day by native `AgentDarkColors` Material styling. |
| Policy against reading notifications / direct SMS & calls; dormant `place` triggers | `e7a4d162`, `2c153063` (2026-09-15) | `3cf03c78`, `e290c36c` (2026-11-15) | Owner explicitly requested deep device control (with runtime permissions & approvals) and Play-Services-free `LocationManager` place triggers. |
| "Never write to `CLAUDE_CONFIG_DIR`" rule | `014e1161` (2026-09-30) | `96bb7fa7` (2026-11-08) | Narrowed at owner's decision to sign-in/config files only so Mike can seed Claude project `.jsonl` transcripts on engine switch. |

## Corrections

- Clarified the Codex vault, WebSocket adapter and browser overlay. Corrected the Accessibility instrumentation scope and noted the automation profile tests. See §§2.6, 2.9, 2.11, 2.19 and 4.2.

- Recounted branch, module and hotspot commits. Classified `6b1e2b71` as `release` and clarified the counting range.
