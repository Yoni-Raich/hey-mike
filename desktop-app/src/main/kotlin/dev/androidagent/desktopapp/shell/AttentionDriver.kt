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
 * Notifications from node states (DESIGN §7): one [planner] for the app's life, outside the window's composition. For
 * each new state, `planner.step(previous, state, visibleChats(), inFront(), clock(), prefs())`; the first state seen
 * is the baseline and tells nothing (what already waited at start is not news). The step's clears go to
 * [Notifier.clear] first, then its notifications to [Notifier.show], unless every kind is switched off in [prefs] or
 * [paused] is true: then the planner still takes the step (so it remembers what changed) but nothing is shown. The
 * planner applies the preferences per kind as well; the check here holds even if it did not.
 *
 * State: [previous] is read and written on the UI thread only, where [onState] runs ([visibleChats] and [inFront]
 * read the window and `AppState` there).
 *
 * @param visibleChats the chats the panes show side by side while the window is visible.
 * @param inFront the window is focused and not minimised.
 * @param paused the tray's "Pause notifications for 1 hour" is in force.
 */
class AttentionDriver(
    private val planner: NotificationPlanner,
    private val notifier: Notifier,
    private val visibleChats: () -> Set<String>,
    private val inFront: () -> Boolean,
    private val prefs: () -> NotificationPrefs,
    private val clock: () -> Long,
    private val paused: () -> Boolean = { false },
) {
    private var previous: NodeState? = null

    /** Called on the UI thread for each node state. */
    fun onState(state: NodeState) {
        val before = previous
        previous = state
        if (before == null || before == state) return
        val wanted = prefs()
        val plan = planner.step(before, state, visibleChats(), inFront(), clock(), wanted)
        plan.clear.forEach(notifier::clear)
        val silent = paused() || (!wanted.needsYou && !wanted.finished && !wanted.failed)
        if (!silent) plan.show.forEach(notifier::show)
    }
}
