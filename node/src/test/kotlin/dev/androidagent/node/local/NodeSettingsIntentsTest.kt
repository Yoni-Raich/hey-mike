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
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RenameNode
import dev.androidagent.node.SetDefaultEngine
import dev.androidagent.node.SetDefaultPermission
import dev.androidagent.node.SetEngineDefault
import dev.androidagent.node.SetLongContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class NodeSettingsIntentsTest {
    @get:Rule val temp = TemporaryFolder()

    private val opened = mutableListOf<EngineTestNode>()

    private suspend fun TestScope.node(secrets: FakeSecretBox = FakeSecretBox()): EngineTestNode {
        val n = EngineTestNode(this, temp.root, secrets = secrets)
        opened += n
        n.quiet()
        return n
    }

    @After
    fun close() {
        opened.forEach { it.close() }
    }

    private fun EngineTestNode.settingsFile() = File(dataRoot, "settings.json")

    @Test
    fun `each setting is in NodeState settings and on disk after a restart`() = runTest {
        val n = node()
        n.accepted(SetDefaultEngine("e", Engine.CLAUDE))
        n.accepted(SetEngineDefault("d1", Engine.CODEX, "codex-small", "high"))
        n.accepted(SetEngineDefault("d2", Engine.CLAUDE, "claude-large", null))
        n.accepted(SetLongContext("l", true))
        n.accepted(SetDefaultPermission("p", PermissionLevel.FULL))
        n.accepted(RenameNode("r", "  שולחן Desk  "))
        n.quiet()
        val expected = NodeSettings(
            nodeName = "שולחן Desk",
            defaultEngine = Engine.CLAUDE,
            engineDefaults = mapOf(Engine.CODEX to EngineDefault("codex-small", "high"), Engine.CLAUDE to EngineDefault("claude-large", null)),
            longContext = true,
            defaultPermission = PermissionLevel.FULL,
        )
        assertEquals(expected, n.node.state.value.settings)
        assertTrue(n.settingsFile().readText(Charsets.UTF_8).contains("שולחן Desk"))

        n.restart()
        n.quiet()
        assertEquals(expected, n.node.state.value.settings)

        // A default back to the engine's own is removed; an engine the platform lacks is refused.
        n.accepted(SetEngineDefault("d3", Engine.CLAUDE, null, null))
        n.refused(SetDefaultEngine("e2", Engine.ANTIGRAVITY), RefusalCode.UNSUPPORTED)
        n.refused(SetEngineDefault("d4", Engine.ANTIGRAVITY, "x", null), RefusalCode.UNSUPPORTED)
        n.quiet()
        assertEquals(mapOf(Engine.CODEX to EngineDefault("codex-small", "high")), n.node.state.value.settings.engineDefaults)
        assertEquals(Engine.CLAUDE, n.node.state.value.settings.defaultEngine)
    }

    @Test
    fun `SetLongContext reaches every engine`() = runTest {
        val n = node()
        // At start each engine is told the saved choice: off by default.
        assertEquals(listOf(false), n.codex.longContext.toList())
        assertEquals(listOf(false), n.claude.longContext.toList())
        n.accepted(SetLongContext("l", true))
        assertEquals(listOf(false, true), n.codex.longContext.toList())
        assertEquals(listOf(false, true), n.claude.longContext.toList())
        n.restart()
        n.quiet()
        assertEquals(true, n.codex.longContext.last())
        assertEquals(true, n.claude.longContext.last())
    }

    @Test
    fun `the default permission is signed - a value edited in settings json reads ASK`() = runTest {
        val n = node()
        n.accepted(SetDefaultPermission("p", PermissionLevel.FULL))
        n.quiet()
        assertEquals(PermissionLevel.FULL, n.node.state.value.settings.defaultPermission)
        val chatFull = n.node.core.seal.sign("default", PermissionLevel.FULL)
        n.node.close()
        n.store.close()

        val file = n.settingsFile()
        val saved = Regex("\"defaultPermission\"\\s*:\\s*\"([^\"]*)\"").find(file.readText())!!.groupValues[1]
        assertTrue(saved.startsWith("v1.FULL."))
        for (forged in listOf("v1.FULL.forged", "FULL", chatFull, saved.replace("v1.FULL.", "v1.FULL.A"))) {
            file.writeText(file.readText().replace(Regex("\"defaultPermission\"\\s*:\\s*\"[^\"]*\""), "\"defaultPermission\": \"$forged\""))
            val again = node()
            assertEquals(forged, PermissionLevel.ASK, again.node.state.value.settings.defaultPermission)
            again.node.close()
            again.store.close()
        }
    }

    @Test
    fun `with a lost key, choosing the default level makes a new key`() = runTest {
        val first = node()
        first.accepted(SetDefaultPermission("p", PermissionLevel.FULL))
        first.node.close()
        first.store.close()

        val lost = node(FakeSecretBox(broken = true))
        assertTrue(lost.node.core.seal.keyWasLost)
        assertEquals(PermissionLevel.ASK, lost.node.state.value.settings.defaultPermission)
        lost.accepted(SetDefaultPermission("p2", PermissionLevel.FULL))
        lost.quiet()
        assertEquals(PermissionLevel.FULL, lost.node.state.value.settings.defaultPermission)
    }

    @Test
    fun `a node name of 41 characters or only spaces is INVALID`() = runTest {
        val n = node()
        n.refused(RenameNode("r1", "x".repeat(41)), RefusalCode.INVALID)
        n.refused(RenameNode("r2", "   "), RefusalCode.INVALID)
        n.refused(RenameNode("r3", ""), RefusalCode.INVALID)
        n.quiet()
        assertEquals("", n.node.state.value.settings.nodeName)
        n.accepted(RenameNode("r4", " " + "y".repeat(40) + " "))
        n.quiet()
        assertEquals("y".repeat(40), n.node.state.value.settings.nodeName)
    }

    @Test
    fun `NodeInstructions texts do not contain phone`() {
        for (name in listOf("", "   ", "Desk", "שולחן")) {
            for (text in listOf(NodeInstructions.codex(name), NodeInstructions.claude(name))) {
                assertFalse(text, text.contains("phone", ignoreCase = true))
                assertTrue(text, text.isNotBlank())
            }
        }
        assertTrue(NodeInstructions.codex("Desk").contains("\"Desk\""))
        assertTrue(NodeInstructions.claude("").contains("this computer"))
    }
}
