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

package dev.androidagent.node

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Whether the node is up. */
@Serializable(with = NodePhaseSerializer::class)
enum class NodePhase {
    STARTING,
    READY,
    FAILED,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object NodePhaseSerializer : LenientEnumSerializer<NodePhase>("dev.androidagent.node.NodePhase", NodePhase.entries, NodePhase.UNKNOWN)

/** Display metadata from the paired phone. Neither id grants access to a path or an engine. */
@Serializable
data class SharedProject(
    val id: String, val name: String, val pinned: Boolean, val onThisPc: Boolean,
    val threads: List<SharedThread> = emptyList(),
)

@Serializable
data class SharedThread(val id: String, val title: String, val engine: String, val updatedAt: Long, val pinned: Boolean)

/** Everything about a node that is not one chat's content. Small and always current. */
@Serializable
data class NodeState(
    val phase: NodePhase = NodePhase.STARTING,
    /** Why [phase] is FAILED, in words for the user. */
    val problem: String? = null,
    /** Every chat this node holds, latest activity first. */
    val chats: List<ChatSummary> = emptyList(),
    /** The queued turns of every chat, in the order they will start. */
    val queue: List<QueuedItem> = emptyList(),
    /** The helpers of every chat, in the order they were asked for. Each is the same as in its parent's [ChatState.helpers]. */
    val helpers: List<HelperView> = emptyList(),
    val engines: List<EngineState> = emptyList(),
    val codexAccounts: CodexAccounts = CodexAccounts(),
    val settings: NodeSettings = NodeSettings(),
    val memory: MemorySummary = MemorySummary(),
    val consent: Consent = Consent(),
    val recentFolders: List<RecentFolder> = emptyList(),
    /** Paired nodes. Empty until nodes can be linked. */
    val nodes: List<PairedNode> = emptyList(),
    val update: AppUpdate = AppUpdate(),
    val sharedProjects: List<SharedProject> = emptyList(),
)

/**
 * A chat's status for the chat list, computed once by the node for every UI. When more than
 * one applies, the one declared first wins.
 */
@Serializable(with = ChatStatusSerializer::class)
enum class ChatStatus {
    NEEDS_APPROVAL, NEEDS_ANSWER, NEEDS_PANEL, LIMIT_REACHED, STOP_UNCONFIRMED, QUEUE_HELD,
    FAILED, STARTING, WORKING, STOPPING, WAITING_FOR_RESET, DONE, STOPPED, IDLE,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object ChatStatusSerializer : LenientEnumSerializer<ChatStatus>("dev.androidagent.node.ChatStatus", ChatStatus.entries, ChatStatus.UNKNOWN)

/** A chat's project folder, and its short [name]. */
@Serializable
data class ChatFolder(
    /** The folder's absolute path on the node. It travels on purpose, as text to show and to choose from. */
    val path: String,
    val name: String,
    /** The folder is not on the node any more. */
    val missing: Boolean = false,
)

private val NEEDS_YOU = setOf(
    ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.NEEDS_PANEL,
    ChatStatus.LIMIT_REACHED, ChatStatus.STOP_UNCONFIRMED, ChatStatus.QUEUE_HELD,
)
private val IN_PROGRESS = setOf(ChatStatus.STARTING, ChatStatus.WORKING, ChatStatus.STOPPING, ChatStatus.WAITING_FOR_RESET)

/** Whether a chat in this status goes in the "Needs you" section. The node sets `ChatSummary.needsYou` with it; `ChatSummaryTest` pins the rule. */
fun ChatStatus.needsYou(unread: Boolean): Boolean = this in NEEDS_YOU || (this == ChatStatus.FAILED && unread)

/** Whether a chat in this status goes in the "Working" section. The node sets `ChatSummary.inProgress` with it; `ChatSummaryTest` pins the rule. */
val ChatStatus.inProgress: Boolean get() = this in IN_PROGRESS

/** One chat as the chat list shows it. Times are epoch milliseconds. */
@Serializable
data class ChatSummary(
    val id: String,
    val title: String,
    /** The node the chat lives on. */
    val homeNodeId: String,
    val engine: Engine,
    /** Epoch milliseconds. */
    val createdAt: Long,
    /** Epoch milliseconds. */
    val lastActivityAt: Long,
    /** The title is still being made. */
    val titlePending: Boolean = false,
    /** The project folder the chat works in; null for a general chat. */
    val folder: ChatFolder? = null,
    /** The chat that started this one as a helper. */
    val parentChatId: String? = null,
    val pinned: Boolean = false,
    /** Order among pinned chats, lowest first. */
    val pinOrder: Long = 0,
    /** Nothing has been sent in this chat yet. */
    val blank: Boolean = false,
    val status: ChatStatus = ChatStatus.IDLE,
    /** What the status is about: the command, the question, the failure, the tool. Not a sentence for the UI. */
    val statusDetail: String? = null,
    /**
     * For STARTING, WORKING and STOPPING, when the run started; for every other status, when
     * the chat entered it. Epoch milliseconds.
     */
    val statusSince: Long? = null,
    /** When a usage limit resets, for LIMIT_REACHED and WAITING_FOR_RESET; epoch milliseconds. */
    val resumesAt: Long? = null,
    /**
     * The status comes from a helper of this chat, not from the chat's own run. It is true only
     * when a helper of this chat waits for the user and that need is what the status shows. A
     * helper's need always shows on its parent; a count of chats that need the user counts
     * chats whose [parentChatId] is null.
     */
    val fromHelper: Boolean = false,
    /** The user has not seen the latest outcome or reply. */
    val unread: Boolean = false,
    /** The first line of the last reply. */
    val preview: String? = null,
    val queuedCount: Int = 0,
    /** The number of entries of `ChatState.helpers`. */
    val helperCount: Int = 0,
    /** In the "Needs you" section of the list. The node decides it with [ChatStatus.needsYou]. */
    val needsYou: Boolean = false,
    /** In the "Working" section of the list. The node decides it with [ChatStatus.inProgress]. */
    val inProgress: Boolean = false,
    /** Phone library display only. Never resolve these as a local path or grant. */
    val phoneProjectId: String? = null,
    val phoneProjectName: String? = null,
    val phonePinned: Boolean = false,
    val phoneProjectHere: Boolean = false,
)

/** A turn waiting in the queue, with what was captured when it was submitted. */
@Serializable
data class QueuedItem(
    val id: String,
    val chatId: String,
    val text: String,
    val attachments: List<FileRef> = emptyList(),
    val engine: Engine? = null,
    val model: String? = null,
    val effort: String? = null,
    val planMode: Boolean = false,
    /**
     * The chat's queue is held; see `ChatState.queueHoldReason`. It equals its chat's
     * `ChatState.queueHeld`. A held item starts only after ResumeQueue or SendQueuedNow.
     */
    val held: Boolean = false,
)

/** Where an engine's runtime stands. */
@Serializable(with = RuntimeStageSerializer::class)
enum class RuntimeStage {
    MISSING,
    PREPARING,
    READY,
    RUNNING,
    ERROR,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object RuntimeStageSerializer : LenientEnumSerializer<RuntimeStage>("dev.androidagent.node.RuntimeStage", RuntimeStage.entries, RuntimeStage.UNKNOWN)

/** An engine's runtime: installed, being prepared, running. [progress] runs from 0 to 1 while it is prepared. */
@Serializable
data class RuntimeView(
    val stage: RuntimeStage = RuntimeStage.MISSING,
    /** English text from the node, a fallback; a UI builds its own sentence from the other fields where it can. */
    val message: String = "",
    val progress: Float? = null,
    val version: String? = null,
)

/** Whether an engine is signed in. */
@Serializable
sealed interface SignIn {
    @Serializable @SerialName("unknown") data object Unknown : SignIn
    @Serializable @SerialName("signedOut") data object SignedOut : SignIn
    /** [loginUrl] and [userCode] are for the node's own screen only; see `forRemote`. */
    @Serializable @SerialName("inProgress")
    data class InProgress(val loginUrl: String? = null, val userCode: String? = null, val needsPastedCode: Boolean = false) : SignIn
    /** [label] is what the account reports, normally the email. */
    @Serializable @SerialName("signedIn") data class SignedIn(val label: String) : SignIn
    /**
     * A sign-in that ended in an error. [message] is English text from the node, a fallback;
     * a UI builds its own sentence from the other fields where it can.
     */
    @Serializable @SerialName("failed") data class Failed(val message: String) : SignIn
    /** A kind this reader does not know. */
    @Serializable @SerialName("unrecognized") data object Unrecognized : SignIn
}

/** A usage window of an engine. [resetsAt] is epoch milliseconds. */
@Serializable
data class UsageLimitView(val name: String, val usedPercent: Double?, val resetsAt: Long? = null, val windowMinutes: Long? = null)

/** One engine on this node: its runtime, its sign-in, its models and usage. */
@Serializable
data class EngineState(
    val kind: Engine,
    val runtime: RuntimeView = RuntimeView(),
    val signIn: SignIn = SignIn.Unknown,
    val models: List<ModelView> = emptyList(),
    val usage: List<UsageLimitView> = emptyList(),
    /** When [usage] was read, epoch milliseconds. */
    val usageReadAt: Long? = null,
    /** A sign-in, a sign-out or an account switch is under way. */
    val busy: Boolean = false,
) {
    /**
     * A chat can run on this engine now. The reader computes it. What a UI may do comes from
     * `ComposerState.canStop` and `canSubmit`, which the node decides.
     */
    val ready: Boolean get() = (runtime.stage == RuntimeStage.READY || runtime.stage == RuntimeStage.RUNNING) && signIn is SignIn.SignedIn
}

/** A saved Codex sign-in. [addedAt] is epoch milliseconds. */
@Serializable
data class AccountView(val id: String, val label: String, val addedAt: Long)

/** One banked usage reset. [grantedAt] and [expiresAt] are epoch milliseconds; an unused credit is lost at [expiresAt]. */
@Serializable
data class ResetCreditView(val id: String, val title: String? = null, val grantedAt: Long? = null, val expiresAt: Long? = null)

/** The resets an account has banked and not used yet. */
@Serializable
data class ResetCreditsView(val available: Int, val credits: List<ResetCreditView> = emptyList())

/** The saved Codex sign-ins. [resetCredits] is keyed by account id. */
@Serializable
data class CodexAccounts(
    val accounts: List<AccountView> = emptyList(),
    val activeId: String? = null,
    val switching: Boolean = false,
    val resetCredits: Map<String, ResetCreditsView> = emptyMap(),
)

/** ASK asks before a command runs; FULL runs it without asking. */
@Serializable(with = PermissionLevelSerializer::class)
enum class PermissionLevel {
    ASK,
    FULL,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object PermissionLevelSerializer :
    LenientEnumSerializer<PermissionLevel>("dev.androidagent.node.PermissionLevel", PermissionLevel.entries, PermissionLevel.UNKNOWN)

/** The model and effort new chats on one engine use. Null is the engine's default. */
@Serializable data class EngineDefault(val model: String? = null, val effort: String? = null)

/** The node's settings. */
@Serializable
data class NodeSettings(
    val nodeName: String = "",
    val defaultEngine: Engine = Engine.CODEX,
    val engineDefaults: Map<Engine, EngineDefault> = emptyMap(),
    val longContext: Boolean = false,
    /** The permission level new chats start with. */
    val defaultPermission: PermissionLevel = PermissionLevel.ASK,
)

/** Memory settings and status. [nightlyHour] is null when the nightly review is off. */
@Serializable
data class MemorySummary(
    val enabled: Boolean = false,
    val autoLearn: Boolean = false,
    val nightlyHour: Int? = null,
    /** A review or a write is under way. */
    val busy: Boolean = false,
    /** When the next review runs, epoch milliseconds. */
    val nextRunAt: Long? = null,
    val hasProfile: Boolean = false,
)

/** The user's consent; [textVersion] is the version of the text they accepted. */
@Serializable
data class Consent(
    val accepted: Boolean = false,
    /** Epoch milliseconds. */
    val acceptedAt: Long? = null,
    val textVersion: Int = 0,
)

/** A project folder used lately, to offer again. */
@Serializable
data class RecentFolder(
    /** The folder's absolute path on the node. It travels on purpose, as text to show and to choose from. */
    val path: String,
    val name: String,
    /** Epoch milliseconds. */
    val lastUsedAt: Long,
)

/** Another node paired with this one. */
@Serializable
data class PairedNode(
    val id: String,
    val name: String,
    val kind: NodeKind,
    val reachable: Boolean,
    val route: String = "",
    val statusNote: String = "",
    val liveEnabled: Boolean = false,
    val sharedByThisDevice: List<String> = emptyList(),
    val usableOnPeer: List<String> = emptyList(),
    val allowedProjects: List<String> = emptyList(),
    val activeRemoteWork: List<String> = emptyList(),
)

/** Where an app update stands. */
@Serializable(with = UpdatePhaseSerializer::class)
enum class UpdatePhase {
    IDLE,
    CHECKING,
    AVAILABLE,
    DOWNLOADING,
    READY,
    FAILED,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object UpdatePhaseSerializer : LenientEnumSerializer<UpdatePhase>("dev.androidagent.node.UpdatePhase", UpdatePhase.entries, UpdatePhase.UNKNOWN)

/** The app's own update. [progress] runs from 0 to 1 while it downloads; [message] says why it failed. */
@Serializable
data class AppUpdate(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val version: String? = null,
    val progress: Float? = null,
    val notesUrl: String? = null,
    val message: String? = null,
)
