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

import dev.androidagent.core.ChatContext
import dev.androidagent.core.EngineKind
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.UserMemoryStore
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * At ASK the desktop starts Claude Code with `--settings <Mike's file>` whose `permissions.ask` names the files an
 * engine loads as settings from a project folder; at FULL it adds nothing. No real `claude` is started.
 */
class ClaudeAskSettingsTest {
    private val setup = FakeHostsSetup()

    @After fun cleanUp() = setup.delete()

    /** One recorded start: the files the host was asked to write and the arguments the engine built for them. */
    private class Start(val files: Map<String, String>, val args: List<String>, val paths: Map<String, String>)

    /** The host's startChat as a recorder; the paths are where the host would have written the files. */
    private fun recorder(into: MutableList<Start>): suspend (String, String, Map<String, String>, Map<String, String>, (Map<String, String>) -> List<String>) -> Process =
        { chatId, _, files, _, args ->
            val paths = files.keys.associateWith { File(File(setup.paths.node, "claude-chats\\$chatId"), it).absolutePath }
            into += Start(files, args(paths), paths)
            throw IllegalStateException("no process in tests")
        }

    private fun start(mode: String?): Start {
        val starts = mutableListOf<Start>()
        val wrapped = ClaudeAskSettings.wrap(recorder(starts))
        val base = listOfNotNull("-p", mode?.let { "--permission-mode" }, mode, "--append-system-prompt-file", "x")
        runCatching { runBlocking { wrapped("chat-1", "C:\\פרויקט", mapOf("mcp.json" to "{}"), emptyMap()) { base } } }
        return starts.single()
    }

    private fun settingsOf(start: Start): JsonObject {
        val at = start.args.indexOf("--settings")
        assertTrue("no --settings in ${start.args}", at >= 0)
        val path = start.args[at + 1]
        assertEquals(start.paths.getValue(ClaudeAskSettings.FILE), path)
        return Json.parseToJsonElement(start.files.getValue(ClaudeAskSettings.FILE)).jsonObject
    }

    private fun asked(settings: JsonObject): List<String> =
        settings.getValue("permissions").jsonObject.getValue("ask").jsonArray.map { it.jsonPrimitive.content }

    @Test fun `at ASK Claude gets Mike's settings file, after the engine's own arguments`() {
        val asked = start("acceptEdits")
        assertEquals(listOf("-p", "--permission-mode", "acceptEdits", "--append-system-prompt-file", "x"), asked.args.dropLast(2))
        assertEquals("--settings", asked.args[asked.args.size - 2])
        // The engine's own files are still written, untouched.
        assertEquals("{}", asked.files["mcp.json"])
        settingsOf(asked)
    }

    @Test fun `at FULL nothing is added`() {
        val full = start("bypassPermissions")
        assertEquals(listOf("-p", "--permission-mode", "bypassPermissions", "--append-system-prompt-file", "x"), full.args)
        assertFalse(full.args.contains("--settings"))
    }

    @Test fun `a start whose level cannot be read is treated as ASK`() {
        settingsOf(start(null))
        settingsOf(start("default"))
    }

    @Test fun `the settings only ask, and name every file an engine loads as settings from the project`() {
        val settings = settingsOf(start("acceptEdits"))
        // Nothing but ask rules: no allow, no deny, no hooks, no environment, no other key.
        assertEquals(setOf("permissions"), settings.keys)
        assertEquals(setOf("ask"), settings.getValue("permissions").jsonObject.keys)
        val rules = asked(settings)
        for (rule in listOf(
            "Edit(.mcp.json)", "Edit(.claude/**)", "Edit(.codex/**)", "Edit(.agents/**)",
            "Bash(*.mcp.json*)", "Bash(*.claude*)", "Bash(*.codex*)", "Bash(*.agents*)",
            "PowerShell(*.mcp.json*)", "PowerShell(*.claude*)", "PowerShell(*.codex*)", "PowerShell(*.agents*)",
        )) {
            assertTrue("missing $rule in $rules", rule in rules)
        }
        // Write(...) rules match nothing in Claude Code: file rules are written as Edit(...).
        assertTrue(rules.none { it.startsWith("Write(") })
        assertEquals(rules.size, (settings.getValue("permissions").jsonObject.getValue("ask") as JsonArray).toSet().size)
    }

    @Test fun `through the real engine, ASK starts with acceptEdits, the prompt tool and Mike's settings, FULL with none`() = runBlocking {
        val starts = mutableListOf<Start>()
        val hosts = DesktopHosts(
            paths = setup.paths,
            codexAccount = setup.account,
            codexChat = setup.chat,
            claude = setup.claude.apply { status.value = RuntimeStatus(RuntimePhase.READY, "Claude Code 2.1.337") },
            claudeStartChat = recorder(starts),
            claudeForget = {},
        )
        val parts = NodeParts({ _, c, _, _ -> c }, { it }, { it })
        val engine = DesktopEngines.claude(hosts, parts, UserMemoryStore(File(setup.paths.node, "memory")), { "Desk" })
        val project = File(setup.root, "project שלום").apply { mkdirs() }
        for (full in listOf(false, true)) {
            runCatching {
                val thread = engine.openSession(ChatContext("chat-$full", EngineKind.CLAUDE, fullAccess = full), project, null, null, emptyList())
                engine.startTurn(thread, "hello", emptyList())
            }
        }
        runCatching { engine.close() }
        assertEquals(2, starts.size)
        val (ask, full) = starts
        assertTrue(ask.args.containsAll(listOf("--permission-mode", "acceptEdits", "--permission-prompt-tool", "stdio")))
        settingsOf(ask)
        assertTrue(full.args.containsAll(listOf("--permission-mode", "bypassPermissions")))
        assertFalse(full.args.contains("--permission-prompt-tool"))
        assertFalse(full.args.contains("--settings"))
    }
}
