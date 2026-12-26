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
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Test

class KeepAwakeTest {
    private val asked = mutableListOf<Boolean>()
    private var answer = true
    private val awake = KeepAwake { asked += it; answer }
    private val sample = SampleNodes.busy().state.value

    private fun with(vararg statuses: ChatStatus): NodeState =
        sample.copy(chats = statuses.mapIndexed { i, status -> sample.chats[i].copy(status = status) })

    @Test fun `it holds from the first working chat to the last, and asks once for each`() {
        awake.onState(with(ChatStatus.IDLE, ChatStatus.IDLE))
        assertEquals(emptyList<Boolean>(), asked)
        awake.onState(with(ChatStatus.STARTING, ChatStatus.IDLE))
        awake.onState(with(ChatStatus.WORKING, ChatStatus.WORKING))
        awake.onState(with(ChatStatus.DONE, ChatStatus.STOPPING))
        assertEquals(listOf(true), asked)
        awake.onState(with(ChatStatus.DONE, ChatStatus.STOPPED))
        awake.onState(with(ChatStatus.DONE, ChatStatus.IDLE))
        assertEquals(listOf(true, false), asked)
    }

    @Test fun `waiting for a person or a limit does not hold it`() {
        awake.onState(with(ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.LIMIT_REACHED, ChatStatus.WAITING_FOR_RESET))
        assertEquals(emptyList<Boolean>(), asked)
    }

    @Test fun `a refusal is asked again`() {
        answer = false
        awake.onState(with(ChatStatus.WORKING))
        answer = true
        awake.onState(with(ChatStatus.WORKING))
        awake.onState(with(ChatStatus.WORKING))
        assertEquals(listOf(true, true), asked)
    }
}
