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

import dev.androidagent.core.PanelHost
import dev.androidagent.core.SavedPanel
import dev.androidagent.core.toolRefusal
import dev.androidagent.node.AnswerPanel
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RefusalCode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * `show_ui` panels.
 *
 * - A panel that lives for its turn is the coordinator's own: `RunState.pendingPanel`, which
 *   `ChatStates` shows as `RunView.panel`, a `PanelCard` (title, the blocks as plain text, the
 *   buttons), and the chat's `NEEDS_PANEL`. [answer] is `AnswerPanel`: the button and values go
 *   to the waiting call (`AgentRuns.answerPanel`), which gives them to the engine as the tool's
 *   result and takes the card down.
 * - A panel that outlives its turn goes to [host], `:core`'s [PanelHost], with the platform's
 *   `savedPanels`, the node's scope and clock, and `screenOn = { true }`. No saved panel reaches a
 *   tool on this node: a tap runs outside any run, and this node has no gateway of its own for
 *   that, so a panel that binds a tool is refused when it is proposed. Its clock runs only while a
 *   saved panel is active.
 *
 * State: [host] keeps its own. The clock is one coroutine in the node's scope.
 */
internal class Panels(private val core: NodeCore) {
    val host = PanelHost(
        scope = core.scope,
        vault = core.platform.savedPanels,
        sessions = core.platform.sessions,
        invoke = { tool, _ -> toolRefusal("unsupported", "$tool cannot run from a saved panel on this computer.") },
        checkCall = { tool, _ -> "$tool cannot run from a saved panel on this computer." },
        clock = core.clock,
        runActive = { core.runs.anyActive },
        screenOn = { true },
        io = core.platform.context[CoroutineDispatcher] ?: Dispatchers.IO,
    )

    /** Called once at start-up: the saved panels' clock, while one is active. */
    fun start() {
        core.scope.launch {
            host.panels.map { list -> list.any { it.status == SavedPanel.Status.ACTIVE } }
                .distinctUntilChanged()
                .collectLatest { active ->
                    while (active) {
                        host.tick()
                        delay(TICK_MS)
                    }
                }
        }
    }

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

    private companion object {
        const val TICK_MS = 1_000L
    }
}
