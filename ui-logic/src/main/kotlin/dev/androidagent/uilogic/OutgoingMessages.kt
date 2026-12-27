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

package dev.androidagent.uilogic

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.PromptFiles

/**
 * A message the user just sent, shown from the tap on. The chat stores it only
 * once its run starts or the engine takes the steer, and a computer chat first
 * reads its history over the network, so the stored copy can be seconds away.
 *
 * [messageId] is that stored copy once it arrived. The entry then only keeps
 * the row's key, so the bubble on screen becomes the stored message in place.
 */
data class OutgoingMessage(
    val id: String,
    val sessionId: String,
    val text: String,
    val attachmentPaths: List<String> = emptyList(),
    val sentAt: Long,
    /** The chat's run has it now, so an error line from here on is about it. */
    val handedOver: Boolean = false,
    val messageId: String? = null,
    /** The earlier message this one takes the place of: it and what came after it are out of view from the tap on. */
    val replaces: String? = null,
) {
    val pending: Boolean get() = messageId == null
    internal fun shown() = ChatMessage(id, sessionId, "user", text, sentAt, attachmentPaths = attachmentPaths)
}

/**
 * [outgoing] after the open chat [sessionId] stored [messages]: each pending
 * entry is tied to its stored copy, oldest first. One that was handed over and
 * answered with an error line instead will not be stored, so it goes.
 */
fun settleOutgoing(outgoing: List<OutgoingMessage>, sessionId: String, messages: List<ChatMessage>): List<OutgoingMessage> {
    if (outgoing.none { it.pending && it.sessionId == sessionId }) return outgoing
    val taken = outgoing.mapNotNullTo(mutableSetOf()) { it.messageId }
    return outgoing.mapNotNull { sent ->
        if (!sent.pending || sent.sessionId != sessionId) return@mapNotNull sent
        val stored = messages.firstOrNull { message ->
            // The same words from before the tap are another message.
            message.role.equals("user", true) && message.createdAt >= sent.sentAt && message.id !in taken &&
                (message.text == sent.text || message.text.startsWith(sent.text + PromptFiles.MARK))
        }
        when {
            stored != null -> { taken += stored.id; sent.copy(messageId = stored.id) }
            sent.handedOver && messages.any { it.role.equals("system", true) && it.createdAt >= sent.sentAt } -> null
            else -> sent
        }
    }
}

/** [messages] with the open chat's pending sends under them, and without what a pending send replaces. */
fun withOutgoing(messages: List<ChatMessage>, outgoing: List<OutgoingMessage>, sessionId: String?): List<ChatMessage> {
    val pending = outgoing.filter { it.pending && it.sessionId == sessionId }
    if (pending.isEmpty()) return messages
    val cut = messages.indexOfFirst { message -> pending.any { it.replaces == message.id } }
    return (if (cut < 0) messages else messages.subList(0, cut)) + pending.map { it.shown() }
}

/** Stored message id to the row key its bubble has had since the tap. */
fun outgoingKeys(outgoing: List<OutgoingMessage>): Map<String, String> =
    outgoing.mapNotNull { sent -> sent.messageId?.let { it to sent.id } }.toMap()

/** Why the wait for a sent message ended: see [awaitSent]. */
enum class SentEnd { STORED, QUEUED, IDLE }

/**
 * Wait for a sent message to be stored. There is no time limit: a run can take
 * long to reach it, and words returned to the composer while they are still on
 * the way get sent twice. It ends when the message is no longer [pending], when
 * it waits in the queue, or once nothing has run for more than [idleChecks]
 * checks in a row. [pause] waits between two checks.
 */
suspend fun awaitSent(
    pending: () -> Boolean,
    queued: () -> Boolean,
    running: () -> Boolean,
    idleChecks: Int,
    pause: suspend () -> Unit,
): SentEnd {
    var idle = 0
    while (idle <= idleChecks) {
        if (!pending()) return SentEnd.STORED
        if (queued()) return SentEnd.QUEUED
        idle = if (running()) 0 else idle + 1
        if (idle <= idleChecks) pause()
    }
    return SentEnd.IDLE
}
