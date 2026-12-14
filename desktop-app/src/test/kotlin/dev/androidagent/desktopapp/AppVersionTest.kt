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


package dev.androidagent.desktopapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.util.Properties

class AppVersionTest {
    @Test
    fun `the build's packageVersion follows the rule for the current version`() {
        val current = AppVersion.current()
        assertEquals(AppVersion.packageVersionOf(current.name, current.code), current.packageVersion)
        val path = System.getProperty("mike.versionProperties") ?: error("the build passes mike.versionProperties")
        val root = Properties().apply { File(path).inputStream().use { load(it) } }
        assertEquals(root.getProperty("versionName").trim(), current.name)
        assertEquals(root.getProperty("versionCode").trim().toInt(), current.code)
    }

    @Test
    fun `0_17_0-dev_codex171-1232 with 1232 gives 0_17_1232`() {
        assertEquals("0.17.1232", AppVersion.packageVersionOf("0.17.0-dev.codex171-1232", 1232))
    }

    @Test
    fun `256_0_0, 0_256_0, code 65536 and dev are refused`() {
        assertThrows(IllegalArgumentException::class.java) { AppVersion.packageVersionOf("256.0.0", 1) }
        assertThrows(IllegalArgumentException::class.java) { AppVersion.packageVersionOf("0.256.0", 1) }
        assertThrows(IllegalArgumentException::class.java) { AppVersion.packageVersionOf("0.17.0", 65536) }
        assertThrows(IllegalArgumentException::class.java) { AppVersion.packageVersionOf("dev", 1) }
        // The edges still hold.
        assertEquals("255.255.65535", AppVersion.packageVersionOf("255.255.0", 65535))
    }
}
