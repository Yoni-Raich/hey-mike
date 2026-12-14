# session

## Purpose

Own the conversation lifecycle and a single run reducer shared by all engine routes. Resolve every submission through one turn builder. Keep the chat library, drafts, transcript assembly, native thread links, child tree, queue and Stop scope here. Depend on `contracts`. Inject stores, engine/transport resolution, account policy, tools, clock, admission fence and Android host work ports via `app`. (`core/src/main/kotlin/dev/androidagent/core/AgentRuns.kt:87,264-331`, `core/src/main/kotlin/dev/androidagent/core/SessionRunQueue.kt:35-80,133-220`, `docs/rebuild/04-problems.md:17-28`.)

## Public API

```kotlin
data class Submission(
    val id: SubmissionId,
    val chat: ChatId,
    val source: SubmissionSource,
    val input: RunInput,
    val delivery: DeliveryChoice,
    val parent: RunKey?
)

interface Sessions {
    fun library(query: LibraryQuery): Flow<LibraryView>
    fun chat(id: ChatId): Flow<ChatView>
    val runs: StateFlow<List<RunView>>
    suspend fun edit(command: ChatCommand): Outcome<Unit>
    suspend fun submit(request: Submission): Outcome<SubmissionReceipt>
    suspend fun queue(command: QueueCommand): Outcome<Unit>
    suspend fun delegate(request: ChildRequest): Outcome<ChatId>
    fun stop(scope: StopScope): StopTicket
}

interface SessionStore {
    fun observe(query: LibraryQuery): Flow<LibraryView>
    suspend fun load(id: ChatId): Outcome<ChatRecord?>
    suspend fun commit(expected: ChatRevision, delta: SessionDelta): Outcome<ChatRevision>
}
```

Use `RunPhase`, `RunView` and `StopScope` from `contracts`. The reducer accepts a closed set of typed events. These include Submit, Queue, EngineFact, ToolFact, WaitOpened/Closed, LimitAction, ChildUpdate, StopFenced, StopAcknowledged and Restored. Return new state plus declared effects. Effects report results with the original key. Define `ChatCommand` as typed intents for draft, rename, pin, delete, resume, saved turn choices and workspace binding. The session module provides `set_chat_title` and `session_agents` to the shared gateway. Route compatibility child commands from `computers` to the same child service. (`core/src/main/kotlin/dev/androidagent/core/ChatTitles.kt:34-87`, `core/src/main/kotlin/dev/androidagent/core/ChatReader.kt:33-146`, `docs/rebuild/04-problems.md:9`.)

## States and behavior

Use the [architecture state table](../08-architecture.md#run-and-session-state). Keep multiple waits by ID, a repeatable projection for actions and a distinct audio observation. Map Starting, Thinking, Tool, Controlling, waits, Stop pending and terminal results once. Apply stream deltas in order by item ID, seal final text over deltas, and retain tool segments in order. Persist the stream cursor with the corresponding records. Drop stale epoch/key facts and quarantine unresolvable event gaps. Retry facts keep the run active. (`docs/ARCHITECTURE.md:2096-2152`, `docs/rebuild/07-constraints.md:77-79,125`.)

| Area | Rule |
| --- | --- |
| Turn build | Resolve consent, workspace, target, account, engine, model, effort and scope once. Freeze picked inputs. At dispatch recheck consent, authority, readiness, thread ownership and effective catalog. Hold unavailable choices with a repair action. Supply live time/timezone and catalog from one context builder. |
| Library | Materialize a chat on first message. Hydration reports loading, available or failed. Coalesce host requests. Keep pin/project/group/draft data scoped. Refine the automatic title only while the current title permits it. |
| Threads | Key native links by route. Maintain history cursors. When switching, disclose the data flow and seed missing authorized history once, or use bounded text context. Prefer supported native history and never replace a busy/imported conversation silently. |
| Queue | At most 32 pending items with resolved inputs and safe attachment references. Pause on restore and hold earlier entries on Stop. Preserve expiry and item cancel. Steer only into the named live run. Definite refusal may queue; uncertain delivery needs verification. |
| Child | Create an ordinary child chat and persist its relation and stable delivery ID before dispatch. Route replies through the same submission rules. Parent Stop atomically fences its descendants and pending child creation. Dedup output delivery and forbid late continuation from a stopped tree. |
| Chat reads | Resolve by ID or unique title. Page results and default to conversation roles. Quote as untrusted, validate scope per read and return references without opening their files. Assumption: use the visible saved-chat grant proposed in P08. |
| Limits and wakes | Account recovery computes candidates/due times. Session validates and dispatches a fresh generation for the approved continuation. Background wake metadata from Claude claims a real run before execution and is discarded if its thread was parked, deleted or stopped. |

Keep keyed waits per run, and project one live gate from them: approval, then question, then blocking panel. A stopping or ended run has no live gate but keeps its content. A source chat shows its own gate first, then the oldest live child gate, and a stopping source shows no child gate. Read a legacy `cancelling` status as Stopping and an unfamiliar saved value as Running. An unknown outcome takes priority and asks for inspection before any new task. (`core/src/main/kotlin/dev/androidagent/core/Contracts.kt:587-639`, `core/src/main/kotlin/dev/androidagent/core/AgentRuns.kt:130-151`, `core/src/main/kotlin/dev/androidagent/core/AgentTaskStatus.kt:11-51`.)

## Errors, threading and persistence

One serialized mailbox per chat. Admit runs, child starts and side effects through the shared short, synchronous fence. Stop fences before any coroutine suspension. Start effects in keyed supervised jobs. Handle interleaving across chats without locking while waiting on lease, protocol, prompts or DB. Enforce a bounded quiescence deadline and report pending/unknown accurately. An acknowledged engine Stop does not erase earlier receipts.

Persist first user message, accepted input and dispatch intent in one commit. Persist thread links, dedup keys, transcript segments, drafts, queue, recovery linkage and child records through the store. Restart restores paused items and tries only identity-verified reattach. An uncertain terminal write requires inspection before another write. Return typed deleted, busy, invalid scope, limit, wait and ownership errors with explicit repair actions. (`core/src/main/kotlin/dev/androidagent/core/AgentCoordinator.kt:918-1016`, `workspace/src/main/java/dev/androidagent/workspace/LocalSessionStore.kt:82-165,184-199`, `docs/ARCHITECTURE.md:4067-4112,4140-4208`.)

Claim an approval answer before reply I/O, so a second surface cannot send while the first is in flight. Release the claim after a failed send only while the request is still live. A repeated local decision leaves a remembered grant unchanged. Keep task status separate from receipts. (`core/src/main/kotlin/dev/androidagent/core/AgentCoordinator.kt:643-683,1002-1014,1030-1085`.)

Give the memory owner one bounded transcript read: top-level chats changed since its watermark, at most 25 per run and 18,000 characters, with user and assistant text only. Exclude child chats and rule chats. (`core/src/main/kotlin/dev/androidagent/core/UserMemoryConsolidator.kt:58-67,108-192`.)

## Features, constraints and unit tests

P03–P08, P12–P14, P18, P21–P22. Use 07's parallel-run/lease, Stop, uncertain write, history and recovery rules (`docs/rebuild/07-constraints.md:41-43,59,66-69,77-86,96,124-129,137`).

| Unit test | Expected result |
| --- | --- |
| Replay reducer transitions and late events for all engine IDs | Same projection, stale events ignored, final item replaces deltas once, waits close independently. |
| Submit two chats and two requests for one chat | Chats progress in parallel; one turn per chat; accepted requests dedup. |
| Race Stop with pending startup, child creation, tool wait and queued continuation | Fence wins later admission. Acknowledgment can be delayed. New explicit input requires safe ownership. Earlier queue entries stay held. |
| Steer with a known loss, unknown delivery, then queue at capacity | Definite loss goes to queue as requested. Unknown is held. Extra item returns Full. |
| Restore an interrupted run and paused queue after journal reopen | Reattach only to matching retained link. Unknown dispatch stays unknown. Cancel and resume preserve frozen choices. |
| Switch engine and account, replay seed response or resume imported busy thread | Cursor advances once, account boundaries remain intact, and Busy offers Fork without blank replacement. |
| Run child follow-up, result replay and other-chat read fixtures | Output delivered once, no late continuation, title ambiguity/unauthorized read denied, attachment refs remain opaque. |
| Hydrate library, rename while auto-title runs, and delete a chat with due work | Loading and error are distinct, manual title wins and delete fences the due work. |
| Hold an approval, a question and a form in one run, answer from two surfaces at once, then stop the run | One live gate in order. The second answer cannot send while the first is in flight. Stop removes the actions and keeps the content. Port `core/src/test/kotlin/dev/androidagent/core/AgentCoordinatorTest.kt:708-726`, `core/src/test/kotlin/dev/androidagent/core/RunInteractionTest.kt:12-44`. |
| Load child receipts with `cancelling`, an unfamiliar status and an unknown outcome under a stopping source | Stopping, Running and Unknown. The stopping source shows no child gate. Port `core/src/test/kotlin/dev/androidagent/core/AgentTaskStatusTest.kt:10-76`, `core/src/test/kotlin/dev/androidagent/core/SessionAgentsTest.kt:30-53`. |
| Build a memory digest from new, child, rule and long chats | Only new top-level messages, within the chat and character bounds. Port `core/src/test/kotlin/dev/androidagent/core/UserMemoryConsolidatorTest.kt:37-146`. |
