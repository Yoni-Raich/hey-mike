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

package dev.androidagent.desktop.app

import dev.androidagent.desktop.testing.testEnvironment
import dev.androidagent.node.ChatState
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MikeNode
import dev.androidagent.node.NodeState
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RenameChat
import dev.androidagent.node.testkit.ScriptedNode
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NodeClientTest {
    private val env = testEnvironment()

    private fun node(): ScriptedNode = ScriptedNode().apply {
        setChat("c1") { it }
        setChat("c2") { it }
    }

    private fun TestScope.client(node: MikeNode) = NodeClient(node, backgroundScope, env)

    @Test
    fun `intents are performed one at a time in the order called`() = runTest {
        val node = node()
        val gate = CompletableDeferred<Unit>()
        node.onIntent { intent -> if (intent.id == "first") gate.await(); null }
        val client = client(node)
        val results = mutableListOf<String>()
        client.perform(RenameChat("first", "c1", "One")) { results += it.intentId }
        client.perform(RenameChat("second", "c2", "Two")) { results += it.intentId }
        runCurrent()
        assertEquals(listOf("first"), node.performed.map { it.id })
        assertEquals(emptyList<String>(), results)

        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("first", "second"), node.performed.map { it.id })
        assertEquals(listOf("first", "second"), results)
    }

    @Test
    fun `a refusal reaches the callback and the refusals flow, with its intent`() = runTest {
        val node = node()
        node.onIntent { IntentResult.Refused(it.id, RefusalCode.BUSY, "The chat is busy.") }
        val client = client(node)
        val refusals = mutableListOf<Refusal>()
        backgroundScope.launch { client.refusals.collect { refusals += it } }
        runCurrent()
        var answer: IntentResult? = null
        val intent = RenameChat("r1", "c1", "New")
        client.perform(intent) { answer = it }
        runCurrent()
        assertEquals(IntentResult.Refused("r1", RefusalCode.BUSY, "The chat is busy."), answer)
        assertEquals(1, refusals.size)
        assertSame(intent, refusals.single().intent)
        assertEquals(answer, refusals.single().result)
    }

    @Test
    fun `two panes on one chat share one collection`() = runTest {
        val node = CountingNode(node())
        val client = client(node)
        val first = client.chat("c1")
        val second = client.chat("c1")
        assertSame(first, second)
        assertNull(first.value)
        val seen = mutableListOf<ChatState?>()
        backgroundScope.launch { first.collect { seen += it } }
        backgroundScope.launch { second.collect { seen += it } }
        runCurrent()
        assertEquals(1, node.started)
        assertEquals(1, node.active)
        assertEquals("c1", first.value?.chatId)
        assertTrue(seen.any { it?.chatId == "c1" })
    }

    @Test
    fun `the collection of a chat ends when its last pane closes`() = runTest {
        val node = CountingNode(node())
        val client = client(node)
        val flow = client.chat("c1")
        val one = backgroundScope.launch { flow.collect {} }
        val two = backgroundScope.launch { flow.collect {} }
        runCurrent()
        assertEquals(1, node.active)
        one.cancel()
        runCurrent()
        assertEquals(1, node.active)
        two.cancel()
        runCurrent()
        assertEquals(0, node.active)
        assertNull("the flow forgets its value when nobody shows it", flow.value)

        // Shown again: one new collection.
        backgroundScope.launch { client.chat("c1").collect {} }
        runCurrent()
        assertEquals(2, node.started)
        assertEquals(1, node.active)
    }

    @Test
    fun `a chat that is gone reports gone and its flow is released`() = runTest {
        val scripted = node()
        val node = CountingNode(scripted)
        val client = client(node)
        val flow = client.chat("c1")
        val seen = mutableListOf<ChatState?>()
        backgroundScope.launch { flow.collect { seen += it } }
        runCurrent()
        assertEquals(false, flow.value?.gone)

        scripted.removeChat("c1")
        runCurrent()
        assertEquals(true, flow.value?.gone)
        assertEquals(true, seen.last()?.gone)
        assertEquals("the node's flow ended after gone", 0, node.active)
        assertNotSame("a later pane gets a new flow", flow, client.chat("c1"))
    }

    @Test
    fun `state is not read after perform`() = runTest {
        val node = node()
        val client = client(node)
        assertSame("the client shows the node's own state", node.state, client.state)
        val titles = mutableListOf<List<String>>()
        backgroundScope.launch { client.state.collect { s -> titles += s.chats.map { it.title } } }
        runCurrent()
        var answer: IntentResult? = null
        client.perform(RenameChat("n1", "c1", "Renamed")) { answer = it }
        runCurrent()
        assertEquals(IntentResult.Accepted("n1"), answer)
        assertTrue("the new title came through the flow", titles.last().contains("Renamed"))
        assertTrue(titles.first().none { it == "Renamed" })
    }

    @Test
    fun `localFile is null for a node that is not local`() = runTest {
        val scripted = node()
        val ref = FileRef("c1", FileRoot.CHAT, "attachments/a.txt", "a.txt", 1)
        val file = File(env.tempDir, "a.txt")
        scripted.putLocalFile(ref, file)
        assertEquals(file, client(scripted).localFile(ref))
        assertNull(client(CountingNode(scripted)).localFile(ref))
    }

    @Test
    fun `a node that throws gives a refusal, and the next intent still runs`() = runTest {
        val node = node()
        node.onIntent { if (it.id == "boom") error("broken") else null }
        val client = client(node)
        val answers = mutableListOf<IntentResult>()
        client.perform(RenameChat("boom", "c1", "X")) { answers += it }
        client.perform(RenameChat("ok", "c1", "Y")) { answers += it }
        runCurrent()
        assertEquals(2, answers.size)
        assertEquals(RefusalCode.FAILED, (answers[0] as IntentResult.Refused).code)
        assertEquals(IntentResult.Accepted("ok"), answers[1])
        assertNotNull(node.state.value.chats.find { it.title == "Y" })
    }

    @Test
    fun `a callback that throws does not stop the queue`() = runTest {
        val node = node()
        val client = client(node)
        val thread = Thread.currentThread()
        val before = thread.uncaughtExceptionHandler
        val reported = mutableListOf<Throwable>()
        thread.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, t -> reported += t }
        try {
            var second: IntentResult? = null
            client.perform(RenameChat("bad", "c1", "X")) { error("a bug in a screen") }
            client.perform(RenameChat("good", "c1", "Y")) { second = it }
            runCurrent()
            assertEquals(IntentResult.Accepted("good"), second)
            assertEquals(listOf("a bug in a screen"), reported.map { it.message })
        } finally {
            thread.uncaughtExceptionHandler = before
        }
    }

    /** A node that is not a `LocalNode`, and counts the collections of its chats. */
    private class CountingNode(private val inner: ScriptedNode) : MikeNode by inner {
        @Volatile var started = 0
        @Volatile var active = 0
        override val state: kotlinx.coroutines.flow.StateFlow<NodeState> get() = inner.state
        override fun chat(chatId: String): Flow<ChatState> =
            inner.chat(chatId).onStart { started++; active++ }.onCompletion { active-- }
    }
}
