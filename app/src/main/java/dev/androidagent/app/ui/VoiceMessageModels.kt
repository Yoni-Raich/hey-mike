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

package dev.androidagent.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import dev.androidagent.uilogic.RecordingMeter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the voice button and the recording panel do. The same object for as long as the screen lives. */
interface RecordingControls {
    val meter: StateFlow<RecordingMeter>
    /** Record for the open chat. False when nothing was started; the reason is on the screen then. */
    fun start(): Boolean
    /** The finger let go: the message is sent. False when it was too short to be one. */
    fun release(): Boolean
    /** Go on without the finger. */
    fun lock()
    fun cancel()
    fun pause()
    fun resume()
    fun send()
    /** The touch was taken away: pause, and send nothing. */
    fun interrupt()
    /** Write a message down again after it failed. */
    fun retry(id: String)
    /** Send the recording of a message whose run failed as a new message. */
    fun sendAgain(chat: String, path: String) {}
    /** Delete a message that is not in its chat yet. */
    fun discard(id: String)

    object None : RecordingControls {
        override val meter = MutableStateFlow(RecordingMeter())
        override fun start() = false
        override fun release() = true
        override fun lock() {}
        override fun cancel() {}
        override fun pause() {}
        override fun resume() {}
        override fun send() {}
        override fun interrupt() {}
        override fun retry(id: String) {}
        override fun discard(id: String) {}
    }
}

/** The voice message that plays, or is paused, now. [length] is 0 until the file was opened. */
data class VoicePlayback(val path: String, val playing: Boolean, val millis: Long = 0, val length: Long = 0) {
    val part: Float get() = if (length > 0) (millis.toFloat() / length).coerceIn(0f, 1f) else 0f
}

interface VoicePlayer {
    val now: StateFlow<VoicePlayback?>
    /** Play [path], or pause it when it plays. */
    fun toggle(path: String)
    /** Go to [part], 0 to 1, of [path] when it is the one that is open. */
    fun seek(path: String, part: Float)
    fun pause()

    object None : VoicePlayer {
        override val now = MutableStateFlow<VoicePlayback?>(null)
        override fun toggle(path: String) {}
        override fun seek(path: String, part: Float) {}
        override fun pause() {}
    }
}

val LocalVoicePlayer = staticCompositionLocalOf<VoicePlayer> { VoicePlayer.None }
