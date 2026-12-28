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
package dev.androidagent.store

import dev.androidagent.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Changing a sent message and going on from an earlier one, from the run to
 * the store and back, on an engine that remembers what each thread was told.
 */
class EditAndForkRunTest {
    private val root = Files.createTempDirectory("mike-edit").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = Engine()
    private var store = JvmSessionStore(root)
    private var runs = runs()

    private fun runs() = AgentRuns(scope, engine) { share -> AgentCoordinator(scope, engine, store, Tools, Overlay, share = share) }

    @After fun close() { scope.cancel(); store.close(); root.deleteRecursively() }

    private suspend fun turn(chat: String, prompt: String, replaces: String? = null, kind: EngineKind? = null) {
        assertTrue(runs.start(QueuedTurn(sessionId = chat, prompt = prompt, replaces = replaces, engine = kind)))
        idle(chat)
    }

    private suspend fun idle(chat: String) = withTimeout(20_000) {
        while (runs.stateOf(chat) != null || runs.slots.any { !it.canStart() }) delay(10)
    }

    private suspend fun said(chat: String) = store.messages(chat).first().filter(ChatBranch::said).map { it.text }
    private suspend fun mine(chat: String, text: String) = store.messages(chat).first().single { it.role == "user" && it.text == text }.id
    private suspend fun thread(chat: String) = store.getSession(chat)!!.engineThreadId!!

    private suspend fun threeTurns(kind: EngineKind = EngineKind.CLAUDE): String {
        val chat = store.createSession(kind).id
        turn(chat, "apple"); turn(chat, "pear"); turn(chat, "plum")
        return chat
    }

    @Test fun `a changed message runs again and the engine has forgotten what came after`() = runBlocking {
        val chat = threeTurns()
        val old = thread(chat)
        turn(chat, "fig", replaces = mine(chat, "pear"))
        assertEquals(listOf("apple", "re: apple", "fig", "re: fig"), said(chat))
        assertEquals(listOf("apple", "fig"), engine.knows(thread(chat)))
        assertEquals("the first thread is kept whole", listOf("apple", "pear", "plum"), engine.knows(old))
        assertEquals(listOf(old), engine.retired)
        assertNull(store.getSession(chat)!!.fork)
        assertNull(store.getSession(chat)!!.catchUpFrom)
        // It goes on in the new thread, and can be cut again, on either side of the first cut.
        turn(chat, "kiwi")
        assertEquals(listOf("apple", "fig", "kiwi"), engine.knows(thread(chat)))
        turn(chat, "date", replaces = mine(chat, "kiwi"))
        assertEquals(listOf("apple", "fig", "date"), engine.knows(thread(chat)))
        turn(chat, "lime", replaces = mine(chat, "fig"))
        assertEquals(listOf("apple", "lime"), engine.knows(thread(chat)))
    }

    @Test fun `changing the first message starts with nothing`() = runBlocking {
        val chat = threeTurns()
        turn(chat, "fig", replaces = mine(chat, "apple"))
        assertEquals(listOf("fig"), engine.knows(thread(chat)))
        assertEquals(listOf("fig", "re: fig"), said(chat))
    }

    @Test fun `an engine that cannot fork is told what is kept as text`() = runBlocking {
        val chat = threeTurns()
        engine.canFork = false
        turn(chat, "fig", replaces = mine(chat, "plum"))
        val told = engine.knows(thread(chat)).single()
        for (word in listOf("User: apple", "Mike: re: apple", "User: pear", "Mike: re: pear", "fig")) assertTrue(word, word in told)
        assertFalse("plum" in told)
        assertNull(store.getSession(chat)!!.fork)
    }

    @Test fun `a connection lost while forking fails the run and the next one still forks`() = runBlocking {
        val chat = threeTurns()
        engine.forkFailure = "Connection lost"
        turn(chat, "fig", replaces = mine(chat, "plum"))
        assertEquals(listOf("apple", "re: apple", "pear", "re: pear", "fig"), said(chat))
        assertNotNull(store.getSession(chat)!!.fork)
        engine.forkFailure = null
        turn(chat, "try again")
        val known = engine.knows(thread(chat))
        assertEquals(listOf("apple", "pear"), known.dropLast(1))
        // The words whose run never started are not lost on the engine.
        assertTrue(known.last(), "User: fig" in known.last() && known.last().endsWith("try again"))
        assertNull(store.getSession(chat)!!.fork)
    }

    @Test fun `a turn that did not start, and a restart, leave the fork to be made`() = runBlocking {
        val chat = threeTurns()
        engine.startFailure = "Out of memory"
        turn(chat, "fig", replaces = mine(chat, "plum"))
        val empty = thread(chat)
        assertNotNull(store.getSession(chat)!!.fork)
        engine.startFailure = null
        store.close(); store = JvmSessionStore(root); runs = runs()
        turn(chat, "again")
        assertFalse("an unused thread is not trusted", thread(chat) == empty)
        assertEquals(listOf("apple", "pear"), engine.knows(thread(chat)).dropLast(1))
    }

    @Test fun `a copy goes on by itself from any reply and the first chat goes on too`() = runBlocking {
        val chat = threeTurns(EngineKind.CODEX)
        val reply = store.messages(chat).first().single { it.text == "re: apple" }.id
        val copy = store.copySession(chat, reply, inclusive = true, title = "Fruit (2)").session.id
        turn(copy, "fig")
        turn(chat, "kiwi")
        assertEquals(listOf("apple", "fig"), engine.knows(thread(copy)))
        assertEquals(listOf("apple", "pear", "plum", "kiwi"), engine.knows(thread(chat)))
        assertTrue("the first chat's thread still belongs to it", engine.retired.isEmpty())
        // The point came along, so the copy can be cut where it was copied.
        turn(copy, "date", replaces = mine(copy, "fig"))
        assertEquals(listOf("apple", "date"), engine.knows(thread(copy)))
    }

    /** As a chat from a build before turn points, or one brought in from a computer. */
    private suspend fun forgetPoints(chat: String) {
        store.close()
        java.sql.DriverManager.getConnection("jdbc:sqlite:" + root.walk().first { it.extension == "db" }.path).use { it.createStatement().use { s -> s.execute("DELETE FROM turn_points") } }
        store = JvmSessionStore(root); runs = runs()
        assertTrue(store.turnPoints(chat).isEmpty())
    }

    @Test fun `an old chat finds its place in the engine's own history`() = runBlocking {
        val chat = threeTurns()
        forgetPoints(chat)
        turn(chat, "fig", replaces = mine(chat, "plum"))
        assertEquals(listOf("apple", "pear", "fig"), engine.knows(thread(chat)))
        // A chat with points for its last turns only: going back before them looks the place up too.
        forgetPoints(chat)
        turn(chat, "kiwi")
        val copied = EarlierMessages(store, engine).continueFrom(chat, store.messages(chat).first().single { it.text == "re: apple" }.id)
        assertEquals("", copied.draft)
        turn(copied.copy.session.id, "date")
        assertEquals(listOf("apple", "date"), engine.knows(thread(copied.copy.session.id)))
    }

    @Test fun `an old chat stays whole when its history cannot be reached`() = runBlocking {
        val chat = threeTurns()
        val before = said(chat)
        forgetPoints(chat)
        engine.forkFailure = "Connection lost"
        turn(chat, "fig", replaces = mine(chat, "pear"))
        assertEquals(before, said(chat))
        assertNotNull(store.getSession(chat)!!.engineThreadId)
    }

    @Test fun `a new chat from one of my messages stops before it and keeps its words for the composer`() = runBlocking {
        val chat = threeTurns()
        store.rename(chat, "Fruit")
        val next = EarlierMessages(store, engine).continueFrom(chat, mine(chat, "pear"))
        assertEquals("pear", next.draft)
        assertEquals("Fruit (2)", next.copy.session.title)
        assertEquals(listOf("apple", "re: apple"), said(next.copy.session.id))
        assertEquals(listOf("apple", "re: apple", "pear", "re: pear", "plum", "re: plum"), said(chat))
        assertEquals("Fruit (3)", EarlierMessages(store, engine).continueFrom(next.copy.session.id, mine(chat, "apple").let { _ ->
            store.messages(next.copy.session.id).first().first { it.text == "re: apple" }.id }).copy.session.title)
    }

    @Test fun `a stopped turn can be gone back to`() = runBlocking {
        val chat = store.createSession(EngineKind.CLAUDE).id
        turn(chat, "apple")
        engine.hold = true
        assertTrue(runs.start(QueuedTurn(sessionId = chat, prompt = "pear")))
        withTimeout(20_000) { while (engine.held == null) delay(10) }
        withTimeout(20_000) { while (runs.stateOf(chat)?.phase != RunPhase.THINKING) delay(10) }
        delay(100)
        runs.stop(chat); idle(chat)
        engine.hold = false
        turn(chat, "plum")
        turn(chat, "fig", replaces = mine(chat, "plum"))
        assertEquals(listOf("apple", "pear", "fig"), engine.knows(thread(chat)))
    }

    @Test fun `a change on another engine gives it the text of what is kept`() = runBlocking {
        val chat = threeTurns()
        turn(chat, "fig", replaces = mine(chat, "pear"), kind = EngineKind.CODEX)
        val told = engine.knows(thread(chat)).single()
        assertTrue(told, "User: apple" in told && told.endsWith("fig") && "pear" !in told)
        assertNull("the Claude thread knows what was removed", store.getSession(chat)!!.parked[EngineKind.CLAUDE])
    }

    @Test fun `a running chat is not cut and gets no steering from it`() = runBlocking {
        val chat = threeTurns()
        engine.hold = true
        assertTrue(runs.start(QueuedTurn(sessionId = chat, prompt = "long")))
        val change = QueuedTurn(sessionId = chat, prompt = "fig", replaces = mine(chat, "pear"))
        assertFalse(runs.start(change))
        runs.send(change)
        delay(200)
        assertTrue(engine.steered.isEmpty())
        assertTrue("plum" in said(chat))
        runs.stop(chat); idle(chat)
    }

    /** Its threads hold the prompts they were given; a turn's id is its point. */
    private inner class Engine : AgentEngine {
        override val events = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 64)
        private val threads = mutableMapOf<String, List<Pair<String, String>>>()
        private var made = 0
        val retired = CopyOnWriteArrayList<String>()
        val steered = CopyOnWriteArrayList<String>()
        @Volatile var canFork = true
        @Volatile var forkFailure: String? = null
        @Volatile var startFailure: String? = null
        @Volatile var hold = false
        @Volatile var held: String? = null

        fun knows(thread: String): List<String> = synchronized(this) { threads.getValue(thread).map { it.second } }
        private fun make(turns: List<Pair<String, String>>) = synchronized(this) { "thread-${++made}".also { threads[it] = turns } }

        override suspend fun connect() = Unit
        override suspend fun account() = AccountStatus(true, "Test")
        override suspend fun login() = account()
        override suspend fun logout() = Unit
        override suspend fun models() = listOf("test")
        override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>) = threadId ?: make(emptyList())
        override suspend fun forkSession(chat: ChatContext, workspace: File, sourceThreadId: String, point: String, model: String?, tools: List<ToolDefinition>): String? {
            forkFailure?.let { error(it) }
            if (!canFork) return null
            val source = synchronized(this) { threads[sourceThreadId] } ?: return null
            val end = source.indexOfFirst { it.first == point }
            return if (end < 0) null else make(source.take(end + 1))
        }
        override suspend fun turnPoint(threadId: String, turnId: String) = turnId
        override suspend fun earlierTurns(workspace: File, threadId: String): List<EngineTurn> {
            forkFailure?.let { error(it) }
            return synchronized(this) { threads[threadId] }.orEmpty().map { (id, prompt) -> EngineTurn(id, "Context first. $prompt", "re: $prompt") }
        }
        override suspend fun retireThread(threadId: String) { retired += threadId }
        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String {
            startFailure?.let { error(it) }
            val turn = synchronized(this) { "turn-${++made}".also { threads[threadId] = threads.getValue(threadId) + (it to prompt) } }
            if (hold) { held = turn; return turn }
            scope.launch {
                events.emit(EngineEvent.TextDelta("re: " + prompt.lines().last(), threadId, turn, "m-$turn"))
                events.emit(EngineEvent.TurnFinished("completed", threadId = threadId, turnId = turn))
            }
            return turn
        }
        override suspend fun steer(threadId: String, turnId: String, prompt: String) { steered += prompt }
        override suspend fun interrupt(threadId: String, turnId: String) = Unit
        override suspend fun answerTool(requestId: String, result: ToolResult) = Unit
        override suspend fun answerApproval(requestId: String, allow: Boolean) = Unit
        override suspend fun close() = Unit
    }

    private object Tools : DeviceToolGateway {
        override val definitions = emptyList<ToolDefinition>()
        override fun beginRun(runId: String, workspace: File) = Unit
        override fun revoke() = Unit
        override fun needsControl(name: String) = false
        override suspend fun invoke(name: String, arguments: JsonObject) = ToolResult("Done")
        override suspend fun cancel() = Unit
    }

    private object Overlay : ControlOverlay {
        override suspend fun show(status: String) = Unit
        override fun update(status: String) = Unit
        override fun hide() = Unit
    }
}
