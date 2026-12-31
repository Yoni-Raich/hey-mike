// Hey Mike. Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only
package dev.androidagent.app

import android.content.Context
import dev.androidagent.remote.SecretBox
import dev.androidagent.voice.GeminiLiveVoice
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** [ON]: calls use Gemini's voice. [OFF]: the key is kept and calls use ChatGPT's. */
enum class GeminiVoiceStatus { EMPTY, OFF, ON, UNREADABLE }

/** The user's own Gemini key and whether calls use it, encrypted on this phone and left out of backups. */
class GeminiVoiceStore(context: Context, private val box: SecretBox = KeystoreSecretBox("hey_mike_gemini_voice")) {
    private val file = File(context.noBackupFilesDir, "gemini-voice.bin")
    @Volatile private var key: String? = null
    private val state = MutableStateFlow(load())
    val status = state.asStateFlow()
    val on: Boolean get() = state.value == GeminiVoiceStatus.ON

    /** The key while Gemini is the chosen voice, or null. */
    fun active(): String? = key.takeIf { on }

    /** The saved key regardless of whether Gemini is the active call voice, for explicit user-started tests. */
    fun savedKeyOrNull(): String? = key

    private fun load(): GeminiVoiceStatus = try {
        val bytes = box.open(file.readBytes())
        val saved = bytes.decodeToString(startIndex = 1)
        check(GeminiLiveVoice.usable(saved))
        key = saved
        if (bytes.first() == 1.toByte()) GeminiVoiceStatus.ON else GeminiVoiceStatus.OFF
    } catch (_: Exception) {
        if (file.exists()) GeminiVoiceStatus.UNREADABLE else GeminiVoiceStatus.EMPTY
    }

    @Synchronized fun save(input: String, on: Boolean) {
        val value = input.trim()
        // The message never holds the key.
        require(GeminiLiveVoice.usable(value)) { GeminiLiveVoice.BAD_KEY }
        val stage = Files.createTempFile(file.parentFile!!.toPath(), "gemini-", ".tmp")
        try {
            Files.write(stage, box.seal(byteArrayOf(if (on) 1 else 0) + value.encodeToByteArray()))
            Files.move(stage, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(stage)
        }
        key = value
        state.value = if (on) GeminiVoiceStatus.ON else GeminiVoiceStatus.OFF
    }

    @Synchronized fun choose(on: Boolean) = save(checkNotNull(key) { GeminiLiveVoice.NO_KEY }, on)

    @Synchronized fun remove() {
        file.delete()
        check(!file.exists())
        key = null
        state.value = GeminiVoiceStatus.EMPTY
    }
}
