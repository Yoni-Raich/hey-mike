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

package dev.androidagent.core

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The coordinator tells the engine which chat a thread is opened for, with the chat's permission level. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatContextTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun `the coordinator opens the thread with the chat's id, engine and level`() = runTest {
        val engine = ChatEngine()
        for (chat in listOf("a", "b")) {
            val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            val coordinator = AgentCoordinator(scope, engine, Store(work()), Tools(), Overlay(), fullAccess = { it == "a" })
            coordinator.send(chat, "Work")
            runCurrent()
            scope.cancel()
        }
        assertEquals(listOf(ChatContext("a", EngineKind.CODEX, true), ChatContext("b", EngineKind.CLAUDE, false)), engine.chats)
    }

    @Test fun `an engine that does not override it gets the old call`() = runTest {
        val engine = OldEngine()
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val work = work()
        val coordinator = AgentCoordinator(scope, engine, Store(work), Tools(), Overlay(), fullAccess = { true })
        coordinator.send("a", "Work")
        runCurrent()
        scope.cancel()
        assertEquals(listOf(work), engine.opened)
    }

    @Test fun `a level that cannot be read opens the thread as ASK and the turn goes on`() = runTest {
        val engine = ChatEngine()
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val coordinator = AgentCoordinator(scope, engine, Store(work()), Tools(), Overlay(), fullAccess = { error("No key") })
        coordinator.send("a", "Work")
        runCurrent()
        scope.cancel()
        assertEquals(listOf(ChatContext("a", EngineKind.CODEX, false)), engine.chats)
        assertEquals(listOf("thread-a"), engine.turns)
    }

    @Test fun `the level a thread was opened with is written to the trace`() = runTest {
        for ((chat, full) in listOf("a" to true, "b" to false)) {
            val store = Store(work())
            val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            val engine = ChatEngine()
            val coordinator = AgentCoordinator(scope, engine, store, Tools(), Overlay(), fullAccess = { it == "a" })
            coordinator.send(chat, "Work")
            runCurrent()
            scope.cancel()
            // On the turn's first entry: the value the engine was given.
            val turn = store.traces.single { it["type"]?.jsonPrimitive?.content == "user" }
            assertEquals("Work", turn["text"]?.jsonPrimitive?.content)
            assertEquals(full, turn["fullAccess"]?.jsonPrimitive?.boolean)
            assertEquals(full, engine.chats.single().fullAccess)
        }
    }

    // A path with a space and Hebrew letters, as this user's folders have.
    private fun work() = File(temp.root, "שולחן העבודה").apply { mkdirs() }

    /** Takes today's call only: [AgentEngine.openSession] with a chat falls back to it. */
    private open class OldEngine : AgentEngine {
        private val stream = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
        override val events = stream.asSharedFlow()
        val opened = mutableListOf<File>()
        override suspend fun connect() = Unit
        override suspend fun account() = AccountStatus(true, "Test")
        override suspend fun login() = account()
        override suspend fun logout() = Unit
        override suspend fun models() = listOf("test")
        override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String {
            opened += workspace
            return "thread"
        }
        val turns = mutableListOf<String>()
        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String {
            turns += threadId
            return "turn"
        }
        override suspend fun steer(threadId: String, turnId: String, prompt: String) = Unit
        override suspend fun interrupt(threadId: String, turnId: String) = Unit
        override suspend fun answerTool(requestId: String, result: ToolResult) = Unit
        override suspend fun answerApproval(requestId: String, allow: Boolean) = Unit
        override suspend fun close() = Unit
    }

    /** Records the chat of every thread it opens. */
    private class ChatEngine : OldEngine() {
        val chats = mutableListOf<ChatContext>()
        override suspend fun openSession(chat: ChatContext, workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String {
            chats += chat
            return "thread-${chat.sessionId}"
        }
    }

    /** Chat "a" runs on Codex, chat "b" on Claude. */
    private class Store(private val work: File) : SessionStore {
        override val sessions = MutableStateFlow(listOf(
            ChatSession("a", "A", 0, 0, engine = EngineKind.CODEX),
            ChatSession("b", "B", 0, 0, engine = EngineKind.CLAUDE),
        ))
        override suspend fun createSession(engine: EngineKind) = sessions.value.first()
        override suspend fun getSession(id: String) = sessions.value.firstOrNull { it.id == id }
        override fun messages(sessionId: String) = flowOf(emptyList<ChatMessage>())
        override suspend fun append(message: ChatMessage) = Unit
        val traces = mutableListOf<JsonObject>()
        override suspend fun appendTrace(sessionId: String, entry: JsonObject) { traces += entry }
        override suspend fun updateMessage(id: String, text: String, state: String) = Unit
        override suspend fun setThread(sessionId: String, threadId: String) {
            sessions.value = sessions.value.map { if (it.id == sessionId) it.copy(engineThreadId = threadId) else it }
        }
        override suspend fun rename(sessionId: String, title: String) = Unit
        override suspend fun deleteSession(sessionId: String) = Unit
        override fun workspace(sessionId: String) = work
    }

    private class Tools : DeviceToolGateway {
        override var definitions = emptyList<ToolDefinition>()
        override fun beginRun(runId: String, workspace: File) = Unit
        override fun revoke() = Unit
        override fun needsControl(name: String) = false
        override fun hidesOverlayDuringCapture(name: String) = false
        override fun requiresDeviceLease(name: String) = false
        override suspend fun invoke(name: String, arguments: JsonObject) = ToolResult("Done")
        override suspend fun cancel() = Unit
    }

    private class Overlay : ControlOverlay {
        override suspend fun show(status: String) = Unit
        override fun update(status: String) = Unit
        override fun hide() = Unit
        override fun finish(state: OverlayState) = Unit
    }
}
