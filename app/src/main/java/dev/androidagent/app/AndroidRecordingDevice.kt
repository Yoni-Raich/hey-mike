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
import android.media.MediaRecorder
import android.os.Build
import dev.androidagent.uilogic.RecordingDevice
import java.io.File

/**
 * The phone's microphone into an .m4a file: small, playable everywhere, and one
 * of the kinds the model that listens takes. Other sound is silent meanwhile;
 * [onLost] is called when something with more right to the microphone, such as
 * a phone call, takes over.
 */
internal class AndroidRecordingDevice(private val app: Context, private val onLost: () -> Unit) : RecordingDevice {
    private val audio = app.getSystemService(AudioManager::class.java)
    private var recorder: MediaRecorder? = null
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setOnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) onLost()
        }
        .build()

    override fun start(file: File) {
        abort()
        @Suppress("DEPRECATION") // The only constructor below Android 12.
        val made = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(app) else MediaRecorder()
        recorder = made
        try {
            made.setAudioSource(MediaRecorder.AudioSource.MIC)
            made.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            made.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            made.setAudioChannels(1)
            made.setAudioSamplingRate(24_000)
            made.setAudioEncodingBitRate(48_000)
            made.setOutputFile(file.absolutePath)
            made.prepare()
            // Refused during a phone call, which has the microphone too.
            check(audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { "Another app is using the sound." }
            made.start()
        } catch (failure: Exception) {
            abort()
            throw failure
        }
    }

    override fun pause() {
        recorder?.pause()
        audio.abandonAudioFocusRequest(focus)
    }

    override fun resume() {
        check(audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { "Another app is using the sound." }
        checkNotNull(recorder).resume()
    }

    override fun amplitude(): Int = recorder?.maxAmplitude ?: 0

    override fun finish() {
        try { checkNotNull(recorder).stop() } finally { abort() }
    }

    override fun abort() {
        audio.abandonAudioFocusRequest(focus)
        recorder?.release()
        recorder = null
    }
}
