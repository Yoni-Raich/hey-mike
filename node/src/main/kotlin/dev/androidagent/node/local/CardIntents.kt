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

import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerPanel
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RefusalCode
import kotlinx.coroutines.yield

/**
 * `AnswerApproval`, `AnswerQuestion` and `AnswerPanel` (rows 26–28).
 *
 * An answer goes only to the card the chat shows now, by its id: the card of the chat's own live
 * run that is not stopping (`ChatFacts.waitingCards`). Any other id, another chat's card, a card
 * already answered, or one whose run was stopped, is `NOT_FOUND`. An approval card offers ALLOW
 * and DENY (no engine carries "for this chat"); any other choice is `INVALID`. The answer
 * reaches the engine that asked with its own request id: the card's id is the router's tagged
 * id, which `NodeEngineRouter.answerApproval` strips. A question's null answer skips it.
 *
 * Core clears a card once the engine has the answer, a moment after it was given. So that a UI
 * that reads the chat right after `Accepted` sees the card gone, the answer waits for that, a
 * bounded number of turns ([MAX_WAIT_TURNS]); a card answered once is never answered again
 * ([answered]), also while it still shows.
 *
 * State: [answered] is guarded by [lock]; it holds only cards that still wait.
 */
internal class CardIntents(private val core: NodeCore) {
    private val lock = Any()
    private val answered = HashSet<String>()

    suspend fun answer(intent: AnswerApproval): IntentResult {
        val chatId = intent.chatId
        val card = cards(chatId).approval?.takeIf { it.id == intent.approvalId && !wasAnswered(it.id) }
            ?: return IntentResult.Refused(intent.id, RefusalCode.NOT_FOUND, "No approval waits for that answer.")
        if (intent.choice !in card.choices) return IntentResult.Refused(intent.id, RefusalCode.INVALID, "That choice was not offered.")
        answering(card.id)
        core.runs.approve(card.id, allow = intent.choice == ApprovalChoice.ALLOW)
        awaitGone(chatId, card.id)
        return IntentResult.Accepted(intent.id)
    }

    suspend fun answer(intent: AnswerQuestion): IntentResult {
        val chatId = intent.chatId
        val card = cards(chatId).question?.takeIf { it.id == intent.questionId && !wasAnswered(it.id) }
        if (card == null || !core.runs.answerQuestion(card.id, intent.answer)) {
            return IntentResult.Refused(intent.id, RefusalCode.NOT_FOUND, "No question waits for that answer.")
        }
        answering(card.id)
        awaitGone(chatId, card.id)
        return IntentResult.Accepted(intent.id)
    }

    suspend fun answer(intent: AnswerPanel): IntentResult {
        val chatId = intent.chatId
        val card = cards(chatId).panel?.takeIf { it.id == intent.panelId && !wasAnswered(it.id) }
            ?: return IntentResult.Refused(intent.id, RefusalCode.NOT_FOUND, "No panel waits for that answer.")
        if (intent.buttonId != null && card.buttons.none { it.id == intent.buttonId }) {
            return IntentResult.Refused(intent.id, RefusalCode.INVALID, "That button is not on the panel.")
        }
        if (!core.runs.answerPanel(card.id, intent.buttonId, intent.values)) {
            return IntentResult.Refused(intent.id, RefusalCode.NOT_FOUND, "No panel waits for that answer.")
        }
        answering(card.id)
        awaitGone(chatId, card.id)
        return IntentResult.Accepted(intent.id)
    }

    private fun cards(chatId: String): Cards = core.states.factsNow(chatId)?.waitingCards ?: Cards()

    private fun wasAnswered(cardId: String): Boolean = synchronized(lock) { cardId in answered }

    /** [cardId] is answered: it is not answered again. The cards no run waits on any more are forgotten. */
    private fun answering(cardId: String) {
        val waiting = core.runs.sessionStates.value.values.flatMap {
            listOfNotNull(it.pendingApproval?.requestId, it.pendingQuestion?.id, it.pendingPanel?.id)
        }.toSet() + cardId
        synchronized(lock) {
            answered.retainAll(waiting)
            answered += cardId
        }
    }

    /**
     * Let the node's work run until [chatId]'s run no longer waits on [cardId], read from its
     * coordinator now, a bounded number of turns. Also for a card answered by typed text (`Submit`).
     */
    suspend fun awaitGone(chatId: String, cardId: String?) {
        if (cardId == null) return
        repeat(MAX_WAIT_TURNS) {
            val run = core.runs.stateOf(chatId) ?: return
            if (cardId != run.pendingApproval?.requestId && cardId != run.pendingQuestion?.id && cardId != run.pendingPanel?.id) return
            yield()
        }
    }

    private companion object {
        /** Turns an answer lets the run take to clear its card before the answer is given anyway. */
        const val MAX_WAIT_TURNS = 10_000
    }
}
