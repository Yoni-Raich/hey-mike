# contracts

## Purpose

Define shared, wire-neutral IDs, outcomes and ports. Keep Android, engine JSON, storage records and product logic in their owners. Dependencies are Kotlin and coroutines only. Split declarations into run, tool and execution packages. The current contract already has capabilities and typed events, but its approval still carries the wire method and JSON into app code. (`core/src/main/kotlin/dev/androidagent/core/Contracts.kt:156-207,349-415`, `app/src/main/java/dev/androidagent/app/ui/ApprovalSummary.kt:106-144`.)

## Public API

Signatures in these specs are build contracts. Opaque ID types and domain values such as `InvocationScope`, `RunInput`, `WorkspaceRef`, `SafeText` and `ToolCatalog` use named wrappers. Schemas are bounded structured values. Keep protocol serialization types private to adapters.

```kotlin
data class RunKey(val chatId: ChatId, val runId: RunId, val generation: Long)

enum class RunPhase {
    IDLE, STARTING, ACTIVE, LIMIT_WAIT, STOPPING, STOP_PENDING,
    COMPLETED, FAILED, STOPPED, OUTCOME_UNKNOWN
}

enum class RunOutcome { COMPLETED, FAILED, STOPPED, UNKNOWN }

sealed interface RunInteraction {
    data class Approval(val waitId: WaitId) : RunInteraction
    data class Question(val waitId: WaitId) : RunInteraction
    data class Panel(val waitId: WaitId) : RunInteraction
}

sealed interface StopScope {
    data class ChatTree(val chat: ChatId) : StopScope
    data object All : StopScope
}

data class RunView(
    val chatId: ChatId,
    val key: RunKey?, // Absent before the chat's first accepted run.
    val phase: RunPhase,
    val interaction: RunInteraction?,
    val outcome: RunOutcome?,
    val activity: List<RunActivity>,
    val waits: Map<WaitId, WaitView>,
    val latestReceipts: List<EffectReceiptView>,
    val stopScope: StopScope?,
    val actions: Set<RunAction>
)

sealed interface ExecutionTarget {
    data object Phone : ExecutionTarget
    data class Computer(val id: ComputerId) : ExecutionTarget
}

data class RouteKey(
    val engineId: EngineId,
    val target: ExecutionTarget,
    val accountId: AccountId?
)

enum class EffectStatus { NOT_DISPATCHED, DISPATCHED_UNVERIFIED, APPLIED, UNKNOWN }

data class AppFailure(
    val code: FailureCode,
    val scope: FailureScope,
    val detail: SafeText,
    val remedy: RecoveryAction?,
    val effect: EffectStatus
)

sealed interface Outcome<out T> {
    data class Value<T>(val value: T) : Outcome<T>
    data class Failed(val failure: AppFailure) : Outcome<Nothing>
}

data class EngineCapabilities(
    val targets: Set<TargetKind>,
    val actions: Set<EngineAction>,
    val historySupport: HistorySupport,
    val modelSelection: ModelSelection
)

data class EngineOpen(
    val route: RouteKey,
    val workspace: WorkspaceRef,
    val thread: NativeThreadRef?,
    val transport: ExecutionLink
)

data class EngineTurn(
    val key: RunKey,
    val input: RunInput,
    val tools: ToolCatalog,
    val context: RuntimeContext
)

interface EngineAdapter {
    val descriptor: EngineDescriptor
    fun capabilities(route: RouteKey): EngineCapabilities
    suspend fun open(request: EngineOpen): Outcome<EngineLink>
}

data class RunEvent(
    val key: RunKey,
    val streamEpoch: Long,
    val sequence: Long,
    val fact: EngineEvent
)

interface EngineLink {
    val events: Flow<RunEvent>
    suspend fun start(turn: EngineTurn): Outcome<Unit>
    suspend fun steer(input: SteerInput): Outcome<SteerReceipt>
    suspend fun reply(reply: EngineReply): Outcome<Unit>
    suspend fun interrupt(runId: RunId): Outcome<InterruptReceipt>
    suspend fun close()
}

interface TransportProvider {
    fun supports(target: ExecutionTarget): Boolean
    suspend fun open(request: TransportRequest): Outcome<ExecutionLink>
}

fun interface ToolDispatch {
    suspend fun invoke(call: ToolCall): ToolReply
}
```

`EngineEvent` facts cover started, text delta/final, native activity, retry/quota, tool request, typed review request/resolution, connection loss/recovery, background wake and terminal result. A started fact includes the native thread and turn ID. Text and tool facts include stable message/item or request IDs. A pre-admission wake carries a native thread/cycle ID and route through the injected session wake port. This port either binds a fresh `RunKey` or instructs the adapter to interrupt that cycle. The adapter holds tool and review requests until that decision. Only then can it emit correlated `RunEvent` facts. (`docs/ARCHITECTURE.md:4140-4177`.) Catalog/auth/usage operations have separate typed provider ports and do not publish run facts.

`RunActivity` distinguishes thinking, running a tool, and visible control. Wait kinds include screen, approval, question, panel, limit and reconnect. `session` owns their projection. `ToolCall` carries its invocation scope, caller binding and stable call identity. `InvocationScope` has a live chat run variant keyed by `RunKey`, and an app-issued detached variant keyed by owner, revision, invocation ID and generation. The detached variant covers a bounded approved panel or eligible direct rule action. An engine cannot mint it. (`core/src/main/kotlin/dev/androidagent/core/SavedPanels.kt:337-344`, `core/src/main/kotlin/dev/androidagent/core/AutomationRunner.kt:130-197`.) The gateway builds `ToolContext` after call admission. Shared contribution contracts are specified in [tool-gateway](tool-gateway.md) and [settings](settings.md). The shared account port is in [accounts](accounts.md), and the launch and transport ports are in [runtime](runtime.md) and [transports](transports.md). Keep Connect Binder service calls in a typed host-service port for scoped capabilities. Execution links describe processes or retained engine sessions.

Use `ResetCredit` for an ID and optional title, grant and expiry in epoch seconds. `ResetCredits` carries the available count and credit list. `UsageReading` and usage updates carry optional `resetCredits`. Preserve omitted and explicit empty readings through the adapter so `accounts` can apply each provider's cache rules. (`core/src/main/kotlin/dev/androidagent/core/Contracts.kt:309-327,359-365`, [accounts](accounts.md).)

**Assumption:** Use a `MemoryContextSource` port that returns only current quoted profile text or no context. Each route reads it at its own startup or prompt boundary. Use a separate `MemoryOneShotRunner` port for a bounded request with app-owned instructions and quoted input. It returns text or a typed failure through `Outcome` and exposes no chat, history, tool catalog or device handle. Keep edits, settings and backups behind the [memory owner](storage.md). (`app/src/main/java/dev/androidagent/app/AgentApplication.kt:102-111,134-137,154-160,590-591`, `app/src/main/java/dev/androidagent/app/UserMemoryConsolidationKeeper.kt:141-144,187-229`.)

## States, errors and threading

These are immutable values. Owners publish their state. Distinguish missing capability, denied, stale, invalid input, busy, reauth, limit, transient link and uncertain outcome. Expected failures are values. Cancellation propagates to the owner and gets classified there. Keep native messages out of user-visible errors. Ports document timeout, ownership and cancellation behavior with their implementation. This module has no persistence or dispatchers. (`docs/ARCHITECTURE.md:1224-1262,2131-2140`, `docs/rebuild/07-constraints.md:41-43,77-86,125`.)

Project one live interaction per run from the keyed waits: approval, then question, then blocking panel. Clear it in stopping and terminal states, even with retained card content. Terminal phase labels derive from the outcome. An unconfirmed Stop or unknown delivery takes priority over failed, stopped or completed. Keep child status typed while preserving the existing wire strings, including phone `stopping` and computer `cancelling`. Read an unfamiliar saved status as Running. Each child owner keeps its own receipts. (`core/src/main/kotlin/dev/androidagent/core/Contracts.kt:587-639`, `core/src/main/kotlin/dev/androidagent/core/AgentTaskStatus.kt:11-51`, `core/src/main/kotlin/dev/androidagent/core/SessionAgents.kt:24-55,345-374`, `remote/src/main/kotlin/dev/androidagent/remote/ComputerTasks.kt:14-66,235-257`.)

## Features and unit tests

Serves P03–P22 through the shared contracts. 07 applies to typed events, scope, shared status, effect certainty and virtual time (`docs/rebuild/07-constraints.md:41-48,62-71,77-86,125,137`).

| Unit test | Expected result |
| --- | --- |
| Compare route, run and request keys with a changed account or generation | Keys differ and cannot share a receipt or pending answer. |
| Filter tools and controls for phone Codex, phone Claude and each computer engine | Only supported actions appear; unknown stable IDs get an unsupported-route result. |
| Project a fixture error and review for multiple surfaces | Scope and safe fields match. Raw provider data and secrets never enter the view. |
| Compare effect certainty and lifecycle | An acknowledged Stop can coexist with an applied or uncertain previous action. |
| Project live and retained approval, question and form waits | Pick one live wait in order. A stopped or ended run exposes no reply. |
| Load phone and computer child receipts and an unrecognized saved status | Keep wire spellings. Unknown terminal outcome wins, unfamiliar saved status reads as Running, and receipt content stays intact. |
| Route omitted and empty banks, then read fresh, disabled or empty memory context | Banks keep their distinct meanings. Only the bound route gets the current quoted text when available. One-shot work emits no chat facts. |

## Corrections

- Allowed the idle projection to have no run key. Specified how the session claims native background wakes before their correlated events. Added a distinct effect status for known dispatch without verified read-back.
