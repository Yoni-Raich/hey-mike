/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 *
 * This file is part of Hey Mike, which is dual-licensed. You may use it under
 * the terms of the GNU Affero General Public License, version 3, as published
 * by the Free Software Foundation, or under a commercial license from the
 * copyright holder. See LICENSE, LICENSE-COMMERCIAL.md and NOTICE.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package dev.androidagent.core

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.io.File

enum class ConnectionPhase { DISCONNECTED, DISCOVERING, PAIRING, CONNECTING, CONNECTED, ERROR }
/**
 * Mike's own ADB connection, plus what Android says about it. [phase] is the
 * connection; the rest is why it is or is not there, so a phone whose
 * Wireless debugging is on is never shown as "off" just because Mike is not
 * connected yet.
 */
data class AdbStatus(
    val phase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
    val message: String = "Not connected",
    val port: Int? = null,
    /** Android's Wireless debugging switch; null when it cannot be read. */
    val wirelessDebugging: Boolean? = null,
    /** Mike holds a pairing identity. */
    val paired: Boolean = false,
    /**
     * adbd refused that identity: Android dropped the pairing, which it does
     * after 7 days without a connection or when authorizations are revoked.
     * Only pairing again fixes it, so retrying is pointless.
     */
    val pairingRejected: Boolean = false,
    /** Mike can flip Wireless debugging on itself, without opening Settings. */
    val canSwitchOn: Boolean = false,
)
data class AdbEndpoint(val port: Int, val pairing: Boolean, val host: String = "127.0.0.1")
data class CommandResult(val output: String, val exitCode: Int)
interface AdbTransport {
    val status: StateFlow<AdbStatus>
    suspend fun discover(): List<AdbEndpoint>
    suspend fun pair(port: Int, code: String)
    suspend fun connect(port: Int)
    suspend fun execute(command: String, timeoutMs: Long = 30_000): CommandResult
    suspend fun executeBytes(command: String, timeoutMs: Long = 30_000): ByteArray
    suspend fun cancelActive()
    suspend fun disconnect()
    suspend fun forgetPairing()
}

@Serializable
/**
 * [hasMessages] is false for a chat nobody has written in yet: it is not history, and it is not kept.
 *
 * [engine] runs the chat's next turn and [engineThreadId] is that engine's
 * thread. A chat can change engine between turns: the thread it leaves waits
 * in [parked], and [catchUpFrom] says what the engine it moves to has missed.
 */
data class ChatSession(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val engineThreadId: String? = null,
    val hasMessages: Boolean = true,
    val engine: EngineKind = EngineKind.CODEX,
    /** The thread of each engine this chat is not running on now. */
    val parked: Map<EngineKind, ParkedThread> = emptyMap(),
    /** Messages newer than this have not reached [engine]'s thread yet. Null when it has seen them all. */
    val catchUpFrom: Long? = null,
    /** A new chat's provisional name may be refined once by the agent. */
    val titlePending: Boolean = false,
    /** A delegated chat is still an ordinary chat; this link keeps its context visible. */
    val parentSessionId: String? = null,
    /** Explicit choices belong to this session, including delegated sessions. */
    val model: String? = null,
    val reasoningEffort: String? = null,
    /** The next turn starts from here instead of from [engineThreadId]; see [ChatBranch]. */
    val fork: ForkPoint? = null,
)

/** An engine's thread for a chat that now runs on another engine, and the time up to which it saw the chat. */
@Serializable
data class ParkedThread(val threadId: String, val seenUntil: Long)
@Serializable
/** [ChatMessage.state] of the `system` row that says why a run failed; its text is the raw reason. */
const val FAILED_RUN = "error"
/** The reply of a run that was stopped before it wrote anything, with the state `interrupted`. */
const val STOPPED_REPLY = "Stopped."
/** [ChatMessage.state] of a `system` row on a step that failed while the run went on: a plain first line, then the raw reason. */
const val FAILED_STEP = "failed"

data class ChatMessage(val id: String, val sessionId: String, val role: String, val text: String, val createdAt: Long, val state: String = "complete", val attachmentPaths: List<String> = emptyList())
interface SessionStore {
    val sessions: StateFlow<List<ChatSession>>
    /** A new chat that starts on [engine]. */
    suspend fun createSession(engine: EngineKind): ChatSession
    suspend fun createSession(): ChatSession = createSession(EngineKind.CODEX)
    suspend fun createChildSession(parentSessionId: String, engine: EngineKind, title: String): ChatSession =
        error("This store does not support child chats.")
    suspend fun setParent(sessionId: String, parentSessionId: String) {}
    suspend fun setModelChoice(sessionId: String, model: String?, reasoningEffort: String?) {}
    suspend fun loadAgentTasks(): List<SessionAgentTask> = emptyList()
    suspend fun saveAgentTask(task: SessionAgentTask) { error("This store does not support agent receipts.") }
    suspend fun getSession(id: String): ChatSession?
    fun messages(sessionId: String): Flow<List<ChatMessage>>
    suspend fun append(message: ChatMessage)
    suspend fun updateMessage(id: String, text: String, state: String = "complete")
    suspend fun setThread(sessionId: String, threadId: String)
    /**
     * Run the chat's next turn on [engine]. The thread of the engine it leaves
     * is kept, and the one it had on [engine] before, if any, comes back; see
     * [EngineSwitch]. Nothing changes when the chat already runs on [engine].
     */
    suspend fun setEngine(sessionId: String, engine: EngineKind) {}
    /** The chat's engine has now been given everything said so far, on a thread of its own. */
    suspend fun markCaughtUp(sessionId: String) {}
    /** The chat's engine has not been given what was said after [since]; its next turn tells it. */
    suspend fun oweFrom(sessionId: String, since: Long) {}
    /** Keep where the engine's thread stood after the turn that ended with this message. */
    suspend fun saveTurnPoint(point: TurnPoint) {}
    suspend fun turnPoints(sessionId: String): List<TurnPoint> = emptyList()
    /** The last message an engine is told about ([ChatBranch.said]): where a turn that ends now is kept. */
    suspend fun lastSaid(sessionId: String): String? = messages(sessionId).first().lastOrNull(ChatBranch::said)?.id
    /**
     * Put [replacement] in the place of the user's message [messageId] and
     * delete everything after it. The chat's next turn goes on from before it;
     * see [ChatBranch]. Nothing changes when this fails.
     */
    suspend fun replaceFrom(messageId: String, replacement: ChatMessage) { error("This store cannot change a sent message.") }
    /**
     * A new chat that goes on from [messageId] of [sessionId], with that
     * message when [inclusive]. The first chat stays as it is.
     */
    suspend fun copySession(sessionId: String, messageId: String, inclusive: Boolean, title: String): ChatCopy =
        error("This store cannot continue a chat from an earlier message.")
    suspend fun rename(sessionId: String, title: String)
    /** Update a provisional name only; manual and finished names are protected. */
    suspend fun setAutomaticTitle(sessionId: String, title: String, complete: Boolean): Boolean = false
    suspend fun deleteSession(sessionId: String)
    fun workspace(sessionId: String): File
    /** Where Mike keeps its own files for a chat. Never the user's project folder. */
    fun privateFolder(sessionId: String): File = workspace(sessionId)
    /** A new chat with the id the caller (the node) chose. Fails when the id is taken or is not a plain id. */
    suspend fun createSession(engine: EngineKind, id: String): ChatSession =
        throw UnsupportedOperationException("This store does not take a chosen id.")
    /** Append one visible, ordered session event to the user's private workspace. */
    suspend fun appendTrace(sessionId: String, entry: JsonObject) {}
    /** Exact, unsent composer text. Kept per chat across navigation and restarts. */
    suspend fun saveComposerDraft(sessionId: String, text: String) {}
    suspend fun composerDraft(sessionId: String): String? = null
    suspend fun loadQueuedTurns(): List<QueuedTurn> = emptyList()
    suspend fun saveQueuedTurns(turns: List<QueuedTurn>) {}
}

enum class RuntimePhase { MISSING, PREPARING, READY, RUNNING, ERROR }
data class RuntimeStatus(val phase: RuntimePhase = RuntimePhase.MISSING, val message: String = "Runtime not ready", val progress: Float? = null, val version: String? = null)
interface RuntimeHost {
    val status: StateFlow<RuntimeStatus>
    val homeDirectory: File
    suspend fun prepare()
    suspend fun startAppServer(): Process
    suspend fun stop()
}

/** A process transport can reconnect while keeping the same agent and turn. */
interface RecoverableConnection {
    val reconnecting: Boolean
}

/** Which agent engine runs a turn. A chat can change it between turns. */
@Serializable
enum class EngineKind { CODEX, CLAUDE, ANTIGRAVITY }

/**
 * The chat a thread is opened for: its id, the engine it runs on, and
 * whether the user gave it full access. An engine that takes the level from
 * the chat sets its own sandbox or permission mode from [fullAccess]; one
 * that does not ignores it.
 */
data class ChatContext(val sessionId: String, val kind: EngineKind, val fullAccess: Boolean)

/** The engine's short name in the app's own words: "Codex", "Claude", or "Antigravity". */
val EngineKind.label: String
    get() = when (this) {
        EngineKind.CODEX -> "Codex"
        EngineKind.CLAUDE -> "Claude"
        EngineKind.ANTIGRAVITY -> "Antigravity"
    }

/** Intrinsic capabilities of an [EngineKind] shared across core, remote and UI. */
data class EngineCapabilities(
    val supportsPlanMode: Boolean,
    val supportsCompact: Boolean,
    val supportsSteer: Boolean,
    val requiresComputer: Boolean,
    val supportsDefaultEngine: Boolean,
    val supportsPersistedChoice: Boolean,
    val usesDisplayNames: Boolean,
    val defaultModelId: String? = null,
    val defaultModelLabel: String? = null,
)

/** Capability descriptor for each engine, replacing scattered engine-kind branches. */
val EngineKind.capabilities: EngineCapabilities
    get() = when (this) {
        EngineKind.CODEX -> EngineCapabilities(
            supportsPlanMode = true,
            supportsCompact = true,
            supportsSteer = true,
            requiresComputer = false,
            supportsDefaultEngine = true,
            supportsPersistedChoice = true,
            usesDisplayNames = false,
        )
        EngineKind.CLAUDE -> EngineCapabilities(
            supportsPlanMode = true,
            supportsCompact = true,
            supportsSteer = true,
            requiresComputer = false,
            supportsDefaultEngine = true,
            supportsPersistedChoice = true,
            usesDisplayNames = true,
        )
        EngineKind.ANTIGRAVITY -> EngineCapabilities(
            supportsPlanMode = false,
            supportsCompact = false,
            supportsSteer = false,
            requiresComputer = true,
            supportsDefaultEngine = false,
            supportsPersistedChoice = false,
            usesDisplayNames = true,
            defaultModelId = "antigravity",
            defaultModelLabel = "Computer default",
        )
    }

/**
 * Launches the official, unmodified Claude Code binary on this phone.
 *
 * The binary is downloaded at first run and never bundled or patched. The
 * host owns the loader, the private config dir, the network proxy and the
 * environment. Engines pass `claude` arguments, and the host adds a chat's
 * earlier turns to a transcript when asked ([extendTranscript]).
 */
interface ClaudeProcessHost {
    /** Changes when new chat processes will use a different runtime. Existing turns keep their process. */
    val runtimeIdentity: String get() = ""
    /** Install state of the active binary; READY once it is present and verified. */
    val status: StateFlow<RuntimeStatus>
    /** Private `HOME` for `claude`. `CLAUDE_CONFIG_DIR` lives below it; the app never reads its sign-in files. */
    val homeDirectory: File
    /** Explicit first installation, or use an already verified active build. */
    suspend fun prepare()
    /** Start `claude <args>` in [workingDirectory] with [extraEnv] on top of the host environment. */
    suspend fun start(args: List<String>, workingDirectory: File, extraEnv: Map<String, String> = emptyMap()): Process
    /** Stop every process this host started. */
    suspend fun stopAll()
    /**
     * Append [records] to Claude Code's transcript of [sessionId], where
     * `claude` runs; see [ClaudeTranscript.extend]. False when this host
     * cannot, and the chat gets its earlier turns as text instead.
     */
    suspend fun extendTranscript(workingDirectory: String, sessionId: String, records: List<String>): Boolean = false
    /** Claude Code's transcript of [sessionId] on this device, for [ClaudeTranscript.turns]; null when there is none here. */
    suspend fun transcript(sessionId: String): File? = null
}

data class ToolDefinition(val name: String, val description: String, val inputSchema: JsonObject)
data class ToolResult(val text: String, val imageBase64: String? = null, val success: Boolean = true, val attachmentPaths: List<String> = emptyList())
data class LocalIntentRequest(
    val action: String,
    val uri: String?,
    val packageName: String?,
    val reason: String,
)
data class AccountStatus(val signedIn: Boolean, val label: String, val loginUrl: String? = null, val userCode: String? = null)

/** A reasoning effort advertised by the connected engine for one model. */
data class ReasoningEffortOption(val value: String, val description: String = "")

/** Model metadata returned by the connected engine's model catalog. */
data class AgentModel(
    val id: String,
    val displayName: String = id,
    val reasoningEfforts: List<ReasoningEffortOption> = emptyList(),
    val defaultReasoningEffort: String? = null,
    /** A short line shown under the name in the picker; empty when the engine gives none. */
    val description: String = "",
    /** The engine that runs this model. Picking the model picks the engine. */
    val engine: EngineKind = EngineKind.CODEX,
    /** The engine's own list says this model takes sound, so a voice message can go to it as it was spoken. */
    val hears: Boolean = false,
)

/** Skill metadata returned by Codex's native skills/list catalog. */
@Serializable
data class AgentSkill(
    val name: String,
    val description: String,
    val path: String,
    val scope: String,
    val enabled: Boolean = true,
    /** From the skill's interface block, when its author gave one. */
    val displayName: String? = null,
    val shortDescription: String? = null,
    /** A `#RRGGBB` colour the skill's author picked for it. */
    val brandColor: String? = null,
    /** What to put in the composer when the skill is picked from an empty field. */
    val defaultPrompt: String? = null,
) {
    val label: String get() = displayName?.takeIf { it.isNotBlank() } ?: name
    val summary: String get() = shortDescription?.takeIf { it.isNotBlank() } ?: description
}
/** A command the connected engine answers itself, such as Claude Code's `/context`. */
data class AgentCommand(
    val name: String,
    val description: String,
    /** How the engine spells its arguments, such as `[low|high]`; empty when it takes none. */
    val argumentHint: String = "",
    val aliases: List<String> = emptyList(),
)
/** What a compaction did, in tokens, when the engine says; null where it does not. */
data class CompactResult(val tokensBefore: Long? = null, val tokensAfter: Long? = null, val durationMs: Long? = null)
/**
 * A chat's token counts. [context] is how many tokens the model read on its
 * latest call: what the chat's context holds now, out of [contextWindow].
 */
data class TokenUsage(
    val total: Long,
    val input: Long,
    val output: Long,
    val cachedInput: Long = 0,
    val contextWindow: Long? = null,
    val context: Long? = null,
)
data class UsageLimit(val name: String, val usedPercent: Double?, val resetsAt: Long? = null, val windowMinutes: Long? = null)
/**
 * One banked rate-limit reset: a credit the plan granted that clears the
 * account's windows when redeemed. [grantedAt] and [expiresAt] are epoch
 * seconds; an unused credit is lost at [expiresAt].
 */
data class ResetCredit(val id: String, val title: String? = null, val grantedAt: Long? = null, val expiresAt: Long? = null)

/** The resets an account has banked and not used yet, soonest to expire first. */
data class ResetCredits(val available: Int, val credits: List<ResetCredit> = emptyList()) {
    /** Only the credits that have not expired by [nowSeconds]. */
    fun current(nowSeconds: Long): ResetCredits {
        val kept = credits.filter { it.expiresAt == null || it.expiresAt > nowSeconds }
        val lost = credits.size - kept.size
        return ResetCredits((available - lost).coerceAtLeast(kept.size), kept)
    }

    /** The credit that expires first, or null when none says when. */
    val nextToExpire: ResetCredit? get() = credits.filter { it.expiresAt != null }.minByOrNull { it.expiresAt!! }
}
/**
 * Where one run's wall clock went.
 *
 * [toolMs] is device time only and [approvalMs] is a person deciding, so the
 * two are never the same number: a send that waited 20 seconds for Allow is not
 * 20 seconds of the phone being slow. [outsideToolsMs] is what is left,
 * including model work, engine overhead and commands run on a remote computer.
 */
data class RunMetrics(
    val firstResponseMs: Long?,
    val totalMs: Long,
    val toolCalls: Int,
    val toolMs: Long,
    /** Time a person was being waited on: a send approval, a sensitive step. */
    val approvalMs: Long = 0,
) {
    /** Residual time includes model work, orchestration, queueing and delivery. */
    val outsideToolsMs: Long get() = (totalMs - toolMs - approvalMs).coerceAtLeast(0)
    val thinkingMs: Long get() = outsideToolsMs
}

sealed interface EngineEvent {
    data class TurnStarted(val threadId: String, val turnId: String,
        /**
         * Set when the engine started this turn by itself, with no message from
         * the app: what woke it, such as a background task that finished. The
         * app gives such a turn a run of its own, so it is shown and can be stopped.
         */
        val wake: String? = null) : EngineEvent
    data class TextDelta(val text: String, val threadId: String? = null, val turnId: String? = null, val itemId: String? = null) : EngineEvent
    data class MessageCompleted(val text: String, val threadId: String, val turnId: String, val itemId: String, val phase: String? = null) : EngineEvent
    data class UsageChanged(
        val threadId: String?,
        val usage: TokenUsage? = null,
        val limits: List<UsageLimit>? = null,
        /** Banked resets, when the engine said; null leaves the last known count alone. */
        val resetCredits: ResetCredits? = null,
    ) : EngineEvent
    data class GeneratedImage(val threadId: String, val turnId: String, val itemId: String, val base64: String, val savedPath: String?) : EngineEvent
    data class ToolCall(val requestId: String, val name: String, val arguments: JsonObject, val threadId: String? = null, val turnId: String? = null) : EngineEvent
    data class Approval(val requestId: String, val method: String, val details: JsonObject, val threadId: String? = null, val turnId: String? = null) : EngineEvent
    /**
     * The server cancelled or otherwise settled this exact pending request:
     * an approval, or a tool call the app has not answered yet.
     */
    data class ApprovalResolved(val requestId: String, val threadId: String?, val turnId: String?) : EngineEvent
    data class Activity(val text: String, val threadId: String? = null, val turnId: String? = null,
        /** Transport progress may span turns, but must be scoped to its own threads. */
        val connectionStatus: Boolean = false) : EngineEvent
    /** One step of an engine. A router marks it [remote] when the chat is to keep it: steps on a computer are kept, the phone's own are not. */
    data class ItemActivity(
        val itemId: String, val title: String, val detail: String, val state: String,
        val threadId: String, val turnId: String, val remote: Boolean = false,
    ) : EngineEvent
    data class TurnFinished(val status: String, val error: String? = null, val threadId: String? = null, val turnId: String? = null,
        /** The turn stopped because the account is out of usage, as the engine itself said. */
        val limitReached: LimitReached? = null,
        /** Work the turn left running in the background, one description each; it may wake the chat again. */
        val backgroundTasks: List<String> = emptyList()) : EngineEvent
    data class AccountChanged(val status: AccountStatus) : EngineEvent
    data object SkillsChanged : EngineEvent
    data class Failure(val message: String, val threadId: String? = null, val turnId: String? = null,
        /** The transport failed after work may have reached the computer. */
        val uncertain: Boolean = false,
        /** The turn stopped because the account is out of usage, as the engine itself said. */
        val limitReached: LimitReached? = null) : EngineEvent
}
interface AgentEngine {
    val events: Flow<EngineEvent>
    suspend fun connect()
    suspend fun account(): AccountStatus
    /**
     * Get ready to run chats of [kind]. An engine that runs one kind ignores
     * it; a router connects only the engine that kind needs.
     */
    suspend fun connect(kind: EngineKind) = connect()
    /** The sign-in that runs chats of [kind]. */
    suspend fun account(kind: EngineKind): AccountStatus = account()
    /**
     * [connect] for the chat whose folder is [workspace]. A chat that runs
     * somewhere else, such as on a computer, may need a different engine of
     * the same kind than a chat on this phone.
     */
    suspend fun connect(kind: EngineKind, workspace: File) = connect(kind)
    /** [account] for the chat whose folder is [workspace]: the sign-in its turn will run on. */
    suspend fun account(kind: EngineKind, workspace: File): AccountStatus = account(kind)
    suspend fun refreshUsage() {}
    /**
     * Whether chats may use a model's long context window, such as Claude's
     * 1M. Off keeps the standard window: every reply reads the whole context
     * again, so a long window spends the usage quota faster. Takes effect at
     * a chat's next turn. Engines without a choice ignore it.
     */
    fun setLongContext(enabled: Boolean) {}
    suspend fun login(): AccountStatus
    suspend fun logout()
    /**
     * Finish a sign-in that needs the user to paste a code back, as Claude
     * Code's browser login does. The engine only relays the code to its own
     * login process; it never keeps it.
     */
    suspend fun completeLogin(code: String): AccountStatus =
        throw UnsupportedOperationException("This engine does not take a pasted sign-in code.")
    suspend fun models(): List<String>
    /**
     * Return model metadata when the engine can provide it. The default keeps
     * older engine implementations usable while exposing a catalog to newer
     * clients.
     */
    suspend fun modelCatalog(): List<AgentModel> = models().map { AgentModel(id = it) }
    suspend fun skillCatalog(workspace: File, forceReload: Boolean = false): List<AgentSkill> = emptyList()
    /**
     * The commands the engine itself answers when a message begins with
     * `/name`, as the engine reports them. Empty for an engine that has no
     * such list: Codex keeps its terminal commands in its own code.
     */
    suspend fun commandCatalog(workspace: File, forceReload: Boolean = false): List<AgentCommand> = emptyList()
    suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String
    /**
     * [openSession] for [chat]. The engine may take the chat's permission
     * level from it; it is read here, when a thread is opened or resumed,
     * and applies from the next turn. The default is today's call.
     */
    suspend fun openSession(chat: ChatContext, workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String =
        openSession(workspace, threadId, model, tools)
    /**
     * Start a new thread for [chat] that holds what [sourceThreadId] held up
     * to [point], one of its [turnPoint]s, and return its id. The source stays
     * as it is, also while it runs. Null only when it is certain that this
     * engine cannot: it has no such call, or the thread or the point is gone.
     * Anything that may pass, such as a lost connection, throws, so the caller
     * can try again instead of going on without what the thread knew.
     */
    suspend fun forkSession(chat: ChatContext, workspace: File, sourceThreadId: String, point: String, model: String?,
                            tools: List<ToolDefinition>): String? = null
    /**
     * The finished turns of [threadId], the thread of the chat whose folder is
     * [workspace], oldest first, read from the engine's own history. Empty when
     * this engine cannot tell or has no such thread; throws when it cannot be
     * reached now.
     */
    suspend fun earlierTurns(workspace: File, threadId: String): List<EngineTurn> = emptyList()
    /** Where [threadId] stands now that [turnId] has ended, as [forkSession] takes it; null when not known. */
    suspend fun turnPoint(threadId: String, turnId: String): String? = null
    /**
     * The chat went back to before this thread's end and will not use it
     * again: end what still runs for it. The thread itself is kept, because it
     * is what the chat goes on from.
     */
    suspend fun retireThread(threadId: String) {}
    /** Persist a name where the engine keeps the thread, when supported. */
    suspend fun renameThread(threadId: String, title: String) {}
    /** An explicitly saved name, excluding the engine's first-message preview. */
    suspend fun threadName(threadId: String): String? = null
    suspend fun startTurn(threadId: String, prompt: String, images: List<File> = emptyList()): String
    /** Start a turn with an optional model-advertised reasoning effort. */
    suspend fun startTurn(threadId: String, prompt: String, images: List<File> = emptyList(), reasoningEffort: String?): String =
        startTurn(threadId, prompt, images)
    /** Start a turn with an explicitly invoked Codex skill input item. */
    suspend fun startTurn(
        threadId: String,
        prompt: String,
        images: List<File> = emptyList(),
        reasoningEffort: String?,
        skill: AgentSkill?,
    ): String = startTurn(threadId, prompt, images, reasoningEffort)
    /** Start a turn with a point-in-time snapshot of the app-owned ADB connection. */
    suspend fun startTurn(
        threadId: String,
        prompt: String,
        images: List<File> = emptyList(),
        reasoningEffort: String?,
        skill: AgentSkill?,
        adbStatus: AdbStatus,
    ): String = startTurn(threadId, prompt, images, reasoningEffort, skill)
    /**
     * Start a turn with a point-in-time snapshot of what device control can do.
     *
     * Preferred over the [AdbStatus] overload: ADB is one backend of several,
     * and a turn that only knows the ADB phase cannot tell the model that
     * accessibility operations are still live.
     */
    suspend fun startTurn(
        threadId: String,
        prompt: String,
        images: List<File> = emptyList(),
        reasoningEffort: String?,
        skill: AgentSkill?,
        capabilities: DeviceCapabilities,
    ): String = startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities.adbStatus)
    /**
     * Start a turn in plan mode when [planModel] is set: the agent agrees a
     * plan before acting. Plan mode needs a model name, so it rides on one.
     */
    suspend fun startTurn(
        threadId: String,
        prompt: String,
        images: List<File> = emptyList(),
        reasoningEffort: String?,
        skill: AgentSkill?,
        capabilities: DeviceCapabilities,
        planModel: String?,
    ): String = startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities)
    /**
     * Whether the model that would answer in this chat can listen: [model], or
     * without one what the thread runs on, or without a thread the engine's
     * default. With a [recording] also whether that one can be sent. Asked again
     * once the thread is open, which is when its model is known for certain.
     */
    suspend fun hears(kind: EngineKind, workspace: File, threadId: String?, model: String?, recording: File? = null): Boolean = false
    /** Start a turn with a [recording] the model hears itself. Only after [hears]; an engine that cannot refuses it before anything is sent. */
    suspend fun startTurn(
        threadId: String,
        prompt: String,
        images: List<File> = emptyList(),
        reasoningEffort: String?,
        skill: AgentSkill?,
        capabilities: DeviceCapabilities,
        planModel: String?,
        recording: File?,
    ): String {
        check(recording == null) { "This model cannot listen to a recording." }
        return startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities, planModel)
    }
    /**
     * Summarize the thread's history to free up context. Returns when the
     * summary is in place, with the sizes the engine reported, if it did.
     */
    suspend fun compact(threadId: String): CompactResult? = throw UnsupportedOperationException("This engine cannot compact a chat.")
    /**
     * Add what [threadId] missed in this chat to its history as its own turns,
     * before its next turn: the way a model switch within one engine keeps the
     * conversation. False when this engine or thread cannot; the caller then
     * puts the [ChatHandoff] text before the prompt instead.
     */
    suspend fun seedHistory(threadId: String, turns: List<HandoffTurn>): Boolean = false
    suspend fun steer(threadId: String, turnId: String, prompt: String)
    suspend fun interrupt(threadId: String, turnId: String)
    suspend fun answerTool(requestId: String, result: ToolResult)
    suspend fun answerApproval(requestId: String, allow: Boolean)
    suspend fun close()
    /** End the process that runs [threadId], without waiting for it. The default closes the whole engine. */
    suspend fun endProcess(threadId: String) { close() }
}

/** Lifecycle phase for the experimental Codex Realtime voice session. */
enum class VoicePhase { IDLE, STARTING, LISTENING, SPEAKING, STOPPING, ERROR }

/** State exposed to the voice UI without coupling it to the app-server protocol. */
data class VoiceState(
    val phase: VoicePhase = VoicePhase.IDLE,
    val message: String = "Ready",
    val threadId: String? = null,
) {
    val active: Boolean get() = phase !in setOf(VoicePhase.IDLE, VoicePhase.ERROR)
}

/** Whose voice carries a call. Who does the work is the chat's engine, never this. */
enum class VoiceProvider { CODEX, GEMINI }

/** Transport used by a realtime voice session. WebRTC is the account-auth path. */
enum class RealtimeTransport { WEBRTC, WEBSOCKET }

/** PCM audio chunk used by the voice contract. The engine owns protocol encoding. */
data class RealtimeAudioChunk(
    val data: ByteArray,
    val sampleRate: Int,
    val numChannels: Int,
    val samplesPerChannel: Int? = null,
) {
    init {
        require(sampleRate > 0) { "sampleRate must be positive" }
        require(numChannels > 0) { "numChannels must be positive" }
        require(samplesPerChannel == null || samplesPerChannel >= 0) {
            "samplesPerChannel must be non-negative"
        }
    }

    /** Return a copy so callers cannot mutate a chunk while it is being sent or played. */
    fun copyData(): ByteArray = data.copyOf()
}

/** Events emitted by a Realtime voice session. */
sealed interface VoiceEvent {
    data class Started(
        val threadId: String,
        val realtimeSessionId: String? = null,
        val version: String? = null,
    ) : VoiceEvent

    /** Remote SDP answer emitted by app-server for a WebRTC session. */
    data class SdpAnswer(val threadId: String, val sdp: String) : VoiceEvent

    data class TranscriptDelta(val threadId: String, val role: String, val delta: String) : VoiceEvent
    data class TranscriptDone(val threadId: String, val role: String, val text: String) : VoiceEvent
    data class OutputAudio(val threadId: String, val audio: RealtimeAudioChunk) : VoiceEvent

    /** The user spoke over the voice: what was sent but not yet heard is dropped. */
    data class Interrupted(val threadId: String) : VoiceEvent

    /** The service was lost for a moment and is being reached again, or is back. */
    data class Connection(val threadId: String, val up: Boolean) : VoiceEvent

    /** The voice passed a request on to the agent behind it. [request] is the voice's own wording of it. */
    data class Delegated(val threadId: String, val id: String, val request: String) : VoiceEvent
    data class Failure(val message: String, val threadId: String? = null) : VoiceEvent
    data class Closed(val threadId: String, val reason: String? = null) : VoiceEvent
}

/** Small boundary around the experimental app-server Realtime Voice API. */
interface RealtimeVoiceEngine {
    val voiceEvents: Flow<VoiceEvent>
    val voiceState: StateFlow<VoiceState>

    suspend fun startVoice(
        threadId: String,
        model: String? = null,
        transport: RealtimeTransport = RealtimeTransport.WEBSOCKET,
        offerSdp: String? = null,
        start: VoiceStart = VoiceStart(),
    )

    /**
     * Whether a session on [threadId] takes [VoiceStart.history]. Known once the thread is open. A session
     * that does not is told the same things with [appendText] instead.
     */
    suspend fun takesVoiceHistory(threadId: String, transport: RealtimeTransport): Boolean = false

    /**
     * Open a thread that only carries a call whose work another agent does ([VoiceStart.delegate]): no tools, no
     * writes, nothing of the chat in it. The caller retires it by not using it again.
     */
    suspend fun openVoiceFront(cwd: String, instructions: String): String =
        error("This engine cannot carry a call for another agent")
    suspend fun appendAudio(audio: RealtimeAudioChunk)
    suspend fun appendText(text: String, role: String = "user")
    suspend fun appendSpeech(text: String)
    suspend fun stopVoice()
}

enum class RunPhase { IDLE, STARTING, THINKING, TOOL, CONTROLLING, STOPPING, ERROR }
/** A live user gate, independent of the engine/tool phase. Stop and terminal phases close it. */
enum class RunInteraction { NONE, APPROVAL, QUESTION, PANEL }
/**
 * How a run ended. Code reads this; [RunState.status] is text for the user and
 * may be reworded. [UNKNOWN] means the work may have happened: inspect, never replay.
 */
@Serializable
enum class RunOutcome { COMPLETED, FAILED, STOPPED, UNKNOWN }
data class RunState(
    val phase: RunPhase = RunPhase.IDLE, val sessionId: String? = null, val status: String = "Ready", val controlling: Boolean = false, val approval: EngineEvent.Approval? = null, val toolName: String? = null,
    /** What the agent asked with `ask_user` and is waiting on. */
    val question: UserQuestion? = null,
    /** The panel Mike showed with `show_ui` and is waiting on. */
    val panel: AgentPanel? = null,
    /** The chat using the phone's screen, while this run's call waits for it. */
    val waitingFor: String? = null,
    /** Live state of [panel]'s action tiles, by action id. */
    val panelActions: Map<String, PanelActionState> = emptyMap(),
    /** This source screen shows a child run; its own composer can start a new turn. */
    val delegated: Boolean = false,
    /** False when local Stop could not confirm remote interruption or connection shutdown. */
    val stopConfirmed: Boolean? = null,
    /** A lost dispatch/connection reply cannot establish the remote task's outcome. */
    val outcomeUnknown: Boolean = false,
    /** Identifies this execution, so a previous turn's outcome cannot finish a new task. */
    val runId: String? = null,
    /** The run ended at a usage limit of [engine][LimitReached], not on an ordinary error. */
    val limit: LimitReached? = null,
    /** The user's Stop or an engine interruption ended this run, not its own last step. */
    val stopped: Boolean = false,
    /** Epoch millis, set when the run starts and kept until it ends; null on a state that is not a live run. */
    val startedAt: Long? = null,
    /** The child chat whose approval, question or panel this state shows; null when it is the chat's own. */
    val gateFrom: String? = null,
) {
    val active: Boolean get() = phase !in setOf(RunPhase.IDLE, RunPhase.ERROR)

    /** Null while the run is live, and for a chat that has not run. An unconfirmed result outranks the rest. */
    val outcome: RunOutcome? get() = when {
        active -> null
        outcomeUnknown || stopConfirmed == false -> RunOutcome.UNKNOWN
        phase == RunPhase.ERROR -> RunOutcome.FAILED
        stopped -> RunOutcome.STOPPED
        runId == null -> null
        else -> RunOutcome.COMPLETED
    }

    /** Shared precedence for UI and agent status; retained payloads are not live requests. */
    val interaction: RunInteraction get() = when {
        !active || phase == RunPhase.STOPPING -> RunInteraction.NONE
        approval != null -> RunInteraction.APPROVAL
        question != null -> RunInteraction.QUESTION
        panel != null -> RunInteraction.PANEL
        else -> RunInteraction.NONE
    }
    val waitingForUser: Boolean get() = interaction != RunInteraction.NONE
    val pendingApproval: EngineEvent.Approval? get() = approval.takeIf { interaction == RunInteraction.APPROVAL }
    val pendingQuestion: UserQuestion? get() = question.takeIf { interaction == RunInteraction.QUESTION }
    val pendingPanel: AgentPanel? get() = panel.takeIf { interaction == RunInteraction.PANEL }

    /**
     * The tool the run is executing right now, or null when it is doing
     * anything else. Reading it through the phase means a name left behind by
     * an earlier call can never be reported as still running.
     */
    val tool: String? get() = toolName?.takeIf { phase == RunPhase.TOOL || phase == RunPhase.CONTROLLING }
}
enum class OverlayPhase { STARTING, THINKING, RUNNING, CONTROLLING, STOPPING, DONE, ERROR }
data class OverlayState(val phase: OverlayPhase, val detail: String? = null) {
    val label: String
        get() = detail?.trim()?.takeIf { it.isNotEmpty() }?.let { "${phase.title} · $it" } ?: phase.title

    private val OverlayPhase.title: String
        get() = if (this == OverlayPhase.THINKING || this == OverlayPhase.RUNNING) "Working" else name.lowercase().replaceFirstChar { it.uppercase() }
}
interface DeviceToolGateway {
    /** Passive, read-only snapshot at an assistant press. Never arms a run or exports node handles. */
    suspend fun assistantScreenText(): AssistantScreenText? = null
    val definitions: List<ToolDefinition>
    fun beginRun(runId: String, workspace: File)
    fun revoke()
    fun needsControl(name: String): Boolean
    /** Operation-based tools only need the floating controls when they use the screen. */
    fun needsControl(name: String, arguments: JsonObject): Boolean = needsControl(name)
    suspend fun invoke(name: String, arguments: JsonObject): ToolResult
    suspend fun cancel()

    /**
     * False for a tool that never touches the phone's screen (the internal
     * browser's own page), so it runs while another chat holds [DeviceLease].
     */
    fun requiresDeviceLease(name: String): Boolean = true

    /** For a tool where only some operations need the phone, such as a location read beside `torch`. */
    fun requiresDeviceLease(name: String, arguments: JsonObject): Boolean = requiresDeviceLease(name)

    /** Arm only what serves [name], for one call that holds no lease. */
    fun beginIndependentTool(name: String, runId: String, workspace: File) { beginRun(runId, workspace) }

    /** The same for a call that [requiresDeviceLease] freed by its [arguments]. */
    fun beginIndependentTool(name: String, arguments: JsonObject, runId: String, workspace: File) =
        beginIndependentTool(name, runId, workspace)

    /** Stop: refuse further independent calls of this run. */
    fun revokeIndependentTools() {}

    /**
     * The run with [workspace] is about to read or act on the phone's screen,
     * or to raise an approval over it. A backend that can cover the screen
     * with a window of its own moves it out of the way before this returns,
     * so a tap never lands in that window instead of the app.
     */
    suspend fun screenInUse(runId: String, workspace: File) {}

    /**
     * True when the overlay must be taken off the captured surface for this
     * tool. Only backends that capture the composited screen need it; a
     * gateway that filters its own package out of the tree does not.
     */
    fun hidesOverlayDuringCapture(name: String): Boolean = false

    /** One human line for `device_status`. Null when the gateway has nothing to report. */
    fun statusLine(): String? = null

    /**
     * Tool names this gateway can serve **right now**.
     *
     * Advisory only. It never changes [definitions], which stays static because
     * Codex binds the tool list once per thread; it exists so a per-turn
     * snapshot can say which operations are live instead of collapsing every
     * backend into one availability flag. A gateway that needs no transport
     * says all of them, which is the right answer for a purely local backend.
     */
    fun readyTools(): Set<String> = definitions.map { it.name }.toSet()

    /**
     * True when this gateway can operate the phone right now.
     *
     * Kept apart from [readyTools] because local gateways (knowledge,
     * workflows) are always ready yet cannot touch the screen; counting them
     * would hide "no device backend is live" behind a non-empty list.
     */
    fun deviceBackendLive(): Boolean = readyTools().isNotEmpty()
}

/**
 * A per-turn snapshot of what device control can actually do.
 *
 * Availability is per operation, not one global ADB flag. The accessibility
 * backend serves observation, touch, text and intents with no ADB at all, so an
 * ADB transport that is down must never read as "no device tools" — that is the
 * blanket block issue #44 reported, which stopped `open_intent` on a deep link
 * that never needed ADB in the first place.
 */
data class DeviceCapabilities(
    val adbStatus: AdbStatus = AdbStatus(),
    /** Advertised names at least one live backend can serve. */
    val ready: Set<String> = emptySet(),
    /** Advertised names with no live backend right now. */
    val blocked: Set<String> = emptySet(),
    /** Human backend lines, e.g. `Accessibility: connected | Wireless ADB (optional): ...`. */
    val backendStatus: String? = null,
    /**
     * At least one backend that can operate the phone is live. The default
     * serves callers that only know the ADB phase; [of] reads the real answer.
     */
    val deviceBackendLive: Boolean = ready.isNotEmpty() || adbStatus.phase == ConnectionPhase.CONNECTED,
) {
    /** True when at least one operation can be dispatched. */
    val anyReady: Boolean get() = ready.isNotEmpty()

    companion object {
        /** Read the live picture off a gateway. Never throws: a snapshot is not worth a failed turn. */
        fun of(tools: DeviceToolGateway, adbStatus: AdbStatus): DeviceCapabilities {
            val ready = runCatching { tools.readyTools() }.getOrDefault(emptySet())
            val advertised = runCatching { tools.definitions.map { it.name }.toSet() }
                .getOrDefault(emptySet())
            return DeviceCapabilities(
                adbStatus = adbStatus,
                ready = advertised intersect ready,
                blocked = advertised - ready,
                backendStatus = runCatching { tools.statusLine() }.getOrNull(),
                deviceBackendLive = runCatching { tools.deviceBackendLive() }.getOrDefault(false),
            )
        }
    }
}

/**
 * A backend cannot serve this call at all — the capability is absent, not
 * broken.
 *
 * Throwing this is a promise that **no device side effect has happened yet**,
 * which is what lets [CompositeDeviceToolGateway] retry the call on another
 * backend. A failure after any action has been dispatched must be a failed
 * [ToolResult] or a different exception, never this one.
 */
class ToolNotServiceable(val errorType: String, override val message: String) : Exception(message)
interface ControlOverlay {
    suspend fun show(status: String)
    fun update(status: String)
    fun hide()
    /** One action ended. The host may keep its controls briefly for the next action. */
    fun screenIdle() { hide() }
    /** The run moved to other work. End any grace period without interrupting an active action. */
    fun endScreenSequence() {}
    /** Show one explicit lifecycle state. Implementations may reuse an existing card. */
    suspend fun showState(state: OverlayState) { show(state.label) }
    /** Update the lifecycle state without changing which window owns the card. */
    fun updateState(state: OverlayState) { update(state.label) }
    /** Display the terminal state, then release the overlay. */
    fun finish(state: OverlayState) { updateState(state); hide() }

    /**
     * The agent's own latest words, as the chat shows them. Kept apart from
     * the status label so a tool call can change what the card says the agent
     * is doing without erasing what it last said.
     */
    fun say(text: String) {}
    /** Move the compact control card away from a planned device coordinate. */
    fun avoidTouch(x: Int, y: Int) {}
    /** Briefly draw a non-touchable ring/label at a screen coordinate so the user sees where Mike acts or points. */
    fun flashTarget(x: Int, y: Int, label: String? = null) {}
    /** Temporarily removes the overlay from screenshots/UI hierarchy capture. */
    suspend fun setCaptureHidden(hidden: Boolean) {}
}
