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

import dev.androidagent.core.EngineKind
import dev.androidagent.node.Delivery
import dev.androidagent.node.FileRoot
import dev.androidagent.node.MessageRole
import dev.androidagent.node.Submit
import dev.androidagent.node.conformance.ToolCallingEngine
import dev.androidagent.node.conformance.tool
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/** `show_media` on the node: files of the chat's folder by the file-reference rules; nothing written in a project folder. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatMediaTest : SubmitNodeTest() {
    private fun showMedia(vararg files: String) = buildJsonObject {
        put("files", JsonArray(files.map(::JsonPrimitive)))
        put("caption", "Look")
    }

    @Test
    fun `a project file is shown where it is, and nothing is written under the project folder`() = runTest {
        val h = harness(wrap = { ToolCallingEngine(it) })
        val project = File(root, "תיקיית פרויקט").apply { mkdirs() }
        File(project, "תמונה 1.png").writeText("png")
        val chatId = h.chatOn(EngineKind.CODEX, "media")
        h.store.update(chatId) { it.copy(folder = project.absolutePath) }
        val before = filesUnder(project).map { it.path to it.length() }

        h.script(chatId, ScriptedRun.build { tool("show_media", showMedia("chat:תמונה 1.png")); reply("Shown") })
        h.accepted(Submit(id(), chatId, "Show it", Delivery.SEND))
        h.quiet()

        val shown = h.chat(chatId).messages.single { it.role == MessageRole.ASSISTANT && it.text == "Look" }
        val ref = shown.attachments.single()
        assertEquals(FileRoot.PROJECT, ref.root)
        assertEquals("תמונה 1.png", ref.path)
        assertEquals(before, filesUnder(project).map { it.path to it.length() })
    }

    @Test
    fun `a name with dot-dot, an absolute path, a device name, a folded name or a link is refused by the file-reference rules`() = runTest {
        val h = harness(wrap = { ToolCallingEngine(it) })
        val project = File(root, "תיקיית פרויקט").apply { mkdirs() }
        File(project, "ok.png").writeText("png")
        val outside = File(root, "מחוץ").apply { mkdirs() }
        val secret = File(outside, "secret.png").apply { writeText("secret") }
        val link = File(project, "link")
        val linked = runCatching { Files.createSymbolicLink(link.toPath(), outside.toPath()) }.isSuccess || junction(link, outside)
        val chatId = h.chatOn(EngineKind.CODEX, "media")
        h.store.update(chatId) { it.copy(folder = project.absolutePath) }
        val before = filesUnder(project).map { it.path to it.length() }

        val refused = listOfNotNull(
            "../מחוץ/secret.png", secret.absolutePath, "chat:CON.png", "chat:a/../../מחוץ/secret.png",
            // Windows reads this name as ok.png: the rules refuse a name it would fold to another.
            "chat:ok.png.",
            "link/secret.png".takeIf { linked },
        )
        h.script(chatId, ScriptedRun.build { tool("show_media", showMedia(*(refused + "ok.png").toTypedArray())); reply("Shown") })
        h.accepted(Submit(id(), chatId, "Show them", Delivery.SEND))
        h.quiet()

        val shown = h.chat(chatId).messages.single { it.role == MessageRole.ASSISTANT && it.text == "Look" }
        assertEquals(listOf("ok.png"), shown.attachments.map { it.path })
        val result = h.codex.lastToolResult().second!!
        assertEquals(refused.size, result["notShown"]!!.jsonArray.size)
        assertEquals(before, filesUnder(project).map { it.path to it.length() })
        assertEquals("secret", secret.readText())
    }

    @Test
    fun `the fetcher refuses by the file-reference rules before anything reads the folder`() = runTest {
        val h = harness()
        val project = File(root, "תיקיית פרויקט").apply { mkdirs() }
        File(project, "ok.png").writeText("png")
        val outside = File(root, "מחוץ").apply { mkdirs() }
        File(outside, "secret.png").writeText("secret")
        val link = File(project, "link")
        val linked = runCatching { Files.createSymbolicLink(link.toPath(), outside.toPath()) }.isSuccess || junction(link, outside)
        val chatId = h.chatOn(EngineKind.CODEX, "media")
        h.store.update(chatId) { it.copy(folder = project.absolutePath) }
        h.quiet()
        val source = h.store.workspace(chatId)
        val target = h.store.privateFolder(chatId)
        val media = h.node.core.media

        assertEquals(File(project, "ok.png").canonicalFile, File(media.fetch(chatId, "chat:ok.png", source, target)).canonicalFile)
        val names = listOfNotNull("../מחוץ/secret.png", File(outside, "secret.png").absolutePath, "CON.png", "chat:ok.png.", "a\\..\\ok.png",
            "phone:ok.png", "link/secret.png".takeIf { linked })
        for (name in names) {
            val refusal = runCatching { media.fetch(chatId, name, source, target) }.exceptionOrNull()
            assertTrue("$name: $refusal", refusal is IllegalArgumentException && refusal.message == "not a file in this chat's folder")
        }
        // The private folder is the target, and nothing was copied anywhere.
        assertEquals(emptyList<File>(), filesUnder(File(target, "media")))
    }

    private fun junction(link: File, target: File): Boolean {
        if (File.separatorChar != '\\') return false
        val process = ProcessBuilder("cmd", "/c", "mklink", "/J", link.path, target.path).redirectErrorStream(true).start()
        return process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0 && link.isDirectory
    }
}
