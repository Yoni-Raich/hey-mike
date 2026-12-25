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

package dev.androidagent.desktopapp.shell

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class KeptLibraryTest {
    @get:Rule val temp = TemporaryFolder()

    private val resource = "/" + KeptLibrary::class.java.name.replace('.', '/') + ".class"
    private val bytes = KeptLibrary::class.java.getResourceAsStream(resource)!!.use { it.readBytes() }

    @Test
    fun `the second start uses the file of the first`() {
        val first = KeptLibrary.of(resource, temp.root, "a.dll")!!
        assertArrayEquals(bytes, first.readBytes())
        first.setLastModified(1_000_000_000_000)
        val second = KeptLibrary.of(resource, temp.root, "a.dll")!!
        assertEquals(first, second)
        assertEquals("it was written again", 1_000_000_000_000, second.lastModified())
        assertEquals(listOf("a.dll"), second.parentFile.list()!!.toList())
    }

    @Test
    fun `a file with other bytes of the same length is replaced`() {
        val file = KeptLibrary.of(resource, temp.root, "a.dll")!!
        file.writeBytes(ByteArray(bytes.size))
        assertArrayEquals(bytes, KeptLibrary.of(resource, temp.root, "a.dll")!!.readBytes())
    }

    @Test
    fun `without the resource or a place to write there is no file, and no error`() {
        assertNull(KeptLibrary.of("/no/such/library.dll", temp.root, "a.dll"))
        val taken = temp.newFile("taken")
        assertNull(KeptLibrary.of(resource, taken, "a.dll"))
    }

    @Test
    fun `both libraries are where Mike looks for them`() {
        val arch = KeptLibrary.windowsArch
        assumeTrue("64-bit Windows only", arch != null)
        for (path in listOf(ProductDeps.sqliteResource(arch!!), ProductDeps.jnaResource(arch))) {
            assertEquals(path, true, File(KeptLibrary.of(path, temp.root, "x.dll")!!.path).length() > 100_000)
        }
    }
}
