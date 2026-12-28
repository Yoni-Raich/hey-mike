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

package dev.androidagent.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import dev.androidagent.app.ui.VoicePlayback
import dev.androidagent.app.ui.VoicePlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Plays one voice message at a time. For the main thread. */
internal class AndroidVoicePlayer(app: Context, private val scope: CoroutineScope, private val onProblem: (String) -> Unit) : VoicePlayer {
    private val audio = app.getSystemService(AudioManager::class.java)
    private val state = MutableStateFlow<VoicePlayback?>(null)
    override val now = state.asStateFlow()
    private var player: MediaPlayer? = null
    private var ready = false
    private var following: Job? = null
    private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(sound)
        .setOnAudioFocusChangeListener { change -> if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause() }
        .build()

    override fun toggle(path: String) {
        val playing = state.value
        when {
            playing?.path != path -> open(path)
            playing.playing -> pause()
            else -> play()
        }
    }

    override fun seek(path: String, part: Float) {
        val playing = state.value?.takeIf { it.path == path && it.length > 0 } ?: return
        val to = (playing.length * part.coerceIn(0f, 1f)).toLong()
        if (ready) player?.seekTo(to, MediaPlayer.SEEK_CLOSEST)
        state.value = playing.copy(millis = to)
    }

    override fun pause() {
        following?.cancel()
        audio.abandonAudioFocusRequest(focus)
        val playing = state.value ?: return
        if (ready) runCatching { player?.pause() }
        state.value = playing.copy(playing = false)
    }

    private fun open(path: String) {
        close()
        state.value = VoicePlayback(path, playing = true)
        val made = MediaPlayer()
        player = made
        made.setAudioAttributes(sound)
        made.setOnPreparedListener { if (player === it) opened(it) }
        made.setOnCompletionListener { if (player === it) ended() }
        made.setOnErrorListener { broken, _, _ -> if (player === broken) failed(); true }
        runCatching { made.setDataSource(path); made.prepareAsync() }.onFailure { failed() }
    }

    private fun opened(made: MediaPlayer) {
        ready = true
        val asked = state.value ?: return
        state.value = asked.copy(length = made.duration.toLong().coerceAtLeast(0))
        if (asked.playing) play()
    }

    private fun play() {
        val made = player?.takeIf { ready } ?: return
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { pause(); return }
        made.start()
        state.value = state.value?.copy(playing = true)
        following?.cancel()
        following = scope.launch {
            while (true) {
                delay(40)
                state.value = state.value?.copy(millis = made.currentPosition.toLong())
            }
        }
    }

    private fun ended() {
        pause()
        if (ready) player?.seekTo(0L, MediaPlayer.SEEK_CLOSEST)
        state.value = state.value?.copy(millis = 0)
    }

    private fun failed() {
        close()
        onProblem("This recording could not be played.")
    }

    private fun close() {
        following?.cancel()
        audio.abandonAudioFocusRequest(focus)
        player?.release()
        player = null
        ready = false
        state.value = null
    }
}
