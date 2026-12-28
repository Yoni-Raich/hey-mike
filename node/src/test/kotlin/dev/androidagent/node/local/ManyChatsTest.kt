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

import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.NodeState
import dev.androidagent.node.RunStage
import dev.androidagent.node.testkit.ScriptedRun
import dev.androidagent.node.testkit.nodeViolations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The node at scale (ruling 21): 300 chats, one of which streams a reply of 200 pieces. The list
 * does not follow streamed text: the other summaries stay the same instances, `NodeState` barely
 * moves, and an intent for another chat is answered while the reply streams.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ManyChatsTest : RunNodeTest() {
    @Test
    fun `300 chats, one streams a reply of 200 pieces`() = runTest {
        val h = harness()
        h.quiet()
        val ids = (1..300).map { "chat-%03d".format(it) }
        for (chatId in ids) h.platform.sessions.createSession(if (chatId.endsWith("7")) EngineKind.CLAUDE else EngineKind.CODEX, chatId)
        h.quiet()
        assertEquals(300, h.node.state.value.chats.size)

        // The streaming chat's turn waits a long while; its reply is streamed meanwhile, piece by piece.
        val streaming = ids[150]
        h.script(streaming, ScriptedRun.build { thinking(60 * 60_000); reply("The end.") })
        h.accepted(dev.androidagent.node.Submit(id(), streaming, "Write a long answer"))
        h.advance(1_000)
        h.node.settled()
        assertEquals(RunStage.THINKING, h.chat(streaming).run.stage)
        val turn = h.codex.turns.single()

        val before = h.node.state.value.chats.filter { it.id != streaming }.associateBy { it.id }
        assertEquals(299, before.size)
        val states = mutableListOf<NodeState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { h.node.state.collect { states += it } }
        h.advance(0)
        val first = states.size

        val item = "reply-item"
        val pieces = (1..200).map { "piece $it. " }
        var answered: IntentResult? = null
        for ((index, piece) in pieces.withIndex()) {
            h.codex.emit(EngineEvent.TextDelta(piece, turn.threadId, turn.turnId, item))
            h.advance(50)
            if (index == 100) {
                // Another chat is opened while the reply streams: its intent is answered at once.
                answered = h.node.perform(MarkSeen(id(), ids[3]))
                assertTrue("The reply still streams", h.chat(streaming).run.stage == RunStage.THINKING)
            }
        }
        h.codex.emit(EngineEvent.MessageCompleted(pieces.joinToString(""), turn.threadId, turn.turnId, item))
        h.advance(50)
        h.node.settled()

        assertTrue("MarkSeen was answered while the reply streamed: $answered", answered is IntentResult.Accepted)
        val during = states.size - first
        assertTrue("NodeState was emitted $during times during the reply", during <= 6)
        val after = h.node.state.value.chats.filter { it.id != streaming }.associateBy { it.id }
        assertEquals(before.keys, after.keys)
        // The one chat MarkSeen touched may change; the 299 others are the very same instances.
        val untouched = before.keys - ids[3]
        for (chatId in untouched) assertSame(chatId, before[chatId], after[chatId])
        assertEquals(298, untouched.size)
        assertTrue(h.chat(streaming).messages.any { it.text == pieces.joinToString("") })

        h.quiet()
        assertEquals(emptyList<String>(), nodeViolations(h.node.state.value, ids.map { h.chat(it) }))
    }
}
