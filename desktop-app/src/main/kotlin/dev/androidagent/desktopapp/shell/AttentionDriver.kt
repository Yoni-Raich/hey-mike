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

package dev.androidagent.desktopapp.shell

import dev.androidagent.desktop.attention.NotificationPlanner
import dev.androidagent.desktop.env.NotificationPrefs
import dev.androidagent.desktop.env.Notifier
import dev.androidagent.node.NodeState

/**
 * Notifications from node states (DESIGN §7): one [planner] for the app's life, outside the window's composition;
 * `planner.deliver(previous, state, visibleChats(), inFront(), clock(), prefs(), notifier)` for each new state, the
 * first state seen being the baseline. A stub with its final signature: task E12 fills it.
 *
 * @param visibleChats the chats the panes show side by side while the window is visible.
 * @param inFront the window is focused and not minimised.
 */
class AttentionDriver(
    private val planner: NotificationPlanner,
    private val notifier: Notifier,
    private val visibleChats: () -> Set<String>,
    private val inFront: () -> Boolean,
    private val prefs: () -> NotificationPrefs,
    private val clock: () -> Long,
) {
    /** Called on the UI thread for each node state. */
    fun onState(state: NodeState) = Unit
}
