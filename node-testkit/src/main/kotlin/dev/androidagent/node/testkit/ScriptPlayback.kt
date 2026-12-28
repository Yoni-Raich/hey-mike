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

import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.Engine
import dev.androidagent.node.FileRef
import dev.androidagent.node.LimitOptionView
import dev.androidagent.node.LimitStopView
import dev.androidagent.node.LimitView
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.QuestionCard
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.node.SwitchTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

/** A script playing as the run of one chat. Its fields other than [job] change under the node's lock. */
internal class PlayingRun(val chatId: String) {
    /** The whole run: the script's steps, then the end of a stop. */
    lateinit var job: Job
    /** The script's own steps; a stop cancels them. */
    var steps: Job? = null
    /** Completed when [ScriptedNode.play] may return; completed with the script's failure when it throws before then. */
    val released = CompletableDeferred<Unit>()
    /** Completed by the user's answer. */
    var waiting: CompletableDeferred<Unit>? = null
    /** A stop asked this run to end; [job] finishes the stop after the settle time. */
    var stopRequested = false
}

/** See [ScriptedNode.play]. */
internal suspend fun ScriptedNode.playScript(chatId: String, script: ScriptedRun) {
    val runScope = CoroutineScope(currentCoroutineContext().minusKey(Job) + Job())
    val run = synchronized(lock) { startRun(chatId, script, runScope) }
    run.job.start()
    try {
        run.released.await()
    } catch (e: CancellationException) {
        run.job.cancel()
        throw e
    }
}

/**
 * Under the lock: make [script] the run of [chatId], creating the chat when absent, and show
 * the run starting. The job is made lazy; whoever called this starts it once the lock is free.
 */
internal fun ScriptedNode.startRun(chatId: String, script: ScriptedRun, runScope: CoroutineScope): PlayingRun {
    check(chatId !in playing) { "The chat $chatId already plays a script" }
    val run = PlayingRun(chatId)
    run.job = runScope.launch(start = CoroutineStart.LAZY) { playBody(run, script) }
    playing[chatId] = run
    updateChat(chatId, create = true) { started(it, nextId("run")) }
    // However the job ends, even cancelled before its first step, play returns and the chat is free.
    run.job.invokeOnCompletion {
        run.released.complete(Unit)
        synchronized(lock) { if (playing[chatId] === run) playing.remove(chatId) }
    }
    return run
}

/** Let the script of [chatId] go on after the user answered its card. Runs under the lock; false when no script plays. */
internal fun ScriptedNode.wake(chatId: String): Boolean {
    val run = playing[chatId] ?: return false
    run.waiting?.complete(Unit)
    run.waiting = null
    return true
}

/** The script's steps, then, when a stop came, the settle time and the end of the stop. */
private suspend fun ScriptedNode.playBody(run: PlayingRun, script: ScriptedRun) = coroutineScope {
    val steps = synchronized(lock) {
        if (run.stopRequested) {
            null
        } else {
            launch(start = CoroutineStart.LAZY) {
                try {
                    runSteps(run, script)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    // Fail the caller of play when it still waits; otherwise the scope's handler reports it.
                    if (!run.released.completeExceptionally(t)) throw t
                }
            }.also { run.steps = it }
        }
    }
    steps?.start()
    steps?.join()
    if (synchronized(lock) { run.stopRequested }) {
        delay(settleMillis)
        locked { settleChat(run.chatId, by = run) }
    }
}

private suspend fun ScriptedNode.runSteps(run: PlayingRun, script: ScriptedRun) {
    for (step in script.steps) {
        when (step) {
            is ScriptedRun.Step.Thinking -> {
                write(run) { working(it, RunStage.THINKING, "Thinking", detail = null) }
                delay(step.millis)
            }
            is ScriptedRun.Step.Activity -> {
                val stored = if (step.detail.isEmpty()) step.text else "${step.text}\n\n${step.detail}"
                write(run) { chat ->
                    working(chat.copy(messages = chat.messages + message(MessageRole.TOOL, stored).copy(state = if (step.failed) "failed" else MessageState.COMPLETE)), RunStage.TOOL, step.text, detail = step.text)
                }
                delay(step.millis)
            }
            is ScriptedRun.Step.Approval -> park(run) { started ->
                val chat = working(started, RunStage.TOOL, "Waiting for approval", detail = null)
                val card = ApprovalCard(
                    id = nextId("approval"), kind = if (step.command != null) ApprovalKind.COMMAND else ApprovalKind.OTHER,
                    title = step.title, summary = step.command ?: step.title, command = step.command,
                    choices = step.choices, waitingSince = clock(),
                )
                withStatus(chat.copy(run = chat.run.copy(approval = card)), ChatStatus.NEEDS_APPROVAL, step.command ?: step.title)
            }
            is ScriptedRun.Step.Question -> park(run) { started ->
                val chat = working(started, RunStage.THINKING, "Waiting for an answer", detail = null)
                val question = QuestionCard(id = nextId("question"), question = step.question, options = step.options)
                val asked = chat.copy(run = chat.run.copy(question = question), composer = chat.composer.copy(answersRequest = true))
                withStatus(asked, ChatStatus.NEEDS_ANSWER, step.question)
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
            working(chat.copy(messages = messages), RunStage.THINKING, "Writing", detail = null)
        }
        if (!last) yield()
    }
}

/**
 * Change the chat for [run], or end the steps when [run] no longer plays or is being
 * stopped: no new work starts after a stop. A run that [ends] completed sends the next
 * queued turn when the node answers by itself; a failed one does not.
 */
private fun ScriptedNode.write(run: PlayingRun, ends: Boolean = false, change: (ChatState) -> ChatState) {
    locked {
        if (playing[run.chatId] !== run || run.stopRequested) throw CancellationException("The run of ${run.chatId} no longer plays")
        val chat = updateChat(run.chatId, create = false, change)
        if (ends) {
            playing.remove(run.chatId)
            if (chat?.run?.result == RunResult.COMPLETED) sendNextQueued(run.chatId)
        }
    }
}

// ---- Chat states of a run, shared with the default handling ----

internal fun ScriptedNode.started(chat: ChatState, runId: String): ChatState {
    val now = clock()
    val run = RunView(stage = RunStage.STARTING, runId = runId, status = "Starting", startedAt = now)
    val next = chat.copy(run = run, composer = chat.composer.starting(), limit = chat.limit?.let { old -> old.plan?.let { LimitView(plan = it, options = old.options) } })
        .summarized { it.copy(lastActivityAt = now, blank = false, resumesAt = null) }
    return withStatus(next, ChatStatus.STARTING)
}

private fun ScriptedNode.working(chat: ChatState, stage: RunStage, status: String, detail: String?): ChatState {
    val now = clock()
    val next = chat.copy(run = chat.run.copy(stage = stage, status = status, tool = detail.takeIf { stage == RunStage.TOOL }), composer = chat.composer.running())
        .summarized { it.copy(lastActivityAt = now) }
    return withStatus(next, ChatStatus.WORKING, detail)
}

/** The chat after the user answered a card of a playing script: working again. */
internal fun ScriptedNode.resumed(chat: ChatState): ChatState = withStatus(chat.copy(composer = chat.composer.running()), ChatStatus.WORKING)

internal fun ScriptedNode.completed(chat: ChatState): ChatState {
    val now = clock()
    val preview = chat.messages.lastOrNull { it.role == MessageRole.ASSISTANT }?.text?.lineSequence()?.firstOrNull()
    val ended = runEnded(chat, RunStage.IDLE, RunResult.COMPLETED, "Done")
        .summarized { it.copy(lastActivityAt = now, unread = true, preview = preview ?: it.preview) }
    return withStatus(ended, ChatStatus.DONE)
}

private fun ScriptedNode.failed(chat: ChatState, message: String): ChatState {
    val ended = runEnded(chat, RunStage.ERROR, RunResult.FAILED, "Failed")
    val next = ended.copy(run = ended.run.copy(failure = message)).summarized { it.copy(lastActivityAt = clock(), unread = true) }
    return withStatus(next, ChatStatus.FAILED, message)
}

private fun ScriptedNode.limited(chat: ChatState, resetsAt: Long): ChatState {
    val now = clock()
    val stop = LimitStopView(target = SwitchTarget(chat.selection.engine), stoppedAt = now, resetsAt = resetsAt)
    val ended = runEnded(chat, RunStage.IDLE, RunResult.FAILED, "Usage limit reached")
    val options = (chat.limit?.options.orEmpty() + switchOptions(chat)).distinctBy { it.target }
    val next = ended.copy(limit = LimitView(plan = chat.limit?.plan, stop = stop, options = options))
        .summarized { it.copy(lastActivityAt = now, resumesAt = resetsAt) }
    return withStatus(next, ChatStatus.LIMIT_REACHED)
}

/**
 * Where a chat stopped at a usage limit could go on: for a Codex chat the node's other saved
 * Codex accounts, and every other engine that is ready.
 */
private fun ScriptedNode.switchOptions(chat: ChatState): List<LimitOptionView> {
    val node = state.value
    val engine = chat.selection.engine
    val accounts = if (engine != Engine.CODEX) {
        emptyList()
    } else {
        node.codexAccounts.accounts.filter { it.id != node.codexAccounts.activeId }
            .map { LimitOptionView(SwitchTarget(Engine.CODEX, it.id), account = it.label) }
    }
    return accounts + node.engines.filter { it.ready && it.kind != engine }.map { LimitOptionView(SwitchTarget(it.kind)) }
}

/**
 * The run is over: its cards go, the composer is idle, streamed text is marked as cut off, and
 * a pending model pick becomes the current one, unless it waits for a queue that is not empty.
 */
internal fun ScriptedNode.runEnded(chat: ChatState, stage: RunStage, result: RunResult, status: String): ChatState {
    val cut = when (result) {
        RunResult.FAILED -> MessageState.ERROR
        RunResult.STOPPED, RunResult.UNCERTAIN -> MessageState.INTERRUPTED
        RunResult.COMPLETED, RunResult.UNKNOWN -> null
    }
    val ended = applyWaitingPick(
        chat.copy(
            run = chat.run.copy(stage = stage, result = result, status = status, tool = null, approval = null, question = null, panel = null),
            messages = if (cut == null) chat.messages else chat.messages.map { if (it.state == MessageState.STREAMING) it.copy(state = cut) else it },
            composer = chat.composer.idle(),
        ),
    )
    return ended.summarized { it.copy(engine = ended.selection.engine) }
}

/**
 * The chat with its pending pick made the current one when it may apply now: the run is not
 * live and, for a pick that waits for the chat to be free, the queue is empty.
 */
internal fun applyWaitingPick(chat: ChatState): ChatState {
    val pick = chat.selection.pending ?: return chat
    if (chat.run.live || (pick.waitsForIdle && chat.queued.isNotEmpty())) return chat
    val selection = chat.selection.copy(engine = pick.engine, model = pick.model, effort = pick.effort, pending = null)
    return chat.copy(selection = selection).summarized { it.copy(engine = selection.engine) }
}

internal fun ScriptedNode.message(role: String, text: String, attachments: List<FileRef> = emptyList(), steered: Boolean = false): ChatMessageView =
    ChatMessageView(id = nextId("message"), role = role, text = text, createdAt = clock(), attachments = attachments, steered = steered)
