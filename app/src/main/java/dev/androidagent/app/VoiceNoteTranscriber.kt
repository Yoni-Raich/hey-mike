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
import dev.androidagent.core.CodexAccountVault
import dev.androidagent.core.VoiceNotes
import dev.androidagent.enginecodex.CodexOneShotRunner
import dev.androidagent.enginecodex.ExternalChatgptTokens
import dev.androidagent.runtime.AndroidRuntimeHost
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Writes down a voice message, whichever engine its chat runs on: only the
 * phone's Codex account has a model that hears.
 *
 * It listens in one turn of its own, with nothing to act with and no saved thread, in a
 * Codex home of its own that holds a sign-in only while the turn runs.
 */
class VoiceNoteTranscriber(
    private val app: Context,
    private val signedIn: () -> Boolean,
    private val liveTokens: suspend (refresh: Boolean, previousAccountId: String?) -> ExternalChatgptTokens,
    private val accountFiles: Mutex,
) {
    private val sideHome = File(app.filesDir, "runtime/voice-messages/.codex")
    private val sideRuntime by lazy { AndroidRuntimeHost(app, sideHome) }

    /** What is said in [recording], or null when no words are. */
    suspend fun transcribe(recording: File, millis: Long): String? = accountFiles.withLock {
        check(signedIn()) { SIGN_IN }
        check(recording.isFile) { "The recording is gone." }
        val auth = File(sideHome, CodexAccountVault.AUTH_FILE)
        try {
            withContext(Dispatchers.IO) { auth.delete() }
            VoiceNotes.transcript(
                CodexOneShotRunner(sideRuntime, timeoutMs = START_MS + millis).complete(
                    instructions = VoiceNotes.INSTRUCTIONS,
                    prompt = VoiceNotes.PROMPT,
                    tokens = liveTokens(false, null),
                    refresh = { previous -> liveTokens(true, previous) },
                    audio = recording,
                ),
            )
        } finally {
            // Also after a cancel: the sign-in is here only while it is used.
            withContext(NonCancellable + Dispatchers.IO) { auth.delete() }
        }
    }

    companion object {
        const val SIGN_IN = "Sign in to Codex to send voice messages. It is what writes them down."
        private const val START_MS = 120_000L
    }
}
