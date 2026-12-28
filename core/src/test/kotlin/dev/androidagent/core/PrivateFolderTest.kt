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
import java.util.Base64
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Mike's own files of a chat go to `SessionStore.privateFolder`, not into the folder the engine works in. */
@OptIn(ExperimentalCoroutinesApi::class)
class PrivateFolderTest {
    @get:Rule val temp = TemporaryFolder()

    /** A PNG's first bytes: enough for the coordinator to name it `.png`. */
    private val png = Base64.getEncoder().encodeToString(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 1, 2, 3))

    private fun folders(): Pair<File, File> {
        // A path with a space and Hebrew letters, as this user's folders have.
        val base = File(temp.root, "שולחן העבודה")
        return File(base, "project").apply { mkdirs() } to File(base, "private").apply { mkdirs() }
    }

    @Test fun `a generated image goes to the private folder`() = runTest {
        val (project, private) = folders()
        val rig = Rig(this, SplitStore(project, private))
        rig.startRun()
        rig.engine.emit(EngineEvent.GeneratedImage("thread", "turn", "item", png, savedPath = null))
        val shown = rig.store.appended { it.text == "Generated image" }.await()
        val image = File(shown.attachmentPaths.single())
        assertTrue(image.isFile)
        assertEquals(File(private, "images").canonicalFile, image.parentFile.canonicalFile)
        assertTrue(image.name.endsWith(".png"))
        assertTrue(project.walkTopDown().drop(1).none())
        rig.close()
    }

    @Test fun `trace artifacts go to the private folder`() = runTest {
        val (project, private) = folders()
        val rig = Rig(this, SplitStore(project, private))
        rig.tools.image = png
        rig.startRun()
        rig.engine.emit(EngineEvent.ToolCall("call-1", "look", buildJsonObject {}, "thread", "turn"))
        val result = rig.store.traced { it["type"]?.jsonPrimitive?.content == "tool_result" }.await()
        val relative = result["imageArtifact"]!!.jsonPrimitive.content
        assertTrue(relative.startsWith("trace-artifacts/"))
        assertTrue(File(private, relative).isFile)
        assertTrue(project.walkTopDown().drop(1).none())
        rig.close()
    }

    @Test fun `a store that does not override it keeps today's folder`() = runTest {
        val (project, _) = folders()
        val store = FakeStore(project)
        assertEquals(project, store.privateFolder("one"))
        val rig = Rig(this, store)
        rig.startRun()
        rig.engine.emit(EngineEvent.GeneratedImage("thread", "turn", "item", png, savedPath = null))
        val shown = rig.store.appended { it.text == "Generated image" }.await()
        assertEquals(File(project, "images").canonicalFile, File(shown.attachmentPaths.single()).parentFile.canonicalFile)
        rig.close()
    }

    @Test fun `a store that does not separate them is asked for one folder per file`() = runTest {
        val (project, _) = folders()
        val store = FakeStore(project)
        val rig = Rig(this, store)
        rig.tools.image = png
        rig.startRun()
        val before = store.workspaceAsks
        rig.engine.emit(EngineEvent.GeneratedImage("thread", "turn", "item", png, savedPath = null))
        rig.store.appended { it.text == "Generated image" }.await()
        assertEquals(before + 1, store.workspaceAsks)
        rig.engine.emit(EngineEvent.ToolCall("call-1", "look", buildJsonObject {}, "thread", "turn"))
        rig.store.traced { it["type"]?.jsonPrimitive?.content == "tool_result" }.await()
        assertEquals(before + 2, store.workspaceAsks)
        rig.close()
    }

    @Test fun `a saved image outside the chat's folders is not taken`() = runTest {
        val (project, _) = folders()
        val store = FakeStore(project)
        val rig = Rig(this, store)
        rig.startRun()
        val outside = File(temp.root, "elsewhere.png").apply { writeBytes(Base64.getDecoder().decode(png)) }
        val before = store.workspaceAsks
        rig.engine.emit(EngineEvent.GeneratedImage("thread", "turn", "item", png, savedPath = outside.path))
        val shown = rig.store.appended { it.text == "Generated image" }.await()
        // Its own copy in the chat's folder, never the file outside it.
        assertEquals(File(project, "images").canonicalFile, File(shown.attachmentPaths.single()).parentFile.canonicalFile)
        // One ask for the private folder, one more to look at the saved path.
        assertEquals(before + 2, store.workspaceAsks)
        rig.close()
    }

    @Test fun `a saved image in the project is shown where it is`() = runTest {
        val (project, private) = folders()
        val rig = Rig(this, SplitStore(project, private))
        rig.startRun()
        val saved = File(project, "out.png").apply { writeBytes(Base64.getDecoder().decode(png)) }
        rig.engine.emit(EngineEvent.GeneratedImage("thread", "turn", "item", png, savedPath = saved.path))
        val shown = rig.store.appended { it.text == "Generated image" }.await()
        assertEquals(saved.canonicalFile, File(shown.attachmentPaths.single()).canonicalFile)
        assertTrue(private.walkTopDown().drop(1).none())
        rig.close()
    }

    // ---- rig and fakes -------------------------------------------------------------

    private class Rig(test: TestScope, val store: FakeStore) {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(test.testScheduler))
        val engine = FakeEngine()
        val tools = FakeTools()
        val coordinator = AgentCoordinator(scope, engine, store, tools, FakeOverlay())
        private val testScope = test

        /** A run of chat "one" on thread "thread", turn "turn", thinking. */
        fun startRun() {
            coordinator.send("one", "Work")
            testScope.runCurrent()
        }

        fun close() = scope.cancel()
    }

    private class FakeEngine : AgentEngine {
        private val stream = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
        override val events = stream.asSharedFlow()
        suspend fun emit(value: EngineEvent) = stream.emit(value)
        override suspend fun connect() = Unit
        override suspend fun account() = AccountStatus(true, "Test")
        override suspend fun login() = account()
        override suspend fun logout() = Unit
        override suspend fun models() = listOf("test")
        override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>) = "thread"
        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>) = "turn"
        override suspend fun steer(threadId: String, turnId: String, prompt: String) = Unit
        override suspend fun interrupt(threadId: String, turnId: String) = Unit
        override suspend fun answerTool(requestId: String, result: ToolResult) = Unit
        override suspend fun answerApproval(requestId: String, allow: Boolean) = Unit
        override suspend fun close() = Unit
    }

    /** A store whose engine works in [work]; Mike's own files go there too, as on the phone. */
    private open class FakeStore(private val work: File) : SessionStore {
        override val sessions = MutableStateFlow(listOf(ChatSession("one", "One", 0, 0)))
        private val messages = mutableListOf<ChatMessage>()
        private val waits = mutableListOf<Pair<(ChatMessage) -> Boolean, CompletableDeferred<ChatMessage>>>()
        private val traceWaits = mutableListOf<Pair<(JsonObject) -> Boolean, CompletableDeferred<JsonObject>>>()

        /** Completes with the first message, already appended or to come, that [match] accepts. */
        fun appended(match: (ChatMessage) -> Boolean): CompletableDeferred<ChatMessage> = synchronized(this) {
            CompletableDeferred<ChatMessage>().also { wait ->
                messages.firstOrNull(match)?.let(wait::complete) ?: waits.add(match to wait)
            }
        }

        fun traced(match: (JsonObject) -> Boolean): CompletableDeferred<JsonObject> = synchronized(this) {
            CompletableDeferred<JsonObject>().also { traceWaits.add(match to it) }
        }

        override suspend fun createSession(engine: EngineKind) = sessions.value.first()
        override suspend fun getSession(id: String) = sessions.value.firstOrNull { it.id == id }
        override fun messages(sessionId: String) = flowOf(synchronized(this) { messages.filter { it.sessionId == sessionId } })
        override suspend fun append(message: ChatMessage) = synchronized(this) {
            messages += message
            waits.filter { it.first(message) }.forEach { it.second.complete(message) }
        }
        override suspend fun appendTrace(sessionId: String, entry: JsonObject) = synchronized(this) {
            traceWaits.filter { it.first(entry) }.forEach { it.second.complete(entry) }
        }
        override suspend fun updateMessage(id: String, text: String, state: String) = Unit
        override suspend fun setThread(sessionId: String, threadId: String) {
            sessions.value = sessions.value.map { if (it.id == sessionId) it.copy(engineThreadId = threadId) else it }
        }
        override suspend fun rename(sessionId: String, title: String) = Unit
        override suspend fun deleteSession(sessionId: String) = Unit
        /** How often the working folder was asked for: on the phone each ask seeds it. */
        var workspaceAsks = 0
        override fun workspace(sessionId: String): File { synchronized(this) { workspaceAsks++ }; return work }
    }

    /** The engine works in [work], a project; Mike's own files go to [private]. */
    private class SplitStore(work: File, private val private: File) : FakeStore(work) {
        override fun privateFolder(sessionId: String) = private
    }

    private class FakeTools : DeviceToolGateway {
        override var definitions = emptyList<ToolDefinition>()
        var image: String? = null
        override fun beginRun(runId: String, workspace: File) = Unit
        override fun revoke() = Unit
        override fun needsControl(name: String) = false
        override fun hidesOverlayDuringCapture(name: String) = false
        override fun requiresDeviceLease(name: String) = false
        override suspend fun invoke(name: String, arguments: JsonObject) = ToolResult("Seen", imageBase64 = image)
        override suspend fun cancel() = Unit
    }

    private class FakeOverlay : ControlOverlay {
        override suspend fun show(status: String) = Unit
        override fun update(status: String) = Unit
        override fun hide() = Unit
        override fun finish(state: OverlayState) = Unit
    }
}
