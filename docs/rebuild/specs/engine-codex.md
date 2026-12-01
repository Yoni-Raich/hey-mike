# Codex engine module

**Depends on** `:contracts`. Own Codex app-server JSON-RPC mapping, native thread and turn protocol, and Codex-specific account and realtime negotiation. Use the same adapter for a phone process and a computer relay. Receive the transport, account and tool ports from `:app`. Keep JSON-RPC IDs, server payloads and provider errors at this boundary. Current sources are `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexEngine.kt:279-350,694-732,786-853` and `remote/src/main/kotlin/dev/androidagent/remote/CodexRelayProcess.kt:1-69`.

## Public API

The adapter descriptor uses the stable Codex ID and declares phone and computer routes. Advertise native Plan, supported steering, compaction, model and effort catalog, skill discovery and optional realtime. Negotiate availability per route and account. `:accounts` uses the adapter's typed login, catalog and usage port. The adapter uses a separate narrow credential port to request access material for the bound account. Evidence `core/src/main/kotlin/dev/androidagent/core/Contracts.kt:167-207`, `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexEngine.kt:409-478,530-549,1156-1162`.

```kotlin
interface CodexAdapter : EngineAdapter, EngineAccountAccess

// Adapter output handed to the session store after a verified open or resume.
data class CodexThreadMetadata(
    val nativeId: NativeThreadId,
    val catalogDigest: ToolCatalogDigest?,
    val binding: ThreadBindingKind,
)
```

`EngineAdapter.open(EngineOpen)` consumes the selected `ExecutionLink` and returns an `EngineLink`. `start`, `steer`, `reply` and `interrupt` return shared outcomes. `close` releases the link. Each `RunEvent` carries a `RunKey`, stream epoch and sequence. The session owner allocates the run and chooses the approved handoff. The adapter reports the native ID and catalog status and executes typed operations against that binding.

## States, events and errors

| Protocol state or input | Output to the app |
| --- | --- |
| Connecting, initializing or connected | Emit transport readiness or typed failure. Device-code login reports pending, signed in, cancelled or failed on the account port. Computer login requests receive only the selected account's short-lived access material. Refresh stays phone-side. |
| Open or resume | Project the registry catalog to `dynamicTools`. Try tool-aware resume first. If the server rejects that field, try compatible resume and verify what is callable. For a missing or stale immutable phone-owned thread, return a repair outcome and create a replacement with approved saved context. For imported or busy threads, preserve identity and surface Resume or Fork. Timeout with unknown outcome pauses repair. |
| Turn or item event | Correlate against bound native thread and turn IDs. Emit start, activity, ordered stable item deltas, final item text, generated media references, context/usage, transient retry or terminal outcome. Map `willRetry` to an active retry fact. Use final text as authoritative for the item. Unscoped diagnostics cannot finish another chat. |
| Phone tool or provider approval | Map typed requests to the central pipeline or approval broker. Preserve a one-use reply ID. A server resolution, Stop or turn end closes the waiter. Unsupported approval forms fail closed. UI receives safe summaries and never parses wire methods. |
| Compact, steer or interrupt result | Compact succeeds on its matching compaction completion. Steer reports accepted, too late or failed so the session can queue exactly once. Interrupt acceptance records that the request was sent. Session records confirmed stop only from the matching terminal event or verified teardown. |

Sources `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexEngine.kt:176-231,293-350,409-428,530-549,694-732,804-853,1031-1099`, `engine-codex/src/main/java/dev/androidagent/enginecodex/McpConfirmation.kt:6-26`, `docs/ARCHITECTURE.md:4067-4112,4180-4208`.

Read an optional reset bank from account reads and rate-limit updates. An omitted bank means no news, and an explicit empty one means none are banked. Send the current quoted memory profile as instructions on thread start, resume and fork, and none when memory is off or empty. Run background text work through a separate one-shot runner: an ephemeral, read-only turn with no tools and approval policy `never`, on a side runtime home, with a 180-second limit. (`engine-codex/src/main/java/dev/androidagent/enginecodex/CodexEngine.kt:183-186,979-1001,1049-1087`, `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexOneShotRunner.kt:50-75,229-235`.)

## Threading and persistence

- Use one reader and a serialized writer per connection. Complete matched RPC replies and send event callbacks outside writer locks. Hold early native events until their request correlates, within a bounded buffer. On close, publish the scoped outcome and complete pending waiters before disposing streams. Ignore old connection epochs after reconnect. Evidence `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexEngine.kt:624-686`, `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexTransportJson.kt:1-39`, `9a642f2b`.
- Let the session store persist native ID, route binding, catalog digest and handoff cursor after a confirmed protocol operation. Keep only bounded in-flight IDs, pending replies and protocol caches in memory. Stage native context with its original authorship and advance the handoff cursor only after a confirmed seed. Preserve app history when rebuilding an app-owned thread. Evidence `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexToolCatalog.kt:8-42`, `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexEngine.kt:530-542`, `docs/ARCHITECTURE.md:4180-4208`.
- Keep the account read bridge scoped to the current allowed schemas and refresh connector data only on configured account paths. Use ephemeral account threads for eligible P20 reads and for the separate opt-in quota window starter. Refuse actions during a window start. Keep per-account credentials and usage caching with `:accounts`. Evidence `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexAccountReads.kt:35-92`, `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexWindowStarter.kt:130-148,174-223`.

The memory runner uses its own Codex home under app-private files and deletes its copied sign-in before and after each run. It never touches the main app-server and leaves no saved thread or chat. (`app/src/main/java/dev/androidagent/app/UserMemoryConsolidationKeeper.kt:89-90,215-229`.)

## Features and constraints

Serves P01 Codex sign-in, P03 native thread links, P04 skill/model commands and streaming, P05 both Codex routes, P06 usage, P07 control, P12 approvals, P13 provider realtime, P14 computer continuation, P20 Codex account reads and P22 memory context and one-shot learning.

Apply [07 engine protocol and runtime](../07-constraints.md#engine-protocol-and-runtime) for catalog changes, scoped retry, disconnect, one canonical skill and context source and V3 AVAS `quicksilver=v2`. Return provider readiness and SDP only through the voice negotiation port. Keep raw SDP and audio out of diagnostics. Apply [07 computers over SSH](../07-constraints.md#computers-over-ssh) for imported/writer locks, account refresh scope and pinned route identity. Apply [07 runs and Stop](../07-constraints.md#runs-screen-control-and-stop) for common approval replies and revocation. Sources `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexEngine.kt:430-478,741-775`, `c633a777`, `c71efb48`, `docs/ARCHITECTURE.md:1663-1686,4067-4112`.

## Unit tests

| Fixture or fake | Expected result |
| --- | --- |
| Fake app-server for fresh, zero-turn, missing, stale and imported/busy threads | Verify tool projection at start and resume. A server ignoring tools triggers app-owned repair where safe. Imported identity survives failure. Port `engine-codex/src/test/kotlin/dev/androidagent/enginecodex/CodexToolCatalogTest.kt:10`, cover `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexEngine.kt:306-342`. |
| Interleaved turns, scoped retry, unscoped errors and item final text | Only the matching run sees a change. Retry stays active. Final text replaces deltas and late epoch events are dropped. Port `engine-codex/src/test/kotlin/dev/androidagent/enginecodex/CodexErrorNotificationTest.kt:24-63,87-113`, cover `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexEngine.kt:804-853`. |
| Approval and phone tool reply races, with server cancellation and Stop | Exactly one valid response. Resolved waits close. Unsupported provider form is declined and safe summary works without JSON in UI. Port `engine-codex/src/test/kotlin/dev/androidagent/enginecodex/CodexApprovalTest.kt:20-134`. |
| Compact success, interruption, lost completion and wrong-thread completion | Publish success only for the completed matching operation. Lost completion is uncertain and cannot be retried automatically. Port `engine-codex/src/test/kotlin/dev/androidagent/enginecodex/CodexCompactionTest.kt:17-80`. |
| Account switch, revoked connector and opt-in window start | Isolate account data. Refuse revoked read and all window tools. One short ephemeral message is sent for the selected eligible account. Port `engine-codex/src/test/kotlin/dev/androidagent/enginecodex/CodexWindowStarterTest.kt:18-67`, `engine-codex/src/test/kotlin/dev/androidagent/enginecodex/CodexAccountReadsTest.kt:32-58`. |
| Feed reset payload variants, start, resume and fork with memory on, off and empty, and run a one-shot that asks for a tool | Banks keep omitted and empty apart. Each thread gets the current profile only when on and not empty. The one-shot denies tool and approval requests and cleans up its sign-in. Port `engine-codex/src/test/kotlin/dev/androidagent/enginecodex/CodexEngineTest.kt:64`, `engine-codex/src/test/kotlin/dev/androidagent/enginecodex/CodexUserMemoryTest.kt:52-168`. |
