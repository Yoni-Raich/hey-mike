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

import dev.androidagent.core.AgentTaskStatus
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.EngineKind
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.core.capabilities
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Engine
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MovePin
import dev.androidagent.node.PinChat
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RenameChat
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SetChatFolder
import dev.androidagent.node.SetPlanMode
import dev.androidagent.node.testkit.nodeViolations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

/** The chat intents of task 9 on the real node, over the real store in a folder with a Hebrew name. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatIntentsTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: LocalNodeHarness? = null

    private fun TestScope.harness(): LocalNodeHarness = LocalNodeHarness(this, temp.root).also { opened = it }

    @After
    fun close() {
        opened?.close()
    }

    private fun id() = UUID.randomUUID().toString()

    private suspend fun LocalNodeHarness.perform(intent: Intent, origin: Origin = Origin.Local): IntentResult {
        val result = node.perform(intent, origin)
        quiet()
        return result
    }

    private suspend fun LocalNodeHarness.refusal(intent: Intent, origin: Origin = Origin.Local): IntentResult.Refused =
        perform(intent, origin) as? IntentResult.Refused ?: throw AssertionError("$intent was not refused")

    private suspend fun LocalNodeHarness.accepted(intent: Intent, origin: Origin = Origin.Local): IntentResult.Accepted =
        perform(intent, origin) as? IntentResult.Accepted ?: throw AssertionError("$intent was not accepted: ${node.perform(intent, origin)}")

    private suspend fun LocalNodeHarness.newChat(engine: Engine? = null, folder: String? = null, origin: Origin = Origin.Local): String =
        accepted(CreateChat(id(), engine, folder), origin).value!!

    private suspend fun LocalNodeHarness.chat(chatId: String) = node.chat(chatId).first()

    private fun folder(name: String): File = File(temp.root, name).apply { mkdirs() }

    private suspend fun LocalNodeHarness.say(chatId: String, text: String) {
        store.append(ChatMessage(id(), chatId, "user", text, now()))
        quiet()
    }

    @Test
    fun `a folder inside the store's root, a folder that contains it, a file, a missing folder and a relative path are each INVALID`() = runTest {
        val h = harness()
        h.quiet()
        val file = File(temp.root, "קובץ רגיל.txt").apply { writeText("x") }
        val bad = mapOf(
            File(h.storeRoot, "בפנים").apply { mkdirs() }.path to FolderSentences.INSIDE_MIKE,
            File(h.dataRoot, "בפנים").apply { mkdirs() }.path to FolderSentences.INSIDE_MIKE,
            temp.root.path to FolderSentences.HOLDS_MIKE,
            file.path to FolderSentences.NOT_A_FOLDER,
            File(temp.root, "אין כאן תיקייה").path to FolderSentences.MISSING,
            "פרויקטים${File.separator}קוד" to FolderSentences.RELATIVE,
        )
        for ((path, sentence) in bad) {
            val refused = h.refusal(CreateChat(id(), folder = path))
            assertEquals(path, RefusalCode.INVALID, refused.code)
            assertEquals(path, sentence, refused.message)
        }
        assertEquals("No chat was made", emptyList<Any>(), h.node.state.value.chats)
        assertEquals(emptyList<Any>(), h.node.state.value.recentFolders)

        // SetChatFolder checks the same.
        val chatId = h.newChat()
        for ((path, sentence) in bad) {
            val refused = h.refusal(SetChatFolder(id(), chatId, path))
            assertEquals(path, RefusalCode.INVALID, refused.code)
            assertEquals(path, sentence, refused.message)
        }
        assertNull(h.chat(chatId).summary!!.folder)
    }

    /**
     * C2 of the review: a project folder that is, lies in or holds an engine's own settings (the
     * standard places under the user's home, and those the platform names) is refused with one
     * sentence. The home here is a temporary folder; nothing of the user's own is touched.
     */
    @Test
    fun `a folder that is, lies in or holds Codex's or Claude's settings is INVALID`() = runTest {
        val h = harness()
        h.quiet()
        val codexHome = File(h.userHome, ".codex").apply { mkdirs() }
        val claudeHome = File(h.userHome, ".claude").apply { mkdirs() }
        val bad = mapOf(
            h.userHome.apply { mkdirs() }.path to FolderSentences.HOLDS_ENGINE_SETTINGS,
            codexHome.path to FolderSentences.IN_ENGINE_SETTINGS,
            claudeHome.path to FolderSentences.IN_ENGINE_SETTINGS,
            File(codexHome, "תוספים").apply { mkdirs() }.path to FolderSentences.IN_ENGINE_SETTINGS,
            File(claudeHome, "projects").apply { mkdirs() }.path to FolderSentences.IN_ENGINE_SETTINGS,
        )
        for ((path, sentence) in bad) {
            val refused = h.refusal(CreateChat(id(), folder = path))
            assertEquals(path, RefusalCode.INVALID, refused.code)
            assertEquals(path, sentence, refused.message)
        }
        val chatId = h.newChat()
        for ((path, sentence) in bad) {
            assertEquals(path, sentence, h.refusal(SetChatFolder(id(), chatId, path)).message)
        }
        // A folder inside the home that holds neither is taken.
        val project = File(h.userHome, "פרויקט שלי").apply { mkdirs() }
        h.newChat(folder = project.path)
        assertEquals(
            "This folder holds Codex's or Claude's own settings. Choose a folder that does not, for example a folder inside it.",
            FolderSentences.HOLDS_ENGINE_SETTINGS,
        )
    }

    @Test
    fun `a chat saved with such a folder before the rule takes no new turn`() = runTest {
        val h = harness()
        h.quiet()
        h.accepted(dev.androidagent.node.AcceptConsent(id(), 1))
        val chatId = h.newChat(folder = folder("פרויקט").path)
        // As a chat made before the rule: its saved folder is the home that holds .codex.
        File(h.userHome, ".codex").mkdirs()
        h.platform.meta.update(chatId) { it.copy(folder = h.userHome.canonicalPath) }
        h.quiet()
        val refused = h.refusal(dev.androidagent.node.Submit(id(), chatId, "Hello"))
        assertEquals(RefusalCode.INVALID, refused.code)
        assertEquals(FolderSentences.CHAT_IN_ENGINE_SETTINGS, refused.message)
        assertTrue("No turn ran", h.codex.turns.isEmpty() && h.claude.turns.isEmpty())
    }

    @Test
    fun `the folders the platform names, the standard places and the environment's are all protected`() {
        val home = File(temp.root, "בית")
        val env = mapOf("CODEX_HOME" to File(temp.root, "codex אחר").path, "CLAUDE_CONFIG_DIR" to File(temp.root, "claude אחר").path)
        val folders = EngineSettingsFolders.standard(env, home)
        assertEquals(
            setOf(File(home, ".codex"), File(home, ".claude"), File(home, ".claude.json"), File(temp.root, "codex אחר"), File(temp.root, "claude אחר")),
            folders.toSet(),
        )
        val other = File(temp.root, "codex אחר").apply { mkdirs() }
        val check = checkProjectFolder(other.path, emptyList(), folders)
        assertEquals(FolderCheck.Refused(FolderSentences.IN_ENGINE_SETTINGS), check)
        // A folder beside them is taken.
        assertTrue(checkProjectFolder(File(temp.root, "פרויקט").apply { mkdirs() }.path, emptyList(), folders) is FolderCheck.Taken)
    }

    @Test
    fun `a folder with spaces and Hebrew letters is taken, and the chat's workspace is that folder while its private folder is not`() = runTest {
        val h = harness()
        h.quiet()
        val project = folder("הפרויקט שלי/קוד ראשי")
        val chatId = h.newChat(folder = project.path)

        val shown = h.chat(chatId).summary!!.folder!!
        assertEquals(project.canonicalPath, shown.path)
        assertEquals("קוד ראשי", shown.name)
        assertFalse(shown.missing)
        assertEquals(project.canonicalFile, h.store.workspace(chatId).canonicalFile)
        val private = h.store.privateFolder(chatId).canonicalFile
        assertNotEquals(project.canonicalFile, private)
        assertFalse("The private folder is not in the project", private.toPath().startsWith(project.canonicalFile.toPath()))
        assertTrue("The private folder is the store's", private.toPath().startsWith(h.storeRoot.canonicalFile.toPath()))
        assertEquals(listOf(project.canonicalPath), h.node.state.value.recentFolders.map { it.path })
        assertTrue(h.chat(chatId).composer.canSubmit)
    }

    @Test
    fun `from a remote UI a folder in recentFolders is taken and any other is NOT_ALLOWED`() = runTest {
        val h = harness()
        h.quiet()
        val known = folder("ידוע")
        val other = folder("אחר")
        h.newChat(folder = known.path)
        val recent = h.node.state.value.recentFolders.single().path
        val remote = Origin.Remote("phone-ui")

        val chatId = h.newChat(folder = recent, origin = remote)
        assertEquals(known.canonicalPath, h.chat(chatId).summary!!.folder!!.path)
        assertEquals(RefusalCode.NOT_ALLOWED, h.refusal(CreateChat(id(), folder = other.path), remote).code)
        val blank = h.newChat(origin = remote)
        assertEquals(RefusalCode.NOT_ALLOWED, h.refusal(SetChatFolder(id(), blank, other.path), remote).code)
        h.accepted(SetChatFolder(id(), blank, recent), remote)
        assertEquals(3, h.node.state.value.chats.size)
    }

    @Test
    fun `the new chat's id is a plain id (letters, digits, dashes) and two creates give two ids`() = runTest {
        val h = harness()
        h.quiet()
        val a = h.newChat()
        val b = h.newChat(Engine.CLAUDE)
        val plain = Regex("[a-z0-9-]+")
        assertTrue(a, plain.matches(a))
        assertTrue(b, plain.matches(b))
        assertNotEquals(a, b)
        assertEquals(setOf(a, b), h.store.sessions.value.map { it.id }.toSet())
        assertEquals(EngineKind.CLAUDE, h.store.sessions.value.single { it.id == b }.engine)
        assertEquals(RefusalCode.UNSUPPORTED, h.refusal(CreateChat(id(), Engine.ANTIGRAVITY)).code)
    }

    @Test
    fun `the folder cannot change after the first message`() = runTest {
        val h = harness()
        h.quiet()
        val first = folder("ראשון")
        val second = folder("שני")
        val chatId = h.newChat()
        assertTrue(h.chat(chatId).composer.canChangeFolder)
        h.accepted(SetChatFolder(id(), chatId, first.path))
        assertEquals(first.canonicalPath, h.chat(chatId).summary!!.folder!!.path)
        h.accepted(SetChatFolder(id(), chatId, null))
        assertNull(h.chat(chatId).summary!!.folder)
        h.accepted(SetChatFolder(id(), chatId, first.path))

        h.say(chatId, "Hello")
        assertFalse(h.chat(chatId).composer.canChangeFolder)
        assertEquals(RefusalCode.CONFLICT, h.refusal(SetChatFolder(id(), chatId, second.path)).code)
        assertEquals(RefusalCode.CONFLICT, h.refusal(SetChatFolder(id(), chatId, null)).code)
        assertEquals(first.canonicalPath, h.chat(chatId).summary!!.folder!!.path)
    }

    @Test
    fun `deleting a chat whose helper runs is BUSY`() = runTest {
        val h = harness()
        h.quiet()
        val chatId = h.newChat()
        fun helper(status: AgentTaskStatus) = SessionAgentTask(
            id = "helper-1", requestId = "r1", parentSessionId = chatId, title = "Helper", task = "Look",
            engine = EngineKind.CODEX, createdAt = 0, status = status.wire,
        )
        h.node.core.helperTasks.value = mapOf(chatId to listOf(helper(AgentTaskStatus.RUNNING)))
        h.quiet()
        assertEquals(RefusalCode.BUSY, h.refusal(DeleteChat(id(), chatId)).code)
        assertFalse(h.chat(chatId).gone)

        h.node.core.helperTasks.value = mapOf(chatId to listOf(helper(AgentTaskStatus.COMPLETED)))
        h.quiet()
        h.accepted(DeleteChat(id(), chatId))
        assertTrue(h.chat(chatId).gone)
    }

    @Test
    fun `deleting forgets the platform's files for it`() = runTest {
        val h = harness()
        h.quiet()
        val chatId = h.newChat(Engine.CLAUDE)
        // One turn, so the chat has a thread and Claude an idle process for it.
        h.node.core.queue.submit(QueuedTurn("t1", chatId, "Hello"))
        h.quiet()
        val thread = h.store.sessions.value.single { it.id == chatId }.engineThreadId!!
        h.accepted(SaveDraft(id(), chatId, "Half a thought"))
        h.node.core.queue.hold(chatId, dev.androidagent.core.QueueHold.STOPPED)
        val private = h.store.privateFolder(chatId)
        assertTrue(private.isDirectory)

        h.accepted(DeleteChat(id(), chatId))
        assertEquals(listOf(EngineKind.CLAUDE to chatId), h.forgotten.toList())
        assertEquals("The idle Claude process of the chat ended", listOf(thread), h.claude.ended)
        assertTrue(h.chat(chatId).gone)
        assertFalse(private.exists())
        assertNull(h.store.composerDraft(chatId))
        assertTrue(chatId !in h.node.core.queue.holds.value)
        assertTrue(chatId !in h.node.core.chatIntents.drafts.value)
    }

    @Test
    fun `a blank chat left from the last run is gone after start-up, a chat with one message is not`() = runTest {
        val h = harness()
        h.quiet()
        val blank = h.newChat()
        val started = h.newChat()
        h.say(started, "Hello")
        val drafted = h.newChat()
        h.accepted(SaveDraft(id(), drafted, "Not sent yet"))
        val project = folder("פרויקט ריק")
        val blankInFolder = h.newChat(folder = project.path)

        h.restart()
        h.quiet()
        val ids = h.node.state.value.chats.map { it.id }.toSet()
        assertTrue(blank !in ids)
        assertTrue(blankInFolder !in ids)
        assertTrue(started in ids)
        assertTrue("A blank chat that holds a draft stays", drafted in ids)
        assertTrue(h.chat(blank).gone)
        assertTrue("The project folder is not touched", project.isDirectory)
    }

    @Test
    fun `MovePin before a chat and to the end, ten times in a row, keeps orders unique`() = runTest {
        val h = harness()
        h.quiet()
        val chats = List(4) { h.newChat() }
        for (chatId in chats) h.accepted(PinChat(id(), chatId, pinned = true))
        fun pinned() = h.node.state.value.chats.filter { it.pinned }.sortedBy { it.pinOrder }.map { it.id }
        fun unique() = h.node.state.value.chats.filter { it.pinned }.map { it.pinOrder }.let { it.size == it.toSet().size && it.all { o -> o >= 1 } }
        assertEquals(chats, pinned())

        val expected = chats.toMutableList()
        repeat(10) { round ->
            val moving = expected[(round * 3 + 1) % expected.size]
            val before = if (round % 3 == 2) null else expected.first { it != moving }
            h.accepted(MovePin(id(), moving, before))
            expected.remove(moving)
            expected.add(if (before == null) expected.size else expected.indexOf(before), moving)
            assertEquals("Round $round", expected, pinned())
            assertTrue("Round $round: orders are unique", unique())
        }
        // Squeezed between the same two chats again and again, there is no room left: the move renumbers and stays right.
        repeat(12) {
            val moving = expected[2]
            h.accepted(MovePin(id(), moving, expected[1]))
            expected.remove(moving)
            expected.add(expected.indexOf(expected[1]), moving)
            assertEquals(expected, pinned())
            assertTrue(unique())
        }
        h.accepted(PinChat(id(), chats[0], pinned = false))
        assertEquals(expected - chats[0], pinned())
        assertEquals(RefusalCode.INVALID, h.refusal(MovePin(id(), chats[0], null)).code)
        assertEquals(emptyList<String>(), nodeViolations(h.node.state.value, chats.map { h.chat(it) }))
    }

    @Test
    fun `a draft is on disk after 150 ms and survives a restart`() = runTest {
        val h = harness()
        h.quiet()
        val chatId = h.newChat()
        val start = h.chat(chatId).draft
        h.node.perform(SaveDraft(id(), chatId, "טיוטה ראשונה"))
        h.advance(100)
        h.node.perform(SaveDraft(id(), chatId, "טיוטה שנייה"))
        h.advance(149)
        assertNull("Not written while the text is not quiet", h.store.composerDraft(chatId))
        h.advance(1)
        assertEquals("טיוטה שנייה", h.store.composerDraft(chatId))
        assertEquals(start.version, h.chat(chatId).draft.version)

        h.restart()
        h.quiet()
        assertEquals("טיוטה שנייה", h.chat(chatId).draft.text)
    }

    @Test
    fun `a draft is written at once when the node closes, and the node's own text moves its version`() = runTest {
        val h = harness()
        h.quiet()
        val chatId = h.newChat()
        val before = h.chat(chatId).draft.version
        h.node.core.chatIntents.setDraftByNode(chatId, "Given back")
        h.quiet()
        assertEquals(before + 1, h.chat(chatId).draft.version)
        h.node.perform(SaveDraft(id(), chatId, "Typed"))
        assertEquals(before + 1, h.node.core.chatIntents.drafts.value.getValue(chatId).version)
        // No time passes: the write is still waiting when the node closes, and the close makes it.
        assertNotEquals("Typed", h.store.composerDraft(chatId))
        h.restart()
        h.quiet()
        assertEquals("Typed", h.chat(chatId).draft.text)
    }

    @Test
    fun `plan mode on an engine that cannot plan is UNSUPPORTED`() = runTest {
        val h = harness()
        h.quiet()
        h.node.core.engineIntents.capabilities.update { it + (EngineKind.CLAUDE to EngineKind.CLAUDE.capabilities.copy(supportsPlanMode = false)) }
        val claude = h.newChat(Engine.CLAUDE)
        val codex = h.newChat(Engine.CODEX)
        assertEquals(RefusalCode.UNSUPPORTED, h.refusal(SetPlanMode(id(), claude, on = true)).code)
        assertFalse(h.chat(claude).planMode)
        h.accepted(SetPlanMode(id(), claude, on = false))
        h.accepted(SetPlanMode(id(), codex, on = true))
        assertTrue(h.chat(codex).planMode)
        assertTrue(h.store.meta.value.getValue(codex).planMode)
    }

    @Test
    fun `recent folders keep the latest ten, newest first, no doubles`() = runTest {
        val h = harness()
        h.quiet()
        val folders = List(12) { folder("תיקייה $it") }
        for (f in folders) {
            h.newChat(folder = f.path)
            h.advance(10)
        }
        assertEquals(folders.takeLast(10).reversed().map { it.canonicalPath }, h.node.state.value.recentFolders.map { it.path })

        // The same folder again, typed another way, moves to the front and is listed once.
        h.newChat(folder = File(folders[5], "..${File.separator}תיקייה 5").path)
        val recent = h.node.state.value.recentFolders.map { it.path }
        assertEquals(10, recent.size)
        assertEquals(folders[5].canonicalPath, recent.first())
        assertEquals(recent.size, recent.toSet().size)
        assertEquals(listOf(11, 10, 9, 8, 7, 6, 4, 3, 2).map { folders[it].canonicalPath }, recent.drop(1))
    }

    @Test
    fun `a chat whose folder was deleted shows missing and FOLDER_MISSING`() = runTest {
        val h = harness()
        h.quiet()
        val project = folder("ימחק בקרוב")
        val chatId = h.newChat(folder = project.path)
        h.say(chatId, "Hello")
        assertTrue(project.delete())

        h.accepted(MarkSeen(id(), chatId))
        val chat = h.chat(chatId)
        assertTrue(chat.summary!!.folder!!.missing)
        assertEquals(ComposerBlock.FOLDER_MISSING, chat.composer.blocked)
        assertFalse(chat.composer.canSubmit)
        assertEquals(emptyList<String>(), nodeViolations(h.node.state.value, listOf(chat)))

        // After a restart too, before any intent.
        h.restart()
        h.quiet()
        assertTrue(h.chat(chatId).summary!!.folder!!.missing)

        // A missing folder may be replaced, also after the first message.
        val replacement = folder("החדשה")
        h.accepted(SetChatFolder(id(), chatId, replacement.path))
        val moved = h.chat(chatId)
        assertEquals(replacement.canonicalPath, moved.summary!!.folder!!.path)
        assertFalse(moved.summary!!.folder!!.missing)
        assertNull(moved.composer.blocked)
    }

    /**
     * M5 of the review: a turn that starts later (here a waiting turn the queue starts) checks the
     * folder again: the run does not reach the engine, says why, and the chat shows the folder missing.
     */
    @Test
    fun `a waiting turn whose folder went meanwhile fails with the sentence and opens no thread`() = runTest {
        val h = harness()
        h.quiet()
        val project = folder("ילך בקרוב")
        val chatId = h.newChat(folder = project.path)
        val opened = h.codex.opened.size
        assertTrue(project.delete())
        h.node.core.queue.enqueue(QueuedTurn("later", chatId, "Go on"))
        h.quiet()
        assertEquals("No thread was opened in a folder that is gone", opened, h.codex.opened.size)
        val chat = h.chat(chatId)
        assertEquals(FolderSentences.FOLDER_GONE, chat.run.failure)
        assertTrue(chat.summary!!.folder!!.missing)
    }

    @Test
    fun `a blank title is INVALID and a rename shows at once`() = runTest {
        val h = harness()
        h.quiet()
        val chatId = h.newChat()
        assertEquals(RefusalCode.INVALID, h.refusal(RenameChat(id(), chatId, "   ")).code)
        h.accepted(RenameChat(id(), chatId, "  טיול לחיפה "))
        assertEquals("טיול לחיפה", h.chat(chatId).summary!!.title)
        assertFalse(h.chat(chatId).summary!!.titlePending)
    }
}
