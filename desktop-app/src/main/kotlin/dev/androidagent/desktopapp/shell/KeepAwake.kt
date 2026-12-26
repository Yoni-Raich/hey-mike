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

import dev.androidagent.node.ChatStatus
import dev.androidagent.node.NodeState

/**
 * Keeps the computer from going to sleep by itself while a chat of this computer works, so a long task is still
 * running when its person comes back. The screen may turn off, and a lid or a Sleep command still puts it to sleep.
 *
 * A chat that waits for a person or for a usage limit does not hold it: either can take days. A chat's status is about
 * its run on this computer, so work on a paired phone does not hold it either.
 *
 * [hold] is told only of a change. Windows ties the request to the thread that made it and drops it when the thread
 * or the process ends, so [onState] runs on the UI thread, always.
 *
 * @param hold true asks Windows to stay awake, false lets go; false when Windows refused, and then the next state asks again.
 */
class KeepAwake(private val hold: (Boolean) -> Boolean) {
    private var held = false

    fun onState(state: NodeState) {
        val working = state.chats.any { it.status in WORKING }
        if (working != held && hold(working)) held = working
    }

    private companion object {
        val WORKING = setOf(ChatStatus.STARTING, ChatStatus.WORKING, ChatStatus.STOPPING)
    }
}
