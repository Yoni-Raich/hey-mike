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

import dev.androidagent.node.AnswerPanel
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RefusalCode

/**
 * `show_ui` panels.
 *
 * - A panel that lives for its turn is the coordinator's own: `RunState.pendingPanel`, which
 *   `ChatStates` shows as `RunView.panel`, a `PanelCard` (title, the blocks as plain text, the
 *   buttons), and the chat's `NEEDS_PANEL`. [answer] is `AnswerPanel`: the button and values go
 *   to the waiting call (`AgentRuns.answerPanel`), which gives them to the engine as the tool's
 *   result and takes the card down.
 * - A panel that would outlive its turn (saved panels) is refused when it is proposed: the
 *   coordinator has no `PanelHost` on this node ([host] is null), so the model is told at once
 *   that panels stay in the chat. Such a panel waits for an approval in "Saved panels", which the
 *   contract has no intent for and no UI of this node shows (review M7).
 *
 * No state of its own.
 */
internal class Panels(private val core: NodeCore) {
    /** The coordinator's `panelHost`: none, so no panel outlives its turn on this node. */
    val host: dev.androidagent.core.PanelHost? = null

    /** Called once at start-up; nothing to start. */
    fun start() = Unit

    /** `AnswerPanel`: the panel must be the one waiting in that chat; a button or values it does not take are `INVALID`. */
    fun answer(intent: AnswerPanel): IntentResult {
        val waiting = core.runs.stateOf(intent.chatId)?.pendingPanel
        if (waiting == null || waiting.id != intent.panelId) {
            return IntentResult.Refused(intent.id, RefusalCode.NOT_FOUND, "This panel is gone.")
        }
        if (!core.runs.answerPanel(intent.panelId, intent.buttonId, intent.values)) {
            // It went meanwhile, or the answer does not fit it.
            val still = core.runs.stateOf(intent.chatId)?.pendingPanel?.id == intent.panelId
            return if (still) IntentResult.Refused(intent.id, RefusalCode.INVALID, "This answer does not fit the panel.")
            else IntentResult.Refused(intent.id, RefusalCode.NOT_FOUND, "This panel is gone.")
        }
        return IntentResult.Accepted(intent.id)
    }
}
