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


package dev.androidagent.desktop.messages

import dev.androidagent.desktop.attention.engineName
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatState
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.problems.Problem
import dev.androidagent.problems.Problems
import dev.androidagent.uilogic.ActivityHeader
import dev.androidagent.uilogic.ActivityKind
import dev.androidagent.uilogic.ActivityStep
import dev.androidagent.uilogic.StepState
import dev.androidagent.uilogic.activityHeader
import dev.androidagent.uilogic.activityStep
import dev.androidagent.uilogic.storedToolName
import dev.androidagent.uilogic.toolStepLabel

/**
 * What one message is drawn as. Roles and states are strings (a newer node may send others):
 * an unknown role or an unknown state is [PLAIN], the text and nothing more.
 */
enum class MessageKind {
    /** A user message: the bubble at the end of the column. */
    USER,

    /** A finished assistant reply, through Markdown. */
    REPLY,

    /** An assistant reply still being written. */
    STREAMING,

    /** A reply a Stop ended: dimmed, with `Interrupted`. */
    INTERRUPTED,

    /** A message in the state ERROR or FAILED: its text with a failed mark. */
    FAILED,

    /** A `show_ui` panel that closed (EXPIRED, EXPIRED_AFTER_TAPS): one quiet line with its title. */
    EXPIRED,

    /** A NOTE or SYSTEM message: a quiet line, centred between two rules. */
    NOTE,

    /** A SUBAGENT message: a quiet line led by the role's name. */
    ROLE_LINE,

    /** A role or a state this build does not know: the text, plain. */
    PLAIN,
}

/** One row of the message list, in the order drawn, the oldest first. [key] is stable while the chat lives. */
sealed interface Row {
    val key: String

    /** A message that is not a step. */
    data class Message(val message: ChatMessageView, val kind: MessageKind) : Row {
        override val key: String get() = message.id
    }

    /**
     * The steps between two other rows (DESIGN §4.2): one group, known by the id of its first step.
     * Engine steps (`REMOTE_ACTIVITY`) and Mike's own tools (`TOOL`) never share a group, as on the
     * phone. [live] when it is the last of the messages and the run is live.
     */
    data class Activity(val id: String, val steps: List<ChatMessageView>, val live: Boolean) : Row {
        override val key: String get() = "group:$id"
    }

    /**
     * The run line, under the last message for as long as the run goes and nothing waits for the
     * user (the phone's `RunStatusLine`). [streaming]: the reply is being written right above it.
     */
    data class Running(val stage: RunStage, val status: String, val tool: String?, val startedAt: Long?, val streaming: Boolean) : Row {
        override val key: String get() = "running"
    }

    /**
     * The error block of a failed run (DESIGN §4.2, ruling 11): the [problem] in words, with the raw text, and
     * [useAgain], the last user message's text, to edit and send again (null when that
     * message had attachments, or there is none).
     */
    data class TurnFailed(val runId: String?, val problem: Problem, val useAgain: String?) : Row {
        override val key: String get() = "failed"
    }

    /** A run whose outcome is unknown (ruling 11). [problem] says it in words, [details] is what `Copy details` copies. */
    data class Uncertain(val problem: Problem, val details: String) : Row {
        override val key: String get() = "uncertain"
    }

    /** The note after a stop (ruling 11): no counts. */
    data object Stopped : Row {
        override val key: String get() = "stopped"
    }
}

/** How many steps a live group shows (DESIGN §4.2: the newest four). */
const val LIVE_STEPS = 4

/** Whether [message] is a step: something an engine or one of Mike's tools did, not something said. */
fun isStep(message: ChatMessageView): Boolean = message.role == MessageRole.TOOL || message.role == MessageRole.REMOTE_ACTIVITY

/**
 * [message] as a step. An engine's step is worded by the rules the phone uses; the text of one of
 * Mike's own tools is already a sentence, its first line the label. [live]: its run still goes.
 */
fun stepOf(message: ChatMessageView, live: Boolean): ActivityStep {
    if (message.role == MessageRole.REMOTE_ACTIVITY) return activityStep(message.id, message.text, message.state, live)
    val state = when (message.state) {
        MessageState.STREAMING -> if (live) StepState.RUNNING else StepState.STOPPED
        MessageState.INTERRUPTED -> StepState.STOPPED
        MessageState.FAILED, MessageState.ERROR -> StepState.FAILED
        else -> StepState.DONE
    }
    val text = message.text.trim()
    // One of Mike's own tools, saved as "name: result": the phone's words for it, its result one click away.
    storedToolName(text)?.let { return ActivityStep(message.id, ActivityKind.TOOL, toolStepLabel(it), text.substringAfter(':').trim(), state) }
    val lines = text.lines()
    return ActivityStep(message.id, ActivityKind.TOOL, lines.first().trim(), lines.drop(1).joinToString("\n").trim(), state)
}

/** The header of [row]: what an engine did, counted as on the phone; null for Mike's own tools, which are only counted. */
fun headerOf(row: Row.Activity): ActivityHeader? {
    if (row.steps.first().role != MessageRole.REMOTE_ACTIVITY) return null
    return activityHeader(row.steps.map { stepOf(it, row.live) }, where = null, live = row.live)
}

/**
 * The rows of [chat], pure: messages in order, each run of steps of one role folded into one
 * [Row.Activity], then what the run adds at the end: the run line while it goes, and after it the
 * error block, the uncertain block or the stopped note.
 */
fun messageRows(chat: ChatState): List<Row> {
    val run = chat.run
    val rows = mutableListOf<Row>()
    var steps = mutableListOf<ChatMessageView>()
    fun closeGroup() {
        if (steps.isEmpty()) return
        rows += Row.Activity(steps.first().id, steps, live = false)
        steps = mutableListOf()
    }
    for (message in chat.messages) {
        if (isStep(message)) {
            if (steps.isNotEmpty() && steps.first().role != message.role) closeGroup()
            steps += message
        } else {
            closeGroup()
            rows += Row.Message(message, kindOf(message))
        }
    }
    closeGroup()

    val last = rows.lastOrNull()
    if (run.active && last is Row.Activity) rows[rows.lastIndex] = last.copy(live = true)
    val waitsOnUser = run.approval != null || run.question != null || run.panel != null || run.stopConfirmed == false
    // The store's own "Stopped." is written when Stop is pressed. A confirmed stop says it better, and a stop
    // that is not confirmed, or a run with an unknown end, must not say it at all.
    val ownWord = (rows.lastOrNull() as? Row.Message)?.let { it.kind == MessageKind.INTERRUPTED && it.message.text == "Stopped." } == true
    if (ownWord && (run.active || run.result == RunResult.STOPPED || run.result == RunResult.UNCERTAIN)) rows.removeAt(rows.lastIndex)

    // A stage this build does not know is live, but what it does cannot be said.
    if (run.active && !waitsOnUser && run.stage != RunStage.UNKNOWN) {
        val streaming = (last as? Row.Message)?.kind == MessageKind.STREAMING
        rows += Row.Running(run.stage, run.status, run.tool, run.startedAt, streaming)
    }

    if (!run.active) {
        when (run.result) {
            RunResult.FAILED -> if (chat.limit?.stop == null) {
                // The run's own failure row says the same again: the block takes its place and its text.
                val at = rows.indexOfLast { it is Row.Message && it.message.role != MessageRole.NOTE }
                val told = (rows.getOrNull(at) as? Row.Message)?.takeIf { it.message.role == MessageRole.SYSTEM && it.kind == MessageKind.FAILED }
                if (told != null) rows.removeAt(at)
                val problem = Problems.ofRun(told?.message?.text ?: failureText(run), chat.summary?.engine?.let(::engineName))
                rows += Row.TurnFailed(run.runId, problem, lastRequest(chat))
            }
            RunResult.UNCERTAIN -> rows += Row.Uncertain(
                Problems.ofRun(run.failure.orEmpty(), chat.summary?.engine?.let(::engineName), uncertain = true),
                listOfNotNull(run.failure, run.status.takeIf { it.isNotBlank() }, run.runId).joinToString("\n"),
            )
            RunResult.STOPPED -> rows += Row.Stopped
            RunResult.COMPLETED, RunResult.UNKNOWN, null -> Unit
        }
    }
    return rows
}

/**
 * One whole answer: everything the agent wrote after one message of the user up to the next.
 * An engine writes it in pieces, with steps between them; what is offered on it is about all of it.
 */
data class Answer(
    /** The last piece: a new chat goes on from here, and the actions stand under it. */
    val lastId: String,
    /** The pieces as Markdown, a blank line between them. */
    val text: String,
    /** The keys of its rows, from its first piece to its last, the steps between them too. */
    val rows: List<String>,
)

/** The answers in [rows], the oldest first; one that is still being written ([running]) is not among them. */
fun answersOf(rows: List<Row>, running: Boolean): List<Answer> {
    val answers = mutableListOf<Answer>()
    var pieces = mutableListOf<ChatMessageView>()
    var keys = mutableListOf<String>()
    var end = 0
    fun close() {
        if (pieces.isNotEmpty()) answers += Answer(pieces.last().id, pieces.joinToString("\n\n") { it.text.trim() }, keys.take(end))
        pieces = mutableListOf()
        keys = mutableListOf()
    }
    for (row in rows) {
        val said = row as? Row.Message
        if (said?.kind == MessageKind.USER) {
            close()
            continue
        }
        val piece = said != null && (said.kind == MessageKind.REPLY || said.kind == MessageKind.INTERRUPTED) && said.message.text.isNotBlank()
        if (piece || pieces.isNotEmpty()) keys += row.key
        if (piece) {
            pieces += said!!.message
            end = keys.size
        }
    }
    if (!running) close()
    return answers
}

/** The kind of a message that is not a step: by role first, then by state. */
fun kindOf(message: ChatMessageView): MessageKind {
    val state = message.state
    if (state !in KNOWN_STATES) return MessageKind.PLAIN
    val failed = state == MessageState.ERROR || state == MessageState.FAILED
    return when (message.role) {
        MessageRole.USER -> MessageKind.USER
        MessageRole.ASSISTANT -> when (state) {
            MessageState.STREAMING -> MessageKind.STREAMING
            MessageState.INTERRUPTED -> MessageKind.INTERRUPTED
            MessageState.ERROR, MessageState.FAILED -> MessageKind.FAILED
            MessageState.EXPIRED, MessageState.EXPIRED_AFTER_TAPS -> MessageKind.EXPIRED
            else -> MessageKind.REPLY
        }
        MessageRole.SYSTEM, MessageRole.NOTE -> if (failed) MessageKind.FAILED else MessageKind.NOTE
        MessageRole.SUBAGENT -> if (failed) MessageKind.FAILED else MessageKind.ROLE_LINE
        else -> MessageKind.PLAIN
    }
}

private val KNOWN_STATES = setOf(
    MessageState.COMPLETE, MessageState.STREAMING, MessageState.INTERRUPTED, MessageState.ERROR,
    MessageState.FAILED, MessageState.EXPIRED, MessageState.EXPIRED_AFTER_TAPS,
)

private fun failureText(run: RunView): String = run.failure?.takeIf { it.isNotBlank() } ?: run.status

/** The text Retry sends: the last user message's, when it had no attachments (ruling 11). */
private fun lastRequest(chat: ChatState): String? {
    val last = chat.messages.lastOrNull { it.role == MessageRole.USER } ?: return null
    return last.text.takeIf { last.attachments.isEmpty() && it.isNotBlank() }
}

/** One find match: [range] of the text of [messageId]. */
data class FindMatch(val messageId: String, val range: IntRange)

/**
 * Every place [query] is in the chat's messages, in the order they are drawn, case ignored, not
 * overlapping. The find bar counts these (`2 of 9`); the list scrolls to and paints the current one.
 */
fun findMatches(chat: ChatState, query: String): List<FindMatch> {
    if (query.isEmpty()) return emptyList()
    val matches = mutableListOf<FindMatch>()
    for (message in chat.messages) {
        var from = 0
        while (true) {
            val at = message.text.indexOf(query, from, ignoreCase = true)
            if (at < 0) break
            matches += FindMatch(message.id, at until at + query.length)
            from = at + query.length
        }
    }
    return matches
}

/**
 * [existing] composer text with [text] added at its end as a Markdown quote, a blank line
 * before it when there was text, and a blank line after it, where the user types.
 */
fun quoteInto(existing: String, text: String): String = buildString {
    val before = existing.trimEnd()
    if (before.isNotEmpty()) append(before).append("\n\n")
    append(text.trim('\n').lines().joinToString("\n") { if (it.isEmpty()) ">" else "> $it" })
    append("\n\n")
}
