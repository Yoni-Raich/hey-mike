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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `:node` knows no platform (ruling 2): no source file of its main code names Android, AWT, the
 * desktop runtime or the desktop store, and none reads the environment or the user's home. What
 * differs between a phone and a computer comes in through `NodePlatform` only.
 */
class NoPlatformLeakTest {
    private val sources: List<File> by lazy {
        // Gradle runs the tests in the module's folder; from the repository's root it is node/.
        val module = listOf(File("src/main"), File("node/src/main")).firstOrNull { it.isDirectory }
            ?: throw AssertionError("The main sources of :node were not found from ${File(".").absolutePath}")
        module.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    @Test
    fun `no source file of node main imports android, androidx, java awt, the desktop runtime or the desktop store`() {
        assertTrue("The scan found the sources", sources.size > 20)
        val found = sources.flatMap { file ->
            file.readLines(Charsets.UTF_8).withIndex()
                .filter { (_, line) -> FORBIDDEN.containsMatchIn(line) }
                .map { (index, line) -> "${file.name}:${index + 1}: ${line.trim()}" }
        }
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun `no source file of node main reads the environment or the user's home`() {
        val found = sources.flatMap { file ->
            file.readLines(Charsets.UTF_8).withIndex()
                .filter { (_, line) -> "System.getenv" in line || HOME.containsMatchIn(line) }
                .map { (index, line) -> "${file.name}:${index + 1}: ${line.trim()}" }
        }
        assertEquals(emptyList<String>(), found)
    }

    @Test
    fun `the scan catches what it looks for`() {
        assertTrue(FORBIDDEN.containsMatchIn("import android.content.Context"))
        assertTrue(FORBIDDEN.containsMatchIn("import androidx.core.app.NotificationCompat"))
        assertTrue(FORBIDDEN.containsMatchIn("import java.awt.Desktop"))
        assertTrue(FORBIDDEN.containsMatchIn("import dev.androidagent.runtime.desktop.DesktopPaths"))
        assertTrue(FORBIDDEN.containsMatchIn("val s = dev.androidagent.store.JvmSessionStore(root)"))
        assertTrue(HOME.containsMatchIn("""System.getProperty("user.home")"""))
        assertTrue(!FORBIDDEN.containsMatchIn("import dev.androidagent.node.local.NodeCore"))
        assertTrue(!FORBIDDEN.containsMatchIn("import dev.androidagent.core.SessionStore"))
    }

    private companion object {
        /** A name in one of the forbidden packages, imported or written out in full. */
        val FORBIDDEN = Regex("""(^|[^A-Za-z0-9_.])(android|androidx|java\.awt)\.|dev\.androidagent\.(runtime\.desktop|store)\.""")
        val HOME = Regex("""getProperty\(\s*"user\.home"\s*\)""")
    }
}
