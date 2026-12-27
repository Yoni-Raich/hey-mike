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

package dev.androidagent.voice

import android.content.Context
import android.media.AudioFormat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.audio.AudioDeviceModule
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** Internal boundary so the voice controller can keep WebRTC lifecycle testable. */
interface RealtimeMediaSession {
    suspend fun createOffer(): String
    suspend fun setRemoteAnswer(sdp: String)
    suspend fun awaitConnected()
    fun startAudio()
    fun stopAudio()
    /** Silence the microphone without tearing the call down. Applies before and after [startAudio]. */
    fun setMicrophoneMuted(muted: Boolean)
    /** Drop current playback while microphone and media clock stay live. */
    fun setPlaybackSuppressed(suppressed: Boolean)
    /** Told when the connection breaks, comes back or is gone, once [awaitConnected] returned; `null` stops it. */
    fun setConnectionListener(listener: ((MediaConnection) -> Unit)?) = Unit
    /** Microphone and playback loudness while audio runs; `null` stops reporting. */
    fun setLevelListener(listener: VoiceLevelListener?)
    /**
     * Experiment: what the service reported and what happened to the camera
     * track, for the chat note. Null when there is nothing to report.
     */
    fun experimentStatus(): String? = null
    fun close()
}

/**
 * Native WebRTC media for Codex realtime.
 *
 * The Java audio device module owns Android microphone capture and speaker
 * playback. The controller still owns permission, foreground-service state,
 * audio focus, and the session stop boundary.
 */
internal class WebRtcRealtimeAudioSession(
    context: Context,
    /** Experiment (exp/gpt-live-1-2): also offer the back camera as a send-only video track. */
    private val camera: Boolean = false,
) : RealtimeMediaSession {
    private val app = context.applicationContext
    private val closed = AtomicBoolean(false)
    private val iceGathered = CompletableDeferred<Unit>()
    private val iceCandidate = CompletableDeferred<Unit>()
    private val connected = CompletableDeferred<Unit>()

    @Volatile private var levelListener: VoiceLevelListener? = null
    @Volatile private var connectionListener: ((MediaConnection) -> Unit)? = null
    @Volatile private var microphoneMuted = false
    @Volatile private var audioStarted = false
    @Volatile private var playbackSuppressed = false

    private val audioDeviceModule: AudioDeviceModule
    private val factory: PeerConnectionFactory
    private val audioSource: org.webrtc.AudioSource
    private val localAudioTrack: AudioTrack
    private val dataChannel: DataChannel
    private val peer: PeerConnection
    private val video: CameraFeed?
    @Volatile private var videoAnswer: RealtimeVideoAnswer? = null
    private val probe = ServiceEventProbe()

    init {
        initializeWebRtc(app)
        audioDeviceModule = JavaAudioDeviceModule.builder(app)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .setSamplesReadyCallback { samples -> reportLevel(VoiceLevelSource.INPUT, samples) }
            .setPlaybackSamplesReadyCallback { samples -> reportLevel(VoiceLevelSource.OUTPUT, samples) }
            .createAudioDeviceModule()
        val egl = if (camera) EglBase.create() else null
        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioDeviceModule)
            .also { builder ->
                if (egl != null) {
                    builder.setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
                    builder.setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
                }
            }
            .createPeerConnectionFactory()
        audioSource = factory.createAudioSource(MediaConstraints())
        localAudioTrack = factory.createAudioTrack("codex-local-audio", audioSource)
        localAudioTrack.setEnabled(false)

        val configuration = PeerConnection.RTCConfiguration(emptyList())
            .also { it.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN }
        peer = checkNotNull(factory.createPeerConnection(configuration, newObserver())) {
            "WebRTC could not create a peer connection."
        }
        checkNotNull(peer.addTrack(localAudioTrack, listOf("codex-audio"))) {
            "WebRTC could not add the microphone track."
        }
        video = egl?.let { context -> runCatching { CameraFeed.open(app, factory, context) }.getOrElse { context.release(); null } }
        video?.track?.let { track ->
            // Send-only: the service never sends us video.
            peer.addTransceiver(
                track,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY, listOf("codex-video")),
            )
        }
        dataChannel = checkNotNull(peer.createDataChannel("oai-events", DataChannel.Init())) {
            "WebRTC could not create the realtime events channel."
        }
        // Experiment: read what the service says about its session. Nothing else uses this channel here.
        dataChannel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit
            override fun onStateChange() = Unit
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (buffer.binary) return
                val bytes = ByteArray(buffer.data.remaining()).also { buffer.data.get(it) }
                probe.record(String(bytes, Charsets.UTF_8))
            }
        })
    }

    override suspend fun createOffer(): String {
        checkOpen()
        val offer = suspendCancellableCoroutine<SessionDescription> { continuation ->
            peer.createOffer(object : SdpObserver {
                override fun onCreateSuccess(description: SessionDescription) {
                    continuation.resume(description)
                }

                override fun onSetSuccess() = Unit

                override fun onCreateFailure(error: String) {
                    continuation.resumeWithException(
                        IllegalStateException("WebRTC could not create an offer: $error")
                    )
                }

                override fun onSetFailure(error: String) = Unit
            }, MediaConstraints())
        }

        suspendCancellableCoroutine<Unit> { continuation ->
            peer.setLocalDescription(object : SdpObserver {
                override fun onCreateSuccess(description: SessionDescription) = Unit

                override fun onSetSuccess() {
                    continuation.resume(Unit)
                }

                override fun onCreateFailure(error: String) = Unit

                override fun onSetFailure(error: String) {
                    continuation.resumeWithException(
                        IllegalStateException("WebRTC could not set the local offer: $error")
                    )
                }
            }, offer)
        }

        if (peer.iceGatheringState() != PeerConnection.IceGatheringState.COMPLETE) {
            awaitLocalCandidates(iceCandidate, iceGathered)
        }
        return checkNotNull(peer.localDescription?.description?.takeIf { it.isNotBlank() }) {
            "WebRTC did not produce a local SDP offer."
        }
    }

    override suspend fun setRemoteAnswer(sdp: String) {
        checkOpen()
        require(sdp.isNotBlank()) { "WebRTC SDP answer is empty." }
        suspendCancellableCoroutine<Unit> { continuation ->
            peer.setRemoteDescription(object : SdpObserver {
                override fun onCreateSuccess(description: SessionDescription) = Unit

                override fun onSetSuccess() {
                    continuation.resume(Unit)
                }

                override fun onCreateFailure(error: String) = Unit

                override fun onSetFailure(error: String) {
                    continuation.resumeWithException(
                        IllegalStateException("WebRTC could not set the remote answer: $error")
                    )
                }
            }, SessionDescription(SessionDescription.Type.ANSWER, sdp))
        }
        if (camera) videoAnswer = RealtimeVideoAnswer.of(sdp)
    }

    override suspend fun awaitConnected() {
        checkOpen()
        withTimeout(CONNECTION_TIMEOUT_MS) { connected.await() }
    }

    override fun startAudio() {
        checkOpen()
        audioStarted = true
        audioDeviceModule.setMicrophoneMute(microphoneMuted)
        audioDeviceModule.setSpeakerMute(playbackSuppressed)
        // ADM replaces muted microphone samples with zeros. Keep the live track
        // running: disabling it also stalls speakable backend updates until unmute.
        localAudioTrack.setEnabled(true)
        // The camera turns on only once the call is live, and only if the service takes video.
        if (videoAnswer == RealtimeVideoAnswer.ACCEPTED) video?.start()
    }

    override fun stopAudio() {
        if (closed.get()) return
        audioStarted = false
        audioDeviceModule.setMicrophoneMute(true)
        audioDeviceModule.setSpeakerMute(true)
        localAudioTrack.setEnabled(false)
        video?.stop()
    }

    override fun setMicrophoneMuted(muted: Boolean) {
        microphoneMuted = muted
        if (closed.get() || !audioStarted) return
        audioDeviceModule.setMicrophoneMute(muted)
        // Mute the samples, not the media clock. Stop/close still disable the track.
        localAudioTrack.setEnabled(true)
    }

    override fun setLevelListener(listener: VoiceLevelListener?) {
        levelListener = listener
    }

    override fun setConnectionListener(listener: ((MediaConnection) -> Unit)?) {
        connectionListener = listener
    }

    override fun setPlaybackSuppressed(suppressed: Boolean) {
        playbackSuppressed = suppressed
        if (!closed.get() && audioStarted) audioDeviceModule.setSpeakerMute(suppressed)
    }

    override fun experimentStatus(): String {
        val service = probe.summary()
        if (!camera) return service
        val feed = video ?: return "$service; camera: WebRTC could not open one"
        if (feed.track == null) return "$service; camera not offered: ${feed.status}"
        val answer = videoAnswer?.note ?: "no answer yet"
        return "$service; camera offered, $answer; ${feed.status}"
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        levelListener = null
        connectionListener = null
        audioStarted = false
        connected.cancel()
        iceGathered.cancel()
        iceCandidate.cancel()
        runCatching { audioDeviceModule.setMicrophoneMute(true) }
        runCatching { audioDeviceModule.setSpeakerMute(true) }
        runCatching { dataChannel.unregisterObserver() }
        runCatching { dataChannel.close() }
        runCatching { localAudioTrack.setEnabled(false) }
        runCatching { video?.stop() }
        runCatching { peer.close() }
        runCatching { peer.dispose() }
        runCatching { video?.dispose() }
        runCatching { localAudioTrack.dispose() }
        runCatching { audioSource.dispose() }
        runCatching { audioDeviceModule.release() }
        runCatching { factory.dispose() }
    }

    // Runs on WebRTC's record and playout threads, every 10 ms while audio runs.
    private fun reportLevel(source: VoiceLevelSource, samples: JavaAudioDeviceModule.AudioSamples) {
        val listener = levelListener ?: return
        if (!audioStarted || samples.audioFormat != AudioFormat.ENCODING_PCM_16BIT) return
        listener.onLevel(source, VoiceLevelMeter.level(samples.data))
    }

    private fun checkOpen() {
        check(!closed.get()) { "WebRTC voice session is closed." }
    }

    private fun newObserver(): PeerConnection.Observer = object : PeerConnection.Observer {
        override fun onSignalingChange(newState: PeerConnection.SignalingState) = Unit

        override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState) {
            if (connected.isCompleted) {
                when (newState) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> MediaConnection.CONNECTED
                    PeerConnection.IceConnectionState.DISCONNECTED -> MediaConnection.INTERRUPTED
                    PeerConnection.IceConnectionState.FAILED -> MediaConnection.LOST
                    else -> null
                }?.let { connectionListener?.invoke(it) }
                return
            }
            when (newState) {
                PeerConnection.IceConnectionState.CONNECTED,
                PeerConnection.IceConnectionState.COMPLETED -> connected.complete(Unit)
                PeerConnection.IceConnectionState.FAILED -> connected.completeExceptionally(
                    IllegalStateException("WebRTC ICE negotiation failed.")
                )
                else -> Unit
            }
        }

        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

        override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState) {
            if (newState == PeerConnection.IceGatheringState.COMPLETE) iceGathered.complete(Unit)
        }

        override fun onIceCandidate(candidate: IceCandidate) { iceCandidate.complete(Unit) }

        override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) = Unit

        override fun onAddStream(stream: MediaStream) {
            stream.audioTracks.forEach { it.setEnabled(true) }
        }

        override fun onRemoveStream(stream: MediaStream) = Unit

        override fun onDataChannel(channel: DataChannel) {
            // The client-created oai-events channel is used by the upstream
            // realtime service. App-server sideband events remain on JSON-RPC.
        }

        override fun onRenegotiationNeeded() = Unit

        override fun onAddTrack(receiver: RtpReceiver, mediaStreams: Array<MediaStream>) {
            (receiver.track() as? AudioTrack)?.setEnabled(true)
        }
    }

    private companion object {
        private const val CONNECTION_TIMEOUT_MS = 30_000L
        private val INITIALIZATION_LOCK = Any()
        private var initialized = false

        private fun initializeWebRtc(context: Context) {
            synchronized(INITIALIZATION_LOCK) {
                if (!initialized) {
                    PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions.builder(context)
                            .createInitializationOptions()
                    )
                    initialized = true
                }
            }
        }
    }
}
