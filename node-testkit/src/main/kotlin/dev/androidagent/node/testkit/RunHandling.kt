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

package dev.androidagent.node.testkit

import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerPanel
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.EditAndRun
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LimitStage
import dev.androidagent.node.MessageRole
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.Submit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The statuses of a live run; for them `statusSince` is when the run started. */
private val RUN_STATUSES = setOf(ChatStatus.STARTING, ChatStatus.WORKING, ChatStatus.STOPPING)

/** The run is live: it started and has not ended. A stop that was not confirmed is still live. */
internal val RunView.live: Boolean
    get() = stage in setOf(RunStage.STARTING, RunStage.THINKING, RunStage.TOOL, RunStage.CONTROLLING, RunStage.STOPPING)

// ---- Submit ----

internal fun ScriptedNode.submit(intent: Submit): IntentResult {
    val chat = current(intent.chatId)
    if (intent.skill != null && chat.skills.none { it.name == intent.skill }) return refused(intent, RefusalCode.INVALID, "This chat has no such skill.")
    if (!chat.composer.canSubmit) return refused(intent, RefusalCode.NOT_READY, "This chat cannot take a message now.")
    val question = chat.run.question
    if (chat.composer.answersRequest && question != null) return answerQuestion(intent.id, intent.chatId, question.id, intent.text)
    val word = intent.text.trimStart().substringBefore(' ').substringBefore('\n')
    val command = chat.commands.firstOrNull { word.startsWith("/") && "/" + it.name.removePrefix("/") == word }
    if (command != null) {
        val builtIn = command.name.removePrefix("/").takeIf { command.builtIn }
        return runCommand(intent, builtIn, argument = intent.text.trimStart().removePrefix(word).trim())
    }
    if (intent.delivery != Delivery.AUTO && intent.delivery !in chat.composer.choices) {
        return refused(intent, RefusalCode.INVALID, "This chat does not offer that delivery now.")
    }
    when (if (intent.delivery == Delivery.AUTO) chat.composer.delivery else intent.delivery) {
        Delivery.QUEUE -> {
            // A turn queued while a stop is under way joins the hold that stop puts on the queue.
            val holds = chat.queueHeld || chat.run.stage == RunStage.STOPPING
            val item = QueuedItem(
                id = nextId("queued"), chatId = intent.chatId, text = intent.text, attachments = chat.staged,
                engine = chat.selection.engine, model = chat.selection.model, effort = chat.selection.effort,
                planMode = chat.planMode, held = holds,
            )
            updateChat(intent.chatId, create = false) { current ->
                val next = current.copy(queued = current.queued + item, staged = emptyList(), draft = current.draft.copy(text = ""))
                if (holds && !current.queueHeld) held(next) else next
            }
        }
        Delivery.STEER -> sendMessage(intent.chatId, intent.text, steered = true)
        Delivery.SEND -> {
            sendMessage(intent.chatId, intent.text, steered = false)
            startAutoReply(intent.chatId, intent.text)
        }
        Delivery.AUTO, Delivery.UNKNOWN -> return refused(intent, RefusalCode.INVALID, "This chat does not offer that delivery now.")
    }
    return accepted(intent)
}

/** The user's earlier message and all after it go, and [EditAndRun.text] is sent in their place. Runs under the lock. */
internal fun ScriptedNode.editAndRun(intent: EditAndRun): IntentResult {
    val chat = current(intent.chatId)
    if (intent.skill != null && chat.skills.none { it.name == intent.skill }) return refused(intent, RefusalCode.INVALID, "This chat has no such skill.")
    val why = when {
        chat.compactingSince != null -> "Wait for compaction to finish first."
        chat.run.live -> "Mike is working in this chat. Stop it first, or continue in a new chat."
        chat.queued.isNotEmpty() -> "Remove the queued messages of this chat first."
        chat.limit?.stop?.let { it.stage != LimitStage.STOPPED } == true -> "This chat waits for its usage limit. Cancel the wait first."
        chat.helpers.any { it.active } -> "Stop this chat's subagents first."
        else -> null
    }
    if (why != null) return refused(intent, RefusalCode.BUSY, why)
    if (!chat.composer.canSubmit) return refused(intent, RefusalCode.NOT_READY, "This chat cannot take a message now.")
    val index = chat.messages.indexOfFirst { it.id == intent.messageId }
    if (index < 0) return refused(intent, RefusalCode.NOT_FOUND, "This message is no longer in the chat.")
    if (chat.messages[index].role != MessageRole.USER) return refused(intent, RefusalCode.INVALID, "Only a message of yours can be edited.")
    if (intent.files.any { it.chatId != intent.chatId }) return refused(intent, RefusalCode.INVALID, "That file belongs to another chat.")
    if (intent.text.isBlank() && intent.files.isEmpty() && chat.staged.isEmpty()) return refused(intent, RefusalCode.INVALID, "Type a message first.")
    updateChat(intent.chatId, create = false) { current ->
        val message = message(MessageRole.USER, intent.text, intent.files + current.staged.filterNot { staged -> intent.files.any { it.sameFile(staged) } })
        current.copy(messages = current.messages.take(index) + message, staged = emptyList())
            .summarized { it.copy(blank = false, lastActivityAt = message.createdAt) }
    }
    startAutoReply(intent.chatId, intent.text)
    return accepted(intent)
}

/**
 * A listed command. The built-in ones that are intents act ([builtIn] is the command's name; null
 * for an engine's command); the others add nothing. Runs under the lock.
 */
private fun ScriptedNode.runCommand(intent: Submit, builtIn: String?, argument: String): IntentResult {
    when (builtIn) {
        "compact" -> return compact(intent.id, intent.chatId)
        "plan" -> updateChat(intent.chatId, create = false) { it.copy(planMode = !it.planMode) }
        "status" -> updateChat(intent.chatId, create = false) { withStatusNote(it) }
        "rename" -> {
            if (argument.isEmpty()) return refused(intent, RefusalCode.INVALID, "Type the new name after /rename.")
            updateChat(intent.chatId, create = false) { chat -> chat.summarized { it.copy(title = argument, titlePending = false) } }
        }
    }
    return accepted(intent)
}

/** The chat with a note of its engine, model and effort, as `/status` and `PostStatusNote` write it. */
internal fun ScriptedNode.withStatusNote(chat: ChatState): ChatState {
    val selection = chat.selection
    val text = "Engine: ${selection.engine}, model: ${selection.model ?: "default"}, effort: ${selection.effort ?: "default"}"
    return chat.copy(messages = chat.messages + message(MessageRole.NOTE, text))
}

/** Append a user message with the staged files, and clear the staged files and the draft's text. */
private fun ScriptedNode.sendMessage(chatId: String, text: String, steered: Boolean) {
    updateChat(chatId, create = false) { chat ->
        val message = message(MessageRole.USER, text, chat.staged, steered)
        chat.copy(
            messages = chat.messages + message,
            staged = emptyList(),
            draft = chat.draft.copy(text = ""),
            composer = chat.composer.copy(canChangeFolder = false),
        ).summarized { it.copy(blank = false, lastActivityAt = message.createdAt) }
    }
}

/**
 * With [ScriptedNode.autoReply] and an active scope, play the script it returns as the turn of
 * [text]. A scope that is no longer active starts nothing, so the chat is not left STARTING.
 * Runs under the lock.
 */
private fun ScriptedNode.startAutoReply(chatId: String, text: String) {
    val scope = scope ?: return
    if (!scope.isActive || chatId in playing) return
    val script = autoReply?.invoke(chatId, text) ?: return
    launched += startRun(chatId, script, scope).job
}

/**
 * When the node answers by itself and the chat is idle with a free queue, send the queue's
 * first item: after a run completed, after `ResumeQueue`. Runs under the lock.
 */
internal fun ScriptedNode.sendNextQueued(chatId: String) {
    val chat = chatFlows[chatId]?.value ?: return
    val scope = scope ?: return
    if (!scope.isActive || autoReply == null || chat.run.live || chat.queueHeld || !chat.composer.canSubmit || chat.limit?.stop != null) return
    val item = chat.queued.firstOrNull() ?: return
    sendItem(chatId, item, steered = false)
    startAutoReply(chatId, item.text)
    applyPickIfFree(chatId)
}

/**
 * A pick that waits for the chat to be free applies once it is: no live run and an empty
 * queue. For when the queue empties with no run left to end, so no run's end applies it.
 * Runs under the lock.
 */
private fun ScriptedNode.applyPickIfFree(chatId: String) {
    val chat = chatFlows[chatId]?.value ?: return
    if (applyWaitingPick(chat) != chat) updateChat(chatId, create = false) { applyWaitingPick(it) }
}

private fun ScriptedNode.sendItem(chatId: String, item: QueuedItem, steered: Boolean) {
    updateChat(chatId, create = false) { chat ->
        val message = message(MessageRole.USER, item.text, item.attachments, steered)
        unheldIfEmpty(chat.copy(queued = chat.queued.filterNot { it.id == item.id }, messages = chat.messages + message))
            .summarized { it.copy(blank = false, lastActivityAt = message.createdAt) }
    }
}

internal fun ScriptedNode.sendQueuedNow(intent: SendQueuedNow): IntentResult {
    val chat = current(intent.chatId)
    val item = chat.queued.firstOrNull { it.id == intent.itemId } ?: return noSuchTurn(intent)
    val steer = chat.run.live && Delivery.STEER in chat.composer.choices
    if (chat.run.live && !steer) return refused(intent, RefusalCode.CONFLICT, "This run cannot take that turn now.")
    // Sending a turn now ends the chat's hold: the user has decided.
    updateChat(intent.chatId, create = false) { unheld(it) }
    sendItem(intent.chatId, item, steered = steer)
    if (!steer) startAutoReply(intent.chatId, item.text)
    applyPickIfFree(intent.chatId)
    return accepted(intent)
}

// ---- Stops ----

/** Start stopping the chat's live run; nothing happens without one. Runs under the lock. */
internal fun ScriptedNode.stopChat(chatId: String) {
    val chat = current(chatId)
    if (!chat.run.live || chat.run.stage == RunStage.STOPPING) return
    updateChat(chatId, create = false) { stopping(it) }
    val run = playing[chatId]
    if (run != null) {
        // The run's own coroutine finishes this stop; a settle left from before must not.
        settleJobs.remove(chatId)?.cancel()
        run.stopRequested = true
        run.steps?.cancel()
    } else {
        settleLater(chatId)
    }
}

/**
 * With an active scope, finish what waits in [chatId] after the settle time. A chat has one
 * such job: a new one replaces the old. Runs under the lock.
 */
internal fun ScriptedNode.settleLater(chatId: String) {
    settleJobs.remove(chatId)?.cancel()
    val scope = scope ?: return
    if (!scope.isActive) return
    val job = scope.launch(start = CoroutineStart.LAZY) {
        delay(settleMillis)
        val self = coroutineContext[Job]
        locked {
            if (settleJobs[chatId] === self) {
                settleJobs.remove(chatId)
                settleChat(chatId, by = null)
            }
        }
    }
    settleJobs[chatId] = job
    launched += job
}

/** With a scope, schedule the settle of every chat that waits for one: a stop under way, a compact. Runs under the lock. */
internal fun ScriptedNode.settleWaitingChats() {
    for ((chatId, flow) in chatFlows) {
        val chat = flow.value
        val stopping = chat.run.stage == RunStage.STOPPING && chat.run.stopConfirmed != false && chatId !in playing
        if (stopping || chat.compactingSince != null) settleLater(chatId)
    }
}

/**
 * Finish what waits in [chatId]: a stop, a compact. [by] is the run whose own coroutine calls
 * this; any other playing run of the chat is ended. A stop is found by the run's stage, never
 * by the status, which an earlier status can hide. Runs under the lock.
 */
internal fun ScriptedNode.settleChat(chatId: String, by: PlayingRun?) {
    val chat = chatFlows[chatId]?.value ?: return
    if (chat.compactingSince != null) {
        updateChat(chatId, create = false) { it.copy(compactingSince = null, composer = it.composer.unblocked(ComposerBlock.COMPACTING)) }
    }
    if (chat.run.stage != RunStage.STOPPING || chat.run.stopConfirmed == false) return
    if (stopConfirms) {
        endStop(chatId, RunResult.STOPPED, by)
    } else {
        updateChat(chatId, create = false) { withStatus(it.copy(run = it.run.copy(stopConfirmed = false, status = "Stop not confirmed")), ChatStatus.STOP_UNCONFIRMED) }
    }
}

/**
 * End the stopping run of [chatId] with [result] and hold its queue. A stop that ends
 * `UNCERTAIN` (a force stop) was not confirmed, so `stopConfirmed` is false. Runs under the lock.
 */
internal fun ScriptedNode.endStop(chatId: String, result: RunResult, by: PlayingRun?) {
    val run = playing.remove(chatId)
    updateChat(chatId, create = false) { chat ->
        val ended = runEnded(chat, RunStage.IDLE, result, "Stopped")
        val held = ended.queued.isNotEmpty()
        val next = ended.copy(
            run = ended.run.copy(stopConfirmed = result == RunResult.STOPPED),
            queued = ended.queued.map { it.copy(held = held) },
            queueHeld = held,
            queueHoldReason = QueueHoldReason.STOPPED.takeIf { held },
        )
        withStatus(next, ChatStatus.STOPPED)
    }
    if (run != null && run !== by) run.job.cancel()
}

/** The chat stopping. A stop holds the queued turns from the moment it is asked for, not only when it ends. */
private fun ScriptedNode.stopping(chat: ChatState): ChatState {
    val run = chat.run.copy(stage = RunStage.STOPPING, status = "Stopping", tool = null, approval = null, question = null, panel = null)
    val holding = if (chat.queued.isEmpty()) {
        chat
    } else {
        chat.copy(queued = chat.queued.map { it.copy(held = true) }, queueHeld = true, queueHoldReason = QueueHoldReason.STOPPED)
    }
    return withStatus(holding.copy(run = run, composer = chat.composer.stopping()), ChatStatus.STOPPING)
}

// ---- Cards ----

internal fun ScriptedNode.answerApproval(intent: AnswerApproval): IntentResult {
    val card = current(intent.chatId).run.approval
    if (card == null || card.id != intent.approvalId) return refused(intent, RefusalCode.NOT_FOUND, "No approval waits for that answer.")
    if (intent.choice !in card.choices) return refused(intent, RefusalCode.INVALID, "That choice was not offered.")
    val scripted = intent.chatId in playing
    if (intent.choice == ApprovalChoice.DENY) {
        val note = message(MessageRole.NOTE, "You denied: ${card.title}")
        val run = playing.remove(intent.chatId)
        updateChat(intent.chatId, create = false) { chat ->
            val denied = chat.copy(messages = chat.messages + note, run = chat.run.copy(approval = null))
            if (scripted) completed(denied) else settled(denied, stopped = true)
        }
        run?.job?.cancel()
        if (scripted) sendNextQueued(intent.chatId)
    } else {
        answered(intent.chatId, scripted) { it.copy(run = it.run.copy(approval = null)) }
    }
    return accepted(intent)
}

internal fun ScriptedNode.answerQuestion(intentId: String, chatId: String, questionId: String, answer: String?): IntentResult {
    val question = current(chatId).run.question
    if (question == null || question.id != questionId) return IntentResult.Refused(intentId, RefusalCode.NOT_FOUND, "No question waits for that answer.")
    answered(chatId, chatId in playing) { it.copy(run = it.run.copy(question = null), composer = it.composer.copy(answersRequest = false)) }
    return IntentResult.Accepted(intentId)
}

internal fun ScriptedNode.answerQuestion(intent: AnswerQuestion): IntentResult = answerQuestion(intent.id, intent.chatId, intent.questionId, intent.answer)

internal fun ScriptedNode.answerPanel(intent: AnswerPanel): IntentResult {
    val panel = current(intent.chatId).run.panel
    if (panel == null || panel.id != intent.panelId) return refused(intent, RefusalCode.NOT_FOUND, "No panel waits for that answer.")
    answered(intent.chatId, intent.chatId in playing) { it.copy(run = it.run.copy(panel = null)) }
    return accepted(intent)
}

/** A card was answered: a playing script goes on; without one the run ends as done. */
private fun ScriptedNode.answered(chatId: String, scripted: Boolean, clearCard: (ChatState) -> ChatState) {
    updateChat(chatId, create = false) { chat ->
        val cleared = clearCard(chat)
        if (scripted) resumed(cleared) else settled(cleared, stopped = false)
    }
    if (scripted) wake(chatId) else sendNextQueued(chatId)
}

/** The run of a chat with no playing script, ended after the user answered its card. */
private fun ScriptedNode.settled(chat: ChatState, stopped: Boolean): ChatState {
    val ended = if (stopped) {
        runEnded(chat, RunStage.IDLE, RunResult.STOPPED, "Stopped").let { it.copy(run = it.run.copy(stopConfirmed = true)) }
    } else {
        runEnded(chat, RunStage.IDLE, RunResult.COMPLETED, "Done")
    }
    return withStatus(ended.summarized { it.copy(unread = false) }, if (stopped) ChatStatus.STOPPED else ChatStatus.DONE)
}

// ---- Compact ----

/** Mark the chat compacting until it settles. Runs under the lock. */
internal fun ScriptedNode.compact(intentId: String, chatId: String): IntentResult {
    val chat = current(chatId)
    if (chat.run.live) return IntentResult.Refused(intentId, RefusalCode.BUSY, "The chat is running.")
    if (chat.compactingSince == null) {
        updateChat(chatId, create = false) { it.copy(compactingSince = clock(), composer = it.composer.blockedBy(ComposerBlock.COMPACTING)) }
        settleLater(chatId)
    }
    return IntentResult.Accepted(intentId)
}

// ---- Statuses and composers ----

/** The statuses a card shows; a helper that waits for the user shows one of them on its parent. */
private val CARD_STATUSES = setOf(ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.NEEDS_PANEL)

/**
 * Show [status], or the status declared earlier in [ChatStatus] that the chat's cards, its held
 * queue or a helper that waits for the user call for: when more than one applies, the first
 * wins, and the chat's own need wins a tie with a helper's. `fromHelper` is true when the
 * helper's need is what shows. Sets `statusSince` as the contract says.
 */
internal fun ScriptedNode.withStatus(chat: ChatState, status: ChatStatus, detail: String? = null): ChatState {
    val own = listOfNotNull(
        status,
        ChatStatus.NEEDS_APPROVAL.takeIf { chat.run.approval != null },
        ChatStatus.NEEDS_ANSWER.takeIf { chat.run.question != null },
        ChatStatus.NEEDS_PANEL.takeIf { chat.run.panel != null },
        ChatStatus.QUEUE_HELD.takeIf { chat.queueHeld && chat.queued.isNotEmpty() },
    ).minBy { it.ordinal }
    val need = helperNeed(chat)
    val fromHelper = need != null && need.first.ordinal < own.ordinal
    val shown = if (fromHelper) need!!.first else own
    val now = clock()
    return chat.summarized { summary ->
        val same = summary.status == shown && summary.fromHelper == fromHelper
        summary.copy(
            status = shown,
            statusDetail = when {
                fromHelper -> need!!.second ?: summary.statusDetail.takeIf { same }
                shown == status -> detail
                else -> summary.statusDetail.takeIf { same }
            },
            statusSince = when {
                shown in RUN_STATUSES -> chat.run.startedAt ?: now
                same -> summary.statusSince
                else -> now
            },
            fromHelper = fromHelper,
        )
    }
}

/**
 * The need of the chat's helpers that wait for the user, and its detail: the card status of a
 * helper's own chat when it has one, else `NEEDS_ANSWER`; the earliest declared wins.
 */
private fun ScriptedNode.helperNeed(chat: ChatState): Pair<ChatStatus, String?>? =
    chat.helpers.filter { it.status == HelperStatus.WAITING_FOR_USER }.map { helper ->
        val own = helper.chatId?.let { chatFlows[it]?.value?.summary }
        val status = own?.status?.takeIf { it in CARD_STATUSES } ?: ChatStatus.NEEDS_ANSWER
        status to own?.statusDetail.takeIf { own?.status == status }
    }.minByOrNull { it.first.ordinal }

/**
 * The status of the chat's own run, its limit stop and the result of its last run, before
 * cards, a held queue and helpers have their say. The one place that says it: a run that a
 * usage limit ended is FAILED at stage IDLE (a failure ends at stage ERROR), so once its limit
 * stop is dismissed or continued past, the chat's own status is IDLE.
 */
internal fun ownStatus(chat: ChatState): ChatStatus {
    val run = chat.run
    val stop = chat.limit?.stop
    return when {
        run.stage == RunStage.STARTING -> ChatStatus.STARTING
        run.stage == RunStage.STOPPING -> if (run.stopConfirmed == false) ChatStatus.STOP_UNCONFIRMED else ChatStatus.STOPPING
        run.live -> ChatStatus.WORKING
        stop != null -> if (stop.stage == LimitStage.WAITING) ChatStatus.WAITING_FOR_RESET else ChatStatus.LIMIT_REACHED
        else -> when (run.result) {
            RunResult.COMPLETED -> ChatStatus.DONE
            RunResult.STOPPED, RunResult.UNCERTAIN -> ChatStatus.STOPPED
            RunResult.FAILED -> if (run.stage == RunStage.ERROR) ChatStatus.FAILED else ChatStatus.IDLE
            RunResult.UNKNOWN, null -> ChatStatus.IDLE
        }
    }
}

/** After items left the queue: an empty queue is no longer held, and `QUEUE_HELD` gives way. */
internal fun ScriptedNode.unheldIfEmpty(chat: ChatState): ChatState = if (chat.queued.isEmpty() && chat.queueHeld) unheld(chat) else chat

/**
 * The queue's hold and its reason cleared, and the status it called for gone. Decided by the
 * hold itself, not by the status, which an earlier status can hide.
 */
internal fun ScriptedNode.unheld(chat: ChatState): ChatState {
    if (!chat.queueHeld) return chat
    val free = chat.copy(queued = chat.queued.map { it.copy(held = false) }, queueHeld = false, queueHoldReason = null)
    return withStatus(free, ownStatus(free), chat.summary?.statusDetail.takeIf { chat.summary?.status == ownStatus(free) })
}

/** The chat's queue held, as `StopAll` holds it: every item held, the reason STOPPED. */
internal fun ScriptedNode.held(chat: ChatState): ChatState {
    val next = chat.copy(queued = chat.queued.map { it.copy(held = true) }, queueHeld = true, queueHoldReason = QueueHoldReason.STOPPED)
    return withStatus(next, ownStatus(next), chat.summary?.statusDetail.takeIf { chat.summary?.status == ownStatus(next) })
}

internal fun ComposerState.idle(): ComposerState =
    copy(canStop = false, delivery = Delivery.SEND, choices = setOf(Delivery.SEND), forced = null, answersRequest = false)

internal fun ComposerState.starting(): ComposerState = copy(
    canStop = true, delivery = Delivery.QUEUE, choices = setOf(Delivery.QUEUE), forced = DeliveryForce.RUN_STARTING,
    answersRequest = false, canChangeFolder = false,
)

internal fun ComposerState.running(): ComposerState =
    copy(canStop = true, delivery = Delivery.STEER, choices = setOf(Delivery.STEER, Delivery.QUEUE), forced = null, answersRequest = false)

internal fun ComposerState.stopping(): ComposerState =
    copy(canStop = false, delivery = Delivery.QUEUE, choices = setOf(Delivery.QUEUE), forced = DeliveryForce.STOPPING, answersRequest = false)

/** Blocked by [block], unless something else blocks it already. */
internal fun ComposerState.blockedBy(block: ComposerBlock): ComposerState = if (blocked != null) this else copy(blocked = block, canSubmit = false)

/** No longer blocked by [block]. */
internal fun ComposerState.unblocked(block: ComposerBlock): ComposerState = if (blocked != block) this else copy(blocked = null, canSubmit = true)

internal inline fun ChatState.summarized(change: (ChatSummary) -> ChatSummary): ChatState = copy(summary = summary?.let(change))
