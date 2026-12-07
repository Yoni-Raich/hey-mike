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

import dev.androidagent.core.LimitStop
import dev.androidagent.core.LimitTarget
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.RunPhase
import dev.androidagent.core.UserQuestion
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Delivery
import dev.androidagent.node.FileRef
import dev.androidagent.node.LimitView
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.RunView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** A script playing as the run of one chat. */
internal class PlayingRun(val chatId: String) {
    lateinit var job: Job
    /** Completed when [ScriptedNode.play] may return; completed with the script's failure when it throws before then. */
    val released = CompletableDeferred<Unit>()
    /** Completed by the user's answer; set under the node's lock. */
    var waiting: CompletableDeferred<Unit>? = null
}

/** See [ScriptedNode.play]. */
internal suspend fun ScriptedNode.playScript(chatId: String, script: ScriptedRun) {
    val run = PlayingRun(chatId)
    val scope = CoroutineScope(currentCoroutineContext().minusKey(Job) + Job())
    run.job = scope.launch(start = CoroutineStart.LAZY) {
        try {
            runScript(run, script)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // Fail the caller of play when it still waits; otherwise the scope's handler reports it.
            if (!run.released.completeExceptionally(t)) throw t
        }
    }
    synchronized(lock) {
        check(chatId !in playing) { "The chat $chatId already plays a script" }
        playing[chatId] = run
        updateChat(chatId, create = true) { started(it, nextId("run")) }
    }
    // However the job ends, even cancelled before its first step, play returns and the chat is free.
    run.job.invokeOnCompletion {
        run.released.complete(Unit)
        synchronized(lock) { if (playing[chatId] === run) playing.remove(chatId) }
    }
    run.job.start()
    try {
        run.released.await()
    } catch (e: CancellationException) {
        run.job.cancel()
        throw e
    }
}

/** Let the script of [chatId] go on after the user answered its card. Runs under the lock; false when no script plays. */
internal fun ScriptedNode.wake(chatId: String): Boolean {
    val run = playing[chatId] ?: return false
    run.waiting?.complete(Unit)
    run.waiting = null
    return true
}

private suspend fun ScriptedNode.runScript(run: PlayingRun, script: ScriptedRun) {
    for (step in script.steps) {
        when (step) {
            is ScriptedRun.Step.Thinking -> {
                write(run) { working(it, RunPhase.THINKING, "Thinking", detail = null) }
                delay(step.millis)
            }
            is ScriptedRun.Step.Activity -> {
                write(run) { chat ->
                    working(chat.copy(messages = chat.messages + message(MessageRole.TOOL, step.text)), RunPhase.TOOL, step.text, detail = step.text)
                }
                delay(step.millis)
            }
            is ScriptedRun.Step.Approval -> park(run) { chat ->
                val now = clock()
                val card = ApprovalCard(
                    requestId = nextId("approval"), title = step.title, summary = step.command ?: step.title,
                    command = step.command, choices = step.choices, waitingSince = now,
                )
                chat.copy(run = chat.run.copy(approval = card))
                    .summarized { it.copy(status = ChatStatus.NEEDS_APPROVAL, statusDetail = step.command ?: step.title, statusSince = now) }
            }
            is ScriptedRun.Step.Question -> park(run) { chat ->
                val now = clock()
                val question = UserQuestion(id = nextId("question"), question = step.question, options = step.options)
                chat.copy(run = chat.run.copy(question = question), composer = chat.composer.copy(answersRequest = true))
                    .summarized { it.copy(status = ChatStatus.NEEDS_ANSWER, statusDetail = step.question, statusSince = now) }
            }
            is ScriptedRun.Step.Reply -> stream(run, step)
            is ScriptedRun.Step.Fail -> {
                write(run, ends = true) { failed(it, step.message) }
                return
            }
            is ScriptedRun.Step.LimitReached -> {
                write(run, ends = true) { limited(it, step.resetsAt) }
                return
            }
        }
    }
    write(run, ends = true) { completed(it) }
}

private suspend fun ScriptedNode.park(run: PlayingRun, change: (ChatState) -> ChatState) {
    val answered = CompletableDeferred<Unit>()
    write(run) { chat ->
        run.waiting = answered
        change(chat)
    }
    run.released.complete(Unit)
    answered.await()
}

private suspend fun ScriptedNode.stream(run: PlayingRun, step: ScriptedRun.Step.Reply) {
    val id = nextId("message")
    val createdAt = clock()
    for (part in 1..step.chunks) {
        val last = part == step.chunks
        val message = ChatMessageView(
            id = id, role = MessageRole.ASSISTANT, text = step.text.substring(0, step.text.length * part / step.chunks),
            createdAt = createdAt, state = if (last) MessageState.COMPLETE else MessageState.STREAMING,
        )
        write(run) { chat ->
            val messages = if (chat.messages.any { it.id == id }) chat.messages.map { if (it.id == id) message else it } else chat.messages + message
            working(chat.copy(messages = messages), RunPhase.THINKING, "Writing", detail = null)
        }
        if (!last) yield()
    }
}

/** Change the chat for [run], or end the script when [run] no longer plays. */
private fun ScriptedNode.write(run: PlayingRun, ends: Boolean = false, change: (ChatState) -> ChatState) {
    synchronized(lock) {
        if (playing[run.chatId] !== run) throw CancellationException("The run of ${run.chatId} no longer plays")
        updateChat(run.chatId, create = false, change)
        if (ends) playing.remove(run.chatId)
    }
}

// ---- Chat states of a run, shared with the default handling ----

private fun ScriptedNode.started(chat: ChatState, runId: String): ChatState {
    val now = clock()
    return chat.copy(
        run = RunView(phase = RunPhase.STARTING, runId = runId, status = "Starting", startedAt = now),
        composer = chat.composer.copy(
            canStop = true, delivery = Delivery.STEER, choices = setOf(Delivery.STEER, Delivery.QUEUE),
            forced = null, answersRequest = false, canChangeFolder = false,
        ),
        limit = chat.limit?.plan?.let { LimitView(plan = it) },
    ).summarized {
        it.copy(status = ChatStatus.WORKING, statusDetail = null, statusSince = now, lastActivityAt = now, blank = false, resumesAt = null)
    }
}

private fun ScriptedNode.working(chat: ChatState, phase: RunPhase, status: String, detail: String?): ChatState {
    val now = clock()
    return chat.copy(run = chat.run.copy(phase = phase, status = status))
        .summarized { it.copy(status = ChatStatus.WORKING, statusDetail = detail, lastActivityAt = now) }
}

/** The chat after the user answered a card of a playing script: working again. */
internal fun ScriptedNode.resumed(chat: ChatState): ChatState {
    val now = clock()
    return chat.summarized { it.copy(status = ChatStatus.WORKING, statusDetail = null, statusSince = now) }
}

internal fun ScriptedNode.completed(chat: ChatState): ChatState {
    val now = clock()
    val preview = chat.messages.lastOrNull { it.role == MessageRole.ASSISTANT }?.text?.lineSequence()?.firstOrNull()
    return chat.copy(
        run = chat.run.ended(RunPhase.IDLE, RunOutcome.COMPLETED, "Done"),
        composer = chat.composer.idle(),
    ).summarized {
        it.copy(
            status = ChatStatus.DONE, statusDetail = null, statusSince = now, lastActivityAt = now, unread = true,
            preview = preview ?: it.preview,
        )
    }
}

private fun ScriptedNode.failed(chat: ChatState, message: String): ChatState {
    val now = clock()
    return chat.copy(
        run = chat.run.ended(RunPhase.ERROR, RunOutcome.FAILED, "Failed").copy(failure = message),
        messages = chat.messages.map { if (it.state == MessageState.STREAMING) it.copy(state = MessageState.ERROR) else it },
        composer = chat.composer.idle(),
    ).summarized {
        it.copy(status = ChatStatus.FAILED, statusDetail = message, statusSince = now, lastActivityAt = now, unread = true)
    }
}

private fun ScriptedNode.limited(chat: ChatState, resetsAt: Long): ChatState {
    val now = clock()
    val stop = LimitStop(sessionId = chat.chatId, target = LimitTarget(chat.models.engine), resetsAt = resetsAt, stoppedAt = now)
    return chat.copy(
        run = chat.run.ended(RunPhase.IDLE, RunOutcome.FAILED, "Usage limit reached"),
        composer = chat.composer.idle(),
        limit = LimitView(plan = chat.limit?.plan, stop = stop),
    ).summarized {
        it.copy(status = ChatStatus.LIMIT_REACHED, statusDetail = null, statusSince = now, lastActivityAt = now, resumesAt = resetsAt)
    }
}

internal fun RunView.ended(phase: RunPhase, outcome: RunOutcome, status: String): RunView =
    copy(phase = phase, outcome = outcome, status = status, tool = null, approval = null, question = null, panel = null)

internal fun ComposerState.idle(): ComposerState =
    copy(canStop = false, delivery = Delivery.SEND, choices = setOf(Delivery.SEND), forced = null, answersRequest = false)

internal inline fun ChatState.summarized(change: (ChatSummary) -> ChatSummary): ChatState = copy(summary = summary?.let(change))

internal fun ScriptedNode.message(role: String, text: String, attachments: List<FileRef> = emptyList()): ChatMessageView =
    ChatMessageView(id = nextId("message"), role = role, text = text, createdAt = clock(), attachments = attachments)
