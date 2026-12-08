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

package dev.androidagent.node.local

import dev.androidagent.node.PermissionLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class PermissionSealTest {
    @get:Rule val temp = TemporaryFolder()

    private val keyFile: File by lazy { File(temp.newFolder("נתונים של מייק"), "permission.key") }

    private fun seal(box: FakeSecretBox = FakeSecretBox()) = PermissionSeal(keyFile, box)

    @Test
    fun `what was signed reads back`() {
        val seal = seal()
        assertFalse(seal.keyWasLost)
        assertEquals(PermissionLevel.FULL, seal.read("a", seal.sign("a", PermissionLevel.FULL)))
        assertEquals(PermissionLevel.ASK, seal.read("a", seal.sign("a", PermissionLevel.ASK)))
        assertEquals(PermissionLevel.FULL, seal.read("default", seal.sign("default", PermissionLevel.FULL)))
        assertTrue(seal.sign("a", PermissionLevel.FULL).startsWith("v1.FULL."))
    }

    @Test
    fun `a value signed for chat a reads ASK for chat b`() {
        val seal = seal()
        val full = seal.sign("a", PermissionLevel.FULL)
        assertEquals(PermissionLevel.ASK, seal.read("b", full))
        assertEquals(PermissionLevel.ASK, seal.read("A", full))
        assertEquals(PermissionLevel.ASK, seal.read("default", full))
        // The chat id and the level cannot be shifted into each other.
        assertEquals(PermissionLevel.ASK, seal.read("a|FULL", seal.sign("a", PermissionLevel.FULL)))
    }

    @Test
    fun `FULL written by hand over a signed ASK reads ASK`() {
        val seal = seal()
        val ask = seal.sign("a", PermissionLevel.ASK)
        val forged = ask.replaceFirst("v1.ASK.", "v1.FULL.")
        assertNotEquals(ask, forged)
        assertEquals(PermissionLevel.ASK, seal.read("a", forged))
        assertEquals(PermissionLevel.ASK, seal.read("a", "v1.FULL." + ask.substringAfterLast('.')))
    }

    @Test
    fun `null, empty and garbage read ASK`() {
        val seal = seal()
        val mac = seal.sign("a", PermissionLevel.FULL).substringAfterLast('.')
        val garbage = listOf(
            null, "", "FULL", "v1.FULL", "v1.FULL.", "v1.FULL.%%%", "v2.FULL.$mac", "v1.full.$mac", "v1.UNKNOWN.$mac",
            "v1.FULL.$mac.", "v1.FULL.${mac}A", "v1.FULL.${mac.dropLast(1)}", " v1.FULL.$mac", "v1.FULL.$mac ",
            "v1.FULL." + Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32)),
        )
        for (value in garbage) assertEquals("for <$value>", PermissionLevel.ASK, seal.read("a", value))
    }

    @Test
    fun `UNKNOWN is signed as ASK`() {
        val seal = seal()
        assertEquals(seal.sign("a", PermissionLevel.ASK), seal.sign("a", PermissionLevel.UNKNOWN))
    }

    @Test
    fun `a second instance on the same key file reads the first one's values`() {
        val first = seal()
        val full = first.sign("a", PermissionLevel.FULL)
        val second = seal()
        assertFalse(second.keyWasLost)
        assertEquals(PermissionLevel.FULL, second.read("a", full))
        assertEquals(full, second.sign("a", PermissionLevel.FULL))
    }

    @Test
    fun `the key is sealed by the box, never kept as it is`() {
        seal()
        val stored = keyFile.readBytes()
        assertTrue(String(stored, Charsets.ISO_8859_1).startsWith("fake-box:"))
        assertEquals(32, FakeSecretBox().open(stored).size)
        assertEquals(listOf("permission.key"), keyFile.parentFile.list()!!.toList())
    }

    @Test
    fun `a key file that cannot be opened - keyWasLost, old values read ASK, new ones work`() {
        val old = seal().sign("a", PermissionLevel.FULL)

        val lost = seal(FakeSecretBox(broken = true))
        assertTrue(lost.keyWasLost)
        assertEquals(PermissionLevel.ASK, lost.read("a", old))
        val fresh = lost.sign("a", PermissionLevel.FULL)
        assertEquals(PermissionLevel.FULL, lost.read("a", fresh))

        // The new key was saved: the next start with a box that works reads the new values, not the old.
        val after = seal()
        assertFalse(after.keyWasLost)
        assertEquals(PermissionLevel.FULL, after.read("a", fresh))
        assertEquals(PermissionLevel.ASK, after.read("a", old))
    }

    @Test
    fun `a key file with garbage or a key of the wrong size is lost too`() {
        keyFile.parentFile.mkdirs()
        keyFile.writeBytes("not a sealed key".toByteArray())
        assertTrue(seal().keyWasLost)
        keyFile.writeBytes(FakeSecretBox().seal(ByteArray(16) { 1 }))
        assertTrue(seal().keyWasLost)
        assertFalse(seal().keyWasLost)
    }

    /**
     * The signature is compared with `MessageDigest.isEqual` (see `PermissionSeal.read`), which
     * takes the same time wherever two values differ: checked by reading the code, as no test can
     * measure it reliably. Here only the outcome is checked: a signature that differs in its last
     * byte alone is refused.
     */
    @Test
    fun `the comparison is MessageDigest isEqual`() {
        val seal = seal()
        val full = seal.sign("a", PermissionLevel.FULL)
        val mac = Base64.getUrlDecoder().decode(full.substringAfterLast('.'))
        mac[mac.lastIndex] = (mac.last().toInt() xor 1).toByte()
        val changed = "v1.FULL." + Base64.getUrlEncoder().withoutPadding().encodeToString(mac)
        assertEquals(PermissionLevel.ASK, seal.read("a", changed))
    }
}
