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

import dev.androidagent.core.AgentModel
import dev.androidagent.core.AgentSkill
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitPlan
import dev.androidagent.core.LimitStop
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.RunPhase
import dev.androidagent.core.TokenUsage
import dev.androidagent.core.UserQuestion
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
    val models: ModelSelection = ModelSelection(),
    val planMode: Boolean = false,
    val permission: PermissionLevel = PermissionLevel.ASK,
    val usage: TokenUsage? = null,
    /** Set while the chat is stopped at, or recovering from, a usage limit. */
    val limit: LimitView? = null,
    /** Files that go with the next message. */
    val staged: List<FileRef> = emptyList(),
    val queued: List<QueuedItem> = emptyList(),
    /** A Stop holds this chat's queue. */
    val queueHeld: Boolean = false,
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

/** This skill as a UI may see it: no file path, no scope. */
fun AgentSkill.toView(): SkillView = SkillView(
    name = name,
    label = label,
    summary = summary,
    enabled = enabled,
    brandColor = brandColor,
    defaultPrompt = defaultPrompt,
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
@Serializable enum class ApprovalChoice { ALLOW, ALLOW_FOR_CHAT, DENY }

/** An approval in the node's words. The engine's own request never reaches a UI. */
@Serializable
data class ApprovalCard(
    val requestId: String,
    val title: String,
    val summary: String,
    /** The command to run, when the approval is for one. */
    val command: String? = null,
    /** What the engine offered. ALLOW_FOR_CHAT is present only when the engine has it. */
    val choices: Set<ApprovalChoice> = setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY),
    /** Epoch milliseconds. */
    val waitingSince: Long? = null,
)

/** A button of a [PanelCard]. */
@Serializable data class PanelButtonView(val id: String, val label: String, val primary: Boolean = false)

/** A `show_ui` panel as text and buttons. The full panel joins the contract when the desktop can draw it. */
@Serializable
data class PanelCard(val id: String, val title: String, val text: String, val buttons: List<PanelButtonView> = emptyList())

/** The chat's run, and what it waits on. */
@Serializable
data class RunView(
    val phase: RunPhase = RunPhase.IDLE,
    val runId: String? = null,
    /** The node's own short English line, as the phone shows it. */
    val status: String = "",
    /** The tool running now. */
    val tool: String? = null,
    /** Epoch milliseconds. */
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
    /** Why the run failed, in words for the user. */
    val failure: String? = null,
) {
    val active: Boolean get() = phase != RunPhase.IDLE && phase != RunPhase.ERROR
}

/** AUTO is valid only in [Submit]: the node chooses. */
@Serializable enum class Delivery { AUTO, SEND, STEER, QUEUE }

/** Why a running chat offers only one delivery. */
@Serializable enum class DeliveryForce { ATTACHMENTS, RUN_STARTING, ENGINE_CANNOT_STEER }

/** Why the composer cannot submit now. */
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

/** A model pick that has not taken effect yet. */
@Serializable
data class PendingPickView(
    val engine: EngineKind,
    val model: String? = null,
    val effort: String? = null,
    /** True when the pick waits for the chat to be free and its queue empty; false when it applies to the next message. */
    val waitsForIdle: Boolean = false,
)

/** The chat's engine, model and effort, and what it can pick. Null model or effort is the default. */
@Serializable
data class ModelSelection(
    val engine: EngineKind = EngineKind.CODEX,
    val model: String? = null,
    val effort: String? = null,
    val pending: PendingPickView? = null,
    /** Every model this chat can pick, of every engine that can run it. */
    val catalog: List<AgentModel> = emptyList(),
    /** The catalog is being read. */
    val loading: Boolean = false,
)

/**
 * One way to go on after a usage limit. [target] is what [SwitchAfterLimit] takes;
 * [account] is the Codex account's label; [freeAt] is when it frees up, epoch milliseconds.
 */
@Serializable
data class LimitOptionView(val target: String, val engine: EngineKind, val account: String? = null, val freeAt: Long? = null, val current: Boolean = false)

/** The chat's usage-limit plan, the stop it is in, and the ways to go on. */
@Serializable
data class LimitView(val plan: LimitPlan? = null, val stop: LimitStop? = null, val options: List<LimitOptionView> = emptyList())

/** The chat's unsent text, as the node keeps it. */
@Serializable
data class Draft(
    val text: String = "",
    /** Goes up only when the node itself sets the text. */
    val version: Long = 0,
)

/** A helper agent a chat started. [chatId] is the helper's own chat, when it has one. */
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

/** A `/` command. [builtIn] is true for Mike's own, false for the engine's. */
@Serializable
data class CommandView(val name: String, val description: String, val argumentHint: String = "", val builtIn: Boolean = false)
