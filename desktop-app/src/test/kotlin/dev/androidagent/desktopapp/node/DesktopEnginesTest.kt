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

import dev.androidagent.core.AgentEngine
import dev.androidagent.core.ClaudeProcessHost
import dev.androidagent.core.RuntimeHost
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.engineclaude.ClaudeCodeEngine
import dev.androidagent.engineclaude.ClaudeComputer
import dev.androidagent.enginecodex.CodexEngine
import dev.androidagent.enginecodex.EngineProfile
import dev.androidagent.enginecodex.ExternalChatgptTokens
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DesktopEnginesTest {
    private val setup = FakeHostsSetup()
    private val hosts = setup.hosts()
    private val memory = UserMemoryStore(File(setup.paths.node, "memory"))

    private class Built(val host: RuntimeHost, val profile: EngineProfile, val engine: CodexEngine)
    private val built = mutableListOf<Built>()
    private val recordingCodex: (RuntimeHost, EngineProfile) -> CodexEngine = { host, profile ->
        CodexEngine(host, profile).also { built += Built(host, profile, it) }
    }

    private class Paired(
        val account: AgentEngine,
        val chat: AgentEngine,
        val signIn: suspend (Boolean, String?) -> ExternalChatgptTokens,
        val supply: suspend (ExternalChatgptTokens, suspend (String?) -> ExternalChatgptTokens) -> Unit,
    )
    private val paired = mutableListOf<Paired>()
    private val parts = NodeParts(
        codexPair = { account, chat, signIn, supply -> paired += Paired(account, chat, signIn, supply); chat },
        codexInstructions = { name -> "Codex on $name" },
        claudeInstructions = { name -> "Claude on $name" },
    )

    @After fun cleanUp() = setup.delete()

    @Test fun `the account engine runs on the account host with empty instructions`() {
        DesktopEngines.codex(hosts, parts, memory, "Desk", recordingCodex)
        val account = built[0]
        assertSame(hosts.codexAccount, account.host)
        assertEquals("", account.profile.developerInstructions)
        assertEquals("danger-full-access", account.profile.sandbox)
        assertEquals("never", account.profile.approvalPolicy)
        assertFalse(account.profile.permissionPerChat)
        assertEquals(null, account.profile.dynamicInstructions())
        assertEquals(0, setup.account.starts.get())
    }

    @Test fun `the chat engine runs on the chat host with workspace-write, on-request, permissionPerChat and the codex instructions`() {
        DesktopEngines.codex(hosts, parts, memory, "Desk", recordingCodex)
        assertEquals(2, built.size)
        val chat = built[1]
        assertSame(hosts.codexChat, chat.host)
        assertEquals("Codex on Desk", chat.profile.developerInstructions)
        assertEquals("workspace-write", chat.profile.sandbox)
        assertEquals("on-request", chat.profile.approvalPolicy)
        assertTrue(chat.profile.permissionPerChat)
        assertFalse(chat.profile.inlineImages)
        assertFalse(chat.profile.disableAccountApps)
        assertEquals(0, setup.chat.starts.get())
    }

    @Test fun `a Codex chat at ASK is read-only so every write asks, and the account engine has no chats`() {
        DesktopEngines.codex(hosts, parts, memory, "Desk", recordingCodex)
        assertTrue(built[1].profile.askReadOnly)
        assertFalse(built[0].profile.askReadOnly)
    }

    @Test fun `the chat engine runs only on Mike's token and the account engine on its own login`() {
        DesktopEngines.codex(hosts, parts, memory, "Desk", recordingCodex)
        assertTrue(built[1].profile.externalAuthOnly)
        assertFalse(built[0].profile.externalAuthOnly)
    }

    @Test fun `the chat profile's dynamic instructions are the memory block`() {
        DesktopEngines.codex(hosts, parts, memory, "Desk", recordingCodex)
        val dynamic = built[1].profile.dynamicInstructions
        assertEquals(memory.promptBlock(), dynamic())
        memory.setEnabled(true)
        memory.write("# About me\n\n- I like tea.\n")
        val block = memory.promptBlock()
        assertNotNull(block)
        assertEquals(block, dynamic())
    }

    @Test fun `codexPair gets the account and the chat engine`() = runTest {
        val engine = DesktopEngines.codex(hosts, parts, memory, "Desk", recordingCodex)
        val pair = paired.single()
        assertSame(built[0].engine, pair.account)
        assertSame(built[1].engine, pair.chat)
        assertSame(built[1].engine, engine)

        // The sign-in is read from Mike's own Codex home, and only from there.
        setup.paths.codexHome.mkdirs()
        File(setup.paths.codexHome, "auth.json").writeText(
            """{"auth_mode":"chatgpt","tokens":{"access_token":"fake-access","account_id":"fake-account"}}""",
        )
        val tokens = pair.signIn(false, null)
        assertEquals("fake-account", tokens.accountId)
        assertEquals("fake-access", tokens.accessToken)
        assertEquals(0, setup.account.starts.get())
    }

    @Test fun `the Claude engine gets the host, a DesktopClaudeComputer with the claude instructions of the current name, and the memory block`() = runTest {
        var name = "First name"
        val seen = mutableListOf<Triple<ClaudeProcessHost, ClaudeComputer, () -> String?>>()
        val marker = DesktopEngines.codex(hosts, parts, memory, "x", recordingCodex)
        val engine = DesktopEngines.claude(hosts, parts, memory, { name }) { host, computer, userMemory ->
            seen += Triple(host, computer, userMemory)
            marker
        }
        assertSame(marker, engine)
        val (host, computer, userMemory) = seen.single()
        assertSame(hosts.claude, host)
        assertTrue(computer is DesktopClaudeComputer)
        assertEquals("Claude on First name", computer.instructions)
        name = "Second name"
        assertEquals("Claude on Second name", computer.instructions)
        assertEquals("acceptEdits", computer.permissionMode(false))
        assertEquals("bypassPermissions", computer.permissionMode(true))

        memory.setEnabled(true)
        memory.write("# About me\n\n- I like tea.\n")
        assertEquals(memory.promptBlock(), userMemory())

        setup.claude.status.value = RuntimeStatus(RuntimePhase.MISSING, "Claude Code is not installed on this computer.")
        assertEquals("Claude Code is not installed on this computer.", computer.notReady)

        try {
            computer.startChat("chat-1", "C:\\work", mapOf("a.md" to "x"), emptyMap()) { listOf("--a") }
            fail("the fake start throws")
        } catch (_: IllegalStateException) {
        }
        assertEquals("chat-1", setup.started.single()[0])
    }

    @Test fun `the default Claude engine is a ClaudeCodeEngine that starts nothing`() {
        val engine = DesktopEngines.claude(hosts, parts, memory, { "Desk" })
        assertTrue(engine is ClaudeCodeEngine)
        assertEquals(0, setup.claude.starts.get())
        assertEquals(0, setup.claude.prepares.get())
    }
}
