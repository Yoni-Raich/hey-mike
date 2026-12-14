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

package dev.androidagent.desktopapp.node

import dev.androidagent.core.RuntimeHost
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.engineclaude.ClaudeComputer
import dev.androidagent.enginecodex.CodexEngine
import dev.androidagent.enginecodex.EngineProfile
import dev.androidagent.node.local.CodexPair
import dev.androidagent.node.local.NodeInstructions
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopEnginesPairTest {
    private val setup = FakeHostsSetup()
    private val hosts = setup.hosts()
    private val memory = UserMemoryStore(File(setup.paths.node, "memory"))

    private val built = mutableListOf<Pair<RuntimeHost, EngineProfile>>()
    private val recordingCodex: (RuntimeHost, EngineProfile) -> CodexEngine = { host, profile ->
        built += host to profile
        CodexEngine(host, profile)
    }

    @After fun cleanUp() = setup.delete()

    @Test fun `with PARTS the Codex engine is a CodexPair`() {
        val engine = DesktopEngines.codex(hosts, DesktopNode.PARTS, memory, "Desk", recordingCodex)
        assertTrue(engine is CodexPair)
        assertEquals(2, built.size)
        assertSame(hosts.codexAccount, built[0].first)
        assertSame(hosts.codexChat, built[1].first)
        // Building started nothing.
        assertEquals(0, setup.account.starts.get())
        assertEquals(0, setup.chat.starts.get())
    }

    @Test fun `the chat profile's instructions are NodeInstructionscodex of the name and hold no word "phone"`() {
        DesktopEngines.codex(hosts, DesktopNode.PARTS, memory, "Studio מייק", recordingCodex)
        val chatInstructions = built[1].second.developerInstructions
        assertEquals(NodeInstructions.codex("Studio מייק"), chatInstructions)
        assertTrue(chatInstructions.contains("Studio מייק"))
        assertFalse(chatInstructions.contains("phone", ignoreCase = true))
        // The account engine is told nothing.
        assertEquals("", built[0].second.developerInstructions)

        // Claude's appended prompt comes from the same parts, and says no "phone" either.
        var computer: ClaudeComputer? = null
        DesktopEngines.claude(hosts, DesktopNode.PARTS, memory, { "Studio מייק" }) { _, given, _ ->
            computer = given
            CodexEngine(setup.chat, EngineProfile(developerInstructions = ""))
        }
        val instructions = computer!!.instructions
        assertEquals(NodeInstructions.claude("Studio מייק"), instructions)
        assertFalse(instructions.contains("phone", ignoreCase = true))
    }
}
