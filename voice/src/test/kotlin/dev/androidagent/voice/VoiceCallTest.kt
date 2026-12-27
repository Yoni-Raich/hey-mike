// Hey Mike. Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only
package dev.androidagent.voice

import android.Manifest
import android.app.Application
import android.content.Context
import android.media.AudioManager
import dev.androidagent.core.RealtimeAudioChunk
import dev.androidagent.core.RealtimeTransport
import dev.androidagent.core.RealtimeVoiceEngine
import dev.androidagent.core.VoiceEvent
import dev.androidagent.core.VoiceLine
import dev.androidagent.core.VoicePhase
import dev.androidagent.core.VoiceStart
import dev.androidagent.core.VoiceState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAudioTrack

/** A whole call with a scripted service and no sound. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, manifest = Config.NONE)
class VoiceCallTest {
    private class Media : RealtimeMediaSession {
        val connected = CompletableDeferred<Unit>()
        var muted = false
        var silent = false
        var audio = false
        var closed = false
        var connection: ((MediaConnection) -> Unit)? = null
        override suspend fun createOffer() = "offer"
        override suspend fun setRemoteAnswer(sdp: String) = Unit
        override suspend fun awaitConnected() = connected.await()
        override fun startAudio() { audio = true }
        override fun stopAudio() { audio = false }
        override fun setMicrophoneMuted(muted: Boolean) { this.muted = muted }
        override fun setPlaybackSuppressed(suppressed: Boolean) { silent = suppressed }
        override fun setConnectionListener(listener: ((MediaConnection) -> Unit)?) { connection = listener }
        override fun setLevelListener(listener: VoiceLevelListener?) = Unit
        override fun close() { closed = true; connected.cancel() }
    }

    private class Service(val onStart: suspend Service.() -> Unit) : RealtimeVoiceEngine {
        override val voiceState = MutableStateFlow(VoiceState())
        override val voiceEvents = MutableSharedFlow<VoiceEvent>(extraBufferCapacity = 16)
        var told: VoiceStart? = null
        var stops = 0
        override suspend fun startVoice(threadId: String, model: String?, transport: RealtimeTransport, offerSdp: String?, start: VoiceStart) {
            told = start
            onStart()
        }
        val heard = java.util.concurrent.CopyOnWriteArrayList<RealtimeAudioChunk>()
        override suspend fun appendAudio(audio: RealtimeAudioChunk) { heard += audio }
        override suspend fun appendText(text: String, role: String) = Unit
        override suspend fun appendSpeech(text: String) = Unit
        override suspend fun stopVoice() { stops++ }
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val media = Media()

    @Before fun allowTheMicrophone() { shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO) }
    @After fun end() { scope.cancel(); ShadowAudioTrack.resetTest() }

    private suspend fun call(service: Service): AndroidRealtimeVoiceController {
        val voice = AndroidRealtimeVoiceController(app, service, scope, webRtcSessionFactory = { _, _ -> media })
        service.voiceEvents.subscriptionCount.first { it > 0 }
        return voice
    }

    private fun answers() = Service {
        voiceEvents.emit(VoiceEvent.Started("t", null))
        voiceEvents.emit(VoiceEvent.SdpAnswer("t", "answer"))
    }

    private suspend fun until(done: () -> Boolean) = withTimeout(5_000) { while (!done()) delay(5) }

    private suspend fun live(): AndroidRealtimeVoiceController {
        media.connected.complete(Unit)
        return call(answers()).also { it.start("t") }
    }

    private fun focus(change: Int) =
        shadowOf(app.getSystemService(Context.AUDIO_SERVICE) as AudioManager).lastAudioFocusRequest.audioFocusRequest
            .let { request -> focusListener(request).onAudioFocusChange(change) }

    private fun focusListener(request: android.media.AudioFocusRequest) =
        android.media.AudioFocusRequest::class.java.getMethod("getOnAudioFocusChangeListener").invoke(request) as AudioManager.OnAudioFocusChangeListener

    /** What reaches the speaker over a WebSocket, as the first byte of each write. */
    private suspend fun overWebSocket(played: MutableList<Byte>): Pair<AndroidRealtimeVoiceController, Service> {
        ShadowAudioTrack.addAudioDataListener { _, data, _ -> played += data[0]; Thread.sleep(5) }
        val service = Service { voiceEvents.emit(VoiceEvent.Started("t", null)) }
        val voice = call(service)
        voice.start("t", transport = RealtimeTransport.WEBSOCKET, microphoneRate = 16_000)
        return voice to service
    }

    private fun sound(mark: Int, ms: Int) = VoiceEvent.OutputAudio("t", RealtimeAudioChunk(ByteArray(48 * ms) { mark.toByte() }, 24_000, 1))

    @Test fun anAnswerThatArrivesAtOnceIsHeardWhole() = runBlocking {
        val played = java.util.concurrent.CopyOnWriteArrayList<Byte>()
        val (voice, service) = overWebSocket(played)
        (1..60).forEach { service.voiceEvents.emit(sound(it, 40)) }
        until { played.toSet().size == 60 }
        assertEquals("in order", played.toList().sorted(), played.toList())
        until { service.heard.isNotEmpty() }
        assertEquals("the service names its microphone rate", 16_000, service.heard.first().sampleRate)
        assertTrue(service.heard.all { it.data.size <= 640 })
        voice.stop()
    }

    @Test fun speakingOverTheVoiceDropsWhatWasNotHeardYet() = runBlocking {
        val played = java.util.concurrent.CopyOnWriteArrayList<Byte>()
        val (voice, service) = overWebSocket(played)
        service.voiceEvents.emit(sound(0, 8_000)) // A long quiet part: only what plays says that Mike speaks.
        until { played.isNotEmpty() }
        delay(500)
        assertEquals("still speaking long after the last sound arrived", VoicePhase.SPEAKING, voice.state.value.phase)
        service.voiceEvents.emit(VoiceEvent.Interrupted("t"))
        service.voiceEvents.emit(sound(2, 40))
        until { 2.toByte() in played }
        assertTrue("${played.size} pieces of the old answer", played.count { it == 0.toByte() } < 150)
        assertTrue(voice.state.value.active)
        service.voiceEvents.emit(VoiceEvent.Connection("t", false))
        until { voice.state.value.message == "Reconnecting" }
        service.voiceEvents.emit(VoiceEvent.Connection("t", true))
        until { voice.state.value.message == "Listening" }
        voice.stop()
    }

    @Test fun theVoiceIsToldItsHistoryWhenTheSessionOpens() = runBlocking {
        media.connected.complete(Unit)
        val service = answers()
        val start = VoiceStart("Mike", listOf(VoiceLine(VoiceLine.USER, "hi")))
        val voice = call(service)
        voice.start("t", start = start)
        assertEquals(start, service.told)
        assertEquals(VoicePhase.LISTENING, voice.state.value.phase)
        assertTrue(media.audio)
    }

    @Test fun aRefusalBeforeTheAnswerIsSaidInItsOwnWords() = runBlocking {
        val voice = call(Service {
            voiceEvents.emit(VoiceEvent.Started("t", null))
            delay(100)
            voiceEvents.emit(VoiceEvent.Failure("You've hit your usage limit.", "t"))
        })
        val failure = runCatching { withTimeout(5_000) { voice.start("t") } }.exceptionOrNull()
        assertEquals("You've hit your usage limit.", failure?.message)
        assertEquals(VoicePhase.ERROR, voice.state.value.phase)
        assertTrue(media.closed)
    }

    @Test fun aRefusalWhileConnectingIsSaidInItsOwnWords() = runBlocking {
        val service = answers()
        val voice = call(service)
        val start = scope.async { runCatching { voice.start("t") }.exceptionOrNull() }
        delay(300)
        service.voiceEvents.emit(VoiceEvent.Closed("t", "Session expired"))
        assertEquals("Session expired", withTimeout(5_000) { start.await() }?.message)
    }

    @Test fun aPhoneCallHoldsTheVoiceAndGivesItBack() = runBlocking {
        val voice = live()
        focus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        assertTrue(media.muted && media.silent)
        assertTrue(voice.state.value.active)
        voice.setMuted(true)
        voice.setMuted(false)
        assertTrue("unmuting does not open the microphone during a hold", media.muted)
        focus(AudioManager.AUDIOFOCUS_GAIN)
        assertFalse(media.muted || media.silent)
        assertEquals("Listening", voice.state.value.message)
    }

    @Test fun theUsersOwnMuteOutlivesAHold() = runBlocking {
        val voice = live()
        voice.setMuted(true)
        focus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        focus(AudioManager.AUDIOFOCUS_GAIN)
        assertTrue(media.muted)
    }

    @Test fun losingTheSoundForGoodEndsTheCall() = runBlocking {
        val voice = live()
        focus(AudioManager.AUDIOFOCUS_LOSS)
        until { voice.state.value.phase == VoicePhase.IDLE }
        assertTrue(media.closed)
    }

    @Test fun aLostConnectionIsShownAndEndsTheCall() = runBlocking {
        val voice = live()
        media.connection!!(MediaConnection.INTERRUPTED)
        assertEquals("Reconnecting", voice.state.value.message)
        media.connection!!(MediaConnection.CONNECTED)
        assertEquals("Listening", voice.state.value.message)
        media.connection!!(MediaConnection.LOST)
        until { voice.state.value.phase == VoicePhase.ERROR }
        assertEquals("The voice connection was lost.", voice.state.value.message)
        assertTrue(media.closed)
    }
}
