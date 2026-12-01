# Antigravity engine module

**Depends on** `:contracts`. Own the ACP adapter for Antigravity on a saved computer, model and usage parsing, and the Antigravity projection of the shared phone tool schemas. `:app` injects the SSH process and phone bridge capabilities through ports. Host sign-in stays with the installed CLI. Evidence `docs/ARCHITECTURE.md:67-127`, `remote/src/main/kotlin/dev/androidagent/remote/RemoteHub.kt:122-154`, `remote/src/main/kotlin/dev/androidagent/remote/AntigravityEngine.kt:315-374`.

## Public API

```kotlin
interface AntigravityAdapter : EngineAdapter, EngineAccountAccess

// Diagnostic output from projecting the canonical registry for the pinned CLI.
data class AcpSchemaProjection(
    val catalogDigest: ToolCatalogDigest,
    val encodedBytes: Int,
    val registered: Set<ToolId>,
    val enumGuidance: String,
)
```

The stable Antigravity engine ID declares computer-only native sessions, host-default/listed models, queued follow-up, ACP activity and single-use approval replies. The shared descriptor marks live steer, Plan, compact and native realtime unsupported. P13's Codex voice route can still serve an Antigravity text chat with Codex sign-in. `EngineAdapter.open(EngineOpen)` consumes the selected `ExecutionLink` and returns the shared `EngineLink`. The account/catalog port reports host availability, models, and usage by group and window. Direct sign-in and sign-out return a host sign-in repair action. An unavailable host is distinct from confirmed CLI absence. Evidence `core/src/main/kotlin/dev/androidagent/core/Contracts.kt:167-207`, `remote/src/main/kotlin/dev/androidagent/remote/AntigravityEngine.kt:485-498`, `docs/ARCHITECTURE.md:67-101`.

## States, events and errors

| Input | Output and effect |
| --- | --- |
| Host probe or catalog refresh | Read real tab-separated model columns. Match the advertised ID and show host default. Separate no CLI, logged-out CLI, blocked host or tunnel, no model match and transient failure. Query quota with the read-only print command, observing the timeout. Normalize fractions, model groups and absent reset time. |
| Open or resume | Launch ACP in the bound project. Negotiate, open or load the saved native session, and apply the selected model. Bind phone tool and permission requests to the current run generation. |
| Prompt and streamed events | Emit item text, activity, typed requests and completion with stable IDs and stream order. Add the canonical per-turn context and schema hints at a clear boundary. Native computer calls and brokered phone calls remain distinguishable. Queue follow-up through session. |
| Idle after success | Reuse a warm peer only for the same verified computer, native session, cwd, model and catalog. Deny phone calls until a new run claim. Dispose on Stop, errors, target change or idle expiry. Use 90 seconds as the initial idle timer and a bounded idle pool. |
| Approval, cancellation or disconnect | Accept only ACP's one-use approval option and resolve exactly once. On Stop, fence dispatch through session, send `session/cancel`, drain within a deadline and close the bridge. If the terminal result is inaccessible, preserve the unknown outcome. Report a bounded, redacted stderr diagnostic and ignore non-JSON stdout. |

Evidence `remote/src/main/kotlin/dev/androidagent/remote/AntigravityModels.kt:11-19`, `remote/src/main/kotlin/dev/androidagent/remote/AntigravityUsage.kt:31-53,117-142`, `remote/src/main/kotlin/dev/androidagent/remote/AntigravityEngine.kt:81-177,212-288,315-374,388-484`, `docs/ARCHITECTURE.md:67-127`.

The zero-turn usage reading also carries banked resets. A successful reply without them means none are banked. Count at most 50 from one entry, and keep a reset that cannot be claimed yet with that label. (`remote/src/main/kotlin/dev/androidagent/remote/AntigravityUsage.kt:55-83`.)

## Threading and persistence

- Use I/O dispatching for ACP and bridge traffic. Serialize writes per peer and dispatch callbacks outside its lifecycle and writer locks. Close pending replies and bridge work on disposal. Evict idle peers by the same ownership key used for reuse. Do not evict a live turn to satisfy an idle bound. Evidence `remote/src/main/kotlin/dev/androidagent/remote/AntigravityEngine.kt:81-177,282-308`, `df447462`.
- Persist native session references and handoff progress through session. Persist model-group window readings, source, age and computer ID through accounts. Refresh on open, turn completion and user request, and delete readings when the host is removed. Maintain process, bridge, credential and approval state in memory. Evidence `docs/ARCHITECTURE.md:67-86`, `PROGRESS.md:150-165`.
- Compact the schema deterministically for the pinned CLI. Remove duplicated prose and use per-turn enum guidance if needed. Keep the canonical validator at the gateway, including nested and array item types, regardless of the projection. Fail clearly if the CLI omits required registrations. Revoke the per-run claim at turn end even when the transport stays warm. Evidence `remote/src/main/kotlin/dev/androidagent/remote/AntigravityPhoneBridge.kt:39-111,138-194`, `PROGRESS.md:303-330`.

- Cache the bank per computer with its window reading. Send the current quoted memory profile on every ACP prompt, also to a warm peer, and none when memory is off or empty. (`remote/src/main/kotlin/dev/androidagent/remote/AntigravityEngine.kt:315-345,388-420`.)

## Features and constraints

Serves P04 streaming and capabilities, P05 computer Antigravity, P06 quotas, P07 queue and Stop, P08 computer child chats, P12 approvals and P14 readiness and native project sessions. Apply [07 engine protocol and runtime](../07-constraints.md#engine-protocol-and-runtime) for the measured ~13.1 KB eager MCP budget, typed capabilities, canonical schema validation and callbacks outside locks. Apply [07 computers over SSH](../07-constraints.md#computers-over-ssh) and [07 runs and Stop](../07-constraints.md#runs-screen-control-and-stop) to loopback forwarding and approvals. Confirm actual registration on the pinned CLI during parity. The old repo recorded 39 of 41 tools registered live, nine calls exercised, and a smaller catalog tested separately. Evidence `PROGRESS.md:303-330`.

## Unit tests

| Fixture or fake | Expected result |
| --- | --- |
| Tab-separated model output, missing executable, absent quota epoch and grouped JSON | Preserve default and model IDs, report supported and missing outcomes separately, and parse source-tagged windows without starting a turn. Port `remote/src/test/kotlin/dev/androidagent/remote/AntigravityUsageTest.kt:108`, cover `remote/src/main/kotlin/dev/androidagent/remote/AntigravityModels.kt:11-19`. |
| Full registry including nested objects and arrays, enum-heavy and over-budget schemas | Stable projection below the pinned target when possible; enum guidance retains values, canonical validation rejects invalid calls, and omitted required schemas report a failure. Evidence `remote/src/main/kotlin/dev/androidagent/remote/AntigravityPhoneBridge.kt:61-111`, `PROGRESS.md:303-330`. |
| Warm peer with same and changed cwd/model/catalog, idle calls, expiry and multiple chats | Reuse only an eligible idle peer; refuse stale/idle phone calls and close expired transports. Use virtual time. Port `remote/src/test/kotlin/dev/androidagent/remote/AntigravityEngineTest.kt:128`. |
| Interleaved ACP requests and teardown, approval single-use, Stop and connection loss | No lock re-entry deadlock, one terminal/approval resolution, bounded cancel drain and correctly scoped unknown outcome. Port `remote/src/test/kotlin/dev/androidagent/remote/AntigravityEngineTest.kt:198-270`. |
| Parse a bank with expiry, a not-yet-claimable entry, an empty bank and a missing field, then prompt a warm peer with memory on and off | Counts and labels match, absence on a successful reply clears that host only, and each prompt carries the current profile only when on. Port `remote/src/test/kotlin/dev/androidagent/remote/AntigravityUsageTest.kt:172-187`, `remote/src/test/kotlin/dev/androidagent/remote/RemoteUserMemoryTest.kt:31-54`. A populated live reply is still unverified. |

## Corrections

- Clarified that native realtime is unavailable on ACP. A text chat can use the separate Codex voice route in P13.
