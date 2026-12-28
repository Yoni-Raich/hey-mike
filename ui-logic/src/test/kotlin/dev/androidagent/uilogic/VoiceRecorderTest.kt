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

package dev.androidagent.uilogic

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceRecorderTest {
    private val folder = Files.createTempDirectory("recorder").toFile()
    private val calls = mutableListOf<String>()
    private var broken = ""
    private val device = object : RecordingDevice {
        private fun call(name: String) { calls += name; check(broken != name) { name } }
        override fun start(file: File) { call("start"); file.writeText("sound") }
        override fun pause() = call("pause")
        override fun resume() = call("resume")
        override fun amplitude() = 32_767
        override fun finish() = call("finish")
        override fun abort() = call("abort")
    }
    private val problems = mutableListOf<String>()
    private var time = 0L
    private val ticks = Channel<Unit>(Channel.UNLIMITED)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private fun recorder() = VoiceRecorder(scope, Dispatchers.Unconfined, folder, device, { time }, { ticks.receive() })
        .also { made -> scope.launch { made.problems.collect(problems::add) } }
    private fun pass(millis: Long) { time += millis; ticks.trySend(Unit) }

    @After fun end() { scope.cancel(); folder.deleteRecursively() }

    @Test fun `a hold that is let go is sent whole`() = runBlocking {
        val recorder = recorder()
        assertTrue(recorder.start("chat"))
        pass(1_500)
        assertEquals(RecordingMeter(1_500, listOf(100)), recorder.meter.value)
        val made = recorder.finish()!!
        assertEquals("chat", made.sessionId)
        assertEquals(1_500, made.millis)
        assertEquals(listOf(100), made.levels)
        assertTrue(made.file.isFile)
        assertNull(recorder.state.value)
        assertEquals(listOf("start", "finish"), calls)
    }

    @Test fun `a tap keeps nothing`() = runBlocking {
        val recorder = recorder()
        recorder.start("chat")
        pass(300)
        assertNull(recorder.finish())
        assertEquals(listOf("start", "abort"), calls)
        assertEquals(0, folder.listFiles()!!.size)
    }

    @Test fun `a pause is not counted`() = runBlocking {
        val recorder = recorder()
        recorder.start("chat"); recorder.lock()
        pass(1_000)
        recorder.pause()
        assertEquals(RecordingPhase.PAUSED, recorder.state.value?.phase)
        pass(60_000)
        recorder.resume()
        pass(500)
        assertEquals(1_500L, recorder.finish()!!.millis)
        assertEquals(listOf("start", "pause", "resume", "finish"), calls)
    }

    @Test fun `an interruption keeps the recording and never sends it`() {
        val recorder = recorder()
        recorder.start("chat")
        pass(2_000)
        recorder.interrupt()
        assertEquals(RecordingPhase.PAUSED, recorder.state.value?.phase)
        // The finger that lets go afterwards is not a hold any more.
        recorder.interrupt()
        assertEquals(listOf("start", "pause"), calls)
        assertFalse(recorder.start("other"))
    }

    @Test fun `an interruption at once leaves nothing`() {
        val recorder = recorder()
        recorder.start("chat")
        recorder.interrupt()
        assertNull(recorder.state.value)
        assertEquals(listOf("start", "abort"), calls)
    }

    @Test fun `delete removes the file`() {
        val recorder = recorder()
        recorder.start("chat"); recorder.lock(); pass(3_000); recorder.cancel()
        assertNull(recorder.state.value)
        assertEquals(0, folder.listFiles()!!.size)
    }

    @Test fun `the longest recording stops and can be sent, not continued`() = runBlocking {
        val recorder = recorder()
        recorder.start("chat")
        pass(VoiceRecorder.MAX_MS)
        assertTrue(recorder.state.value!!.full)
        recorder.resume()
        assertEquals(RecordingPhase.PAUSED, recorder.state.value?.phase)
        assertNotNull(recorder.finish())
        Unit
    }

    @Test fun `a microphone that is taken says so`() {
        broken = "start"
        val recorder = recorder()
        recorder.start("chat")
        assertNull(recorder.state.value)
        assertEquals(1, problems.size)
        broken = ""
        assertTrue(recorder.start("chat"))
    }

    @Test fun `a recording that cannot be written is not sent`() = runBlocking {
        broken = "finish"
        val recorder = recorder()
        recorder.start("chat"); pass(2_000)
        assertTrue(runCatching { recorder.finish() }.isFailure)
        assertNull(recorder.state.value)
        assertEquals(0, folder.listFiles()!!.size)
    }

    @Test fun `what a closed app left is deleted`() {
        File(folder, "voice-old.m4a").writeText("half")
        recorder()
        assertEquals(0, folder.listFiles()!!.size)
    }
}
