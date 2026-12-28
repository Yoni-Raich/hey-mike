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


package dev.androidagent.desktop.dock

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.androidagent.desktop.components.ToastModel
import dev.androidagent.desktop.theme.LocalStrings
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.PaneFocus
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.components.ScrollArea
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.node.ChatState
import dev.androidagent.node.Intent

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`.
 */

/** Room kept for Up next when cards are tall, so its header and a row stay in view. */
private val QUEUE_ROOM = MikeDimens.space56 * 2

/**
 * The dock above the composer (DESIGN §4.2), as wide as the message column: top to bottom, the
 * stop-not-confirmed card, the limit card, the approval card, the question card, the panel card,
 * the held banner and Up next, each when it applies. Draws nothing when none applies.
 *
 * - It never takes more than half the height the pane gives it: the cards scroll, Up next scrolls.
 * - A card that can be answered (approval, question, panel) takes the focus when it arrives only
 *   from this pane's composer field, holding the focus and empty (DESIGN §6, focus rule 5): never
 *   from the list, the side area, another pane or a field with text (`PaneModel.focusIn`). Its answer
 *   keys wait [DockCardKeys.ARM_MILLIS] before they work, so a key meant for the composer never
 *   answers it. After a card answered with the focus, the next card takes it, else the composer
 *   (rule 6). Esc in a card goes back to the composer.
 * - Queued items of another chat are not drawn.
 */
@Composable
fun Dock(chat: ChatState, pane: PaneModel, paneIndex: Int, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val focus = remember { DockFocus() }
    focus.pane = pane
    val focusManager = LocalFocusManager.current
    val dock = DockScope(chat, pane, paneIndex, client, ui, env, focus, focusManager)
    val run = chat.run
    val limitStop = chat.limit?.stop
    val items = chat.queued.filter { it.chatId == chat.chatId }
    val held = chat.queueHeld && items.isNotEmpty()
    val cardId = run.approval?.id ?: run.question?.id ?: run.panel?.id
    focus.currentCard = cardId
    CardArrival(cardId, dock)
    // A queued message that ran while it was being edited is not in the queue any more: the edit closes and says so.
    val editing = pane.editingQueued
    val sentWords = LocalStrings.current.dock.queuedSent
    LaunchedEffect(editing, items.map { it.id }) {
        if (editing != null && chat.chatId == pane.chatId && items.none { it.id == editing }) {
            pane.editingQueued = null
            ui.toast(ToastModel(env.newId(), sentWords))
        }
    }
    // Ctrl+Shift+A opened this chat for its card: the card takes the focus once it is drawn.
    LaunchedEffect(cardId, ui.focusCardOf) {
        if (cardId == null || ui.focusCardOf != chat.chatId) return@LaunchedEffect
        ui.focusCardOf = null
        runCatching { focus.card(cardId).requestFocus() }
    }
    DockLayout(
        modifier
            .testTag(DockTags.dock(paneIndex))
            .focusProperties { canFocus = focus.leaving }
            .focusRequester(focus.root)
            .focusTarget(),
        hasQueue = items.isNotEmpty(),
        cards = {
            ScrollArea {
                // Room for a card's focus ring, which is drawn outside it and would be cut at the scroller's edge.
                Spacer(Modifier.height(MikeDimens.focusRing + MikeDimens.focusGap))
                // Only while the run has not ended: after Force end the run is over (UNCERTAIN) and its stop stays unconfirmed.
                if (run.stopConfirmed == false && run.result == null) StopCardView(dock)
                if (limitStop != null) LimitCardView(limitStop, dock)
                run.approval?.let { ApprovalCardView(it, dock) }
                run.question?.let { QuestionCardView(it, dock) }
                run.panel?.let { PanelCardView(it, dock) }
            }
        },
        queue = {
            Column {
                if (held) HeldBannerView(items, dock)
                if (items.isNotEmpty()) QueueListView(items, dock, Modifier.weight(1f, fill = false))
            }
        },
    )
}

/**
 * Focus rules 5 and 6 for the card that can be answered ([cardId]): a new card takes the focus
 * from an empty composer of the focused pane; after an answer given with the focus, the next card
 * or the composer takes it. The card shown when the dock first draws takes nothing.
 */
@Composable
private fun CardArrival(cardId: String?, dock: DockScope) {
    val seen = remember { arrayOf(cardId) }
    // Read before the old card leaves the tree: a card taken away by the node (answered on another device) with the focus on it.
    val heldFocus = dock.focus.focusedCard != null && dock.focus.focusedCard == seen[0]
    LaunchedEffect(cardId) {
        val before = seen[0]
        seen[0] = cardId
        if (cardId == before) return@LaunchedEffect
        val focus = dock.focus
        if (focus.answeredWithFocus || heldFocus) {
            focus.answeredWithFocus = false
            if (cardId != null) runCatching { focus.card(cardId).requestFocus() } else focus.toComposer(dock.focusManager)
            return@LaunchedEffect
        }
        if (cardId != null && dock.pane.focusIn == PaneFocus.COMPOSER && dock.pane.composer.text.isEmpty()) {
            runCatching { focus.card(cardId).requestFocus() }
        }
    }
}

/**
 * What every card of one dock reads: the chat, its pane, the node client, the screen state, the
 * environment and the dock's focus.
 */
@Stable
internal class DockScope(
    val chat: ChatState,
    val pane: PaneModel,
    val paneIndex: Int,
    val client: NodeClient,
    val ui: AppState,
    val env: AppEnvironment,
    val focus: DockFocus,
    val focusManager: FocusManager,
) {
    /** Answer the card [cardId] with [intent] through [sender] (once); remembers whether the card had the focus (rule 6). */
    fun answer(cardId: String, sender: Sender, intent: Intent) {
        // The screen may not have taken in a change yet (a card answered elsewhere): the node's latest word decides.
        val latest = client.chat(chat.chatId).value?.run
        if (latest != null && cardId != latest.approval?.id && cardId != latest.question?.id && cardId != latest.panel?.id) return
        val hadFocus = focus.focusedCard == cardId
        val sent = sender.send(intent) { focus.answeredWithFocus = false }
        if (sent && hadFocus) focus.answeredWithFocus = true
    }
}

/**
 * The dock's two parts, centred, as wide as the messages' text (a column of at most 760 with 32
 * inside each edge, 16 below 600): the cards above, the queue below, together at most half the height the
 * pane gives. The cards get that room less [QUEUE_ROOM] when there is a queue; the queue gets what
 * the cards leave. Each part scrolls inside its room.
 */
@Composable
private fun DockLayout(modifier: Modifier, hasQueue: Boolean, cards: @Composable () -> Unit, queue: @Composable () -> Unit) {
    Layout(contents = listOf(cards, queue), modifier = modifier) { (cardParts, queueParts), constraints ->
        val pad = (if (constraints.maxWidth < MikeDimens.messageColumnNarrowBelow.roundToPx()) MikeDimens.messageColumnPaddingNarrow else MikeDimens.messageColumnPadding).roundToPx()
        // The message column's own width: at most 760 with its padding inside, as the messages draw it.
        val width = (minOf(constraints.maxWidth, MikeDimens.messageColumnMax.roundToPx()) - 2 * pad).coerceAtLeast(0)
        val cap = if (constraints.hasBoundedHeight) constraints.maxHeight / 2 else Constraints.Infinity
        val reserve = if (hasQueue && cap != Constraints.Infinity) minOf(cap / 2, QUEUE_ROOM.roundToPx()) else 0
        fun room(height: Int) = Constraints(minWidth = width, maxWidth = width, minHeight = 0, maxHeight = height.coerceAtLeast(0))
        val top = cardParts.map { it.measure(room(if (cap == Constraints.Infinity) cap else cap - reserve)) }
        val used = top.sumOf { it.height }
        val bottom = queueParts.map { it.measure(room(if (cap == Constraints.Infinity) cap else cap - used)) }
        val height = used + bottom.sumOf { it.height }
        layout(constraints.maxWidth, height) {
            val x = (constraints.maxWidth - width) / 2
            var y = 0
            (top + bottom).forEach {
                it.placeRelative(x, y)
                y += it.height
            }
        }
    }
}
