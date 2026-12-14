# 08. Target architecture

Compare this target with the [live module map](../MODULES.md). The current Windows app uses a node contract and JVM store. The proposed desktop host has a separate role. This is the design for the rebuilt Mike app. Current-app evidence is from `21ef985b`. Feature IDs come from [05](05-product-spec.md). Use [06](06-settings-and-ux.md) for screens and [07](07-constraints.md) for implementation limits. During the side-by-side period it runs under a temporary identity with its own storage and authorities. The final release updates current Mike in place under the current IDs and signer, migrates its stores and keeps its component names, as in 05 and the [build plan](10-build-plan.md#app-identity-and-repo). (`app/build.gradle.kts:9-29`, `app/src/main/AndroidManifest.xml:69,166-177`, `docs/rebuild/05-product-spec.md:5-9`.)

## Modules and dependency rules

An arrow means a Gradle project dependency. Each module between `app` and `contracts` can depend only on `contracts`. Runtime calls between modules use typed ports injected by `app`. Define narrow caller-owned ports for single-owner use cases. Put shared wire-neutral types in packages by domain in `contracts`. Keep Android widgets, DB models, provider JSON and feature implementation out of it. Tests may use fakes for any injected port. Keep `contracts`, the engine adapters' protocol code and `host-protocol` plain JVM with no Android dependency, so the desktop host can reuse them. `host-protocol` is the one shared library besides `contracts`: only `transports` and `desktop-host` depend on it.

Put each feature's wiring beside its app binding. The composition root collects typed lists of tool handlers, settings items, routes, engine and transport factories, and due-work sources. It verifies unique IDs and required bindings at startup. Each feature adds to its own lists. A new module needs one binding and a build dependency. The global run reducer, Settings renderer and protocol adapters stay independent of individual feature IDs. (`docs/rebuild/04-problems.md:7-16,30-53`, `docs/rebuild/07-constraints.md:85,126`.)

```mermaid
flowchart TD
  App[app]
  Core[contracts]
  App --> Control[session · tool-gateway · accounts]
  App --> Data[storage · settings]
  App --> Views[ui]
  App --> Engine[engine-codex · engine-claude · engine-antigravity]
  App --> Links[runtime · transports · connect]
  Links -. transports only .-> HostProto[host-protocol]
  Host[desktop-host] --> HostProto
  Host -. protocol code only .-> Engine
  HostProto --> Core
  App --> Features[device · browser · voice · automations · panels · workflows]
  Control --> Core
  Data --> Core
  Views --> Core
  Engine --> Core
  Links --> Core
  Features --> Core
  App --> Core
```

| Module | Owns |
| --- | --- |
| [app](specs/app.md) | App identity and packaging, dependency wiring, navigation and Android entry points. Hosts the foreground services, floating controls, notifications, widgets and assistant UI. Binds memory scheduling and provider selection. |
| [contracts](specs/contracts.md) | Shared IDs, typed errors, run views, engine and tool ports, and transport capability types. |
| [session](specs/session.md) | Chat and run reducer, one turn builder, transcript ordering, handoff, queue, child lifecycle and Stop scope. Provides a bounded transcript read for memory. |
| [tool-gateway](specs/tool-gateway.md) | Registry, permissions, approval and answer broker, live permits, screen lease, dispatch, receipts and the scoped `user_memory` tool. |
| [accounts](specs/accounts.md) | Consent-aware account operations, vault, catalogs, usage and reset-bank policy, limit recovery and opt-in window starter. |
| [storage](specs/storage.md) | Record and file backends, schema migration, scoped paths, transfer staging, workspace seed and private memory persistence. |
| [settings](specs/settings.md) | One settings catalog, editor binding and route allowlist. Feature stores own the values. |
| [ui](specs/ui.md) | Compose feature screens, shared design system and projection into small screen states. |
| [engine-codex](specs/engine-codex.md) | App-server events, account protocol, tools, native history, skills, Plan, compact and steer. |
| [engine-claude](specs/engine-claude.md) | Stream-json, CLI skills/commands, auth and native history, MCP mapping and background-cycle facts. |
| [engine-antigravity](specs/engine-antigravity.md) | Computer ACP, model/usage reads, bounded warm peer and tool schema mapping. |
| [runtime](specs/runtime.md) | Local binaries and process launch, Claude and APK update preparation, CONNECT proxy. |
| [transports](specs/transports.md) | Local process and computer SSH links, the desktop host link, host identity, relay, ownership, SFTP and Desktop handoff. |
| [host-protocol](specs/desktop-host.md#public-api) | Plain-JVM frames, pairing and pinned keys shared by the phone transport and the desktop host. Depends only on `contracts`. |
| [desktop-host](specs/desktop-host.md) | Separate Kotlin/JVM app for Windows and Linux, not part of the APK. Pairing, run table, engine supervision, files, engine install and desktop tools. Reuses `contracts`, `host-protocol` and the engine adapters' protocol code. |
| [connect](specs/connect.md) | Android provider discovery, trust, SDK wire compatibility and capability calls. |
| [device](specs/device.md) | Android capability APIs, Accessibility/self-ADB backends and phone action handlers. |
| [browser](specs/browser.md) | Per-chat WebView, CDP, browser input and URL/upload safety. |
| [voice](specs/voice.md) | Audio capture and playback, realtime protocol, voice facts and local mute. |
| [automations](specs/automations.md) | Standing rules, triggers, conditions, scheduling, dedup and dispatch into the run path. |
| [panels](specs/panels.md) | Panel schema, requests and replies, saved state and per-surface action rules. |
| [workflows](specs/workflows.md) | Bounded plans, saved workflows, app knowledge and step receipts. |

The app modules above are the rebuild graph. The existing Mike Connect protocol, published SDK, testing support and sample app keep their compatibility boundary. Reuse or reference those artifacts from `connect` and its tests. They are separate from the app module graph. (`settings.gradle.kts:7-9`, `docs/ARCHITECTURE.md:842-889`.)

**Assumption:** Apply [P22](05-product-spec.md#p22-personal-memory-across-chats) across these modules without a new Gradle module. Keep profile, settings, run status and backups behind `storage`. Engine and Voice adapters own context delivery, `tool-gateway` owns admission, and `app` binds the digest and due work. Keep reset-bank rules in `accounts`; engine adapters parse the provider response. (`docs/ARCHITECTURE.md:3-53`, `core/src/main/kotlin/dev/androidagent/core/AccountUsageBook.kt:55-80`, `323fa523`, `36e22ce8`.)

| Keep from Mike | Change in the rebuild and why |
| --- | --- |
| Engine owns wire parsing. A chat can change engine between turns. | Type every event, reply and review before it crosses the adapter. Keep engine/host choices in the turn builder and registry. The old approval UI decodes provider fields and has multiple choice paths. (`AGENTS.md:16-18`, `docs/rebuild/04-problems.md:9-16,23-27,46-53`.) |
| Parallel chats, one screen lease, early Stop fence and a shared live gate. | One reducer and one projection for chat, overlay, notifications, child status, voice and background cycles. Keep orchestration, tool safety and storage in their own owners. Preserve the live-gate behavior across surfaces. (`docs/ARCHITECTURE.md:710-731,2055-2130,4140-4177`, `docs/STATE_MACHINES.md:62-81`.) |
| Device gateway, verified Android operations, scoped approvals. | Register every exposed tool once. Feed all engine, MCP, voice and rule calls into the same dispatch and approval path. Current wrappers duplicate policy and remote Claude missed a browser upload review. (`AGENTS.md:17`, `docs/rebuild/04-problems.md:7-15`, `PROGRESS.md:218-225`.) |
| App-private workspaces and narrowly scoped Android capabilities. | Give each record one writer and a typed mutation API. Track dispatch and receipts durably. Separate session data from credentials and OS grant state. (`docs/rebuild/03-inventory.md:211-234`, `docs/ARCHITECTURE.md:1213-1222,2828-2930`.) |
| Reused native setup, UI design and published Connect capabilities. | Use one settings registry and shared widgets/review models. Keep Connect package/signer trust explicit. (`docs/rebuild/04-problems.md:30-53`, `docs/rebuild/06-settings-and-ux.md:5-49`, `docs/ARCHITECTURE.md:842-889`.) |

## Run and session state

Each chat has one logical reducer in `session`. It owns one active run at a time. Separate chats can run in parallel. Every accepted run has a fresh `RunKey(chatId, runId, generation)`, immutable route and picked inputs. Voice, child, scheduled and engine background entry points submit to that same owner. Transport, audio and Android grants keep their own state owners and feed typed observations into the run. Use scoped input/operation IDs to make duplicate events safe. Follow the one-app-at-a-time screen control assumption in 07 during side-by-side tests. (`AGENTS.md:17`, `docs/ARCHITECTURE.md:2055-2130,4140-4177`, `docs/STATE_MACHINES.md:11-42,161-172`, `docs/rebuild/05-product-spec.md:67-80`, `docs/rebuild/07-constraints.md:53`.)

Keep phase, activity, keyed waits and typed outcome separate. The reducer can hold several waits; resolving one removes only its key. Project one live wait for display in this order: approval, question, blocking panel. A stopping or ended run has no live wait. In a group, use the source's live wait first, then the oldest eligible child's. Hide child actions when the source is stopping. Use this projection across surfaces and derive Stop scope and allowed actions from the current key and fence. A retained receipt can outlive its run. (`core/src/main/kotlin/dev/androidagent/core/Contracts.kt:587-639`, `core/src/main/kotlin/dev/androidagent/core/AgentRuns.kt:130-151,184-188,334-353`, `docs/STATE_MACHINES.md:62-81`.)

| From | Event and guard | To | Effects |
| --- | --- | --- | --- |
| Idle or terminal | Submit, eligible queue item, approved recovery, child, scheduled or background wake. Check consent, source, generation, route and workspace. | Starting | Save accepted input and dispatch identity. Acquire foreground support as needed. Open or attach to engine link. |
| Starting | Engine starts this run; live generation matches. | Active / Thinking | Save native thread link and start stream. |
| Starting or Active | Retry or disconnect; trusted reconnect possible. | Same phase + Reconnect wait | Pause dispatch on the broken link. Discard stale stream epochs and wait replies. Reattach by identity and recover event cursor. Keep the same run and do not restart an uncertain write. |
| Active | Tool call, screen contention or review request admitted. | Active + tool activity and/or keyed wait | Validate, await lease or answer, then dispatch with a live permit. Show visible control and wait reason as applicable. |
| Active | Wait resolved or tool completes. | Active, remove matching wait or activity | Return one reply; retain receipt and release per-call lease. Keep a screen lease to turn exit. |
| Active | Steer supported and delivered to this run. | Active | Save delivered input once. If delivery was definitely refused or lost to a turn boundary, queue per user intent. If delivery is uncertain, verify first. |
| Any live phase | Queue input | Same phase + queue change | Save up to 32 pending items with frozen inputs. Surface Full instead of dropping an item. |
| Starting or Active | Limit stops the engine | Limit wait | End the provider attempt and release its resources. Offer retry, wait, switch or dismiss. Start a fresh run on an accepted continuation with a generation check. |
| Limit wait | Dismiss, or accepted recovery becomes ineligible | Failed (limit) | Disarm the old due work. Keep the reason and transcript with the originating run. |
| Starting or Active | Provider ends and correlated results are settled | Completed, Failed or Outcome unknown | Commit final text once, reconcile tool receipts, clear waits, release screen and resources, then dispatch the eligible queue item. |
| Any live phase or Limit wait | Chat Stop, Stop all, task removed or consent withdrawn | Stopping | Atomically fence scope and descendants, hold queued work, revoke pending answers/recovery and local dispatch, stop audio, then signal provider and transport. |
| Stopping | Local path quiescent; interrupt confirmation pending | Stop pending | Release cleared local resources. Retain the fence while recording the known receipts and waiting for the provider outcome. |
| Stopping or Stop pending | Confirmed interruption, or timeout/owner lost | Stopped or Outcome unknown | Keep the old generation revoked. Allow a new explicit turn when route ownership is safe. Hold earlier queued items until explicit resume. Repeated Stop is safe. |
| Restored process | Last run lacks a locally verified terminal event | Active + Reconnect wait or Outcome unknown | Reattach only to a verified retained owner. Otherwise mark interrupted/unknown. Restore earlier queued items paused and never redispatch a pending write. |

Late events with old keys cannot start work, change an active run, or reopen waits. A late stop acknowledgment can update only its own stop record. The projection distinguishes Stop pending from an unknown outcome. Confirmation and side-effect receipts answer separate questions. Record known dispatch without read-back as unverified. Reserve Unknown for an outcome that cannot be established after possible handoff. Unknown takes precedence in child status and requires inspection before replacement. Keep legacy receipt/status spellings, including phone `stopping` and computer `cancelling`. (`core/src/main/kotlin/dev/androidagent/core/AgentRuns.kt:264-331`, `core/src/main/kotlin/dev/androidagent/core/AgentTaskStatus.kt:11-51`, `core/src/main/kotlin/dev/androidagent/core/SessionAgents.kt:24-55,345-374`, `remote/src/main/kotlin/dev/androidagent/remote/ComputerTasks.kt:14-66,299-317`, `core/src/main/kotlin/dev/androidagent/core/SessionRunQueue.kt:65-80,133-220`.)

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Starting: accepted input
    Starting --> Active: engine started
    Active --> Active: stream, tools, waits, steer
    Starting --> Starting: retry or reconnect
    Active --> LimitWait: quota exhausted
    LimitWait --> Starting: accepted continuation
    LimitWait --> Failed: dismiss or recovery fails
    Starting --> LimitWait: quota exhausted during start
    Starting --> Completed: settled finish before start notice
    Starting --> Failed: start failed
    Active --> Completed: settled finish
    Active --> Failed: settled error
    Starting --> OutcomeUnknown: cannot establish outcome
    Active --> OutcomeUnknown: cannot establish outcome
    Starting --> Stopping: fence
    Active --> Stopping: fence
    LimitWait --> Stopping: fence
    Stopping --> StopPending: awaiting confirmation
    Stopping --> Stopped: confirmed
    Stopping --> OutcomeUnknown: owner lost
    StopPending --> Stopped: confirmed
    StopPending --> OutcomeUnknown: confirmation unavailable
    Completed --> Starting: next eligible input
    Failed --> Starting: next eligible input
    Stopped --> Starting: safe explicit input or resumed queue
    OutcomeUnknown --> Starting: verified safe continuation
```

## UI and settings

- **Unidirectional data flow.** A small screen intent goes to a feature state holder. It validates and calls a typed command. The feature publishes immutable state from its store plus the shared run projection. The UI renders and sends the next intent. Ephemeral focus, expanded rows and scroll live with the screen. Collect flows with the host lifecycle. Route notification/overlay/widget actions through the same typed intent handler with fresh ID checks. (`docs/rebuild/06-settings-and-ux.md:67-152`, `docs/rebuild/04-problems.md:17-28,39-53`.)
- **Shared components.** Use the complete Material 3 scheme, whole composer chips, one scroll owner, Hebrew/English content direction, and one display-safe review model. Native Android surfaces adapt the same status, permitted actions and labels. Stop is chat-scoped in Chat and explicitly Stop all on aggregate surfaces. (`docs/rebuild/06-settings-and-ux.md:92-152`, `AGENTS.md:17`.)
- **One settings registry.** A feature contributes a stable setting or destination ID, group, scope, owner, type, default, validation, editor, resources, availability and allowed entry points. The registry verifies them at startup and builds the lists and deep links. A feature exposes a typed read/write binding. A settings change is an intent to that owner. Security grants use trusted review. Generated panels can open only explicitly allowed destinations. Preserve the definitions and scoped editors in [06](06-settings-and-ux.md#settings). Memory is a dedicated editor under How Mike works. Usage bank values come from the usage read model. (`app/src/main/java/dev/androidagent/app/ui/AgentSettings.kt:135-195,331-339,531-594,1315-1319`, `app/src/main/java/dev/androidagent/app/ui/MemorySettings.kt:180-247,258-380`.)

```mermaid
flowchart LR
  Intent[Typed user intent] --> Owner[Feature state holder]
  Owner --> Command[Validated domain command]
  Command --> Store[Owner state and records]
  Store --> Projection[Screen projection]
  Run[Shared run projection] --> Projection
  Projection --> Render[Render UI]
  Render --> Intent
```

## Tools, approvals and Stop

1. The catalog validates stable names, versioned schemas and operation policy. The resolved route gets a capability-filtered catalog and engine-specific schema encoding. Register phone, browser, Connect, chat, workflow, rule and memory tools through contributions. `user_memory` uses the live run fence with no screen lease or device backend. Engine-native actions stay on their engine protocol and enter the same typed review broker when review is needed. (`core/src/test/kotlin/dev/androidagent/core/ToolSchemaAuditTest.kt:42`, `core/src/main/kotlin/dev/androidagent/core/UserMemoryToolGateway.kt:44-102,109-187`.)
2. The gateway binds each call to a verified invocation scope, request ID, caller, route and validated arguments. Use a live RunKey for chat work. Assumption: authorized saved-panel actions and direct rule actions use a short-lived app-issued scope keyed to owner, revision, invocation and generation. They can work after the source chat ends. Stop all, owner removal, expiry or grant revocation fences their active scope. Chat Stop also fences work that is still bound to that chat. (`core/src/main/kotlin/dev/androidagent/core/SavedPanels.kt:337-344`, `core/src/main/kotlin/dev/androidagent/core/AutomationRunner.kt:130-197`.) Check consent, capability, grants, host/child/rule scope, data bounds and effect type. One broker routes engine approvals, local approvals, questions and blocking panel answers. Claim the first live approval reply before sending it or changing a remembered grant. Check request ID, turn, scope and epoch before dispatch and before applying the result. A failed send can release the claim while the same gate is live. Full access only skips eligible prompts. (`core/src/main/kotlin/dev/androidagent/core/AgentCoordinator.kt:1030-1085,1390-1395,2317-2327`, `docs/rebuild/07-constraints.md:37-71`.)
3. Acquire the phone lease only for tools with a phone footprint. First screen read or action promotes a chat run to lease ownership through turn exit. Other phone calls borrow it per call. A detached scope holds the screen only for its bounded action sequence. Waiters are cancellable. Recheck ownership after waits, hide conflicting Mike surfaces, and await visible control before guarded mutations or arbitrary shell. Typed reads or ordinary resolved launch use the declared lighter policy. (`AGENTS.md:17`, `core/src/main/kotlin/dev/androidagent/core/AgentCoordinator.kt:2362-2424`, `docs/ARCHITECTURE.md:2012-2054,2449-2460`.)
4. Stage an operation receipt before handoff. At the last handoff, claim admission against the current fence and target. Give handlers mediated side-effect ports, with a fresh claim per mutating step. Nested workflows and delegated tool calls re-enter validation under inherited authority. If the result is lost after admission or the process dies during handoff, record an uncertain outcome and require inspection before repetition. The review and answer broker claims the first live reply before any send, under the same scope and epoch check. A second surface loses while that send is pending, and a failed send frees the claim only while the request is still current. (`core/src/main/kotlin/dev/androidagent/core/AgentCoordinator.kt:643-683,1030-1085`, `docs/rebuild/02-lessons-from-history.md:160-164`, `web/src/main/kotlin/dev/androidagent/web/BrowserSession.kt:162-187`.)
5. Stop and operation admission share one short, non-suspending critical section. Stop invalidates the old scope before any interrupt or other suspension. Then cancel waits and stop audio, release the lease after local input quiesces, and report engine acknowledgment separately. Pre-admitted operations may still finish. On restart, pending effects stay quarantined. (`core/src/main/kotlin/dev/androidagent/core/AgentRuns.kt:264-331`, `core/src/main/kotlin/dev/androidagent/core/AgentCoordinator.kt:918-1016`.)

## Engines and transports

- An `EngineAdapter` declares stable ID and route-dependent capabilities. It opens an `EngineLink` with normalized events and explicit start, steer, reply, interrupt and close. The session builder freezes route, model, effort, access, tools and context per turn. Catalog reads and repair actions can work without a live turn. Key native threads by chat and route, including account boundary. Seed only missed history using stored cursors, after relevant disclosure and authorization. Import/fork rules preserve remote ownership. (`core/src/main/kotlin/dev/androidagent/core/Contracts.kt:156-207,349-415`, `docs/ARCHITECTURE.md:4067-4112,4180-4208`.)
- The transport registry resolves typed capabilities by target. Phone uses local managed processes and loopback facilities. Computer uses a pinned SSH link, process streams, isolated SFTP and a retained relay when supported. A separate host-service link uses Mike Connect Binder for discovered per-capability requests under package, certificate, caller and capability checks. Connect exposes app services. It has no Codex/Claude turn routing. Transport state and request receipts inform recovery. Session policy authorizes reattach and decides the turn outcome. (`docs/ARCHITECTURE.md:842-889,3521-3587`, `remote/src/main/kotlin/dev/androidagent/remote/SshLink.kt:148-159,233`.)
- A paired computer can use the desktop host link instead of SSH. The host owns each run and its engine process, and the phone reattaches by run ID and sequence cursor. Phone-tool calls, approvals and questions cross the link to the phone gateway and are never answered on the host. A run keeps the route it started on. SSH stays the fallback and the route for computers without the host. ([Desktop host](specs/desktop-host.md), [P23](05-product-spec.md#p23-desktop-host-for-computers).)
- Codex uses the same adapter for app-server on phone and computer. Claude shares stream-json parsing and protocol with local/SSH hosts. Antigravity uses ACP on a compatible computer only. MCP bridges decode, encode and authenticate calls scoped to the current run. The shared gateway authorizes the call and delivers review on the phone regardless of engine host. The remote Claude browser upload path still needs its end-to-end check. (`docs/rebuild/05-product-spec.md:41-54`, `docs/ARCHITECTURE.md:67-127,3814-3862`, `PROGRESS.md:218-225`.)
- Serialize SSH authentication per saved computer across base and isolated links. Back off transient failures with jitter and preserve separate live sessions. Trust, auth and confirmation failures need their own repair. A retained Windows route can retry attaching to the same live relay within its recovery window and host lease. Direct routes have no such guarantee. If delivery is uncertain, surface Unknown and require inspection before replay. Claude drops a broken writer and can resume the native session on a later explicit message. (`remote/src/main/kotlin/dev/androidagent/remote/SshLink.kt:77-112,130-172,499-510`, `remote/src/main/kotlin/dev/androidagent/remote/RemoteHub.kt:207-231,725-763,856-889,1006-1021`, `remote/src/main/kotlin/dev/androidagent/remote/CodexRelayProcess.kt:167-189`, `engine-claude/src/main/kotlin/dev/androidagent/engineclaude/ClaudeCodeEngine.kt:861-865,902-908,1199-1220,1254-1267`.)
- Fetch Codex banks with existing live usage reads and opted-in side starts. Fetch Antigravity banks with the existing per-computer zero-turn usage read. `accounts` scopes the cache and supplies expiry-filtered display data. An omitted Codex bank keeps the last reading, while an explicit empty bank clears it. A usable Antigravity reading with no bank clears that host's stored bank. There is no reset redemption path in these changes. (`core/src/main/kotlin/dev/androidagent/core/AccountUsageBook.kt:55-116,239-253`, `app/src/main/java/dev/androidagent/app/UsageWindowKeeper.kt:175-198`, `remote/src/main/kotlin/dev/androidagent/remote/RemoteHub.kt:128-145`, `PROGRESS.md:21-55`.)
- Read the one phone-owned profile at each adapter's context boundary. Codex uses native thread start/resume/fork; Claude uses CLI start/resume or computer host instructions; Antigravity reads it on each ACP prompt; Voice sends it before audio. Treat it as quoted background and omit it when off or empty. The active engine or its provider may receive the data. Keep it out of app transcript history and diagnostics. (`docs/ARCHITECTURE.md:21-32`, `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexEngine.kt:1049-1087`, `remote/src/main/kotlin/dev/androidagent/remote/AntigravityEngine.kt:315-345,388-420`, `app/src/main/java/dev/androidagent/app/VoiceConversation.kt:161-175,239-259`, [P22](05-product-spec.md#p22-personal-memory-across-chats).)

## Threading, errors and storage

| Area | Target rule and evidence |
| --- | --- |
| Coroutines | Keep reducer transitions pure and short. Use supervised app scope with keyed child jobs for runs and links. Serialize reducer input per chat and connect/reply per link. Post callbacks outside transport locks. Use injected dispatchers and monotonic deadlines for runtime waits. Main thread owns WebView, Android views and overlay; use I/O for DB, SSH, DNS and files. Coalesce render updates without dropping transitions or replies. Use virtual time in timer, retry and debounce tests. (`docs/rebuild/07-constraints.md:73-86,109-130,136-138`, `docs/rebuild/02-lessons-from-history.md:97-103,172-174,192`.) |
| Errors | Normalize to stable code, safe detail, affected scope, recoverability and effect certainty. Distinguish stale target, denied, missing OS capability, reauth, busy, transient connection, invalid data and unknown outcome. Preserve structured cancellation. The owner decides retry only when safe and shows repair links where supported. (`docs/ARCHITECTURE.md:1224-1262,2131-2140`, `docs/rebuild/07-constraints.md:37-47,90-96`.) |
| Logging | Keep bounded local traces for state transitions, normalized IDs, waits, latency, approval decisions and effect certainty. Redact before writing or exporting. Keep raw prompts, account identifiers, contents and credentials out of diagnostics. User-initiated export previews the safe fields. Assumption: no outbound telemetry at parity. (`docs/ARCHITECTURE.md:2828-2930`, `docs/rebuild/05-product-spec.md:201-207`.) |
| Persistence | Use an app-private SQLite store with one ordered migration registry for sessions, transcripts, drafts, route links, queue, due claims, receipts and other transactional records. Feature owners supply schemas/codecs behind typed stores. Write related state and dispatch intent together, dedup by stable ID, and reconcile before doing external work on restart. Never wipe unknown/newer schemas. Read saved child receipts with the old `stopping` and `cancelling` spellings, and read an unfamiliar status as running (`core/src/main/kotlin/dev/androidagent/core/AgentTaskStatus.kt:11-51`). Keep files under canonical roots and publish verified transfers with atomic rename. Secrets use a separate Keystore-backed vault. OS grants are queried live. (`docs/ARCHITECTURE.md:1213-1222`, `docs/rebuild/03-inventory.md:211-234`, `docs/rebuild/07-constraints.md:120-129`.) |
| Background work | App uses an applicable foreground service during user-visible work, keyed notifications, and a bounded wake lock only when needed. A shared alarm host arms the earliest due slot across opted-in sources. Each owner dedups its claims and reports approximate timing if exact access is missing. Recompute on boot, app update, clock/timezone changes and relevant grant changes. Schedule eligible maintenance and unmetered Claude checks through the app lifecycle binding. Choose a deferrable backend only if required by the supported behavior. Use the shared builder for admitted work. Task removal and consent withdrawal fence active work. (`docs/rebuild/03-inventory.md:235-250`, `docs/rebuild/07-constraints.md:30-33,55-62`.) |
| Security | Treat providers, native engines, web pages, external chats and agent UI payloads as untrusted input. Validate on the service side. Use trustworthy user review for privilege changes and scoped one-use action approvals. Keep app-private paths, account scopes, verified SSH identity, CONNECT host/port checks and provider signature verification. Enforce browser address policy at every supported entry and track the redirect/network-boundary evidence gap. Start screen access only after app launch and manual Android grant. The app boundary checks both Android Assistant context switches before it hands over text or a typed screenshot. The browser module owns WebView feature restrictions and invalidates targets after renderer loss. Use P13 and P15 for proof. (`docs/rebuild/07-constraints.md:5-16,21-27,55-71,88-118`.) |

**Native engine trust boundary.** The trusted app holds grants, Keystore operations and privileged Android calls. Give the engine only scoped workspace/auth access and the mediated gateway for Android operations. Separate engine execution from the trusted app's authority. Assumption: an isolated runner with a narrow IPC link can host both packaged Codex and downloaded Claude on supported ARM64 releases. Verify the native helper, loader, auth, Stop and access restrictions together before adopting it. A separate process under the same UID does not establish this boundary. Test tamper, replay of a previously valid grant, and native attempts to call the signer, invoke privileged IPC, or access another account or workspace. Keep the parity gate open until this protection is proven. (`docs/rebuild/07-constraints.md:10-13,62-71`, `docs/ARCHITECTURE.md:4221-4226`.)

## Add a feature

Example: add a read-only device status capability.

1. Add the input/result types and handler in `device`. Add a `ToolContribution` with its schema, required capability and read-only phone footprint. Register it with the device module's contribution list.
2. If it needs a preference or setup entry, add a feature-owned definition and binding with a stable ID, scope and allowed entry points. Settings creates the generated row or links to the feature editor. Existing shells receive it through the same registry.
3. If it needs a screen, add the typed screen port and composable in the feature package within `ui`, and register the destination in its `app` binding. Use the same reusable controls and route its intents to the feature's command port.
4. Test schema validation, stale/grant denial, read-only behavior, lease release and adapter catalog projection. Add real-phone evidence for any Android capability required by 07. A new engine follows the same pattern through an adapter registration and capability fixtures. The only composition change for a new module is its app binding and Gradle dependency.

These extension points address the repeated tool lists, settings route mapping and UI switches in the current app. (`docs/rebuild/04-problems.md:7-16,30-53`, `docs/rebuild/07-constraints.md:124-127`.)

## Constraint owners

Apply each group below at the module boundary. Use [09](09-parity-test-plan.md) for release evidence and [10](10-build-plan.md) for sequencing.

| History and constraints | Owner and proof |
| --- | --- |
| Android packaging, app identity, OEM sensors and lifecycle (`02-lessons-from-history.md:7-50`, `07-constraints.md:5-35`) | [app](specs/app.md), [runtime](specs/runtime.md), [device](specs/device.md), [voice](specs/voice.md), [automations](specs/automations.md) and [panels](specs/panels.md). P01–P02, P06, P09–P13, P16, P18–P19, P21–P22 and X05. |
| Screen ownership, reliable actions, review and Stop (`02-lessons-from-history.md:54-72,153-162`, `07-constraints.md:37-53,63-71,130`) | [session](specs/session.md), [tool-gateway](specs/tool-gateway.md), [device](specs/device.md), [workflows](specs/workflows.md) and app surface bindings. P07–P12, P16–P19, P21 and X03. |
| Engine streams, background wakes, schemas and prompt context (`02-lessons-from-history.md:76-103,191-192`, `07-constraints.md:73-86`) | [engine-codex](specs/engine-codex.md), [engine-claude](specs/engine-claude.md), [engine-antigravity](specs/engine-antigravity.md), [accounts](specs/accounts.md), [runtime](specs/runtime.md), [session](specs/session.md) and [storage](specs/storage.md). P02, P04–P08, P12–P14, P22 and X03–X05. |
| SSH ownership, encoding, streams and files (`02-lessons-from-history.md:107-123`, `07-constraints.md:88-97`, [07 Desktop host](07-constraints.md#desktop-host)) | [transports](specs/transports.md), the [desktop host](specs/desktop-host.md) and the computer engine adapters. Proof includes the sign-in gate, relay window, writer fixtures and host reattach. P05, P14, P16 and P23. |
| Browser rendering, input, permissions and network guards (`02-lessons-from-history.md:127-143`, `07-constraints.md:109-118`) | [browser](specs/browser.md) and the shared gateway. P12 and P15. |
| Standing authority, private data and provider trust (`02-lessons-from-history.md:26-33,147-162`, `07-constraints.md:55-71,122`) | [automations](specs/automations.md), [panels](specs/panels.md), [connect](specs/connect.md), [accounts](specs/accounts.md), storage and app entry binding. P12, P18–P22. |
| Settings, run labels and UI responsiveness (`02-lessons-from-history.md:166-181`, `07-constraints.md:120-130`) | [settings](specs/settings.md), [ui](specs/ui.md), [app](specs/app.md) and feature owners. P03–P04, P06–P07, P19, P22, X01–X02. |
| Reproducible builds and release evidence (`02-lessons-from-history.md:185-199`, `07-constraints.md:132-142`) | App packaging, module fixtures and the [build plan](10-build-plan.md). P02, P04, P16, X04–X05. |

## Corrections

- The older test guidance predates unit tests in the automations module. The current notification-profile rules have a module test. Doze, reboot and live event delivery still need physical checks. (`docs/rebuild/01-history.md:150`, `automations/src/test/kotlin/dev/androidagent/automations/PersonalNotificationPolicyTest.kt:33-93`, `docs/rebuild/07-constraints.md:59-61`.)
- The shared gateway now covers actions authorized by saved panels and direct standing rules after a chat turn ends. Screen ownership still follows the one-owner rule. The UI example now follows the module dependency graph.

- Named the app and browser owners for Assistant context, WebView restrictions and renderer recovery. Linked time-sensitive tests to virtual time.

- Made unverified read-back distinct from unknown handoff outcomes and clarified filtering for stale stream events.
