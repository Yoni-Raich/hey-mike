package dev.androidagent.app

import dev.androidagent.core.ChatSyncStore
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.SessionAgentUpdate
import dev.androidagent.core.SyncPage
import dev.androidagent.core.ToolResult
import dev.androidagent.node.testkit.ScriptedChat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class ScriptedEngineTest {
    private class Rig(scope: CoroutineScope) {
        val engine = ScriptedEngine(scope, tick = 5, now = { 1_000_000 })
        val seen = Channel<EngineEvent>(Channel.UNLIMITED)
        lateinit var turn: String
        init { scope.launch(start = CoroutineStart.UNDISPATCHED) { engine.events.collect { seen.send(it) } } }
        suspend fun start(prompt: String) { turn = engine.startTurn("thread", prompt) }
        suspend inline fun <reified T : EngineEvent> next(): T = withTimeout(5_000) {
            var event = seen.receive()
            while (event !is T) event = seen.receive()
            event
        }
        suspend fun reply() = next<EngineEvent.MessageCompleted>().text
        suspend fun completes() = assertEquals("completed", next<EngineEvent.TurnFinished>().status)
    }

    private fun rig(block: suspend Rig.() -> Unit) = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        try { Rig(scope).block() } finally { scope.cancel() }
    }

    @Test fun textStreamsInPartsThatMakeTheWholeMessage() = rig {
        start("qa:long")
        val parts = StringBuilder()
        var count = 0
        while (true) when (val event = withTimeout(5_000) { seen.receive() }) {
            is EngineEvent.TextDelta -> { parts.append(event.text); count++ }
            is EngineEvent.MessageCompleted -> { assertEquals(event.text, parts.toString()); assertTrue(count > 50); break }
            else -> Unit
        }
        completes()
    }

    @Test fun theSharedChatPlaysItsStepsAndItsReply() = rig {
        start("Fix the age field\nqa:steps")
        for (step in ScriptedChat.steps) {
            val begun = next<EngineEvent.ItemActivity>()
            val ended = next<EngineEvent.ItemActivity>()
            assertEquals(listOf(step.title, step.detail, "streaming"), listOf(begun.title, begun.detail, begun.state))
            assertEquals(listOf(begun.itemId, if (step.failed) "failed" else "completed"), listOf(ended.itemId, ended.state))
            assertTrue("the chat keeps it", begun.remote && ended.remote)
        }
        assertEquals(ScriptedChat.reply, reply())
        completes()
    }

    @Test fun aNamedToolIsCalledWithItsArgumentsAndItsAnswerIsTheReply() = rig {
        start("qa:call copy_file {\"from\":\"a b.txt\",\"replace\":false}")
        val call = next<EngineEvent.ToolCall>()
        assertEquals("copy_file", call.name)
        assertEquals("a b.txt", call.arguments.getValue("from").jsonPrimitive.content)
        engine.answerTool(call.requestId, ToolResult("no such file", success = false))
        assertEquals("failed: no such file", reply())
        completes()
    }

    @Test fun toolCallWaitsForItsResult() = rig {
        start("qa:tool")
        val call = next<EngineEvent.ToolCall>()
        assertEquals("device_status", call.name)
        engine.answerTool(call.requestId, ToolResult("no", success = false))
        assertEquals("tool failed", reply())
        completes()
    }

    @Test fun approvalEndsBothWays() = rig {
        for ((allow, text) in listOf(true to "approved", false to "denied")) {
            start("qa:approval")
            engine.answerApproval(next<EngineEvent.Approval>().requestId, allow)
            assertEquals(text, reply())
            completes()
        }
    }

    @Test fun questionRepliesWithTheAnswer() = rig {
        start("qa:question")
        val call = next<EngineEvent.ToolCall>()
        assertEquals("ask_user", call.name)
        engine.answerTool(call.requestId, ToolResult("node"))
        assertEquals("answer: node", reply())
        completes()
    }

    @Test fun slowTurnCanBeStoppedAndSteered() = rig {
        start("qa:slow")
        next<EngineEvent.Activity>()
        engine.steer("thread", turn, "hurry")
        assertEquals("steered: hurry", reply())
        engine.interrupt("thread", turn)
        assertEquals("interrupted", next<EngineEvent.TurnFinished>().status)
        assertTrue(runCatching { engine.steer("thread", turn, "late") }.isFailure)
    }

    @Test fun failureAndLimitEndTheTurn() = rig {
        start("qa:fail")
        assertEquals("QA failure", next<EngineEvent.Failure>().message)
        start("qa:limit")
        val end = next<EngineEvent.TurnFinished>()
        assertEquals("failed", end.status)
        assertEquals(1_120L, end.limitReached?.resetsAt)
    }

    @Test fun lostNetworkExpiredSignInAndADeadEngineReadAsWhatTheyAre() = rig {
        fun kind(text: String) = dev.androidagent.problems.Problems.ofRun(text, "Codex").kind
        start("qa:offline")
        assertEquals(dev.androidagent.problems.ProblemKind.NETWORK, kind(next<EngineEvent.TurnFinished>().error!!))
        start("qa:signin")
        assertEquals(dev.androidagent.problems.ProblemKind.SIGN_IN, kind(next<EngineEvent.TurnFinished>().error!!))
        start("qa:died")
        val died = next<EngineEvent.Failure>()
        assertTrue(died.uncertain)
        assertEquals(dev.androidagent.problems.ProblemKind.ENGINE, kind(died.message))
    }

    @Test fun stuckTurnEndsOnlyWithItsProcess() = rig {
        start("qa:stuck")
        next<EngineEvent.TurnStarted>()
        engine.interrupt("thread", turn)
        assertNull(withTimeoutOrNull(200) { next<EngineEvent.TurnFinished>() })
        engine.endProcess("thread")
        assertTrue(next<EngineEvent.Failure>().uncertain)
    }

    @Test fun childrenStartThroughTheNormalToolAndTheirUpdatesStartNoMore() = rig {
        start("qa:children")
        val tasks = List(3) {
            val call = next<EngineEvent.ToolCall>()
            assertEquals("session_agents", call.name)
            engine.answerTool(call.requestId, ToolResult("{}"))
            call.arguments.getValue("task").jsonPrimitive.content
        }
        assertEquals(listOf("qa:slow", "qa:question", "qa:fail"), tasks)
        completes()
        start(SessionAgentUpdate.GUIDANCE + "\n\n{\"title\":\"qa:child\"}")
        assertEquals("Child update received.", reply())
        completes()
    }

    @Test fun theLastScriptLineWinsOverTextBeforeIt() = rig {
        start("Earlier in this chat:\nqa:stuck\n\nqa:fail")
        assertEquals("QA failure", next<EngineEvent.Failure>().message)
        start("hello")
        assertEquals("ok: hello", reply())
    }

    @Test fun onlyTheSeparateTestPackageCanPlayScripts() {
        assertTrue(isTestPackage("dev.androidagent.app.v1"))
        listOf("dev.androidagent.app", "dev.androidagent.app.dev", "dev.androidagent.app.v", "xdev.androidagent.app.v1").forEach {
            assertFalse(it, isTestPackage(it))
        }
    }

    @Test fun syntheticLibraryIsValidAndStable() {
        val library = syntheticLibrary(2_000_000_000_000)
        assertEquals(300, library.map { it.chat }.distinct().size)
        assertEquals(500, library.count { it.chat == BIG_CHAT })
        // tools/e2e_validation/perf_phone.py opens the chat by this id.
        assertEquals("bef02fae-c9a6-3b9e-8bec-f34a7f4f965c", BIG_CHAT)
        assertEquals(library.size, library.map { it.id }.distinct().size)
        library.chunked(ChatSyncStore.PAGE_SIZE).forEach { SyncPage(0, it).validate() }
        assertEquals(library, syntheticLibrary(2_000_000_000_000))
    }
}
