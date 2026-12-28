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

package dev.androidagent.engineclaude

import dev.androidagent.core.AdbStatus
import dev.androidagent.core.ChatContext
import dev.androidagent.core.DeviceCapabilities
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.HandoffTurn
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.CopyOnWriteArrayList

class ClaudeCodeEngineTest {
    private val home = Files.createTempDirectory("claude-home").toFile()
    private val workspace = Files.createTempDirectory("claude-ws").toFile()
    private val host = FakeHost(home)
    private val servers = FakeToolServers()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val events = CopyOnWriteArrayList<EngineEvent>()
    private val engines = mutableListOf<ClaudeCodeEngine>()
    private val tapTool = ToolDefinition("tap", "Tap the screen", buildJsonObject { put("type", "object") })

    private fun engine(grace: Long = 3_000, retryDelay: Long = 2_000, catalogClock: () -> Long = System::nanoTime): ClaudeCodeEngine =
        ClaudeCodeEngine(host, servers, interruptGraceMs = grace, authRetryDelayMs = retryDelay, clock = { ZonedDateTime.of(2026, 9, 30, 12, 0, 0, 0, ZoneId.of("UTC")) }, catalogClock = catalogClock)
            .also { engine ->
                engines += engine
                scope.launch(start = CoroutineStart.UNDISPATCHED) { engine.events.collect { events += it } }
            }

    @After fun tearDown() {
        runBlocking { engines.forEach { runCatching { withTimeout(10_000) { it.close() } } } }
        scope.cancel()
    }

    private inline fun <reified T : EngineEvent> awaitEvent(timeoutMs: Long = 5_000, predicate: (T) -> Boolean = { true }): T {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            events.filterIsInstance<T>().firstOrNull(predicate)?.let { return it }
            Thread.sleep(10)
        }
        throw AssertionError("No ${T::class.simpleName} in $events")
    }

    private fun waitUntil(timeoutMs: Long = 5_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("Timed out; events: $events")
            Thread.sleep(10)
        }
    }

    private fun fixture(name: String): List<String> =
        javaClass.getResource("/claude/$name")!!.readText().lines().filter { it.isNotBlank() }

    private fun result(extra: String = """"subtype":"success","is_error":false,"result":"ok""""): String = """{"type":"result",$extra}"""

    private suspend fun ClaudeCodeEngine.begin(prompt: String = "hello", effort: String? = null, threadId: String? = null): Pair<String, String> {
        val id = openSession(workspace, threadId, "sonnet", listOf(tapTool))
        val turn = startTurn(id, prompt, emptyList(), effort, null, DeviceCapabilities(ready = setOf("tap")), null)
        return id to turn
    }

    private fun transientAuthFailure() = result(""""subtype":"error_during_execution","is_error":true,"errors":["Failed to refresh OAuth token: Another Claude Code process is refreshing it or exited mid-refresh. This is usually transient; retry in a minute."]""")

    @Test fun transientPreWorkAuthFailureRetriesExactlyOnceWithTheSameContentAndTurn() = runBlocking {
        val engine = engine(retryDelay = 20)
        val (_, turnId) = engine.begin("exact אבג\nkeep spaces  ")
        val chat = host.chats().single()
        val first = chat.nextFrame { it.type() == "user" }
        chat.send(transientAuthFailure())
        val second = chat.nextFrame { it.type() == "user" }
        assertEquals(first["message"], second["message"])
        assertTrue(first["uuid"] != second["uuid"])
        assertTrue(events.none { it is EngineEvent.TurnFinished })
        chat.send(result())
        assertEquals("completed", awaitEvent<EngineEvent.TurnFinished> { it.turnId == turnId }.status)
        assertEquals(1, events.filterIsInstance<EngineEvent.TurnStarted>().size)
        assertEquals(1, events.filterIsInstance<EngineEvent.TurnFinished>().size)
    }

    @Test fun aSecondAuthFailureEndsTheTurnWithoutAThirdRequest() = runBlocking {
        val engine = engine(retryDelay = 20)
        val (_, turnId) = engine.begin()
        val chat = host.chats().single()
        chat.nextFrame { it.type() == "user" }
        chat.send(transientAuthFailure())
        chat.nextFrame { it.type() == "user" }
        chat.send(transientAuthFailure())
        assertEquals("failed", awaitEvent<EngineEvent.TurnFinished> { it.turnId == turnId }.status)
        Thread.sleep(100)
        assertTrue(chat.lines.none { it.contains("\"type\":\"user\"") })
    }

    @Test fun stopDuringAuthBackoffPreventsReplay() = runBlocking {
        val engine = engine(grace = 20, retryDelay = 200)
        val (threadId, turnId) = engine.begin()
        val chat = host.chats().single()
        chat.nextFrame { it.type() == "user" }
        chat.send(transientAuthFailure())
        awaitEvent<EngineEvent.Activity> { it.text.contains("retrying once") }
        engine.interrupt(threadId, turnId)
        assertEquals("interrupted", awaitEvent<EngineEvent.TurnFinished> { it.turnId == turnId }.status)
        Thread.sleep(250)
        assertTrue(chat.lines.none { it.contains("\"type\":\"user\"") })
    }

    @Test fun authLookingFailureAfterVisibleOutputIsNeverReplayed() = runBlocking {
        val engine = engine(retryDelay = 20)
        val (_, turnId) = engine.begin()
        val chat = host.chats().single()
        chat.nextFrame { it.type() == "user" }
        chat.send("""{"type":"assistant","message":{"id":"msg-1","content":[{"type":"text","text":"Started work"}]}}""")
        chat.send(transientAuthFailure())
        assertEquals("failed", awaitEvent<EngineEvent.TurnFinished> { it.turnId == turnId }.status)
        Thread.sleep(100)
        assertTrue(chat.lines.none { it.contains("\"type\":\"user\"") })
    }

    @Test fun authLookingFailureAfterAPhoneToolIsNeverReplayed() = runBlocking {
        val engine = engine(retryDelay = 20)
        val (_, turnId) = engine.begin()
        val chat = host.chats().single()
        chat.nextFrame { it.type() == "user" }
        val tool = async(Dispatchers.Default) { servers.servers.single().call("tap", JsonObject(emptyMap())) }
        val request = awaitEvent<EngineEvent.ToolCall>()
        engine.answerTool(request.requestId, ToolResult("done"))
        tool.await()
        chat.send(transientAuthFailure())
        assertEquals("failed", awaitEvent<EngineEvent.TurnFinished> { it.turnId == turnId }.status)
        Thread.sleep(100)
        assertEquals(1, events.filterIsInstance<EngineEvent.ToolCall>().size)
        assertTrue(chat.lines.none { it.contains("\"type\":\"user\"") })
    }

    @Test fun steeringDuringAuthBackoffDoesNotReplayTheEarlierPrompt() = runBlocking {
        val engine = engine(retryDelay = 200)
        val (threadId, turnId) = engine.begin()
        val chat = host.chats().single()
        chat.nextFrame { it.type() == "user" }
        chat.send(transientAuthFailure())
        awaitEvent<EngineEvent.Activity> { it.text.contains("retrying once") }
        engine.steer(threadId, turnId, "changed intent")
        val steer = chat.nextFrame { it.type() == "user" }
        assertTrue(steer.toString().contains("changed intent"))
        Thread.sleep(250)
        assertTrue(chat.lines.none { it.contains("\"type\":\"user\"") })
        chat.send("""{"type":"command_lifecycle","state":"started","command_uuid":${steer["uuid"]}}""")
        chat.send(result())
        assertEquals("completed", awaitEvent<EngineEvent.TurnFinished>().status)
    }

    @Test fun aTurnRunsInItsOwnProcessAndStreamsTheRecordedReply() = runBlocking {
        File(workspace, "AGENTS.md").writeText("# Mike manual\nUse act_plan.")
        val engine = engine()
        val id = engine.openSession(workspace, null, "opus", listOf(tapTool))
        assertTrue(ClaudeProtocol.isSessionId(id))
        assertTrue("the process starts with the first turn", host.started.isEmpty())

        val turnId = engine.startTurn(id, "hello", emptyList(), "high", null, DeviceCapabilities(ready = setOf("tap")), null)
        val chat = host.chats().single()
        assertEquals(workspace.absoluteFile, chat.cwd)
        assertEquals(id, chat.after("--session-id"))
        assertEquals("opus", chat.after("--model"))
        assertEquals("high", chat.after("--effort"))
        assertEquals(ClaudeProtocol.CHAT_ENV, chat.env)
        assertEquals("false", chat.env["ENABLE_TOOL_SEARCH"])
        val mcpConfig = File(chat.after("--mcp-config"))
        assertTrue(mcpConfig.readText().contains("Bearer test-token"))
        assertTrue("the MCP token stays in the private home", mcpConfig.canonicalPath.startsWith(home.canonicalPath))
        val prompt = File(chat.after("--system-prompt-file")).readText()
        assertTrue(prompt.contains("Your name is Mike") && prompt.endsWith("# Mike manual\nUse act_plan."))
        assertTrue(servers.servers.single().started)

        chat.nextFrame { it.type() == "control_request" && it.requestSubtype() == "initialize" }
        val frame = chat.nextFrame { it.type() == "user" }
        val content = frame["message"]!!.jsonObject["content"]!!.jsonArray
        assertTrue(content.first().jsonObject["text"]!!.jsonPrimitive.content.startsWith("[Trusted Android Agent runtime context]"))
        assertEquals("hello", content.last().jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals(turnId, awaitEvent<EngineEvent.TurnStarted>().turnId)

        fixture("turn-text.jsonl").forEach(chat::send)
        val finished = awaitEvent<EngineEvent.TurnFinished>()
        assertEquals("completed", finished.status)
        assertEquals(id, finished.threadId)
        assertEquals(turnId, finished.turnId)
        assertEquals("hi there", awaitEvent<EngineEvent.TextDelta>().text)
        assertEquals(turnId, awaitEvent<EngineEvent.MessageCompleted> { it.phase == "final_answer" }.turnId)
        // The model list now comes from the running CLI.
        assertTrue(engine.modelCatalog().any { it.id == "claude-opus-4-8" })
    }

    @Test fun aToolCallReachesTheAppAndWaitsForItsAnswer() = runBlocking {
        val engine = engine()
        val (id, turnId) = engine.begin()
        val chat = host.chats().single()
        val server = servers.servers.single()
        assertEquals(listOf("tap"), server.tools().map { it.name })

        val call = async(Dispatchers.Default) { server.call("mcp__mike__tap", buildJsonObject { put("x", 5) }) }
        val toolCall = awaitEvent<EngineEvent.ToolCall>()
        assertEquals("tap", toolCall.name)
        assertEquals(id, toolCall.threadId)
        assertEquals(turnId, toolCall.turnId)
        assertEquals(5, toolCall.arguments["x"]!!.jsonPrimitive.int)
        assertFalse("the call waits for the app", call.isCompleted)
        engine.answerTool(toolCall.requestId, ToolResult("tapped", imageBase64 = "AAAA"))
        assertEquals("tapped", call.await().text)

        chat.send(result())
        awaitEvent<EngineEvent.TurnFinished>()
        val late = server.call("tap", JsonObject(emptyMap()))
        assertFalse(late.success)
        assertTrue(late.text.contains("No task is running"))
    }

    @Test fun stopRevokesToolCallsThenKillsWhenNoResultArrives() = runBlocking {
        val engine = engine(grace = 300)
        val (id, turnId) = engine.begin()
        val chat = host.chats().single()
        val call = async(Dispatchers.Default) { servers.servers.single().call("tap", JsonObject(emptyMap())) }
        awaitEvent<EngineEvent.ToolCall>()

        engine.interrupt(id, turnId)
        assertFalse("a pending call is revoked", call.await().success)
        val interrupt = chat.nextFrame { it.type() == "control_request" && it.requestSubtype() == "interrupt" }
        assertEquals(JsonPrimitive(true), interrupt["request"]!!.jsonObject["cancel_queued"])

        val finished = awaitEvent<EngineEvent.TurnFinished>()
        assertEquals("interrupted", finished.status)
        assertEquals(turnId, finished.turnId)
        assertTrue("SIGKILL after the grace period", chat.forced)
        assertTrue(events.none { it is EngineEvent.Failure })
        assertTrue(events.filterIsInstance<EngineEvent.TurnFinished>().size == 1)
    }

    @Test fun aStopTheCliHonoursEndsTheTurnWithoutAKill() = runBlocking {
        val engine = engine(grace = 300)
        val (id, turnId) = engine.begin()
        val chat = host.chats().single()
        engine.interrupt(id, turnId)
        chat.nextFrame { it.requestSubtype() == "interrupt" }
        chat.send(result(""""subtype":"error_during_execution","is_error":true,"terminal_reason":"aborted_streaming""""))
        assertEquals("interrupted", awaitEvent<EngineEvent.TurnFinished>().status)
        Thread.sleep(600)
        assertFalse(chat.forced)
        assertTrue(chat.isAlive)
    }

    /**
     * Found on a phone: a stop right after sending is not answered (the CLI
     * drops the queued message), so the process is killed after the grace.
     * SIGKILL is asynchronous, and a message sent at once must not be
     * written to the dying process.
     */
    @Test fun aTurnRightAfterAKilledStopStartsANewProcess() = runBlocking {
        val engine = engine(grace = 300)
        val (id, turnId) = engine.begin()
        val first = host.chats().single()
        first.lingerOnKill = true
        engine.interrupt(id, turnId)
        assertEquals("interrupted", awaitEvent<EngineEvent.TurnFinished>().status)
        assertTrue(first.forced)
        assertTrue("the killed process still reads as alive", first.isAlive)

        engine.startTurn(id, "again", emptyList(), null, null, DeviceCapabilities(), null)
        val second = host.chats()[1]
        assertEquals(id, second.after("--resume"))
        assertEquals("again", second.nextFrame { it.type() == "user" }["message"]!!.jsonObject["content"]!!.jsonArray.last().jsonObject["text"]!!.jsonPrimitive.content)
        first.finish(137)
    }

    @Test fun aProcessThatDiesMidTurnFailsAndTheNextTurnResumes() = runBlocking {
        val engine = engine()
        val (id, turnId) = engine.begin()
        val chat = host.chats().single()
        chat.err("fatal: bad token sk-ant-api03-SECRETSECRETSECRET")
        chat.finish(1)
        val failure = awaitEvent<EngineEvent.Failure>()
        assertEquals(turnId, failure.turnId)
        assertFalse(failure.message.contains("SECRETSECRETSECRET"))
        assertEquals("failed", awaitEvent<EngineEvent.TurnFinished>().status)

        engine.startTurn(id, "again", emptyList(), null, null, DeviceCapabilities(), null)
        val second = host.chats()[1]
        assertEquals(id, second.after("--resume"))
    }

    @Test fun damagedOutputFailsWithoutPayloadOrAutomaticTaskReplay() = runBlocking {
        val engine = engine()
        val (_, turnId) = engine.begin()
        val chat = host.chats().single()
        chat.send("{\"private\":\"personal-content\", BROKEN}")
        val failure = awaitEvent<EngineEvent.Failure>()
        assertEquals(turnId, failure.turnId)
        assertTrue(failure.message.contains("Invalid Claude protocol message"))
        assertFalse(failure.message.contains("personal-content"))
        assertEquals("failed", awaitEvent<EngineEvent.TurnFinished>().status)
        assertEquals(1, host.chats().size)
        assertFalse(chat.isAlive)
    }

    @Test fun aSessionThatNeverGotAMessageStartsAgainUnderTheSameId() = runBlocking {
        val known = "0b9f6a8e-3f7d-4c1a-9e2b-5d6c7e8f9a0b"
        host.script = { process ->
            if ("--resume" in process.args) {
                process.err("No conversation found with session ID: $known")
                process.send(result(""""subtype":"error_during_execution","is_error":true,"num_turns":0"""))
                process.finish(1)
            } else {
                process.answerInitialize()
            }
        }
        val engine = engine()
        val (id, _) = engine.begin(threadId = known)
        assertEquals(known, id)
        val chats = host.chats()
        assertEquals(2, chats.size)
        assertEquals(known, chats[0].after("--resume"))
        assertEquals(known, chats[1].after("--session-id"))
        assertNotNull(chats[1].nextFrame { it.type() == "user" })
    }

    @Test fun aStartFailureIsReportedWithoutSecrets() = runBlocking {
        host.script = { process ->
            process.err("boom sk-ant-oat01-ZZZZZZZZZZZZ")
            process.finish(1)
        }
        val engine = engine()
        val id = engine.openSession(workspace, null, "sonnet", emptyList())
        try {
            engine.startTurn(id, "hi", emptyList(), null, null, DeviceCapabilities(), null)
            fail("the turn must not start")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.startsWith("Claude could not open this chat"))
            assertFalse(error.message!!.contains("ZZZZZZZZZZZZ"))
        }
    }

    @Test fun turningTheLongWindowOffRestartsTheChatWithTheStandardWindow() = runBlocking {
        val engine = engine()
        val id = engine.openSession(workspace, null, "sonnet[1m]", listOf(tapTool))
        engine.startTurn(id, "hello", emptyList(), null, null, DeviceCapabilities(), null)
        val first = host.chats().single()
        assertEquals("sonnet[1m]", first.after("--model"))
        assertNull(first.env[ClaudeProtocol.DISABLE_LONG_CONTEXT])
        first.send(result())
        awaitEvent<EngineEvent.TurnFinished>()

        engine.setLongContext(false)
        engine.startTurn(id, "again", emptyList(), null, null, DeviceCapabilities(), null)
        val second = host.chats()[1]
        assertEquals(id, second.after("--resume"))
        assertEquals("1", second.env[ClaudeProtocol.DISABLE_LONG_CONTEXT])
        assertEquals("the CLI refuses a 1M alias while the window is off", "sonnet", second.after("--model"))
        assertFalse(first.isAlive)
    }

    @Test fun earlierTurnsGoToTheTranscriptAndANewSessionResumesIt() = runBlocking {
        val engine = engine()
        val id = engine.openSession(workspace, null, "sonnet", emptyList())
        assertTrue(engine.seedHistory(id, listOf(HandoffTurn(HandoffTurn.USER, "My dog is Pilpel"), HandoffTurn(HandoffTurn.ASSISTANT, "Got it"))))
        assertEquals(2, host.transcripts!!.getValue(id).size)
        engine.startTurn(id, "What is my dog called?", emptyList(), null, null, DeviceCapabilities(), null)
        assertEquals(id, host.chats().single().after("--resume"))
    }

    @Test fun aHostThatCannotWriteTheTranscriptLeavesTheTextHandoff() = runBlocking {
        host.transcripts = null
        val engine = engine()
        val id = engine.openSession(workspace, null, "sonnet", emptyList())
        assertFalse(engine.seedHistory(id, listOf(HandoffTurn(HandoffTurn.USER, "hi"))))
        engine.startTurn(id, "hello", emptyList(), null, null, DeviceCapabilities(), null)
        assertEquals(id, host.chats().single().after("--session-id"))
    }

    @Test fun anEffortChangeRestartsTheChatWithResume() = runBlocking {
        val engine = engine()
        val (id, _) = engine.begin(effort = "high")
        val first = host.chats().single()
        first.send(result())
        awaitEvent<EngineEvent.TurnFinished>()

        engine.startTurn(id, "again", emptyList(), "low", null, DeviceCapabilities(), null)
        val second = host.chats()[1]
        assertEquals(id, second.after("--resume"))
        assertEquals("low", second.after("--effort"))
        assertFalse("the idle process was closed, not killed", first.forced)
        assertFalse(first.isAlive)

        // Same settings: the running process is reused.
        second.send(result())
        waitUntil { events.filterIsInstance<EngineEvent.TurnFinished>().size == 2 }
        engine.startTurn(id, "third", emptyList(), "low", null, DeviceCapabilities(), null)
        assertEquals(2, host.chats().size)
    }

    // ---- a chat that goes on from an earlier message ----------------------------------

    private val source = "0b9f6a8e-3f7d-4c1a-9e2b-5d6c7e8f9a0b"
    private val point = "1c0a7b9f-4a8e-4d2b-8f3c-6e7d8f9a0b1c"
    private val here = ChatContext("chat", EngineKind.CLAUDE, fullAccess = true)

    private suspend fun ClaudeCodeEngine.fork() = forkSession(here, workspace, source, point, "sonnet", listOf(tapTool))

    private suspend fun ClaudeCodeEngine.turn(id: String, effort: String? = null) =
        startTurn(id, "go on", emptyList(), effort, null, DeviceCapabilities(), null)

    private fun FakeClaude.assertForks(id: String) {
        assertEquals(source, after("--resume"))
        assertEquals(point, after("--resume-session-at"))
        assertEquals(id, after("--session-id"))
        assertTrue("--fork-session" in args)
    }

    private fun refuse(process: FakeClaude, words: String) {
        process.err(words)
        process.finish(1)
    }

    @Test fun aForkStartsFromThePointUnderAnIdOfItsOwnAndIsThenAChatLikeAnyOther() = runBlocking {
        val engine = engine()
        val id = engine.fork()!!
        assertTrue(id != source)
        host.chats().single().assertForks(id)
        assertFalse("nothing may be written into it before Claude Code has", engine.seedHistory(id, listOf(HandoffTurn(HandoffTurn.USER, "hi"))))

        engine.turn(id)
        val first = host.chats().single()
        first.send(result())
        awaitEvent<EngineEvent.TurnFinished>()

        // Another effort needs a new process, and by now the fork has a transcript.
        engine.turn(id, effort = "low")
        val second = host.chats()[1]
        assertEquals(id, second.after("--resume"))
        assertFalse("--fork-session" in second.args)
    }

    @Test fun aForkWithoutAMessageYetForksAgainWhenItsProcessStartsAgain() = runBlocking {
        val engine = engine()
        val id = engine.fork()!!
        engine.turn(id, effort = "low")
        assertEquals(2, host.chats().size)
        host.chats()[1].assertForks(id)
    }

    @Test fun aForkThatDiedBeforeItWasWrittenForksAgainInsteadOfStartingEmpty() = runBlocking {
        val engine = engine()
        val id = engine.fork()!!
        engine.turn(id)
        host.chats().single().finish(1)
        awaitEvent<EngineEvent.TurnFinished>()
        host.script = { process ->
            if (process.after("--resume") == id) refuse(process, "No conversation found with session ID: $id") else process.answerInitialize()
        }
        engine.turn(id)
        assertEquals(id, host.chats()[1].after("--resume"))
        host.chats()[2].assertForks(id)
    }

    @Test fun aPointClaudeCodeDoesNotHaveIsNoFork() = runBlocking {
        val engine = engine()
        for (words in listOf("No message found with message.uuid of: $point", "No conversation found with session ID: $source", "error: unknown option '--resume-session-at'")) {
            host.script = { refuse(it, words) }
            assertNull(words, engine.fork())
        }
        val started = host.chats().size
        assertNull(engine.forkSession(here, workspace, source, "msg_1", "sonnet", emptyList()))
        assertNull(engine.forkSession(here, workspace, "codex-thread", point, "sonnet", emptyList()))
        assertEquals("an id that is not Claude Code's is not tried", started, host.chats().size)
    }

    @Test fun aForkThatFailedForAnotherReasonIsNotTakenForAMissingPoint() = runBlocking {
        host.script = { refuse(it, "connection lost") }
        val engine = engine()
        try {
            engine.fork()
            fail("the failure must be told")
        } catch (error: IllegalStateException) {
            assertTrue(error.message!!.startsWith("Claude could not open this chat"))
        }
    }

    @Test fun aTurnsPointIsItsLastMessageOutsideASubagent() = runBlocking {
        val engine = engine()
        val (id, turnId) = engine.begin()
        val chat = host.chats().single()
        fun said(uuid: String, parent: String = "null") =
            chat.send("""{"type":"assistant","uuid":"$uuid","parent_tool_use_id":$parent,"message":{"role":"assistant","content":[{"type":"text","text":"x"}]}}""")
        said("2d1b8c0a-5b9f-4e3c-9a4d-7f8e9a0b1c2d")
        said(point)
        said("3e2c9d1b-6c0a-4f4d-8b5e-8a9fab1c2d3e", "\"toolu_1\"")
        chat.send(result())
        awaitEvent<EngineEvent.TurnFinished>()
        assertEquals(point, engine.turnPoint(id, turnId))
        assertNull(engine.turnPoint(id, "another turn"))
        assertNull(engine.turnPoint("another thread", turnId))
    }

    @Test fun aThreadTheChatLeftHasNoProcessAndCanStillBeForked() = runBlocking {
        val engine = engine()
        val (id, _) = engine.begin()
        val chat = host.chats().single()
        chat.send(result())
        awaitEvent<EngineEvent.TurnFinished>()
        engine.retireThread(id)
        waitUntil { !chat.isAlive }
        assertNotNull(engine.forkSession(here, workspace, id, point, "sonnet", listOf(tapTool)))
        assertEquals(id, host.chats()[1].after("--resume"))
    }

    @Test fun steerJoinsTheRunningTurnOnly() = runBlocking {
        val engine = engine()
        val (id, turnId) = engine.begin()
        val chat = host.chats().single()
        chat.nextFrame { it.type() == "user" }
        engine.steer(id, turnId, "also this")
        val steer = chat.nextFrame { it.type() == "user" }
        assertEquals("next", steer["priority"]!!.jsonPrimitive.content)
        assertEquals("also this", steer["message"]!!.jsonObject["content"]!!.jsonArray.single().jsonObject["text"]!!.jsonPrimitive.content)

        chat.send(result())
        awaitEvent<EngineEvent.TurnFinished>()
        try {
            engine.steer(id, turnId, "too late")
            fail("a finished turn takes no steer")
        } catch (expected: IllegalStateException) {
        }
    }

    @Test fun compactWritesTheCommandAndWaitsForItsResult() = runBlocking {
        val engine = engine()
        val (id, _) = engine.begin()
        val chat = host.chats().single()
        chat.send(result())
        awaitEvent<EngineEvent.TurnFinished>()

        val compact = async(Dispatchers.Default) { engine.compact(id) }
        val frame = chat.nextFrame { it.type() == "user" && it.toString().contains("/compact") }
        assertNotNull(frame["uuid"])
        assertFalse(compact.isCompleted)
        chat.send("""{"type":"system","subtype":"compact_boundary","compact_metadata":{"trigger":"manual","pre_tokens":7015,"post_tokens":911}}""")
        chat.send(result(""""subtype":"success","is_error":false,"result":"""""))
        val done = compact.await()
        assertEquals(7015L, done?.tokensBefore)
        assertEquals(911L, done?.tokensAfter)
        assertEquals(1, events.filterIsInstance<EngineEvent.TurnFinished>().size)
    }

    @Test fun signInRelaysThePastedCodeToTheLoginProcessOnly() = runBlocking {
        val url = "https://claude.ai/oauth/authorize?code=true&client_id=abc&response_type=code&state=xyz"
        host.script = { process ->
            when (process.args.take(2)) {
                listOf("auth", "login") -> {
                    process.send("Opening browser to sign in…")
                    process.send("If the browser didn't open, visit: $url")
                    process.sendRaw("Paste code here if prompted > ")
                    process.onLine = { p, line -> if (line == "the-code#the-state") p.finish(0) else p.finish(1) }
                }
                listOf("auth", "status") -> {
                    process.send("""{"loggedIn":true,"authMethod":"claude.ai","email":"user@example.com"}""")
                    process.finish(0)
                }
            }
        }
        val engine = engine()
        val started = engine.login()
        assertFalse(started.signedIn)
        assertEquals(url, started.loginUrl)
        val login = host.started.single()
        assertEquals(listOf("auth", "login", "--claudeai"), login.args)
        assertEquals(home, login.cwd)
        assertEquals("true", login.env["BROWSER"])

        try {
            engine.completeLogin("a\nb")
            fail("a code with a line break must be refused")
        } catch (expected: IllegalArgumentException) {
        }
        val status = engine.completeLogin("  the-code#the-state \n")
        assertEquals(0, login.exitCode)
        assertTrue(status.signedIn)
        assertEquals("user@example.com", status.label)
        assertEquals(status, awaitEvent<EngineEvent.AccountChanged>().status)
        assertEquals(listOf("auth", "status", "--json"), host.started.last().args)
    }

    @Test fun cancelLoginStopsOnlyTheWaitingProcessAndTheCodeCannotBeSubmittedAfterwards() = runBlocking {
        val url = "https://claude.ai/oauth/authorize?state=xyz"
        host.script = { it.send("If the browser didn't open, visit: $url") }
        val engine = engine()
        engine.login()
        val process = host.started.single()
        engine.cancelLogin()
        assertFalse(process.isAlive)
        assertEquals(0, host.stopAllCalls)
        try {
            engine.completeLogin("unused-code")
            fail("cancelled login must reject the code")
        } catch (_: IllegalStateException) { }
        assertEquals(1, host.started.size)
    }

    @Test fun cancellingWhileWaitingForTheLinkDestroysTheStartedProcess() = runBlocking {
        host.script = { }
        val engine = engine()
        val pending = launch { engine.login() }
        withTimeout(5_000) { while (host.started.isEmpty()) kotlinx.coroutines.delay(10) }
        val process = host.started.single()
        pending.cancelAndJoin()
        assertFalse(process.isAlive)
        engine.cancelLogin()
    }

    @Test fun aFailedLoginDoesNotReportAnOlderSavedAccountAsSuccessful() = runBlocking {
        host.script = { process ->
            if (process.args.take(2) == listOf("auth", "login")) {
                process.send("If the browser didn't open, visit: https://claude.ai/oauth/authorize?state=xyz")
                process.onLine = { p, _ -> p.finish(1) }
            } else {
                process.send("""{"loggedIn":true,"email":"older@example.com"}""")
                process.finish(0)
            }
        }
        val engine = engine()
        engine.login()
        try {
            engine.completeLogin("bad-code")
            fail("nonzero login exit must not report success")
        } catch (_: IllegalStateException) { }
        assertEquals(1, host.started.size)
    }

    @Test fun cancellationDuringCodeSubmissionDoesNotWaitForTheLoginTimeout() = runBlocking {
        host.script = { it.send("If the browser didn't open, visit: https://claude.ai/oauth/authorize?state=xyz") }
        val engine = engine()
        engine.login()
        val process = host.started.single()
        val pending = launch { engine.completeLogin("code") }
        withTimeout(5_000) { while (process.lines.isEmpty()) kotlinx.coroutines.delay(10) }
        withTimeout(5_000) { pending.cancelAndJoin() }
        assertFalse(process.isAlive)
    }

    @Test fun nothingRunsBeforeTheBinaryIsDownloaded() = runBlocking {
        host.status.value = RuntimeStatus(RuntimePhase.MISSING, "Not downloaded")
        val engine = engine()
        val status = engine.account()
        assertFalse(status.signedIn)
        assertEquals(ClaudeCodeEngine.DOWNLOAD_FIRST, status.label)
        try {
            engine.connect()
            fail("connect needs the binary")
        } catch (expected: IllegalStateException) {
        }
        assertEquals(ClaudeProtocol.FALLBACK_MODELS, engine.modelCatalog())
        assertEquals("no silent download", 0, host.prepareCalls)
        assertTrue(host.started.isEmpty())
    }

    @Test fun theModelListIsProbedFromTheCliWhenNoChatRuns() = runBlocking {
        val engine = engine()
        val models = engine.modelCatalog()
        assertEquals("sonnet", models.first().id)
        val probe = host.started.single()
        assertFalse("the probe never sends a message", probe.lines.any { it.contains("\"type\":\"user\"") })
        assertFalse(probe.isAlive)
    }

    private fun catalogScript(name: String): (FakeClaude) -> Unit = { process ->
        process.onLine = { p, line ->
            val frame = Json.parseToJsonElement(line).jsonObject
            if (frame.requestSubtype() == "initialize") {
                val id = frame["request_id"]!!.jsonPrimitive.content
                p.send(FakeClaude.initializeResponse(id).toString().replace("Haiku 4.5", name))
            }
        }
    }

    @Test fun modelCatalogExpiresAndDiscoversNewModelsWithoutAppRestart() = runBlocking {
        var at = 0L
        val engine = engine(catalogClock = { at })
        assertEquals("Haiku 4.5", engine.modelCatalog().first { it.id == "haiku" }.displayName)
        host.script = catalogScript("Haiku 5.5")
        at = 59_000_000_000L
        assertEquals("Haiku 4.5", engine.modelCatalog().first { it.id == "haiku" }.displayName)
        assertEquals(1, host.started.size)
        at = 60_000_000_000L
        assertEquals("Haiku 5.5", engine.modelCatalog().first { it.id == "haiku" }.displayName)
        assertEquals(2, host.started.size)
    }

    @Test fun runtimeChangeRefreshesModelsImmediatelyWithoutWaitingForTtl() = runBlocking {
        val engine = engine(catalogClock = { 0 })
        engine.modelCatalog()
        host.script = catalogScript("Haiku 5.5")
        host.runtimeIdentity = "2.1.294"
        assertEquals("Haiku 5.5", engine.modelCatalog().first { it.id == "haiku" }.displayName)
        assertEquals(2, host.started.size)
    }

    @Test fun failedCatalogRefreshKeepsLastGoodModelsAndBacksOff() = runBlocking {
        var at = 0L
        val engine = engine(catalogClock = { at })
        val before = engine.modelCatalog()
        host.script = { process ->
            process.onLine = { p, line ->
                val frame = Json.parseToJsonElement(line).jsonObject
                p.send(ClaudeProtocol.controlError(frame["request_id"]!!.jsonPrimitive.content, "offline"))
            }
        }
        at = 60_000_000_000L
        assertEquals(before, engine.modelCatalog())
        at += 29_000_000_000L
        assertEquals(before, engine.modelCatalog())
        assertEquals(2, host.started.size)
        host.script = catalogScript("Haiku 5.5")
        at += 1_000_000_000L
        assertEquals("Haiku 5.5", engine.modelCatalog().first { it.id == "haiku" }.displayName)
    }

    @Test fun cancellingCatalogProbeStopsItAndAllowsImmediateRetry() = runBlocking {
        val engine = engine(catalogClock = { 0 })
        host.script = {}
        val work = async(Dispatchers.IO) { engine.modelCatalog() }
        waitUntil { host.started.size == 1 }
        work.cancelAndJoin()
        assertFalse(host.started.single().isAlive)
        host.script = catalogScript("Haiku 5.5")
        assertEquals("Haiku 5.5", engine.modelCatalog().first { it.id == "haiku" }.displayName)
    }

    @Test fun runtimeChangeKeepsActiveTurnAndResumesOnNewProcessAtNextTurn() = runBlocking {
        val engine = engine()
        val (id, turn) = engine.begin()
        val old = host.chats().single()
        old.nextFrame { it.type() == "user" }
        host.runtimeIdentity = "2.1.294"
        engine.modelCatalog()
        assertTrue(old.isAlive)
        assertEquals(1, host.chats().size)
        old.send(result())
        awaitEvent<EngineEvent.TurnFinished> { it.turnId == turn }
        engine.startTurn(id, "next", emptyList())
        assertFalse(old.isAlive)
        val fresh = host.chats().last()
        assertEquals(2, host.chats().size)
        assertEquals(id, fresh.after("--resume"))
        fresh.nextFrame { it.type() == "user" }
        fresh.send(result())
    }

    @Test fun brokenInputIsNotReplayedAndTheFollowingMessageResumesTheChat() = runBlocking {
        val engine = engine()
        val (id, turn) = engine.begin()
        val old = host.chats().single()
        old.nextFrame { it.type() == "user" }
        old.send(result())
        awaitEvent<EngineEvent.TurnFinished> { it.turnId == turn }
        old.breakInput()
        assertTrue(old.isAlive)

        try {
            engine.startTurn(id, "delivery uncertain", emptyList())
            fail("The broken write should fail")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("not running"))
        }
        assertEquals("A failed write must not be replayed", 1, host.chats().size)

        engine.startTurn(id, "new message", emptyList())
        val fresh = host.chats().last()
        assertEquals(2, host.chats().size)
        assertEquals(id, fresh.after("--resume"))
        val sent = fresh.nextFrame { it.type() == "user" }.toString()
        assertTrue(sent.contains("new message"))
        assertFalse(sent.contains("delivery uncertain"))
        fresh.send(result())
    }


    private fun usageAnswer(requestId: String, error: String? = null): JsonObject =
        if (error == null) ClaudeProtocol.controlSuccess(requestId, GET_USAGE_REPLY) else ClaudeProtocol.controlError(requestId, error)

    /** A probe that answers `initialize`, and `get_usage` with [usageError] or the reply. */
    private fun probeScript(usageError: String? = null): (FakeClaude) -> Unit = { process ->
        process.onLine = { p, line ->
            val frame = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull()
            val id = frame?.get("request_id")?.jsonPrimitive?.content
            when (frame?.requestSubtype()) {
                "initialize" -> p.send(FakeClaude.initializeResponse(id!!))
                "get_usage" -> p.send(usageAnswer(id!!, usageError))
            }
        }
    }

    private fun limitEvents() = events.filterIsInstance<EngineEvent.UsageChanged>().filter { it.limits != null }

    @Test fun refreshUsageAsksTheRunningChatAndSendsNoMessage() = runBlocking {
        val engine = engine()
        engine.begin()
        val chat = host.chats().single()
        chat.nextFrame { it.type() == "user" }
        chat.send(result())
        awaitEvent<EngineEvent.TurnFinished>()

        val refresh = async(Dispatchers.Default) { engine.refreshUsage() }
        val request = chat.nextFrame { it.type() == "control_request" && it.requestSubtype() == "get_usage" }
        assertEquals(JsonPrimitive(true), request["request"]!!.jsonObject["skip_behaviors"])
        chat.send(usageAnswer(request["request_id"]!!.jsonPrimitive.content))
        refresh.await()

        val limits = awaitEvent<EngineEvent.UsageChanged> { it.limits != null }.limits!!
        assertEquals(listOf("5-hour", "weekly"), limits.map { it.name })
        assertEquals(12.5, limits[0].usedPercent!!, 0.001)
        assertEquals("no process just for usage", 1, host.started.size)
        assertTrue("no message is sent for usage", chat.lines.none { it.contains("\"type\":\"user\"") })
    }

    @Test fun aChatThatRefusesTheUsageRequestIsLeftAsItWas() = runBlocking {
        val engine = engine()
        val (_, turnId) = engine.begin()
        val chat = host.chats().single()

        val refresh = async(Dispatchers.Default) { engine.refreshUsage() }
        val request = chat.nextFrame { it.requestSubtype() == "get_usage" }
        chat.send(usageAnswer(request["request_id"]!!.jsonPrimitive.content, error = "Unsupported control request subtype: get_usage"))
        refresh.await()
        Thread.sleep(200)
        assertTrue(limitEvents().isEmpty())
        assertTrue(events.none { it is EngineEvent.Failure })

        // The running turn is not disturbed.
        assertTrue(chat.isAlive)
        chat.send(result())
        assertEquals("completed", awaitEvent<EngineEvent.TurnFinished> { it.turnId == turnId }.status)
    }

    @Test fun withNoChatRunningRefreshOnlyFillsTheModelListAndAsksNoUsage() = runBlocking {
        // A fresh CLI has no limits to report (`"rate_limits": null` until its
        // first model request), so asking a throwaway process is pointless.
        host.script = probeScript()
        val engine = engine()
        engine.refreshUsage()

        val probe = host.started.single()
        assertTrue("--no-session-persistence" in probe.args)
        assertFalse(probe.lines.any { it.contains("\"subtype\":\"get_usage\"") })
        assertFalse("the probe never sends a message", probe.lines.any { it.contains("\"type\":\"user\"") })
        assertFalse(probe.isAlive)
        Thread.sleep(200)
        assertTrue(limitEvents().isEmpty())
        assertTrue(engine.modelCatalog().any { it.id == "claude-opus-4-8" })
        assertEquals(1, host.started.size)
    }

    @Test fun withNoChatRunningAndModelsKnownRefreshStartsNothing() = runBlocking {
        host.script = probeScript()
        val engine = engine()
        engine.refreshUsage()
        engine.refreshUsage()
        assertEquals("the second refresh starts no process", 1, host.started.size)
    }

    @Test fun skillsAreReadFromTheInstalledSkillFilesOnly() = runBlocking {
        val skills = File(home, ".claude/skills")
        File(skills, "quick-actions").mkdirs()
        File(skills, "quick-actions/SKILL.md").writeText("---\nname: quick-actions\ndescription: Fast things\n---\n")
        File(skills, "device-automation").mkdirs()
        File(skills, "device-automation/SKILL.md").writeText("---\nname: device-automation\ndescription: Drive the phone\n---\n")
        File(skills, "empty").mkdirs()
        val catalog = engine().skillCatalog(workspace)
        assertEquals(listOf("device-automation", "quick-actions"), catalog.map { it.name })
        assertEquals("Drive the phone", catalog.first().description)
    }

    @Test fun commandsComeFromTheCliAndAreAskedOnceForAMinute() = runBlocking {
        host.script = probeScript()
        var now = 0L
        val engine = engine(catalogClock = { now })
        val commands = engine.commandCatalog(workspace)
        assertEquals(listOf("deep-research", "design", "slides"), commands.map { it.name })
        assertEquals("[what to design]", commands.first { it.name == "design" }.argumentHint)
        val probe = host.started.single()
        assertTrue("the user's settings and skills load", probe.args.zipWithNext().any { it == "--setting-sources" to "user" })
        assertFalse("the probe never sends a message", probe.lines.any { it.contains("\"type\":\"user\"") })
        now += 10_000_000_000L
        engine.commandCatalog(workspace, forceReload = false)
        engine.commandCatalog(workspace, forceReload = true)
        assertEquals("one process answers both within the cache", 1, host.started.size)
        now += 61_000_000_000L
        engine.commandCatalog(workspace, forceReload = false)
        assertEquals("an old answer is asked for again", 2, host.started.size)
    }

    @Test fun anAnswerThatFailsLeavesNoCommandsInsteadOfAMadeUpList() = runBlocking {
        host.script = { process -> process.finish(1) }
        assertTrue(engine().commandCatalog(workspace).isEmpty())
    }

    @Test fun closeStopsEveryChatAndTheHost() = runBlocking {
        val engine = engine()
        val (_, turnId) = engine.begin()
        val chat = host.chats().single()
        engine.close()
        assertFalse(chat.isAlive)
        assertTrue(servers.servers.single().stopped)
        assertEquals(1, host.stopAllCalls)
        assertEquals("interrupted", awaitEvent<EngineEvent.TurnFinished> { it.turnId == turnId }.status)
    }

    @Test fun cliPermissionPromptsAreDenied() = runBlocking {
        val engine = engine()
        engine.begin()
        val chat = host.chats().single()
        chat.send("""{"type":"control_request","request_id":"cli-1","request":{"subtype":"can_use_tool","tool_name":"Bash","input":{}}}""")
        val reply = chat.nextFrame { it.type() == "control_response" }
        val response = reply["response"]!!.jsonObject
        assertEquals("cli-1", response["request_id"]!!.jsonPrimitive.content)
        assertEquals("deny", response["response"]!!.jsonObject["behavior"]!!.jsonPrimitive.content)
    }

    @Test fun olderAdbOverloadsStillStartATurn() = runBlocking {
        val engine = engine()
        val id = engine.openSession(workspace, null, null, emptyList())
        val turn = engine.startTurn(id, "hi", emptyList(), null, null, AdbStatus())
        assertTrue(turn.isNotBlank())
        val frame = host.chats().single().nextFrame { it.type() == "user" }
        assertEquals("sonnet", host.chats().single().after("--model"))
        assertTrue(Json.encodeToString(JsonObject.serializer(), frame).contains("[Trusted Android Agent runtime context]"))
    }
}
