# Mike Desktop 2A: The Node Contract Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Two new JVM modules: `:node-contract`, the one interface and the serializable types through which every UI sees and drives a Mike node, and `:node-testkit`, a scripted fake node that a UI and a test can run against with no engine.

**Architecture:** `:node-contract` depends on `:core` and reuses its platform-free types, which gain `@Serializable`. Everything in the contract is a value: no `File`, no `JsonObject`, no Android type, no secret. The fake node in `:node-testkit` holds state in memory, records every intent, and plays scripted runs.

**Tech Stack:** Kotlin 2.1.0 on JVM 17, kotlinx.serialization-json 1.7.3, kotlinx-coroutines 1.9.0, JUnit 4.13.2, kotlinx-coroutines-test 1.9.0, kotlin-reflect (tests only). Same versions as `:core`.

**Spec:** `docs/superpowers/specs/2026-12-07-mike-node-contract-design.md`. Also read: `docs/superpowers/plans/2026-12-07-desktop-stage2-roadmap.md` (rulings 2, 3, 6, 7), `docs/design/mike-desktop/DESIGN.md` sections 4.1, 4.2, 5 and 14, and `docs/superpowers/research/2026-12-07-phone-ui-inventory.md` sections 1.2 and 2.

> **Amended during execution (2026-12-08).** Reviews changed this plan's
> design: `:node-contract` does not depend on `:core`, `:core` gets no
> `@Serializable`, every wire enum has `UNKNOWN`, and several types and
> intents were added or renamed. The text below is kept as it was written.
> What is true now is in the spec's "Amendments after plan 2A" and in the
> code.

## Global Constraints

- No change to how the phone app behaves. In `:core` this plan only adds `@Serializable` (and `@SerialName` where needed) to existing types. No field, default, name or function of an existing type changes.
- `:node-contract` and `:node-testkit` compile with no `android.*`, no `androidx.*`, and no dependency on `:app`, `:remote`, `:runtime`, `:web`, `:a11y` or `:workspace`.
- Package `dev.androidagent.node` for `:node-contract`; `dev.androidagent.node.testkit` for `:node-testkit`.
- Every type that appears in `NodeState`, `ChatState`, `Intent`, `IntentResult`, `Query`, `QueryResult` or `UiRequest` is `@Serializable`. No type in them holds a `java.io.File`, a `JsonObject`, a function, or an absolute path of a file. A file is a `FileRef`. A chat's project folder is the one path that travels, as text to show.
- No secret is in any state type. A password or a pasted sign-in code exists only as a field of a local-only intent.
- Every source file starts with the repository's licence header (copy it from `core/src/main/kotlin/dev/androidagent/core/Contracts.kt`).
- Build with `JAVA_HOME=C:\Program Files\Android\Android Studio\jbr`, `gradlew.bat`, `--no-daemon`.
- Do not edit `.github/workflows/android.yml`, `docs/ARCHITECTURE.md` or `PROGRESS.md`: other work is changing them. Put what belongs there in your report; the architect adds it at merge.
- In `settings.gradle.kts` add one new line, `include(":node-contract", ":node-testkit")`, directly after the line `include(":samples:connect-clock")`. Change no other line of it.
- Commits: conventional messages, no `git commit -s`, ending with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and `Signed-off-by: Claude Opus 5.5 <noreply@anthropic.com>`. No push, no pull request.

## Review Focus

1. A new intent added later without a scope would default to any UI. The scope test must fail when an intent class is missing from its expected list.
2. A type that serializes today but not after someone adds a field of a non-serializable type: the round-trip test must build every sealed subclass, found by reflection, not by a hand-kept list alone.
3. Sign-in material (`loginUrl`, `userCode`) leaving the node: `forRemote()` must clear it wherever it sits in `NodeState`.
4. The same intent id performed twice must act once. The fake node must show this behaviour, so UI code is written against it.
5. A `ChatState` for a deleted chat: collectors must get one value with `gone = true`, not silence and not an exception.

---

### Task 1: `:node-contract`

**Files:**
- Modify: `settings.gradle.kts` (one line, see Global Constraints)
- Modify: files of `:core` that declare the types listed in step 1 (annotations only)
- Create: `node-contract/build.gradle.kts`
- Create: `node-contract/src/main/kotlin/dev/androidagent/node/MikeNode.kt`, `NodeState.kt`, `ChatState.kt`, `Intents.kt`, `Queries.kt`, `UiRequests.kt`, `FileRef.kt`, `RemoteView.kt`, `ContractJson.kt`
- Test: `node-contract/src/test/kotlin/dev/androidagent/node/ContractSerializationTest.kt`, `IntentScopeTest.kt`, `RemoteViewTest.kt`, `ChatSummaryTest.kt`

**Interfaces:**
- Consumes: `:core` types `EngineKind`, `RunPhase`, `RunOutcome`, `UserQuestion`, `TokenUsage`, `UsageLimit`, `ResetCredits`, `AgentModel`, `AgentSkill`, `SavedAccount`, `RuntimePhase`, `LimitPlan`, `LimitStop`.
- Produces: everything in the code blocks below, with exactly these names. Tasks and plans after this one are written against them.

- [ ] **Step 1: Make the reused `:core` types serializable**

Add `@Serializable` to these types where it is missing, and to every type they hold: `RunPhase`, `RunOutcome`, `RuntimePhase`, `UserQuestion`, `TokenUsage`, `UsageLimit`, `ResetCredit`, `ResetCredits`, `ReasoningEffortOption`, `AgentModel`, `LimitReached`. `EngineKind`, `AgentSkill`, `SavedAccount`, `LimitPlan` and `LimitStop` already have it. Run `gradlew.bat :core:test --no-daemon`. Expected: the same number of tests as before your change, all passing. Write both counts in your report.

- [ ] **Step 2: Create the module**

`node-contract/build.gradle.kts`: the same plugins, Kotlin target and Java versions as `core/build.gradle.kts`; `api(project(":core"))`; test dependencies `junit:junit:4.13.2`, `org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0`, `org.jetbrains.kotlin:kotlin-reflect`.

- [ ] **Step 3: Write the failing tests**

`ContractSerializationTest`:
- `everyIntentSurvivesARoundTrip`: a list holds one instance of each `Intent` subclass. Assert that the set of classes in the list equals the set of all final subclasses of `Intent` found by reflection (walk `sealedSubclasses`), then that `ContractJson.decodeFromString<Intent>(ContractJson.encodeToString<Intent>(x)) == x` for each.
- The same pair of assertions for `IntentResult`, `Query`, `QueryResult`, `UiRequest` and `SignIn`.
- `aFullNodeStateSurvivesARoundTrip` and `aFullChatStateSurvivesARoundTrip`: build values with every field set to a non-default value, round-trip, assert equality.
- `anUnknownFieldIsIgnored`: decoding `{"chatId":"c","futureField":1}` as `ChatState` gives `ChatState(chatId = "c")`.

`IntentScopeTest`:
- `exactlyTheseIntentsAreLocalOnly`: the set of simple names of the `Intent` subclasses whose instance (from the list above) has `scope == IntentScope.LOCAL_ONLY` equals: `CloseBlankChat, StageFiles, SetPermission, SetDefaultPermission, RenameNode, PrepareEngine, StartSignIn, CompleteSignIn, CancelSignIn, SignOut, AddCodexAccount, SwitchCodexAccount, RemoveCodexAccount, RefreshAccount, AcceptConsent, WithdrawConsent, DownloadUpdate, InstallUpdate`.

`RemoteViewTest`:
- `signInMaterialDoesNotLeaveTheNode`: a `NodeState` whose Codex engine has `SignIn.InProgress(loginUrl = "https://x", userCode = "ABCD-1234", needsPastedCode = false)` gives, after `forRemote()`, `SignIn.InProgress(loginUrl = null, userCode = null, needsPastedCode = false)`, and every other field equal.
- `aLocalOnlyIntentIsNotAllowedFromARemoteUi`: `SetPermission(...).allowedFrom(remote = true)` is false, `allowedFrom(remote = false)` is true; `RenameChat(...)` is true for both.

`ChatSummaryTest` (the sections of `DESIGN.md` 4.1):
- `needsYou` is true for status `NEEDS_APPROVAL`, `NEEDS_ANSWER`, `NEEDS_PANEL`, `LIMIT_REACHED`, `STOP_UNCONFIRMED`, `QUEUE_HELD`; true for `FAILED` with `unread = true`; false for `FAILED` with `unread = false`; false for every other status.
- `working` is true for `STARTING`, `WORKING`, `STOPPING`, `WAITING_FOR_RESET` and false for the rest.
- No status is both.

Run `gradlew.bat :node-contract:test --no-daemon`. Expected: compilation fails, the types do not exist.

- [ ] **Step 4: Write the contract**

`MikeNode.kt`:

```kotlin
const val CONTRACT_VERSION = 1

/**
 * One Mike node, as a UI sees it. The same interface is used by a UI in the
 * node's own process and, later, by a UI on another machine.
 *
 * [perform] returns when the node has checked the intent and taken it on. It
 * never waits for a turn, a sign-in or a download to finish; their progress is
 * in [state] and [chat]. An intent id is acted on once: performing an id the
 * node has already seen returns the first result again and does nothing else.
 * A caller that does not know whether an intent arrived asks with
 * [Query.Outcome]; it never performs the intent again under a new id.
 */
interface MikeNode {
    val info: NodeInfo
    val state: StateFlow<NodeState>
    /** One chat in full, while collected. A chat that is deleted or unknown gives one value with `gone = true`. */
    fun chat(chatId: String): Flow<ChatState>
    /** What the node asks a UI to do. The UI that handles one performs [AcknowledgeRequest]. */
    val requests: Flow<UiRequest>
    suspend fun perform(intent: Intent): IntentResult
    suspend fun ask(query: Query): QueryResult
}

/** What a UI in the node's own process may also do. Never offered to a UI on another machine. */
interface LocalNode : MikeNode {
    /** The file [ref] names, on this machine; null when it is gone or outside the chat's folders. */
    fun localFile(ref: FileRef): java.io.File?
}

@Serializable enum class NodeKind { PHONE, DESKTOP, SERVER }

@Serializable
data class NodeInfo(
    val id: String,
    val kind: NodeKind,
    val appVersion: String,
    val contractVersion: Int = CONTRACT_VERSION,
    val capabilities: Set<String> = emptySet(),
)

object NodeCapability {
    const val PROJECT_FOLDERS = "project-folders"
    const val DEVICE_TOOLS = "device-tools"
    const val VOICE = "voice"
    const val SSH_COMPUTERS = "ssh-computers"
    const val RULES = "rules"
}
```

`FileRef.kt`:

```kotlin
@Serializable enum class FileRoot { CHAT, PROJECT }

/** A file of a chat. [path] is relative to the root, with forward slashes, and never holds `..`. */
@Serializable
data class FileRef(
    val chatId: String,
    val root: FileRoot,
    val path: String,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String? = null,
    /** Lower-case hex. Always set for a file attached to a message; may be null in a folder listing. */
    val sha256: String? = null,
)

@Serializable enum class FileChange { ADDED, MODIFIED, DELETED }

@Serializable
data class FileEntry(val ref: FileRef, val isDirectory: Boolean, val modifiedAt: Long, val change: FileChange? = null)
```

`FileRef`'s `init` requires that `path` is not absolute, has no `\`, and no segment equal to `..`; add a test for each to `ContractSerializationTest`.

`NodeState.kt`:

```kotlin
@Serializable enum class NodePhase { STARTING, READY, FAILED }

@Serializable
data class NodeState(
    val phase: NodePhase = NodePhase.STARTING,
    /** Why [phase] is FAILED, in words for the user. */
    val problem: String? = null,
    /** Every chat this node holds, latest activity first. */
    val chats: List<ChatSummary> = emptyList(),
    /** The queued turns of every chat, in the order they will start. */
    val queue: List<QueuedItem> = emptyList(),
    val engines: List<EngineState> = emptyList(),
    val codexAccounts: CodexAccounts = CodexAccounts(),
    val settings: NodeSettings = NodeSettings(),
    val memory: MemorySummary = MemorySummary(),
    val consent: Consent = Consent(),
    val recentFolders: List<RecentFolder> = emptyList(),
    /** Paired nodes. Empty until nodes can be linked. */
    val nodes: List<PairedNode> = emptyList(),
    val update: AppUpdate = AppUpdate(),
)

@Serializable
enum class ChatStatus {
    NEEDS_APPROVAL, NEEDS_ANSWER, NEEDS_PANEL, LIMIT_REACHED, STOP_UNCONFIRMED, QUEUE_HELD,
    FAILED, STARTING, WORKING, STOPPING, WAITING_FOR_RESET, DONE, STOPPED, IDLE,
}

@Serializable data class ChatFolder(val path: String, val name: String)

@Serializable
data class ChatSummary(
    val id: String,
    val title: String,
    val homeNodeId: String,
    val engine: EngineKind,
    val createdAt: Long,
    val lastActivityAt: Long,
    val titlePending: Boolean = false,
    /** The project folder the chat works in; null for a general chat. */
    val folder: ChatFolder? = null,
    val parentChatId: String? = null,
    val pinned: Boolean = false,
    /** Order among pinned chats, lowest first. */
    val pinOrder: Long = 0,
    /** Nothing has been sent in this chat yet. */
    val blank: Boolean = false,
    val status: ChatStatus = ChatStatus.IDLE,
    /** What the status is about: the command, the question, the failure, the tool. Not a sentence for the UI. */
    val statusDetail: String? = null,
    /** When the run started, or when the request began to wait. */
    val statusSince: Long? = null,
    /** When a usage limit resets, for LIMIT_REACHED and WAITING_FOR_RESET. */
    val resumesAt: Long? = null,
    /** The status comes from a helper of this chat, not from the chat's own run. */
    val fromHelper: Boolean = false,
    /** The user has not seen the latest outcome or reply. */
    val unread: Boolean = false,
    /** The first line of the last reply. */
    val preview: String? = null,
    val queuedCount: Int = 0,
    val helperCount: Int = 0,
) {
    /** In the "Needs you" section of the list; `ChatSummaryTest` pins the rule. */
    val needsYou: Boolean
    /** In the "Working" section of the list; `ChatSummaryTest` pins the rule. */
    val working: Boolean
}

@Serializable
data class QueuedItem(
    val id: String,
    val chatId: String,
    val text: String,
    val attachments: List<FileRef> = emptyList(),
    val engine: EngineKind? = null,
    val model: String? = null,
    val effort: String? = null,
    val planMode: Boolean = false,
    /** A Stop holds it; it starts only after ResumeQueue or SendQueuedNow. */
    val held: Boolean = false,
)

@Serializable
data class RuntimeView(
    val phase: RuntimePhase = RuntimePhase.MISSING,
    val message: String = "",
    val progress: Float? = null,
    val version: String? = null,
)

@Serializable
sealed interface SignIn {
    @Serializable @SerialName("unknown") data object Unknown : SignIn
    @Serializable @SerialName("signedOut") data object SignedOut : SignIn
    /** [loginUrl] and [userCode] are for the node's own screen only; see `forRemote`. */
    @Serializable @SerialName("inProgress")
    data class InProgress(val loginUrl: String? = null, val userCode: String? = null, val needsPastedCode: Boolean = false) : SignIn
    @Serializable @SerialName("signedIn") data class SignedIn(val label: String) : SignIn
}

@Serializable
data class EngineState(
    val kind: EngineKind,
    val runtime: RuntimeView = RuntimeView(),
    val signIn: SignIn = SignIn.Unknown,
    val models: List<AgentModel> = emptyList(),
    val usage: List<UsageLimit> = emptyList(),
    val usageReadAt: Long? = null,
    /** A sign-in, a sign-out or an account switch is under way. */
    val busy: Boolean = false,
) {
    /** A chat can run on this engine now. */
    val ready: Boolean get() = (runtime.phase == RuntimePhase.READY || runtime.phase == RuntimePhase.RUNNING) && signIn is SignIn.SignedIn
}

@Serializable
data class CodexAccounts(
    val accounts: List<SavedAccount> = emptyList(),
    val activeId: String? = null,
    val switching: Boolean = false,
    val resetCredits: Map<String, ResetCredits> = emptyMap(),
)

@Serializable enum class PermissionLevel { ASK, FULL }

@Serializable data class EngineDefault(val model: String? = null, val effort: String? = null)

@Serializable
data class NodeSettings(
    val nodeName: String = "",
    val defaultEngine: EngineKind = EngineKind.CODEX,
    val engineDefaults: Map<EngineKind, EngineDefault> = emptyMap(),
    val longContext: Boolean = false,
    val defaultPermission: PermissionLevel = PermissionLevel.ASK,
)

@Serializable
data class MemorySummary(
    val enabled: Boolean = false,
    val autoLearn: Boolean = false,
    val nightlyHour: Int? = null,
    val busy: Boolean = false,
    val nextRunAt: Long? = null,
    val hasProfile: Boolean = false,
)

@Serializable data class Consent(val accepted: Boolean = false, val acceptedAt: Long? = null, val textVersion: Int = 0)
@Serializable data class RecentFolder(val path: String, val name: String, val lastUsedAt: Long)
@Serializable data class PairedNode(val id: String, val name: String, val kind: NodeKind, val reachable: Boolean)

@Serializable enum class UpdatePhase { IDLE, CHECKING, AVAILABLE, DOWNLOADING, READY, FAILED }

@Serializable
data class AppUpdate(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val version: String? = null,
    val progress: Float? = null,
    val notesUrl: String? = null,
    val message: String? = null,
)
```

`ChatState.kt`:

```kotlin
@Serializable
data class ChatState(
    val chatId: String,
    /** The chat was deleted or is unknown. Every other field is at its default. */
    val gone: Boolean = false,
    val loading: Boolean = false,
    /** The same value as this chat's entry in `NodeState.chats`. */
    val summary: ChatSummary? = null,
    val messages: List<ChatMessageView> = emptyList(),
    val run: RunView = RunView(),
    val composer: ComposerState = ComposerState(),
    val models: ModelSelection = ModelSelection(),
    val planMode: Boolean = false,
    val permission: PermissionLevel = PermissionLevel.ASK,
    val usage: TokenUsage? = null,
    val limit: LimitView? = null,
    /** Files that go with the next message. */
    val staged: List<FileRef> = emptyList(),
    val queued: List<QueuedItem> = emptyList(),
    val queueHeld: Boolean = false,
    val draft: Draft = Draft(),
    /** Set while the chat's history is being compacted. */
    val compactingSince: Long? = null,
    val helpers: List<HelperView> = emptyList(),
    val skills: List<AgentSkill> = emptyList(),
    val commands: List<CommandView> = emptyList(),
    val engineThreadId: String? = null,
)

/** A message as stored. Folding messages into rows is presentation logic and stays with the UI. */
@Serializable
data class ChatMessageView(
    val id: String,
    val role: String,
    val text: String,
    val createdAt: Long,
    val state: String = "complete",
    val attachments: List<FileRef> = emptyList(),
)

@Serializable enum class ApprovalChoice { ALLOW, ALLOW_FOR_CHAT, DENY }

/** An approval in the node's words. The engine's own request never reaches a UI. */
@Serializable
data class ApprovalCard(
    val requestId: String,
    val title: String,
    val summary: String,
    val command: String? = null,
    /** What the engine offered. ALLOW_FOR_CHAT is present only when the engine has it. */
    val choices: Set<ApprovalChoice> = setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY),
    val waitingSince: Long? = null,
)

@Serializable data class PanelButtonView(val id: String, val label: String, val primary: Boolean = false)

/** A `show_ui` panel as text and buttons. The full panel joins the contract when the desktop can draw it. */
@Serializable
data class PanelCard(val id: String, val title: String, val text: String, val buttons: List<PanelButtonView> = emptyList())

@Serializable
data class RunView(
    val phase: RunPhase = RunPhase.IDLE,
    val runId: String? = null,
    /** The node's own short English line, as the phone shows it. */
    val status: String = "",
    val tool: String? = null,
    val startedAt: Long? = null,
    /** This chat shows a helper's run; its own composer can still start a turn. */
    val delegated: Boolean = false,
    val approval: ApprovalCard? = null,
    val question: UserQuestion? = null,
    val panel: PanelCard? = null,
    /** Null while the run is live and for a chat that has not run. */
    val outcome: RunOutcome? = null,
    /** False when a Stop could not be confirmed. */
    val stopConfirmed: Boolean? = null,
    val failure: String? = null,
) {
    val active: Boolean get() = phase != RunPhase.IDLE && phase != RunPhase.ERROR
}

/** AUTO is valid only in [Submit]: the node chooses. */
@Serializable enum class Delivery { AUTO, SEND, STEER, QUEUE }
@Serializable enum class DeliveryForce { ATTACHMENTS, RUN_STARTING, ENGINE_CANNOT_STEER }
@Serializable enum class ComposerBlock { LOADING, COMPACTING, NO_ENGINE_READY, HOME_NOT_REACHABLE }

/** What the composer may do now, decided by the node so that no UI decides it again. */
@Serializable
data class ComposerState(
    val canSubmit: Boolean = true,
    val blocked: ComposerBlock? = null,
    /** What a Submit with Delivery.AUTO does now. Never AUTO. */
    val delivery: Delivery = Delivery.SEND,
    /** What the user may choose now. Never holds AUTO. */
    val choices: Set<Delivery> = setOf(Delivery.SEND),
    /** Why the chat is running and [choices] still has one entry. */
    val forced: DeliveryForce? = null,
    /** Typed text would answer the waiting approval or question. */
    val answersRequest: Boolean = false,
    val canStop: Boolean = false,
    val canCompact: Boolean = false,
    val canPlan: Boolean = false,
    val canRunEngineCommands: Boolean = false,
    /** True until the first message is sent. */
    val canChangeFolder: Boolean = false,
)

@Serializable
data class PendingPickView(val engine: EngineKind, val model: String? = null, val effort: String? = null,
    /** True when the pick waits for the chat to be free and its queue empty; false when it applies to the next message. */
    val waitsForIdle: Boolean = false)

@Serializable
data class ModelSelection(
    val engine: EngineKind = EngineKind.CODEX,
    val model: String? = null,
    val effort: String? = null,
    val pending: PendingPickView? = null,
    /** Every model this chat can pick, of every engine that can run it. */
    val catalog: List<AgentModel> = emptyList(),
    val loading: Boolean = false,
)

@Serializable
data class LimitOptionView(val target: String, val engine: EngineKind, val account: String? = null, val freeAt: Long? = null, val current: Boolean = false)

@Serializable
data class LimitView(val plan: LimitPlan? = null, val stop: LimitStop? = null, val options: List<LimitOptionView> = emptyList())

@Serializable data class Draft(val text: String = "", /** Goes up only when the node itself sets the text. */ val version: Long = 0)

@Serializable
data class HelperView(
    val id: String,
    val chatId: String?,
    val title: String,
    val task: String,
    val status: String,
    val progress: String? = null,
    val result: String? = null,
    val model: String? = null,
    val effort: String? = null,
    val active: Boolean = false,
)

@Serializable
data class CommandView(val name: String, val description: String, val argumentHint: String = "", val builtIn: Boolean = false)
```

`Intents.kt`. Every intent is a `@Serializable data class` with `@SerialName` equal to its simple name, `id: String` first, and `chatId: String` second when it is a `ChatIntent`. The ones marked local override `scope`.

```kotlin
@Serializable enum class IntentScope { ANY_UI, LOCAL_ONLY }

@Serializable
sealed interface Intent {
    val id: String
    val scope: IntentScope get() = IntentScope.ANY_UI
}
sealed interface ChatIntent : Intent { val chatId: String }

fun Intent.allowedFrom(remote: Boolean): Boolean = !remote || scope == IntentScope.ANY_UI
```

| Intent | Fields after `id` | Accepted value | Scope |
|---|---|---|---|
| `CreateChat` | `engine: EngineKind? = null`, `folder: String? = null` | the new chat's id | any |
| `CloseBlankChat` | `chatId` | | local |
| `SetChatFolder` | `chatId`, `folder: String?` | | any |
| `RenameChat` | `chatId`, `title: String` | | any |
| `DeleteChat` | `chatId` | | any |
| `PinChat` | `chatId`, `pinned: Boolean` | | any |
| `MovePin` | `chatId`, `beforeChatId: String?` | | any |
| `MarkSeen` | `chatId` | | any |
| `MarkUnread` | `chatId` | | any |
| `SaveDraft` | `chatId`, `text: String` | | any |
| `Submit` | `chatId`, `text: String`, `delivery: Delivery = Delivery.AUTO` | the id of the message or queued turn | any |
| `StageFiles` | `chatId`, `paths: List<String>` | | local |
| `StageChatFile` | `chatId`, `file: FileRef` | | any |
| `UnstageFile` | `chatId`, `file: FileRef` | | any |
| `SetPlanMode` | `chatId`, `on: Boolean` | | any |
| `Compact` | `chatId` | | any |
| `PostStatusNote` | `chatId` | | any |
| `StopChat` | `chatId` | | any |
| `StopAll` | | | any |
| `CancelQueued` | `chatId`, `turnId: String` | | any |
| `EditQueued` | `chatId`, `turnId: String`, `text: String` | | any |
| `SendQueuedNow` | `chatId`, `turnId: String` | | any |
| `ResumeQueue` | `chatId` | | any |
| `AnswerApproval` | `chatId`, `requestId: String`, `choice: ApprovalChoice` | | any |
| `AnswerQuestion` | `chatId`, `questionId: String`, `answer: String?` | | any |
| `AnswerPanel` | `chatId`, `panelId: String`, `buttonId: String?`, `values: Map<String, String> = emptyMap()` | | any |
| `PickModel` | `chatId`, `engine: EngineKind`, `model: String?` | | any |
| `PickEffort` | `chatId`, `effort: String?` | | any |
| `SetPermission` | `chatId`, `level: PermissionLevel` | | local |
| `SaveLimitPlan` | `chatId`, `plan: LimitPlan` | | any |
| `ContinueAtReset` | `chatId` | | any |
| `CancelLimitWait` | `chatId` | | any |
| `ContinueAfterLimit` | `chatId` | | any |
| `SwitchAfterLimit` | `chatId`, `target: String` | | any |
| `DismissLimit` | `chatId` | | any |
| `SetDefaultEngine` | `engine: EngineKind` | | any |
| `SetEngineDefault` | `engine: EngineKind`, `model: String?`, `effort: String?` | | any |
| `SetLongContext` | `on: Boolean` | | any |
| `SetDefaultPermission` | `level: PermissionLevel` | | local |
| `RenameNode` | `name: String` | | local |
| `PrepareEngine` | `engine: EngineKind` | | local |
| `StartSignIn` | `engine: EngineKind` | | local |
| `CompleteSignIn` | `engine: EngineKind`, `code: String` | | local |
| `CancelSignIn` | `engine: EngineKind` | | local |
| `SignOut` | `engine: EngineKind` | | local |
| `AddCodexAccount` | | | local |
| `SwitchCodexAccount` | `accountId: String` | | local |
| `RemoveCodexAccount` | `accountId: String` | | local |
| `RefreshAccount` | `engine: EngineKind` | | local |
| `RefreshUsage` | `engine: EngineKind` | | any |
| `RefreshModels` | | | any |
| `SetMemoryEnabled` | `on: Boolean` | | any |
| `SetMemoryAutoLearn` | `on: Boolean` | | any |
| `SetMemoryNightlyHour` | `hour: Int?` | | any |
| `WriteMemoryProfile` | `text: String` | | any |
| `ClearMemory` | | | any |
| `RestoreMemoryBackup` | `backupId: String` | | any |
| `RunMemoryReviewNow` | | | any |
| `AcceptConsent` | `textVersion: Int` | | local |
| `WithdrawConsent` | | | local |
| `CheckForUpdate` | | | any |
| `DownloadUpdate` | | | local |
| `InstallUpdate` | | | local |
| `AcknowledgeRequest` | `requestId: String` | | any |

The sign-in intent is named `StartSignIn`, because `SignIn` is the state type.

`CompleteSignIn.toString()` must not print `code`: override it to print `CompleteSignIn(id=…, engine=…)`, and test that.

```kotlin
@Serializable enum class RefusalCode { NOT_FOUND, BUSY, NOT_ALLOWED, LOCAL_ONLY, UNSUPPORTED, INVALID, CONFLICT, NOT_READY, FAILED }

@Serializable
sealed interface IntentResult {
    val intentId: String
    @Serializable @SerialName("accepted") data class Accepted(override val intentId: String, val value: String? = null) : IntentResult
    /** [message] is a sentence for the user, in English. */
    @Serializable @SerialName("refused") data class Refused(override val intentId: String, val code: RefusalCode, val message: String) : IntentResult
}
```

`Queries.kt`:

```kotlin
@Serializable
sealed interface Query {
    /** What happened to an intent this caller sent. */
    @Serializable @SerialName("outcome") data class Outcome(val intentId: String) : Query
    @Serializable @SerialName("files") data class Files(val chatId: String, val root: FileRoot, val folder: String = "") : Query
    @Serializable @SerialName("memoryProfile") data object MemoryProfile : Query
    @Serializable @SerialName("searchChats") data class SearchChats(val text: String, val limit: Int = 20) : Query
}

@Serializable data class MemoryBackup(val id: String, val savedAt: Long)
@Serializable data class ChatHit(val chatId: String, val title: String, val snippet: String? = null, val messageId: String? = null)

@Serializable
sealed interface QueryResult {
    /** [result] is null when the node never saw that intent. */
    @Serializable @SerialName("outcome") data class Outcome(val result: IntentResult?) : QueryResult
    @Serializable @SerialName("files") data class Files(val entries: List<FileEntry>, val truncated: Boolean = false) : QueryResult
    @Serializable @SerialName("memoryProfile") data class MemoryProfile(val text: String, val backups: List<MemoryBackup> = emptyList()) : QueryResult
    @Serializable @SerialName("chats") data class Chats(val hits: List<ChatHit>) : QueryResult
    @Serializable @SerialName("failed") data class Failed(val code: RefusalCode, val message: String) : QueryResult
}
```

`UiRequests.kt`:

```kotlin
@Serializable
sealed interface UiRequest {
    val id: String
    @Serializable @SerialName("openChat") data class OpenChat(override val id: String, val chatId: String) : UiRequest
    /** Put [text] in the chat's composer. The node has already raised the draft's version. */
    @Serializable @SerialName("seedDraft") data class SeedDraft(override val id: String, val chatId: String, val text: String) : UiRequest
    @Serializable @SerialName("openSettings") data class OpenSettings(override val id: String, val page: String) : UiRequest
}
```

`RemoteView.kt`: `fun NodeState.forRemote(): NodeState` (clears `loginUrl` and `userCode` of every `SignIn.InProgress`).

`ContractJson.kt`: `val ContractJson: Json = Json { ignoreUnknownKeys = true; encodeDefaults = false }`.

- [ ] **Step 5: Run the tests**

Run: `gradlew.bat :node-contract:test :core:test --no-daemon`
Expected: all pass; the `:core` count equals the count of step 1.

- [ ] **Step 6: Prove the module is free of platform types**

Run: `gradlew.bat :node-contract:dependencies --configuration runtimeClasspath --no-daemon` and check that no line names `android`, `androidx`, or a project other than `:core` and `:connect-protocol`. Search the module's sources for `java.io.File`: the only hit allowed is `LocalNode.localFile`.

- [ ] **Step 7: Commit**

```bash
git add settings.gradle.kts core node-contract
git commit -m "feat(node): add the node contract module"
```

---

### Task 2: `:node-testkit`

**Files:**
- Create: `node-testkit/build.gradle.kts`
- Create: `node-testkit/src/main/kotlin/dev/androidagent/node/testkit/ScriptedNode.kt`, `ScriptedRun.kt`, `SampleNodes.kt`
- Test: `node-testkit/src/test/kotlin/dev/androidagent/node/testkit/ScriptedNodeTest.kt`, `ScriptedRunTest.kt`, `SampleNodesTest.kt`

**Interfaces:**
- Consumes: everything Task 1 produced.
- Produces:

```kotlin
class ScriptedNode(
    override val info: NodeInfo = NodeInfo(id = "node-test", kind = NodeKind.DESKTOP, appVersion = "0.0.0-test"),
    initial: NodeState = NodeState(phase = NodePhase.READY),
    private val clock: () -> Long = { 0L },
) : LocalNode {
    /** Every intent received, in order, including ones refused. A repeated id is listed once. */
    val performed: List<Intent>
    fun setState(change: (NodeState) -> NodeState)
    /** Change one chat. Creates it when absent, and keeps `NodeState.chats` equal to the chats' summaries. */
    fun setChat(chatId: String, change: (ChatState) -> ChatState)
    fun removeChat(chatId: String)
    fun request(request: UiRequest)
    /** Runs before the default handling. Returning null lets the default handle the intent. */
    fun onIntent(handler: suspend ScriptedNode.(Intent) -> IntentResult?)
    fun onQuery(handler: suspend ScriptedNode.(Query) -> QueryResult?)
    /** Files that `localFile` answers, by reference. */
    fun putLocalFile(ref: FileRef, file: java.io.File)
    /** Play [script] as the run of [chatId]. Suspends until the script ends, is stopped, or waits for the user. */
    suspend fun play(chatId: String, script: ScriptedRun)
}

class ScriptedRun private constructor(...) {
    companion object { fun build(block: Builder.() -> Unit): ScriptedRun }
    class Builder {
        fun thinking(millis: Long = 0)
        fun step(text: String, millis: Long = 0)          // one activity message
        fun approval(title: String, command: String?, choices: Set<ApprovalChoice> = setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY))
        fun question(question: String, options: List<String> = emptyList())
        fun reply(text: String, chunks: Int = 1)          // an assistant message, streamed in [chunks] parts
        fun fail(message: String)
        fun limitReached(resetsAt: Long)
    }
}

object SampleNodes {
    fun empty(): ScriptedNode          // ready, signed in, no chats
    fun firstRun(): ScriptedNode       // consent not accepted, no engine signed in
    fun busy(): ScriptedNode           // one chat in every ChatStatus, two of them in project folders, one pinned
}
```

Default handling of `ScriptedNode.perform`, which exists so a UI can be clicked through and is not a model of the real node's rules:
- An id seen before returns the first result again and changes nothing.
- An intent whose chat does not exist is `Refused(NOT_FOUND)`.
- `CreateChat` adds a blank chat with `composer.canChangeFolder = true` and answers its id. `DeleteChat` removes the chat; its collectors get `gone = true`. `RenameChat`, `PinChat`, `MarkSeen`, `MarkUnread`, `SaveDraft`, `SetPlanMode`, `SetChatFolder`, `SetPermission`, `PickModel`, `PickEffort`, `StageChatFile` and `UnstageFile` change the matching field. `SaveDraft` does not change `draft.version`.
- `Submit` on an idle chat appends a user message with the staged files, clears `staged` and the draft, and answers the message id. On a chat with an active run it follows `composer.delivery` when `delivery` is AUTO: a steer appends a user message; a queue adds a `QueuedItem`. A `delivery` not in `composer.choices` is `Refused(INVALID)`.
- `StopChat` ends the playing script, sets the run's outcome to `STOPPED`, and marks the chat's queued items `held`. `ResumeQueue` clears the hold. `CancelQueued` and `EditQueued` change the item. `SendQueuedNow` removes the item and appends it as a user message.
- `AnswerApproval` and `AnswerQuestion` clear the card and let a waiting script go on; a `DENY` appends a note and ends the script.
- Every other intent is `Accepted` and changes nothing.
- `ask(Query.Outcome)` answers from the recorded results. `Query.Files` answers the entries set with `putLocalFile` for that chat. Other queries answer empty results.

While a script plays, the fake keeps `ChatState.run`, `ChatState.composer` (`canStop`, `delivery = STEER`, `choices = {STEER, QUEUE}`) and the chat's `ChatSummary.status` in step: `WORKING` while it thinks or steps, `NEEDS_APPROVAL` or `NEEDS_ANSWER` while it waits, then `DONE` with `unread = true`, `FAILED` or `LIMIT_REACHED`. Time passes through `delay`, so a test with a `TestScope` controls it.

- [ ] **Step 1: Create the module**

`node-testkit/build.gradle.kts`: plugins and targets as `:node-contract`; `api(project(":node-contract"))`; test dependencies as in Task 1.

- [ ] **Step 2: Write the failing tests**

`ScriptedNodeTest`:
- `anIntentIdActsOnce`: `CreateChat("i1")` twice gives the same chat id both times and one chat in `state`.
- `anUnknownChatIsRefused`: `RenameChat("i2", "nope", "x")` gives `Refused` with `NOT_FOUND`.
- `aDeletedChatTellsItsCollectors`: collect `chat(id)`, perform `DeleteChat`, the last value has `gone = true`.
- `aChatNeverCreatedIsGone`: `chat("nope").first().gone` is true.
- `theChatListFollowsTheChats`: after `setChat("c") { it.copy(summary = it.summary!!.copy(title = "T")) }`, `state.value.chats.single { it.id == "c" }.title == "T"`.
- `submitWhileIdleAppendsTheMessageAndClearsTheDraft`.
- `aDeliveryThatIsNotOfferedIsRefused`: idle chat, `Submit(delivery = Delivery.STEER)` gives `Refused` with `INVALID`.
- `stopHoldsThatChatsQueueOnly`: two chats with queued items; `StopChat` on one; its items have `held = true`, the other chat's do not.
- `theOutcomeQueryAnswersWhatPerformReturned`, and `Outcome` of an unknown id has `result == null`.
- `everyIntentIsRecordedOnce`.

`ScriptedRunTest` (with `runTest`):
- `aRunWalksThroughItsStatuses`: script `thinking(1000); step("Ran tests"); reply("Done")`. While suspended in the first delay the summary status is `WORKING` and `composer.canStop` is true; at the end the status is `DONE`, `unread` is true, the last message is the reply, and `run.outcome == RunOutcome.COMPLETED`.
- `anApprovalWaitsForItsAnswer`: after `approval(...)` the status is `NEEDS_APPROVAL` and `run.approval` is set; `AnswerApproval(ALLOW)` lets the script reach its reply.
- `aDenyEndsTheRun`.
- `stopEndsTheRunAsStopped`: `run.outcome == RunOutcome.STOPPED` and the status is `STOPPED`.
- `aStreamedReplyGrowsInPlace`: `reply("abcdef", chunks = 3)` gives one message id whose text grows `ab`, `abcd`, `abcdef`, with `state` `streaming` until the last.
- `aFailureAndALimitSetTheirStatuses`.

`SampleNodesTest`:
- `busyHoldsOneChatOfEveryStatus`: the set of statuses in `SampleNodes.busy().state.value.chats` equals `ChatStatus.entries.toSet()`.
- `everySampleSurvivesARoundTrip`: `NodeState` and each chat's `ChatState` of every sample encode and decode with `ContractJson` to an equal value.
- `firstRunHasNoConsentAndNoEngineReady`.

Run: `gradlew.bat :node-testkit:test --no-daemon`. Expected: compilation fails.

- [ ] **Step 3: Implement `ScriptedNode`, `ScriptedRun` and `SampleNodes`**

State lives in `MutableStateFlow`s guarded by one `Mutex`. `chat(chatId)` is a flow over the chat's own `MutableStateFlow`, or a single `ChatState(chatId, gone = true)` for an unknown id. The samples use only invented names, folders under `C:\Users\me\`, and the account label `personal`.

- [ ] **Step 4: Run the tests**

Run: `gradlew.bat :node-testkit:test :node-contract:test --no-daemon`
Expected: all pass.

- [ ] **Step 5: Commit**

```bash
git add node-testkit
git commit -m "feat(node): add a scripted fake node for UI work and tests"
```

---

## Gate of this plan

1. Task reviews, then one review of the whole diff.
2. The architect reads `node-contract/src/main` in full before plans 2C and 2D are written.
3. `gradlew.bat :core:test :node-contract:test :node-testkit:test :app:assembleDevDebug :app:lintDevDebug --no-daemon`.
