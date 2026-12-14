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

import dev.androidagent.node.Engine
import dev.androidagent.node.EngineDefault
import dev.androidagent.node.NodeSettings
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NodeSettingsFileTest {
    @get:Rule val temp = TemporaryFolder()

    private val folder: File by lazy { temp.newFolder("הגדרות של מייק") }
    private val file: File by lazy { File(folder, "settings.json") }
    private val defaults = NodeSettings(
        nodeName = "המחשב של דנה",
        defaultEngine = Engine.CLAUDE,
        engineDefaults = mapOf(Engine.CODEX to EngineDefault("codex-large", "high")),
        longContext = true,
    )

    private fun open(clock: () -> Long = { 1_700_000_000_000 }) = NodeSettingsFile(file, defaults, clock)

    @Test
    fun `the first read gives the platform's defaults`() {
        val settings = open()
        assertFalse(settings.wasReset)
        val state = settings.state.value
        assertEquals("המחשב של דנה", state.nodeName)
        assertEquals(Engine.CLAUDE, state.defaultEngine)
        assertEquals(mapOf(Engine.CODEX to EngineDefault("codex-large", "high")), state.engineDefaults)
        assertTrue(state.longContext)
        assertNull(state.defaultPermission)
        assertNull(state.consentVersion)
        assertNull(state.consentAt)
        assertFalse(state.memoryNightlyOff)
        assertTrue(state.recentFolders.isEmpty())
        assertEquals(SavedSettings.from(defaults), state)
    }

    @Test
    fun `an update is on disk and a new instance reads it`() = runTest {
        val settings = open()
        val folder = RecentFolderEntry("C:\\פרויקטים\\אתר עם רווח", 1_700_000_000_500)
        val saved = settings.update {
            it.copy(nodeName = "Desk", defaultPermission = "v1.ASK.x", consentVersion = 3, consentAt = 42, memoryNightlyOff = true, recentFolders = listOf(folder))
        }
        assertEquals(saved, settings.state.value)
        assertTrue(file.isFile)

        val again = open()
        assertFalse(again.wasReset)
        assertEquals(saved, again.state.value)
        assertEquals(listOf(folder), again.state.value.recentFolders)
    }

    @Test
    fun `a broken file is moved aside as settings bad-time, wasReset is true, defaults are in use`() = runTest {
        folder.mkdirs()
        file.writeText("{ this is not json")
        val settings = open { 1234 }
        assertTrue(settings.wasReset)
        assertEquals(SavedSettings.from(defaults), settings.state.value)
        val aside = File(folder, "settings.json.bad-1234")
        assertTrue(aside.isFile)
        assertEquals("{ this is not json", aside.readText())
        assertFalse(file.exists())

        // The next update writes a good file again.
        settings.update { it.copy(nodeName = "Desk") }
        assertEquals("Desk", open().state.value.nodeName)
    }

    @Test
    fun `a file that is JSON but not an object is broken too`() {
        folder.mkdirs()
        file.writeText("[1, 2]")
        assertTrue(open { 5 }.wasReset)
        assertTrue(File(folder, "settings.json.bad-5").isFile)
    }

    @Test
    fun `a field this build cannot read loses only that field`() {
        folder.mkdirs()
        file.writeText("""{"nodeName":"Desk","longContext":"maybe","defaultEngine":"GEMINI"}""")
        val settings = open()
        assertFalse(settings.wasReset)
        assertEquals("Desk", settings.state.value.nodeName)
        assertEquals(defaults.longContext, settings.state.value.longContext)
        assertEquals(Engine.UNKNOWN, settings.state.value.defaultEngine)
    }

    @Test
    fun `a key this build does not know survives an update`() = runTest {
        folder.mkdirs()
        file.writeText("""{"nodeName":"Desk","fromANewerBuild":{"kept":[1,2]},"longContext":"maybe"}""")
        val settings = open()
        settings.update { it.copy(nodeName = "Laptop") }
        val stored = Json.parseToJsonElement(file.readText()).jsonObject
        assertEquals(JsonPrimitive("Laptop"), stored["nodeName"])
        assertEquals(Json.parseToJsonElement("""{"kept":[1,2]}"""), stored["fromANewerBuild"])
        // A value this build could not read, and the change left alone, stays as it was saved.
        assertEquals(JsonPrimitive("maybe"), stored["longContext"])
        assertTrue(stored["recentFolders"] is kotlinx.serialization.json.JsonArray)
        assertTrue(stored is JsonObject)
    }

    @Test
    fun `no temporary file is left after an update`() = runTest {
        val settings = open()
        settings.update { it.copy(nodeName = "One") }
        settings.update { it.copy(nodeName = "Two") }
        assertEquals(listOf("settings.json"), folder.list()!!.sorted())
        assertEquals("Two", open().state.value.nodeName)
    }
}
