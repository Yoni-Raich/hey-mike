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

import dev.androidagent.core.ChatMeta
import dev.androidagent.core.ChatSession
import dev.androidagent.core.LimitStop
import dev.androidagent.core.QueueHold
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.RunState
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.PanelCard
import dev.androidagent.node.QuestionCard

/**
 * Everything the rules read about one chat, taken at one instant. The rules (`composerOf`,
 * `statusOf`, `runViewOf`, `summaryOf`) read nothing else, so the same facts always give the same
 * view.
 */
internal data class ChatFacts(
    val session: ChatSession,
    val meta: ChatMeta,
    /** The chat's state in `AgentRuns` while it has one: live, or as its run ended. Null when it has none. */
    val run: RunState?,
    /** The state the chat's latest run ended in, since the node started; null when none ended. */
    val outcome: RunState?,
    /** The chat's queued turns, in the order they start. */
    val queued: List<QueuedTurn>,
    /** Why the chat's queue is held; null when it is not. */
    val hold: QueueHold?,
    /** The usage limit the chat is stopped at. */
    val limit: LimitStop?,
    /** The helper agents the chat started. */
    val helpers: List<SessionAgentTask>,
    /** The chat's engine can run a turn now: installed, prepared, signed in. */
    val engineReady: Boolean,
    val engineCanSteer: Boolean,
    val engineCanPlan: Boolean,
    val engineCanCompact: Boolean,
    /** How many files wait to go with the next message. */
    val staged: Int,
    /** Set while the chat's history is compacted: when it began, epoch milliseconds. */
    val compactingSince: Long?,
    /** The chat is being read. */
    val loading: Boolean,
    /** The chat's project folder is not on the node any more. */
    val folderMissing: Boolean,
    val hasMessages: Boolean,
    /** The cards of the chat's run, in the node's words, built once when they arrived. */
    val cards: Cards,
    /** When the chat entered its present status, epoch milliseconds; the node keeps it in memory. */
    val statusSince: Long,
    /** The node the chat lives on. */
    val homeNodeId: String = "",
    /** The first line of the chat's last reply, taken when a run ends; never streamed text. */
    val preview: String? = null,
)

/** The cards a chat's run waits on. A card shows only while its run is live and not stopping. */
internal data class Cards(
    val approval: ApprovalCard? = null,
    val question: QuestionCard? = null,
    val panel: PanelCard? = null,
)

/** The status the chat list shows, and whether it is a helper's need rather than the chat's own. */
internal data class ShownStatus(val status: ChatStatus, val fromHelper: Boolean)

/** A chat's title as the list shows it: [pending] while it is still being made. */
internal data class TitleView(val title: String, val pending: Boolean) {
    companion object {
        fun of(session: ChatSession): TitleView = TitleView(session.title, session.titlePending)
    }
}
