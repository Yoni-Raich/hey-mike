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
package dev.androidagent.runtime.desktop

import dev.androidagent.remote.RemoteComputer
import dev.androidagent.remote.RemoteStore
import java.io.File
import java.security.GeneralSecurityException
import java.security.SecureRandom
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DpapiSecretBoxTest {
    @get:Rule val temp = TemporaryFolder()

    private val random = SecureRandom()

    private fun randomBytes(size: Int) = ByteArray(size).also { random.nextBytes(it) }

    private fun assertDoesNotOpen(box: DpapiSecretBox, sealed: ByteArray) {
        val error = assertThrows(GeneralSecurityException::class.java) { box.open(sealed) }
        assertEquals("The saved secret could not be opened", error.message)
    }

    @Test
    fun `what is sealed opens`() {
        assumeTrue(EngineProcesses.isWindows)
        val box = DpapiSecretBox()
        for (size in listOf(0, 1, 32, 100_000)) {
            val plain = randomBytes(size)
            assertArrayEquals("$size bytes", plain, box.open(box.seal(plain)))
        }
    }

    @Test
    fun `the sealed form does not hold the plain text`() {
        assumeTrue(EngineProcesses.isWindows)
        val plain = "correct horse battery staple".toByteArray(Charsets.UTF_8)
        val sealed = DpapiSecretBox().seal(plain)
        assertEquals(0x01.toByte(), sealed[0])
        val found = (0..sealed.size - plain.size).any { start -> plain.indices.all { sealed[start + it] == plain[it] } }
        assertFalse("the plain text is in the sealed form", found)
    }

    @Test
    fun `a changed blob does not open`() {
        assumeTrue(EngineProcesses.isWindows)
        val box = DpapiSecretBox()
        val sealed = box.seal(randomBytes(64))
        sealed[sealed.size / 2] = (sealed[sealed.size / 2].toInt() xor 0x10).toByte()
        assertDoesNotOpen(box, sealed)
    }

    @Test
    fun `a cut blob does not open`() {
        assumeTrue(EngineProcesses.isWindows)
        val box = DpapiSecretBox()
        val sealed = box.seal(randomBytes(64))
        assertDoesNotOpen(box, sealed.copyOf(sealed.size - 1))
        assertDoesNotOpen(box, sealed.copyOf(sealed.size / 2))
        assertDoesNotOpen(box, sealed.copyOf(1))
    }

    @Test
    fun `an empty input does not open`() {
        assumeTrue(EngineProcesses.isWindows)
        assertDoesNotOpen(DpapiSecretBox(), ByteArray(0))
    }

    @Test
    fun `another first byte does not open`() {
        assumeTrue(EngineProcesses.isWindows)
        val box = DpapiSecretBox()
        val sealed = box.seal(randomBytes(64))
        for (first in listOf(0x00, 0x02, 0xFF)) {
            assertDoesNotOpen(box, sealed.copyOf().also { it[0] = first.toByte() })
        }
    }

    @Test
    fun `another purpose does not open`() {
        assumeTrue(EngineProcesses.isWindows)
        val sealed = DpapiSecretBox("a").seal(randomBytes(64))
        assertDoesNotOpen(DpapiSecretBox("b"), sealed)
    }

    @Test
    fun `it works as the box of RemoteStore`() {
        assumeTrue(EngineProcesses.isWindows)
        val file = File(temp.root, "computers.bin")
        val computer = RemoteComputer(id = "pc", label = "Desk", host = "192.168.1.20", user = "test-user")
        RemoteStore(file, DpapiSecretBox()).save(computer, "test-password")
        val reopened = RemoteStore(file, DpapiSecretBox())
        assertFalse(reopened.state.value.unreadable)
        assertEquals(computer, reopened.computer("pc"))
        assertEquals("test-password", reopened.password("pc"))
        assertTrue(file.readBytes().isNotEmpty())
    }

    @Test
    fun `off Windows there is no box`() {
        assumeFalse(EngineProcesses.isWindows)
        val error = assertThrows(UnsupportedOperationException::class.java) { SecretBoxes.forThisComputer() }
        assertEquals("Mike has no secret box for this system yet", error.message)
    }
}
