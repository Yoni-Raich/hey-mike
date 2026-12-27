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

import android.app.Application
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class VoiceNoteTranscriberTest {
    @Test
    fun aMessageDeletedWhileItIsWrittenDownLeavesNoSignInAndNoLock() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val auth = File(app.filesDir, "runtime/voice-messages/.codex/auth.json")
        val recording = File(app.cacheDir, "note.m4a").apply { writeText("sound") }
        val listening = CompletableDeferred<Unit>()
        val accountFiles = Mutex()
        val transcriber = VoiceNoteTranscriber(
            app,
            signedIn = { true },
            liveTokens = { _, _ ->
                auth.parentFile!!.mkdirs()
                auth.writeText("sign-in")
                listening.complete(Unit)
                awaitCancellation()
            },
            accountFiles = accountFiles,
        )

        val work = launch { transcriber.transcribe(recording, 1_000) }
        withTimeout(10_000) { listening.await() }
        assertTrue(auth.isFile)
        withTimeout(10_000) { work.cancelAndJoin() }

        assertFalse(auth.exists())
        assertFalse(accountFiles.isLocked)
        assertTrue(recording.isFile)
    }
}
