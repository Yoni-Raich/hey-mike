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

import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ApprovalKind
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ApprovalCardsTest {
    @get:Rule val temp = TemporaryFolder()

    private lateinit var store: JvmSessionStore
    private lateinit var refs: FileRefs
    private lateinit var chat: String
    private lateinit var project: File
    private lateinit var outside: File
    private val built = mutableListOf<ApprovalCard>()

    @Before
    fun setUp() = runBlocking {
        val base = File(temp.root, "שולחן העבודה")
        store = JvmSessionStore(File(base, "mike data"))
        project = File(base, "הפרויקט שלי").apply { mkdirs() }
        outside = File(base, "פרטי").apply { mkdirs() }
        chat = store.createSession(EngineKind.CODEX).id
        store.update(chat) { it.copy(folder = project.path) }
        refs = FileRefs(store) { id -> store.meta.value[id]?.folder }
    }

    @After
    fun tearDown() {
        // No card of any test names a path of the computer whole.
        for (card in built) {
            for (path in card.files + listOfNotNull(card.workingFolder)) {
                assertFalse("$path is absolute", File(path).isAbsolute || path.startsWith("/") || path.startsWith("\\") || path.contains(':'))
                assertFalse(path, path.contains(temp.root.name))
            }
        }
        store.close()
    }

    private fun card(method: String, kind: EngineKind = EngineKind.CODEX, waitingSince: Long = 1_234, details: JsonObjectBuilder.() -> Unit): ApprovalCard =
        approvalCard(EngineEvent.Approval("req-1", method, buildJsonObject(details)), kind, chat, refs, waitingSince).also { built += it }

    @Test
    fun `a Codex command approval - COMMAND, the command, the working folder relative to the project root`() {
        val card = card("item/commandExecution/requestApproval") {
            put("command", "gradlew.bat test --no-daemon"); put("cwd", File(project, "app").path); put("reason", "Run the tests")
        }
        assertEquals(ApprovalKind.COMMAND, card.kind)
        assertEquals("gradlew.bat test --no-daemon", card.command)
        assertEquals("app", card.workingFolder)
        assertEquals("Run the tests", card.reason)
        assertEquals(setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY), card.choices)
        assertTrue(card.title.isNotBlank())
        assertFalse(card.summary.contains(project.path))
        // The project root itself shows as ".".
        assertEquals(".", card("execCommandApproval") { putJsonArray("command") { add("git"); add("status") }; put("cwd", project.path) }.workingFolder)
    }

    @Test
    fun `the command is the engine's text, unchanged`() {
        val text = "echo \"שלום\" && rm -rf build   # keep the spaces"
        assertEquals(text, card("item/commandExecution/requestApproval") { put("command", text) }.command)
    }

    @Test
    fun `a Codex patch approval with three files, one outside - two files, and the outside path in full under the sentence`() {
        val card = card("applyPatchApproval") {
            put("reason", "Fix the build")
            putJsonObject("fileChanges") {
                put(File(project, "src/main.kt").path, buildJsonObject { put("type", "update") })
                put(File(project, "docs/read me.md").path, buildJsonObject { put("type", "add") })
                put(File(outside, "secrets.txt").path, buildJsonObject { put("type", "update") })
            }
        }
        assertEquals(ApprovalKind.FILE_CHANGE, card.kind)
        assertEquals(listOf("src/main.kt", "docs/read me.md"), card.files)
        // I4 of the review: the card shows where the write goes, in full, on this computer's own screen.
        assertTrue(card.summary, card.summary.endsWith("and 1 path outside this chat's folders:\n" + File(outside, "secrets.txt").path))
        // A UI on another machine gets the count only.
        val remote = card.forRemoteUi()
        assertTrue(remote.summary, remote.summary.endsWith("and 1 path outside this chat's folders"))
        assertFalse(remote.summary.contains("secrets"))
        assertFalse(remote.summary.contains(outside.path))
        assertEquals(card.copy(summary = remote.summary), remote)

        val two = card("item/permissions/requestApproval") {
            putJsonObject("permissions") {
                putJsonObject("fileSystem") {
                    putJsonArray("read") { add(File(outside, "a").path); add(File(project, "b").path) }
                    putJsonArray("write") { add(File(outside, "c").path) }
                }
            }
        }
        assertEquals(listOf("b"), two.files)
        assertTrue(two.summary, two.summary.endsWith("and 2 paths outside this chat's folders:\n" + File(outside, "a").path + "\n" + File(outside, "c").path))
        assertTrue(two.forRemoteUi().summary.endsWith("and 2 paths outside this chat's folders"))
        // Nothing outside: no sentence.
        assertFalse(card("item/commandExecution/requestApproval") { put("command", "ls") }.summary.contains("outside"))
    }

    @Test
    fun `a Claude Bash, Edit, WebFetch and other tool - COMMAND, FILE_CHANGE, NETWORK, TOOL`() {
        fun claude(tool: String, kind: String, more: JsonObjectBuilder.() -> Unit = {}) = card("claude/can_use_tool", EngineKind.CLAUDE) {
            put("tool", tool); put("kind", kind); put("cwd", project.path); more()
        }
        val bash = claude("Bash", "command") { put("command", "npm test") }
        assertEquals(ApprovalKind.COMMAND, bash.kind)
        assertEquals("npm test", bash.command)
        assertEquals(".", bash.workingFolder)
        val edit = claude("Edit", "file") { put("path", File(project, "src/app.ts").path) }
        assertEquals(ApprovalKind.FILE_CHANGE, edit.kind)
        assertEquals(listOf("src/app.ts"), edit.files)
        assertEquals(ApprovalKind.NETWORK, claude("WebFetch", "tool") { put("input", "{\"url\":\"https://example.com\"}") }.kind)
        assertEquals(ApprovalKind.NETWORK, claude("WebSearch", "tool").kind)
        assertEquals(ApprovalKind.TOOL, claude("mcp__files__list", "tool").kind)
        // A file outside the chat's folders is left out and counted.
        val away = claude("Write", "file") { put("path", File(outside, "x.txt").path) }
        assertEquals(ApprovalKind.FILE_CHANGE, away.kind)
        assertTrue(away.files.isEmpty())
        assertTrue(away.summary, away.summary.endsWith("and 1 path outside this chat's folders:\n" + File(outside, "x.txt").path))
    }

    @Test
    fun `an unknown method - OTHER with a title that is not empty`() {
        val card = card("item/somethingNew/requestApproval") { put("reason", "New") }
        assertEquals(ApprovalKind.OTHER, card.kind)
        assertTrue(card.title.isNotBlank())
        assertNotNull(card.summary)
        assertNull(card.command)
    }

    @Test
    fun `no absolute path appears in files or workingFolder for any of them`() {
        card("item/commandExecution/requestApproval") { put("command", "dir"); put("cwd", outside.path) }.also {
            assertNull(it.workingFolder)
            assertTrue(it.summary.endsWith("and 1 path outside this chat's folders:\n" + outside.path))
            assertTrue(it.forRemoteUi().summary.endsWith("and 1 path outside this chat's folders"))
        }
        card("item/fileChange/requestApproval") { put("grantRoot", "C:\\Windows") }
        card("item/fileChange/requestApproval") { put("grantRoot", File(project, "src").path) }.also { assertEquals(listOf("src"), it.files) }
        card("claude/can_use_tool", EngineKind.CLAUDE) { put("tool", "Edit"); put("kind", "file"); put("path", "relative/only.txt") }
        card("claude/can_use_tool", EngineKind.CLAUDE) { put("tool", "Read"); put("kind", "tool"); put("cwd", "\\\\server\\share") }
        // A file of the chat's private folder is shown relative to it too.
        val private = File(store.privateFolder(chat), "images/shot.png").path
        card("claude/can_use_tool", EngineKind.CLAUDE) { put("tool", "Edit"); put("kind", "file"); put("path", private) }.also {
            assertEquals(listOf("images/shot.png"), it.files)
        }
        // The tearDown checks every card these tests built.
        assertTrue(built.size >= 6)
    }

    @Test
    fun `waitingSince is the given time`() {
        assertEquals(98_765L, card("item/commandExecution/requestApproval", waitingSince = 98_765) { put("command", "ls") }.waitingSince)
        assertEquals("req-1", card("item/commandExecution/requestApproval") { put("command", "ls") }.id)
    }
}
