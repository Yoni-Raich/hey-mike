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
import dev.androidagent.core.EngineKind
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.node.AppUpdate
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.NodeCapability
import dev.androidagent.node.NodeKind
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.local.NodeUpdater
import dev.androidagent.node.local.PermissionSeal
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DesktopNodeFactoryTest {
    private val setup = FakeHostsSetup()
    private val hosts = setup.hosts()
    private val version = AppVersion("0.17.0-test", 1232, "0.17.1232")
    private val box = FakeSecretBox()
    private val opened = mutableListOf<DesktopPlatform>()

    private val codexNames = mutableListOf<String>()
    private val claudeNames = mutableListOf<() -> String>()
    private val memories = mutableListOf<UserMemoryStore>()
    // Two real engines that start nothing until used; the factory only has to place them.
    private val codexEngine: AgentEngine = DesktopEngines.claude(hosts, NodeParts({ _, c, _, _ -> c }, { it }, { it }), UserMemoryStore(File(setup.root, "m1")), { "x" })
    private val claudeEngine: AgentEngine = DesktopEngines.claude(hosts, NodeParts({ _, c, _, _ -> c }, { it }, { it }), UserMemoryStore(File(setup.root, "m2")), { "x" })

    /** Stand-ins for the user's home and environment: temporary paths, never the real ones. */
    private val home = File(setup.root, "בית user")
    private val profile = File(setup.root, "profile home")
    private val environment = mapOf(
        "codex_home" to File(setup.root, "my codex").path,
        "CLAUDE_CONFIG_DIR" to File(setup.root, "my claude").path,
        "USERPROFILE" to profile.path,
        "ProgramFiles" to File(setup.root, "Program Files").path,
    )

    private val factory = DesktopNodeFactory(
        codex = { _, memory, name -> codexNames += name; memories += memory; codexEngine },
        claude = { _, memory, name -> claudeNames += name; memories += memory; claudeEngine },
        environment = { environment },
        userHome = { home.path },
    )

    private fun build(
        computerName: String = "DESK-1",
        nodeName: () -> String = { "" },
        updater: NodeUpdater = NodeUpdater.None,
    ): DesktopPlatform = factory.build(hosts, version, box, updater, computerName, nodeName, clock = { 42L }).also { opened += it }

    @After fun cleanUp() {
        opened.forEach { runCatching { it.close() } }
        setup.delete()
    }

    @Test fun `info is DESKTOP with the app version, the contract version, PROJECT_FOLDERS and a stable id`() {
        val first = build()
        val info = first.platform.info
        assertEquals(NodeKind.DESKTOP, info.kind)
        assertEquals("0.17.0-test", info.appVersion)
        assertEquals(CONTRACT_VERSION, info.contractVersion)
        assertEquals(setOf(NodeCapability.PROJECT_FOLDERS), info.capabilities)
        assertEquals(info.id, UUID.fromString(info.id).toString())
        first.close()
        assertEquals(info.id, build().platform.info.id)
    }

    @Test fun `the platform names every place the engines read their settings from`() {
        val settings = build().platform.engineSettings.toSet()
        val expected = setOf(
            File(setup.root, "my codex"),
            File(setup.root, "my claude"),
            File(home, ".codex"), File(home, ".claude"), File(home, ".claude.json"), File(home, ".agents"),
            File(profile, ".codex"), File(profile, ".claude"), File(profile, ".claude.json"), File(profile, ".agents"),
            setup.paths.codexHome,
            setup.paths.codexAccounts,
            File(File(setup.root, "Program Files"), "ClaudeCode"),
        )
        assertEquals(expected, settings)
        // Only paths: nothing was created there.
        assertFalse(home.exists())
        assertFalse(profile.exists())
    }

    @Test fun `the node's close waits at most the desktop's bound, on a context with more than one thread`() {
        val platform = build().platform
        assertEquals(DesktopNode.CLOSE_WAIT_MILLIS, platform.closeWaitMillis)
        assertSame(kotlinx.coroutines.Dispatchers.Default, platform.context)
    }

    @Test fun `dataRoot is paths_node and the store is opened there`() {
        val built = build()
        assertEquals(setup.paths.node, built.platform.dataRoot)
        assertEquals(setup.paths.node, built.platform.storeRoot)
        assertSame(built.store, built.platform.sessions)
        assertSame(built.store, built.platform.meta)
        assertSame(hosts, built.hosts)
        assertTrue(File(setup.paths.node, "mike.lock").isFile)
        assertEquals(42L, built.platform.clock())
        // The memory lives under the node folder and is the one store the engines got.
        assertEquals(2, memories.size)
        assertSame(built.platform.memory, memories[0])
        assertSame(built.platform.memory, memories[1])
    }

    @Test fun `the engines are exactly CODEX and CLAUDE, with the hosts' status flows`() {
        val engines = build().platform.engines
        assertEquals(setOf(EngineKind.CODEX, EngineKind.CLAUDE), engines.keys)
        assertSame(codexEngine, engines.getValue(EngineKind.CODEX).engine)
        assertSame(claudeEngine, engines.getValue(EngineKind.CLAUDE).engine)
        assertSame(hosts.codexChat.status, engines.getValue(EngineKind.CODEX).runtime)
        assertSame(hosts.claude.status, engines.getValue(EngineKind.CLAUDE).runtime)
    }

    @Test fun `prepare of CODEX prepares the chat host once and the account host not at all`() = runTest {
        val engines = build().platform.engines
        engines.getValue(EngineKind.CODEX).prepare()
        assertEquals(1, setup.chat.prepares.get())
        assertEquals(0, setup.account.prepares.get())
        assertEquals(0, setup.claude.prepares.get())
        engines.getValue(EngineKind.CLAUDE).prepare()
        assertEquals(1, setup.claude.prepares.get())
        assertEquals(1, setup.chat.prepares.get())
    }

    @Test fun `forgetChat of CLAUDE forgets on the host`() = runTest {
        val engines = build().platform.engines
        engines.getValue(EngineKind.CLAUDE).forgetChat("chat-7")
        assertEquals(listOf("chat-7"), setup.forgotten)
        engines.getValue(EngineKind.CODEX).forgetChat("chat-8")
        assertEquals(listOf("chat-7"), setup.forgotten)
    }

    @Test fun `the vault is on codex-home and codex-accounts`() {
        val vault = build().platform.codexAccounts!!
        assertNull(vault.captureActive("nobody"))
        setup.paths.codexHome.mkdirs()
        File(setup.paths.codexHome, "auth.json").writeText("""{"auth_mode":"chatgpt"}""")
        assertNotNull(vault.captureActive("someone"))
        assertTrue(setup.paths.codexAccounts.list()!!.isNotEmpty())
        // Nothing of the vault is written anywhere else under the root.
        assertEquals(setOf("codex-accounts", "codex-home", "node"), setup.root.list()!!.toSet())
    }

    @Test fun `the default node name is the computer name cut to 40, This computer when blank`() {
        assertEquals("DESK-1", build("  DESK-1 ").platform.defaults.nodeName)
        assertEquals("DESK-1", codexNames.last())
        opened.removeLast().close()
        val long = "N".repeat(39) + "XYZ"
        assertEquals("N".repeat(39) + "X", build(long).platform.defaults.nodeName)
        opened.removeLast().close()
        assertEquals("This computer", build("   ").platform.defaults.nodeName)
        assertEquals("This computer", codexNames.last())
        opened.removeLast().close()
        // A surrogate pair is never cut in half.
        val emoji = "😀"
        assertEquals("a".repeat(39), DesktopNodeFactory.defaultNodeName("a".repeat(39) + emoji))
        assertEquals("This computer", DesktopNodeFactory.defaultNodeName(""))
        // A name the user set wins for Codex's instructions; Claude reads the name each time.
        var current = "Studio"
        build("DESK-1", { current })
        assertEquals("Studio", codexNames.last())
        current = "Office"
        assertEquals("Office", claudeNames.last()())
    }

    @Test fun `the platform's updater is the one given`() {
        val updater = object : NodeUpdater {
            override val state: StateFlow<AppUpdate> = MutableStateFlow(AppUpdate())
            override suspend fun check() = Unit
            override suspend fun download() = Unit
            override suspend fun install() = Unit
        }
        assertSame(updater, build(updater = updater).platform.updater)
    }

    @Test fun `the secret box is the one given, and its failure reaches the node as a lost key`() {
        val built = build()
        assertSame(box, built.platform.secrets)
        val keyFile = File(built.platform.dataRoot, "permission.key")
        val first = PermissionSeal(keyFile, built.platform.secrets)
        assertFalse(first.keyWasLost)
        val full = first.signDefault(PermissionLevel.FULL)
        val saved = keyFile.readBytes()

        box.failing = true
        try {
            built.platform.secrets.open(saved)
            fail("the box's failure is not swallowed")
        } catch (_: IOException) {
        }
        val failed = PermissionSeal(keyFile, built.platform.secrets)
        assertTrue(failed.keyWasLost)
        assertEquals(PermissionLevel.ASK, failed.readDefault(full))
        assertTrue(saved.contentEquals(keyFile.readBytes()))

        box.failing = false
        assertEquals(PermissionLevel.FULL, PermissionSeal(keyFile, built.platform.secrets).readDefault(full))
    }

    @Test fun `close closes the store, and a second build on the same root then succeeds`() {
        val first = build()
        try {
            build()
            fail("a second store on the same root while the first is open")
        } catch (_: IllegalStateException) {
        }
        first.close()
        val second = build()
        assertEquals(first.platform.info.id, second.platform.info.id)
    }

    @Test fun `a failed build closes the store it opened`() {
        val failing = DesktopNodeFactory(
            codex = { _, _, _ -> throw IllegalStateException("no engine") },
            claude = { _, _, _ -> claudeEngine },
        )
        try {
            failing.build(hosts, version, box, NodeUpdater.None, "DESK", { "" })
            fail("the engine failed")
        } catch (_: IllegalStateException) {
        }
        build()
    }
}
