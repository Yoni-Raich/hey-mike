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

import kotlinx.serialization.Serializable

/** One chat in full, as [MikeNode.chat] gives it. */
@Serializable
data class ChatState(
    val chatId: String,
    /** The chat was deleted or is unknown. Every other field is at its default. */
    val gone: Boolean = false,
    /** The chat is being read; the other fields are not filled yet. */
    val loading: Boolean = false,
    /** The same value as this chat's entry in `NodeState.chats`. */
    val summary: ChatSummary? = null,
    val messages: List<ChatMessageView> = emptyList(),
    val run: RunView = RunView(),
    val composer: ComposerState = ComposerState(),
    val selection: ModelSelection = ModelSelection(),
    val planMode: Boolean = false,
    val permission: PermissionLevel = PermissionLevel.ASK,
    val usage: TokenUsageView? = null,
    /**
     * Set while the chat has a plan or is stopped at a limit. Its `options` always lists what
     * the chat could switch to.
     */
    val limit: LimitView? = null,
    /** Files that go with the next message. */
    val staged: List<FileRef> = emptyList(),
    val queued: List<QueuedItem> = emptyList(),
    /** The chat's queue is held; see [queueHoldReason]. A Stop holds it, and so does a restart. */
    val queueHeld: Boolean = false,
    /** Why the queue is held, while [queueHeld] is true. */
    val queueHoldReason: QueueHoldReason? = null,
    val draft: Draft = Draft(),
    /** Set while the chat's history is being compacted: when it began, epoch milliseconds. */
    val compactingSince: Long? = null,
    /** The helper agents this chat started. */
    val helpers: List<HelperView> = emptyList(),
    val skills: List<SkillView> = emptyList(),
    /** Built-in and engine commands, for the composer's `/` list. */
    val commands: List<CommandView> = emptyList(),
    /** The engine's own id for this chat's thread. */
    val engineThreadId: String? = null,
)

/** Why a chat's queue is held. */
@Serializable(with = QueueHoldReasonSerializer::class)
enum class QueueHoldReason {
    /** A Stop held it. */
    STOPPED,

    /** The node restarted with turns in the queue. */
    RESTARTED,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object QueueHoldReasonSerializer :
    LenientEnumSerializer<QueueHoldReason>("dev.androidagent.node.QueueHoldReason", QueueHoldReason.entries, QueueHoldReason.UNKNOWN)

/** A skill the chat can use. The skill's file stays on the node. */
@Serializable
data class SkillView(
    val name: String,
    val label: String,
    val summary: String,
    val enabled: Boolean = true,
    /** A `#RRGGBB` colour the skill's author picked for it. */
    val brandColor: String? = null,
    /** What to put in the composer when the skill is picked from an empty field. */
    val defaultPrompt: String? = null,
)

/** A message as stored. Folding messages into rows is presentation logic and stays with the UI. */
@Serializable
data class ChatMessageView(
    val id: String,
    /** Who wrote it, as stored; one of [MessageRole] today. A newer node may send another value. */
    val role: String,
    val text: String,
    /** Epoch milliseconds. */
    val createdAt: Long,
    /** The message's state as stored; one of [MessageState] today. A newer node may send another value. */
    val state: String = MessageState.COMPLETE,
    val attachments: List<FileRef> = emptyList(),
    /** A user message that joined a running turn. */
    val steered: Boolean = false,
)

/** The values of [ChatMessageView.role] the app writes today. */
object MessageRole {
    /** What the user sent, typed or spoken. */
    const val USER = "user"
    /** The agent's reply. */
    const val ASSISTANT = "assistant"
    /** A failure or warning from the app itself. */
    const val SYSTEM = "system"
    /** A tool's result. */
    const val TOOL = "tool"
    /** A line the user did not type: a notice from the app, or an update sent to the agent from another chat. */
    const val NOTE = "note"
    /** An item the engine ran on a computer, shown as it runs. */
    const val REMOTE_ACTIVITY = "remote_activity"
    /** A helper agent's progress, in the chat that started it. */
    const val SUBAGENT = "subagent"
}

/** The values of [ChatMessageView.state] the app writes today. */
object MessageState {
    const val COMPLETE = "complete"
    /** Still being written. */
    const val STREAMING = "streaming"
    /** A Stop ended the reply. */
    const val INTERRUPTED = "interrupted"
    /** The run failed while the reply was written. */
    const val ERROR = "error"
    /** An item on a computer failed, was declined or was interrupted. */
    const val FAILED = "failed"
    /** A `show_ui` panel that closed before the user used it. The message's text is the panel's title. */
    const val EXPIRED = "expired"
    /** As [EXPIRED], after the user ran at least one of the panel's actions. Those stay done. */
    const val EXPIRED_AFTER_TAPS = "expired_after_taps"
}

/** How the user answers an approval. ALLOW_FOR_CHAT allows the same for the rest of the chat. */
@Serializable(with = ApprovalChoiceSerializer::class)
enum class ApprovalChoice {
    ALLOW,
    ALLOW_FOR_CHAT,
    DENY,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object ApprovalChoiceSerializer :
    LenientEnumSerializer<ApprovalChoice>("dev.androidagent.node.ApprovalChoice", ApprovalChoice.entries, ApprovalChoice.UNKNOWN)

/** What an approval is for. */
@Serializable(with = ApprovalKindSerializer::class)
enum class ApprovalKind {
    COMMAND,
    FILE_CHANGE,
    NETWORK,
    TOOL,
    OTHER,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object ApprovalKindSerializer : LenientEnumSerializer<ApprovalKind>("dev.androidagent.node.ApprovalKind", ApprovalKind.entries, ApprovalKind.UNKNOWN)

/** An approval in the node's words. The engine's own request never reaches a UI. */
@Serializable
data class ApprovalCard(
    /** What [AnswerApproval.approvalId] names. */
    val id: String,
    val kind: ApprovalKind = ApprovalKind.OTHER,
    /** English text from the node, a fallback; a UI builds its own sentence from the other fields where it can. */
    val title: String,
    /** English text from the node, a fallback; a UI builds its own sentence from the other fields where it can. */
    val summary: String,
    /** The command to run, when the approval is for one. */
    val command: String? = null,
    /**
     * The folder the command runs in, when the engine said. Written as [files] are; null when
     * it may not be shown.
     */
    val workingFolder: String? = null,
    /**
     * The files the approval is about. A path inside the chat's folder is written relative to
     * it, in [FileRef.path] form. A path outside it is written whole only when it is inside a
     * folder the user chose for a chat; any other path is left out. They are for showing, not
     * for opening.
     */
    val files: List<String> = emptyList(),
    /** Why the engine asks, in its own words. */
    val reason: String? = null,
    /** What the engine offered. ALLOW_FOR_CHAT is present only when the engine has it. */
    val choices: Set<ApprovalChoice> = setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY),
    /** Epoch milliseconds. */
    val waitingSince: Long? = null,
    /** Target device display name for cross-device tool approvals (e.g. "Mobile" or "Pc"). */
    val targetDeviceName: String? = null,
)

/** A question the agent asks the user. With [options] the user may still type something else. */
@Serializable
data class QuestionCard(val id: String, val question: String, val options: List<String> = emptyList())

/** A button of a [PanelCard]. */
@Serializable data class PanelButtonView(val id: String, val label: String, val primary: Boolean = false)

/** A `show_ui` panel as text and buttons. The full panel joins the contract when the desktop can draw it. */
@Serializable
data class PanelCard(val id: String, val title: String, val text: String, val buttons: List<PanelButtonView> = emptyList())

/** What a chat's run is doing. */
@Serializable(with = RunStageSerializer::class)
enum class RunStage {
    IDLE,
    STARTING,
    THINKING,
    TOOL,
    CONTROLLING,
    STOPPING,
    ERROR,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object RunStageSerializer : LenientEnumSerializer<RunStage>("dev.androidagent.node.RunStage", RunStage.entries, RunStage.UNKNOWN)

/** How a run ended. */
@Serializable(with = RunResultSerializer::class)
enum class RunResult {
    COMPLETED,
    FAILED,
    STOPPED,

    /** The work may have happened: inspect, never replay. */
    UNCERTAIN,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object RunResultSerializer : LenientEnumSerializer<RunResult>("dev.androidagent.node.RunResult", RunResult.entries, RunResult.UNKNOWN)

/** The chat's run, and what it waits on. */
@Serializable
data class RunView(
    val stage: RunStage = RunStage.IDLE,
    val runId: String? = null,
    /** English text from the node, a fallback; a UI builds its own sentence from the other fields where it can. */
    val status: String = "",
    /** The tool running now. */
    val tool: String? = null,
    /** Epoch milliseconds. */
    val startedAt: Long? = null,
    /** This chat shows a helper's run; its own composer can still start a turn. */
    val delegated: Boolean = false,
    val approval: ApprovalCard? = null,
    val question: QuestionCard? = null,
    val panel: PanelCard? = null,
    /** Null while the run is live and for a chat that has not run. */
    val result: RunResult? = null,
    /** False when a Stop could not be confirmed. */
    val stopConfirmed: Boolean? = null,
    /** Why the run failed, in words for the user. */
    val failure: String? = null,
) {
    /**
     * The run is live. The reader computes it, and an `UNKNOWN` stage counts as live. What a UI
     * may do comes from `ComposerState.canStop` and `canSubmit`, which the node decides.
     */
    val active: Boolean get() = stage != RunStage.IDLE && stage != RunStage.ERROR
}

/** A chat's token counts. [context] is how many tokens the model read on its latest call, out of [contextWindow]. */
@Serializable
data class TokenUsageView(
    val total: Long,
    val input: Long,
    val output: Long,
    val cachedInput: Long = 0,
    val contextWindow: Long? = null,
    val context: Long? = null,
)

/** AUTO is valid only in [Submit]: the node chooses. */
@Serializable(with = DeliverySerializer::class)
enum class Delivery {
    AUTO,
    SEND,
    STEER,
    QUEUE,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object DeliverySerializer : LenientEnumSerializer<Delivery>("dev.androidagent.node.Delivery", Delivery.entries, Delivery.UNKNOWN)

/** Why a running chat offers only one delivery. */
@Serializable(with = DeliveryForceSerializer::class)
enum class DeliveryForce {
    ATTACHMENTS,
    RUN_STARTING,
    ENGINE_CANNOT_STEER,

    /** The run is being stopped. */
    STOPPING,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object DeliveryForceSerializer :
    LenientEnumSerializer<DeliveryForce>("dev.androidagent.node.DeliveryForce", DeliveryForce.entries, DeliveryForce.UNKNOWN)

/** Why the composer cannot submit now. */
@Serializable(with = ComposerBlockSerializer::class)
enum class ComposerBlock {
    LOADING,
    COMPACTING,

    /** This chat's engine is not ready. */
    NO_ENGINE_READY,
    HOME_NOT_REACHABLE,

    /** The chat's project folder is missing; see `ChatFolder.missing`. */
    FOLDER_MISSING,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object ComposerBlockSerializer :
    LenientEnumSerializer<ComposerBlock>("dev.androidagent.node.ComposerBlock", ComposerBlock.entries, ComposerBlock.UNKNOWN)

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

/** A model pick that has not taken effect yet. */
@Serializable
data class PendingPickView(
    val engine: Engine,
    val model: String? = null,
    val effort: String? = null,
    /** True when the pick waits for the chat to be free and its queue empty; false when it applies to the next message. */
    val waitsForIdle: Boolean = false,
)

/** The chat's engine, model and effort, and what it can pick. Null model or effort is the default. */
@Serializable
data class ModelSelection(
    val engine: Engine = Engine.CODEX,
    val model: String? = null,
    val effort: String? = null,
    val pending: PendingPickView? = null,
    /** Every model this chat can pick, of every engine that can run it. */
    val catalog: List<ModelView> = emptyList(),
    /** The catalog is being read. */
    val loading: Boolean = false,
)

/** Where a chat stopped at a usage limit stands. */
@Serializable(with = LimitStageSerializer::class)
enum class LimitStage {
    STOPPED,
    SWITCHING,
    WAITING,
    CONTINUING,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object LimitStageSerializer : LenientEnumSerializer<LimitStage>("dev.androidagent.node.LimitStage", LimitStage.entries, LimitStage.UNKNOWN)

/** Somewhere a chat can go on after a usage limit: an engine and, for Codex, a saved account. Null [accountId] is the active one. */
@Serializable
data class SwitchTarget(val engine: Engine, val accountId: String? = null)

/** What a chat does when it reaches a usage limit: wait for the reset, or switch to the first of [switchTo] that is free. */
@Serializable
data class LimitPlanView(val continueAtReset: Boolean = false, val switchTo: List<SwitchTarget> = emptyList())

/**
 * The usage limit a chat is stopped at. [stoppedAt], [resetsAt] and [continueAt] are epoch
 * milliseconds. [reason] is English text from the node, a fallback; a UI builds its own
 * sentence from the other fields where it can.
 */
@Serializable
data class LimitStopView(
    val target: SwitchTarget,
    val stoppedAt: Long,
    val resetsAt: Long? = null,
    val stage: LimitStage = LimitStage.STOPPED,
    val continueAt: Long? = null,
    val reason: String? = null,
)

/**
 * One way to go on after a usage limit. [target] is what [SwitchAfterLimit] takes;
 * [account] is the Codex account's label; [freeAt] is when it frees up, epoch milliseconds.
 */
@Serializable
data class LimitOptionView(val target: SwitchTarget, val account: String? = null, val freeAt: Long? = null, val current: Boolean = false)

/** The chat's usage-limit plan, the stop it is in, and the ways to go on. */
@Serializable
data class LimitView(val plan: LimitPlanView? = null, val stop: LimitStopView? = null, val options: List<LimitOptionView> = emptyList())

/** The chat's unsent text, as the node keeps it. */
@Serializable
data class Draft(
    val text: String = "",
    /**
     * Goes up only when the node itself sets the text. Compare it for inequality only: it
     * starts again when the node restarts.
     */
    val version: Long = 0,
)

/** A helper agent a chat started. [chatId] is the helper's own chat, when it has one. [status] is one of [HelperStatus] today. */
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
    /** The chat that started it. */
    val parentChatId: String? = null,
    val engine: Engine? = null,
    /** Epoch milliseconds: when it was asked for, when its latest turn began, and when that turn ended. */
    val createdAt: Long = 0,
    val startedAt: Long? = null,
    /** Null also when the node did not see it end. */
    val endedAt: Long? = null,
    /** The node lost sight of it and is finding out how it ended. */
    val checking: Boolean = false,
    /** It stopped at a usage limit and goes on by itself then, epoch milliseconds. */
    val continuesAt: Long? = null,
    /** [RepeatHelper] is taken for it. */
    val repeatable: Boolean = false,
)

/** The values of [HelperView.status] the app writes today. A newer node may send another value. */
object HelperStatus {
    const val QUEUED = "queued"
    const val STARTING = "starting"
    const val RUNNING = "running"
    const val WAITING_FOR_USER = "waiting_for_user"
    const val STOPPING = "stopping"
    const val COMPLETED = "completed"
    const val FAILED = "failed"
    const val CANCELLED = "cancelled"
    const val UNKNOWN = "unknown"
}

/** A `/` command. [builtIn] is true for Mike's own, false for the engine's. */
@Serializable
data class CommandView(val name: String, val description: String, val argumentHint: String = "", val builtIn: Boolean = false)
