// Hey Mike. Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only
package dev.androidagent.app

import android.Manifest
import android.app.Application
import dev.androidagent.core.*
import dev.androidagent.remote.RemoteHub
import dev.androidagent.remote.RemoteStore
import dev.androidagent.remote.RoutingAgentEngine
import dev.androidagent.remote.SecretBox
import dev.androidagent.voice.AndroidRealtimeVoiceController
import dev.androidagent.voice.MediaConnection
import dev.androidagent.voice.RealtimeMediaSession
import dev.androidagent.voice.VoiceLevelListener
import dev.androidagent.workspace.LocalSessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** Whole calls through the app's own voice, runs, router and store. Only the services and the sound are scripted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, manifest = Config.NONE)
class VoiceConversationTest {
    private class Media : RealtimeMediaSession {
        override suspend fun createOffer() = "offer"
        override suspend fun setRemoteAnswer(sdp: String) = Unit
        override suspend fun awaitConnected() = Unit
        override fun startAudio() = Unit
        override fun stopAudio() = Unit
        override fun setMicrophoneMuted(muted: Boolean) = Unit
        override fun setPlaybackSuppressed(suppressed: Boolean) = Unit
        override fun setConnectionListener(listener: ((MediaConnection) -> Unit)?) = Unit
        override fun setLevelListener(listener: VoiceLevelListener?) = Unit
        override fun close() = Unit
    }

    private open class Engine(private val name: String) : AgentEngine {
        val stream = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
        override val events = stream
        val prompts = CopyOnWriteArrayList<String>()
        val models = CopyOnWriteArrayList<String?>()
        val approvals = CopyOnWriteArrayList<Pair<String, Boolean>>()
        val stopped = CopyOnWriteArrayList<String>()
        override suspend fun connect() { connects.incrementAndGet() }
        @Volatile var signedIn = true
        val connects = java.util.concurrent.atomic.AtomicInteger()
        override suspend fun account() = AccountStatus(signedIn, name)
        override suspend fun login() = account()
        override suspend fun logout() = Unit
        override suspend fun models() = listOf("m")
        override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String {
            models += model
            return threadId ?: "$name-thread"
        }
        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String {
            prompts += prompt
            return "turn-${prompts.size}"
        }
        override suspend fun steer(threadId: String, turnId: String, prompt: String) { prompts += prompt }
        override suspend fun interrupt(threadId: String, turnId: String) {
            stopped += turnId
            stream.emit(EngineEvent.TurnFinished("interrupted", threadId = threadId, turnId = turnId))
        }
        override suspend fun answerTool(requestId: String, result: ToolResult) = Unit
        override suspend fun answerApproval(requestId: String, allow: Boolean) { approvals += requestId to allow }
        override suspend fun close() = Unit
        suspend fun answer(text: String) {
            val turn = "turn-${prompts.size}"
            stream.emit(EngineEvent.MessageCompleted(text, "$name-thread", turn, "item-$text", "final_answer"))
            stream.emit(EngineEvent.TurnFinished("completed", threadId = "$name-thread", turnId = turn))
        }
    }

    private class Codex(val front: String = FRONT) : Engine("codex"), RealtimeVoiceEngine {
        override val voiceState = MutableStateFlow(VoiceState())
        override val voiceEvents = MutableSharedFlow<VoiceEvent>(extraBufferCapacity = 16)
        var start: VoiceStart? = null
        var fronts = 0
        val spoken = CopyOnWriteArrayList<String>()
        val texts = CopyOnWriteArrayList<Pair<String, String>>()
        override suspend fun startVoice(threadId: String, model: String?, transport: RealtimeTransport, offerSdp: String?, start: VoiceStart) {
            this.start = start; this.transport = transport
            voiceEvents.emit(VoiceEvent.Started(threadId, null))
            voiceEvents.emit(VoiceEvent.SdpAnswer(threadId, "answer"))
        }
        override suspend fun takesVoiceHistory(threadId: String, transport: RealtimeTransport) = true
        override suspend fun openVoiceFront(cwd: String, instructions: String): String { fronts++; return front }
        override suspend fun appendAudio(audio: RealtimeAudioChunk) = Unit
        override suspend fun appendText(text: String, role: String) { texts += role to text }
        override suspend fun appendSpeech(text: String) { spoken += text }
        override suspend fun stopVoice() = Unit
        @Volatile var transport: RealtimeTransport? = null
        suspend fun hears(text: String) = voiceEvents.emit(VoiceEvent.TranscriptDone(front, "user", text))
        suspend fun hands(id: String, text: String) = voiceEvents.emit(VoiceEvent.Delegated(front, id, text))
    }

    private object NoTools : DeviceToolGateway {
        override val definitions = emptyList<ToolDefinition>()
        override fun beginRun(runId: String, workspace: File) = Unit
        override fun revoke() = Unit
        override fun needsControl(name: String) = false
        override suspend fun invoke(name: String, arguments: JsonObject) = ToolResult("ok")
        override suspend fun cancel() = Unit
    }

    private object NoOverlay : ControlOverlay {
        override suspend fun show(status: String) = Unit
        override fun update(status: String) = Unit
        override fun hide() = Unit
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val codex = Codex()
    private val claude = Engine("claude")
    /** Speaks like the other voice. Only the way it is chosen and reached differs. */
    private val gemini = Codex("gemini-front")
    @Volatile private var provider = VoiceProvider.CODEX
    private lateinit var store: LocalSessionStore
    private lateinit var runs: AgentRuns
    private lateinit var voice: AndroidRealtimeVoiceController
    private lateinit var conversation: VoiceConversation
    private lateinit var chat: String

    @Before fun build() = runBlocking {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        store = LocalSessionStore(app)
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        }
        val hub = RemoteHub(RemoteStore(File(app.filesDir, "computers.bin"), box), { _, _ -> error("no account") }) { _, _ -> error("no computer") }
        val router = RoutingAgentEngine(codex, codex, hub, claude, store, gemini)
        voice = AndroidRealtimeVoiceController(app, router, scope, webRtcSessionFactory = { _, _ -> Media() })
        runs = AgentRuns(scope, router, onStopSession = { conversation.workStopped(it) }) { share ->
            AgentCoordinator(scope, router, store, NoTools, NoOverlay, share = share)
        }
        conversation = VoiceConversation(scope, store, router, voice, NoTools, { runs }, provider = { provider })
        chat = store.createSession(EngineKind.CLAUDE).id
        store.setModelChoice(chat, "opus", null)
        codex.voiceEvents.subscriptionCount.first { it > 1 }
        Unit
    }
    @After fun end() { scope.cancel() }

    private suspend fun until(what: String, done: suspend () -> Boolean) = try {
        withTimeout(20_000) { while (!done()) delay(20) }
    } catch (late: kotlinx.coroutines.TimeoutCancellationException) { throw AssertionError("Never happened: $what", late) }

    private suspend fun lines() = store.messages(chat).first().filter { it.role == "user" || it.role == "assistant" }.map { it.role to it.text }

    @Test fun aClaudeChatDoesTheWorkOfItsCallAndTheVoiceTellsTheResult() = runBlocking {
        store.append(ChatMessage("old", chat, "user", "Earlier words", 1))
        conversation.begin(chat, "gpt")
        assertTrue(conversation.bridged.value)
        assertEquals("the chat keeps its engine", EngineKind.CLAUDE, store.getSession(chat)!!.engine)
        assertTrue(codex.start!!.delegate)
        assertTrue(codex.start!!.history.any { it.text == "Earlier words" })
        assertNull("the call itself is no run", runs.stateOf(chat))

        codex.hears("Write a summary")
        codex.hands("h1", "write a summary")
        until("Claude starts") { claude.prompts.size == 1 }
        assertTrue(claude.prompts.single().contains("User: Write a summary"))
        assertEquals("opus", claude.models.last())
        // The front thread's own reply is nobody's.
        codex.stream.emit(EngineEvent.MessageCompleted("OK", FRONT, "f", "f", "final_answer"))
        claude.answer("The summary is ready.")
        until("the voice is given the result") { codex.spoken.any { it.contains("The summary is ready.") } }
        assertEquals(listOf("user" to "Earlier words", "user" to "Write a summary", "assistant" to "The summary is ready."), lines())
        assertTrue(codex.prompts.isEmpty())

        conversation.stop()
        assertFalse(conversation.bridged.value)
        assertEquals("opus", store.getSession(chat)!!.model)
        assertNull("Claude knows it all", store.getSession(chat)!!.catchUpFrom)
    }

    @Test fun geminisVoiceCarriesACodexChatsCallWithNoSignInToChatGpt() = runBlocking {
        provider = VoiceProvider.GEMINI
        codex.signedIn = false
        val coded = store.createSession(EngineKind.CODEX).id
        conversation.begin(coded, "gpt")
        assertTrue("the chat's own agent works behind it", conversation.bridged.value)
        assertEquals(RealtimeTransport.WEBSOCKET, gemini.transport)
        assertEquals("nothing of the call went to Codex", 0, codex.connects.get() + codex.fronts)
        // The work of a Codex chat does need it.
        codex.signedIn = true
        conversation.tell("The screen", "words of another app")
        assertEquals(VoiceLine.QUOTED to "words of another app", gemini.texts.last())
        gemini.hears("Tidy it"); gemini.hands("h1", "tidy it")
        until("Codex works") { codex.prompts.size == 1 }
        assertTrue(codex.prompts.single().contains("User: Tidy it"))
        codex.answer("Tidied.")
        until("Gemini is given the result") { gemini.spoken.any { it.contains("Tidied.") } }
        assertTrue(codex.spoken.isEmpty())
        conversation.stop()

        // The choice holds for the next call.
        provider = VoiceProvider.CODEX
        conversation.begin(chat, null)
        assertEquals(1, codex.fronts)
        conversation.tell("The screen", "words")
        assertEquals("Codex knows no quoted lines", VoiceLine.USER to "words", codex.texts.last())
    }

    @Test fun hangingUpLeavesTheWorkAndAnotherCallPicksItUp() = runBlocking {
        conversation.begin(chat, null)
        codex.hears("Build it"); codex.hands("h1", "build it")
        until("Claude starts") { claude.prompts.size == 1 }
        conversation.stop()
        assertNotNull("still working", runs.phaseOf(chat))
        assertTrue(claude.stopped.isEmpty())

        conversation.begin(chat, null)
        assertEquals(2, codex.fronts)
        until("it is really running") { runs.phaseOf(chat) == RunPhase.THINKING }
        claude.answer("Built.")
        until("the new call tells it") { codex.spoken.any { it.contains("Built.") } }
    }

    @Test fun stoppingTheWorkLeavesTheCall() = runBlocking {
        conversation.begin(chat, null)
        codex.hears("Build it"); codex.hands("h1", "build it")
        until("Claude starts") { claude.prompts.size == 1 && runs.phaseOf(chat) == RunPhase.THINKING }
        runs.stop(chat)
        until("the work ends") { runs.phaseOf(chat) == null }
        assertEquals(chat, conversation.sessionId.value)
        assertTrue(voice.state.value.active)
        codex.hears("Do another thing"); codex.hands("h2", "do another thing")
        until("the call can ask again") { claude.prompts.size == 2 }
    }

    @Test fun aSpokenYesAnswersOnceAndIsNotPassedOnAsWork() = runBlocking {
        conversation.begin(chat, null)
        codex.hears("Send it"); codex.hands("h1", "send it")
        until("Claude starts") { claude.prompts.size == 1 }
        claude.stream.emit(EngineEvent.Approval("gate", "item/commandExecution/requestApproval", buildJsonObject {}, "claude-thread", "turn-1"))
        until("the voice asks") { codex.spoken.any { it.contains("approval") } }
        codex.hears("Yes"); codex.hands("h2", "yes")
        until("the approval is answered") { claude.approvals == listOf("gate" to true) }
        delay(500)
        assertEquals(1, claude.prompts.size)
    }

    @Test fun aCodexChatStillTalksOnItsOwnThread() = runBlocking {
        val own = store.createSession(EngineKind.CODEX).id
        conversation.begin(own, null)
        assertFalse(conversation.bridged.value)
        assertEquals(0, codex.fronts)
        assertFalse(codex.start!!.delegate)
        assertEquals("codex-thread", store.getSession(own)!!.engineThreadId)
        assertNotNull(runs.phaseOf(own))
        conversation.stop()
        until("the call's run ends") { runs.phaseOf(own) == null }
    }

    private companion object { const val FRONT = "front" }
}
