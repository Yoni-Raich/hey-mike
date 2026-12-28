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

import dev.androidagent.desktopapp.LaunchArgs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppFoldersTest {
    private val base = TestRoots.make("בסיס עם רווח")
    private val temp = File(base, "temp folder").apply { mkdirs() }

    private fun resolve(root: File?, env: Map<String, String> = emptyMap(), launcher: File? = null): AppFolders =
        AppFolders.resolve(LaunchArgs(root = root), env, temp.path, launcher)

    private fun refused(root: File?, env: Map<String, String> = emptyMap(), launcher: File? = null): String {
        val error = assertThrows(IllegalStateException::class.java) { resolve(root, env, launcher) }
        val message = error.message.orEmpty()
        assertTrue("one sentence: $message", message.endsWith(".") && '\n' !in message)
        assertFalse("no path in the sentence: $message", message.contains(base.path))
        return message
    }

    @Test
    fun `no --root gives LOCALAPPDATAHeyMike`() {
        val local = File(base, "Local App Data").apply { mkdirs() }
        val folders = resolve(null, env = mapOf("LOCALAPPDATA" to local.path))
        assertEquals(File(local, "HeyMike"), folders.paths.root)
    }

    @Test
    fun `a root inside the temp folder is refused`() {
        refused(File(temp, "mike"))
        refused(temp)
        refused(null, env = mapOf("LOCALAPPDATA" to temp.path))
    }

    @Test
    fun `a root that holds the launcher, that is its folder, or that is inside it is refused`() {
        val program = File(base, "Program Mike")
        val launcher = File(program, "Mike.exe")
        val sentence = refused(base, launcher = launcher)
        assertEquals(sentence, refused(program, launcher = launcher))
        assertEquals(sentence, refused(File(program, "app"), launcher = launcher))
        assertEquals(File(base, "Mike data"), resolve(File(base, "Mike data"), launcher = launcher).paths.root)
    }

    @Test
    fun `a Hebrew root with spaces is taken`() {
        val root = File(base, "התיקייה של Mike עם רווחים")
        assertEquals(root, resolve(root).paths.root)
    }

    @Test
    fun `the 2E folders are where facts §9 says`() {
        val root = File(base, "שורש")
        val folders = resolve(root)
        assertEquals(File(root, "desktop"), folders.desktop)
        assertEquals(File(File(root, "desktop"), "ui-prefs.json"), folders.uiPrefs)
        assertEquals(File(File(root, "desktop"), "window.json"), folders.window)
        assertEquals(File(root, "updates"), folders.updates)
        assertEquals(File(root, "diagnostics"), folders.diagnostics)
        assertEquals(File(File(root, "runtime"), "jna"), folders.jna)
        assertEquals(File(root, "logs"), folders.paths.logs)
    }
}
