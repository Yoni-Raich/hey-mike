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

package dev.androidagent.node.local

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AccountVaultState
import dev.androidagent.core.AgentCommand
import dev.androidagent.core.AgentModel
import dev.androidagent.core.AgentPanel
import dev.androidagent.core.AgentSkill
import dev.androidagent.core.AgentTaskStatus
import dev.androidagent.core.ButtonStyle
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatSession
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitPhase
import dev.androidagent.core.LimitPlan
import dev.androidagent.core.LimitReached
import dev.androidagent.core.LimitStop
import dev.androidagent.core.LimitTarget
import dev.androidagent.core.PanelBlock
import dev.androidagent.core.PendingPick
import dev.androidagent.core.QueueHold
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.ResetCredit
import dev.androidagent.core.ResetCredits
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.SavedAccount
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.core.TokenUsage
import dev.androidagent.core.UsageLimit
import dev.androidagent.core.UserMemorySnapshot
import dev.androidagent.core.UserQuestion
import dev.androidagent.node.AccountView
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.CodexAccounts
import dev.androidagent.node.CommandView
import dev.androidagent.node.EffortOption
import dev.androidagent.node.Engine
import dev.androidagent.node.FileRef
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.HelperView
import dev.androidagent.node.LimitPlanView
import dev.androidagent.node.LimitStage
import dev.androidagent.node.LimitStopView
import dev.androidagent.node.MemorySummary
import dev.androidagent.node.ModelView
import dev.androidagent.node.PanelButtonView
import dev.androidagent.node.PanelCard
import dev.androidagent.node.PendingPickView
import dev.androidagent.node.QuestionCard
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.ResetCreditView
import dev.androidagent.node.ResetCreditsView
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn
import dev.androidagent.node.SkillView
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.TokenUsageView
import dev.androidagent.node.UsageLimitView
import dev.androidagent.uilogic.summary
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import dev.androidagent.core.MemoryBackup as CoreMemoryBackup
import dev.androidagent.node.MemoryBackup as NodeMemoryBackup

// Every conversion between `:core` types and the contract's, and nothing else makes one.
//
// Every time a UI gets is epoch milliseconds. `:core` keeps three in seconds (UsageLimit.resetsAt,
// ResetCredit.grantedAt/expiresAt, LimitReached.resetsAt); they are converted here and only here.
// No sign-in material reaches a contract type: an account gives its label, a sign-in its link
// and code (which `forRemote` strips), a skill its name and words but never its file.

private const val MILLIS_PER_SECOND = 1_000L

private fun Long.secondsToMillis(): Long = this * MILLIS_PER_SECOND

// ---- Engines ----

internal fun EngineKind.toEngine(): Engine = when (this) {
    EngineKind.CODEX -> Engine.CODEX
    EngineKind.CLAUDE -> Engine.CLAUDE
    EngineKind.ANTIGRAVITY -> Engine.ANTIGRAVITY
}

/** Null for [Engine.UNKNOWN]: an engine this node does not know, which an intent may not name. */
internal fun Engine.toKind(): EngineKind? = when (this) {
    Engine.CODEX -> EngineKind.CODEX
    Engine.CLAUDE -> EngineKind.CLAUDE
    Engine.ANTIGRAVITY -> EngineKind.ANTIGRAVITY
    Engine.UNKNOWN -> null
}

internal fun RuntimeStatus.toView(): RuntimeView = RuntimeView(
    stage = when (phase) {
        RuntimePhase.MISSING -> RuntimeStage.MISSING
        RuntimePhase.PREPARING -> RuntimeStage.PREPARING
        RuntimePhase.READY -> RuntimeStage.READY
        RuntimePhase.RUNNING -> RuntimeStage.RUNNING
        RuntimePhase.ERROR -> RuntimeStage.ERROR
    },
    message = message,
    progress = progress,
    version = version,
)

/**
 * The engine's sign-in. A link or a code is a sign-in under way; Claude's browser sign-in gives a
 * link and wants the code pasted back ([SignIn.InProgress.needsPastedCode]). Anything else not
 * signed in is signed out, whatever its label says.
 */
internal fun AccountStatus.toSignIn(kind: EngineKind): SignIn = when {
    signedIn -> SignIn.SignedIn(label)
    loginUrl != null || userCode != null ->
        SignIn.InProgress(loginUrl = loginUrl, userCode = userCode, needsPastedCode = kind == EngineKind.CLAUDE && userCode == null)
    else -> SignIn.SignedOut
}

internal fun AgentModel.toView(): ModelView = ModelView(
    id = id,
    engine = engine.toEngine(),
    displayName = displayName,
    efforts = reasoningEfforts.map { EffortOption(it.value, it.description) },
    defaultEffort = defaultReasoningEffort,
    description = description,
)

internal fun UsageLimit.toView(): UsageLimitView = UsageLimitView(name, usedPercent, resetsAt?.secondsToMillis(), windowMinutes)

internal fun ResetCredit.toView(): ResetCreditView = ResetCreditView(id, title, grantedAt?.secondsToMillis(), expiresAt?.secondsToMillis())

/** The credits that have not expired at [nowMillis]. */
internal fun ResetCredits.toView(nowMillis: Long): ResetCreditsView =
    current(nowMillis / MILLIS_PER_SECOND).let { kept -> ResetCreditsView(kept.available, kept.credits.map { it.toView() }) }

internal fun TokenUsage.toView(): TokenUsageView = TokenUsageView(total, input, output, cachedInput, contextWindow, context)

internal fun SavedAccount.toView(): AccountView = AccountView(id, label, addedAt)

/** The saved Codex sign-ins. [switching] is the node's own; [credits] are by account id. */
internal fun AccountVaultState.toView(switching: Boolean, credits: Map<String, ResetCredits>, nowMillis: Long): CodexAccounts = CodexAccounts(
    accounts = accounts.map { it.toView() },
    activeId = activeId,
    switching = switching,
    resetCredits = credits.mapValues { (_, value) -> value.toView(nowMillis) },
)

// ---- Runs ----

/** A run that may have done its work is UNCERTAIN: inspect, never replay. */
internal fun RunOutcome.toResult(): RunResult = when (this) {
    RunOutcome.COMPLETED -> RunResult.COMPLETED
    RunOutcome.FAILED -> RunResult.FAILED
    RunOutcome.STOPPED -> RunResult.STOPPED
    RunOutcome.UNKNOWN -> RunResult.UNCERTAIN
}

/** The stage of a run: its phase, with CONTROLLING while a live run holds the screen. */
internal fun RunState.stage(): RunStage = when (phase) {
    RunPhase.IDLE -> RunStage.IDLE
    RunPhase.STARTING -> RunStage.STARTING
    RunPhase.STOPPING -> RunStage.STOPPING
    RunPhase.ERROR -> RunStage.ERROR
    RunPhase.CONTROLLING -> RunStage.CONTROLLING
    RunPhase.THINKING, RunPhase.TOOL -> when {
        controlling -> RunStage.CONTROLLING
        phase == RunPhase.TOOL -> RunStage.TOOL
        else -> RunStage.THINKING
    }
}

/** Epoch milliseconds; the engine said seconds. */
internal fun LimitReached.resetsAtMillis(): Long? = resetsAt?.secondsToMillis()

internal fun LimitTarget.toView(): SwitchTarget = SwitchTarget(engine.toEngine(), accountId)

/** Null for an engine this node does not know. */
internal fun SwitchTarget.toTarget(): LimitTarget? = engine.toKind()?.let { LimitTarget(it, accountId) }

internal fun LimitPhase.toStage(): LimitStage = when (this) {
    LimitPhase.STOPPED -> LimitStage.STOPPED
    LimitPhase.SWITCHING -> LimitStage.SWITCHING
    LimitPhase.WAITING -> LimitStage.WAITING
    LimitPhase.CONTINUING -> LimitStage.CONTINUING
}

internal fun LimitPlan.toView(): LimitPlanView = LimitPlanView(continueAtReset, switchTo.map { it.toView() })

/** Null when a target names an engine this node does not know. */
internal fun LimitPlanView.toPlan(): LimitPlan? {
    val targets = switchTo.map { it.toTarget() ?: return null }
    return LimitPlan(continueAtReset, targets)
}

/** All times are epoch milliseconds already. */
internal fun LimitStop.toView(): LimitStopView = LimitStopView(target.toView(), stoppedAt, resetsAt, phase.toStage(), continueAt, reason)

internal fun PendingPick.toView(waitsForIdle: Boolean): PendingPickView = PendingPickView(engine.toEngine(), model, effort, waitsForIdle)

// ---- Messages and the queue ----

/**
 * A message as stored. Its role and state are open strings in the contract, kept as they are:
 * a value the contract does not list has no UNKNOWN to become, and a UI draws it as its neutral
 * case. [attachment] turns a stored absolute path into a ref; a path outside the chat's roots is
 * left out.
 */
internal fun ChatMessage.toView(steered: Boolean, attachment: (path: String) -> FileRef?): ChatMessageView = ChatMessageView(
    id = id,
    role = role,
    text = text,
    createdAt = createdAt,
    state = state,
    attachments = attachmentPaths.mapNotNull(attachment),
    steered = steered,
)

/** The user's own words when the prompt also carries Mike's context; [attachment] as for a message. */
internal fun QueuedTurn.toItem(held: Boolean, attachment: (path: String) -> FileRef?): QueuedItem = QueuedItem(
    id = id,
    chatId = sessionId,
    text = displayPrompt ?: prompt,
    attachments = imagePaths.mapNotNull(attachment),
    engine = engine?.toEngine(),
    model = model,
    effort = effort,
    planMode = planMode,
    held = held,
)

internal fun QueueHold.toReason(): QueueHoldReason = when (this) {
    QueueHold.STOPPED -> QueueHoldReason.STOPPED
    QueueHold.RESTARTED -> QueueHoldReason.RESTARTED
}

// ---- Catalogs, helpers and memory ----

/** The skill's file stays on the node: its path may be under an engine's own folder. */
internal fun AgentSkill.toView(): SkillView = SkillView(name, label, summary, enabled, brandColor, defaultPrompt)

/** The engine's other spellings are dropped: the composer lists one name per command. */
internal fun AgentCommand.toView(builtIn: Boolean): CommandView = CommandView(name, description, argumentHint, builtIn)

/**
 * A helper agent. A status the contract does not list is [HelperStatus.UNKNOWN] (`cancelling`
 * is the old name of `stopping`); such a helper stays [HelperView.active], as `:core` reads an
 * unknown status as work in progress. [chat] is its own chat and [stop] the usage limit it stopped at.
 */
internal fun SessionAgentTask.toView(chat: ChatSession? = null, stop: LimitStop? = null): HelperView {
    // Its own chat may have been given another engine or model since.
    val same = chat == null || chat.engine == engine
    return HelperView(
        id = id,
        chatId = sessionId,
        title = chat?.title ?: title,
        task = task,
        status = helperStatus(status),
        progress = lastStep().takeIf { it.isNotBlank() },
        result = result,
        model = chat?.model ?: model.takeIf { same },
        effort = if (chat?.model != null) chat.reasoningEffort else reasoningEffort.takeIf { same },
        active = !state.terminal,
        parentChatId = parentSessionId,
        engine = (chat?.engine ?: engine).toEngine(),
        createdAt = createdAt,
        startedAt = startedAt,
        endedAt = endedAt,
        checking = checking,
        continuesAt = stop?.takeIf { it.phase == LimitPhase.WAITING && terminal }?.continueAt,
        repeatable = terminal && !checking,
    )
}

/** What it asks, else what it last wrote while it works, else its state in words: at its end the reason counts. */
private fun SessionAgentTask.lastStep(): String = when (state) {
    AgentTaskStatus.WAITING_FOR_USER -> question?.takeIf { it.isNotBlank() }
    AgentTaskStatus.RUNNING, AgentTaskStatus.STOPPING -> activity?.takeIf { it.isNotBlank() }
    else -> null
} ?: progress

private val HELPER_STATUSES = setOf(
    HelperStatus.QUEUED, HelperStatus.STARTING, HelperStatus.RUNNING, HelperStatus.WAITING_FOR_USER, HelperStatus.STOPPING,
    HelperStatus.COMPLETED, HelperStatus.FAILED, HelperStatus.CANCELLED, HelperStatus.UNKNOWN,
)

private fun helperStatus(wire: String): String = when {
    wire in HELPER_STATUSES -> wire
    wire == "cancelling" -> AgentTaskStatus.STOPPING.wire
    else -> HelperStatus.UNKNOWN
}

internal fun CoreMemoryBackup.toView(): NodeMemoryBackup = NodeMemoryBackup(id, createdAt)

/** [nightlyOff] comes from the settings file; [busy] and [nextRunAt] (epoch milliseconds) from the node. */
internal fun UserMemorySnapshot.toSummary(nightlyOff: Boolean, busy: Boolean, nextRunAt: Long?): MemorySummary = MemorySummary(
    enabled = config.enabled,
    autoLearn = config.autoLearn,
    nightlyHour = if (nightlyOff) null else config.nightlyHour,
    busy = busy,
    nextRunAt = nextRunAt,
    hasProfile = hasContent,
)

// ---- Cards ----

internal fun UserQuestion.toCard(): QuestionCard = QuestionCard(id, question, options)

/** A `show_ui` panel as text and buttons: its text blocks and its readouts, one line each. */
internal fun AgentPanel.toCard(): PanelCard = PanelCard(
    id = id,
    title = title,
    text = blocks.mapNotNull { block ->
        when (block) {
            is PanelBlock.Text -> block.text
            is PanelBlock.Status -> "${block.label}: ${block.value}"
            else -> null
        }
    }.joinToString("\n"),
    buttons = buttons.map { PanelButtonView(it.id, it.label, primary = it.style == ButtonStyle.PRIMARY) },
)

/**
 * What an approval of [engine] offers. Both engines answer an approval once, yes or no
 * (`AgentEngine.answerApproval(requestId, allow)`): Codex sends `accept` or `decline` (for a
 * permission request, the profile for this turn only), Claude `allow` or `deny`. Neither can
 * carry "for the rest of this chat", so [ApprovalChoice.ALLOW_FOR_CHAT] is not offered until an
 * engine really supports it.
 */
internal fun approvalChoices(engine: EngineKind, approval: EngineEvent.Approval): Set<ApprovalChoice> =
    when (engine) {
        EngineKind.CODEX, EngineKind.CLAUDE, EngineKind.ANTIGRAVITY -> setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY)
    }

/** The engine's answer for [this] choice; null for a choice no engine can give. */
internal fun ApprovalChoice.allows(): Boolean? = when (this) {
    ApprovalChoice.ALLOW -> true
    ApprovalChoice.DENY -> false
    ApprovalChoice.ALLOW_FOR_CHAT, ApprovalChoice.UNKNOWN -> null
}

/** Labels of `ApprovalSummary` lines whose values are paths, one per line. */
private val PATH_LINES = setOf("In", "File", "Folder", "Read files", "Change files", "No access", "Files")

/**
 * An approval in the node's words. Every path the engine gave goes through [shown]: inside a root
 * of the chat it becomes relative to it, anything else is left out, from the fields and from the
 * summary alike. [waitingSince] is epoch milliseconds.
 */
internal fun EngineEvent.Approval.toCard(engine: EngineKind, waitingSince: Long?, shown: (path: String) -> String?): ApprovalCard {
    fun text(key: String) = (details[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    val summary = summary()
    val lines = summary.lines.mapNotNull { (label, value) ->
        if (label !in PATH_LINES) return@mapNotNull "$label: $value"
        val kept = value.lines().mapNotNull { shown(it)?.ifEmpty { "." } }
        if (kept.isEmpty()) null else "$label: ${kept.joinToString("\n")}"
    }
    val files = buildList {
        text("path")?.let(::add)
        text("grantRoot")?.let(::add)
        // Codex's patch approval names its files as the keys of `fileChanges`.
        (details["fileChanges"] as? JsonObject)?.keys?.let(::addAll)
        val fileSystem = (details["permissions"] as? JsonObject)?.get("fileSystem") as? JsonObject
        for (key in listOf("read", "write")) {
            (fileSystem?.get(key) as? JsonArray).orEmpty().mapNotNullTo(this) { (it as? JsonPrimitive)?.contentOrNull }
        }
    }.mapNotNull(shown).distinct()
    return ApprovalCard(
        id = requestId,
        kind = approvalKind(),
        title = summary.headline,
        summary = lines.joinToString("\n"),
        command = command(),
        workingFolder = text("cwd")?.let(shown),
        files = files,
        reason = text("reason") ?: text("message"),
        choices = approvalChoices(engine, this),
        waitingSince = waitingSince,
    )
}

/** Claude Code's tools by what they do, as `ClaudePermission` sorts them, and those that reach the network. */
private val CLAUDE_SHELL_TOOLS = setOf("Bash", "PowerShell")
private val CLAUDE_FILE_TOOLS = setOf("Edit", "Write", "MultiEdit", "NotebookEdit")
private val CLAUDE_NETWORK_TOOLS = setOf("WebFetch", "WebSearch")

private fun EngineEvent.Approval.approvalKind(): ApprovalKind {
    fun text(key: String) = (details[key] as? JsonPrimitive)?.contentOrNull
    return when (method) {
        "item/commandExecution/requestApproval", "execCommandApproval" -> ApprovalKind.COMMAND
        "item/fileChange/requestApproval", "applyPatchApproval" -> ApprovalKind.FILE_CHANGE
        "item/permissions/requestApproval" -> {
            val network = ((details["permissions"] as? JsonObject)?.get("network") as? JsonObject)?.get("enabled") as? JsonPrimitive
            if (network?.booleanOrNull == true) ApprovalKind.NETWORK else ApprovalKind.OTHER
        }
        "mcpServer/elicitation/request", "antigravity/request_permission" -> ApprovalKind.TOOL
        "claude/can_use_tool" -> when {
            text("kind") == "command" || text("tool") in CLAUDE_SHELL_TOOLS -> ApprovalKind.COMMAND
            text("kind") == "file" || text("tool") in CLAUDE_FILE_TOOLS -> ApprovalKind.FILE_CHANGE
            text("tool") in CLAUDE_NETWORK_TOOLS -> ApprovalKind.NETWORK
            else -> ApprovalKind.TOOL
        }
        else -> ApprovalKind.OTHER
    }
}

/** The command as one line, whether the engine gave a string or argv. */
private fun EngineEvent.Approval.command(): String? = when (val command = details["command"]) {
    is JsonPrimitive -> command.contentOrNull
    is JsonArray -> command.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(" ")
    else -> null
}?.takeIf { it.isNotBlank() }
