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

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.EglBase
import org.webrtc.PeerConnectionFactory
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Experiment (exp/gpt-live-1-2): the back camera as a WebRTC video track.
 *
 * Nothing is recorded or kept: frames go only to the peer connection. The
 * camera opens on [start], after the service accepted video, and closes on
 * [stop]. Android lets the app use the camera only while it is on screen,
 * because the voice service is not a camera foreground service.
 */
internal class CameraFeed private constructor(
    private val egl: EglBase,
    private val capturer: CameraVideoCapturer?,
    private val helper: SurfaceTextureHelper?,
    private val source: VideoSource?,
    val track: VideoTrack?,
    initialStatus: String,
) {
    private val running = AtomicBoolean(false)
    @Volatile var status: String = initialStatus
        private set

    fun start() {
        val camera = capturer ?: return
        if (!running.compareAndSet(false, true)) return
        runCatching { camera.startCapture(WIDTH, HEIGHT, FPS) }
            .onSuccess { status = "camera starting" }
            .onFailure { status = "camera could not start: ${it.message}"; running.set(false) }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { capturer?.stopCapture() }
    }

    fun dispose() {
        stop()
        runCatching { capturer?.dispose() }
        runCatching { track?.dispose() }
        runCatching { source?.dispose() }
        runCatching { helper?.dispose() }
        runCatching { egl.release() }
    }

    private val events = object : CameraVideoCapturer.CameraEventsHandler {
        override fun onCameraError(error: String) { status = "camera error: $error" }
        override fun onCameraDisconnected() { status = "camera disconnected" }
        override fun onCameraFreezed(error: String) { status = "camera froze: $error" }
        override fun onCameraOpening(name: String) { status = "camera opening" }
        override fun onFirstFrameAvailable() { status = "camera sending frames" }
        override fun onCameraClosed() = Unit
    }

    companion object {
        private const val WIDTH = 640
        private const val HEIGHT = 480
        private const val FPS = 15

        /** Prepare the track; the camera itself stays closed until [start]. */
        fun open(context: Context, factory: PeerConnectionFactory, egl: EglBase): CameraFeed {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) return CameraFeed(egl, null, null, null, null, "camera permission is off")
            val enumerator = Camera2Enumerator(context)
            val name = enumerator.deviceNames.firstOrNull { enumerator.isBackFacing(it) }
                ?: enumerator.deviceNames.firstOrNull()
                ?: return CameraFeed(egl, null, null, null, null, "no camera found")
            val holder = arrayOfNulls<CameraFeed>(1)
            val handler = object : CameraVideoCapturer.CameraEventsHandler {
                override fun onCameraError(error: String) { holder[0]?.events?.onCameraError(error) }
                override fun onCameraDisconnected() { holder[0]?.events?.onCameraDisconnected() }
                override fun onCameraFreezed(error: String) { holder[0]?.events?.onCameraFreezed(error) }
                override fun onCameraOpening(name: String) { holder[0]?.events?.onCameraOpening(name) }
                override fun onFirstFrameAvailable() { holder[0]?.events?.onFirstFrameAvailable() }
                override fun onCameraClosed() = Unit
            }
            val capturer = enumerator.createCapturer(name, handler)
                ?: return CameraFeed(egl, null, null, null, null, "camera could not be opened")
            val helper = SurfaceTextureHelper.create("mike-voice-camera", egl.eglBaseContext)
            val source = factory.createVideoSource(capturer.isScreencast)
            capturer.initialize(helper, context, source.capturerObserver)
            val track = factory.createVideoTrack("codex-local-video", source)
            return CameraFeed(egl, capturer, helper, source, track, "camera ready, not started")
                .also { holder[0] = it }
        }
    }
}
