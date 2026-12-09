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

package dev.androidagent.desktop.overlays

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.DeleteChatDialog
import dev.androidagent.desktop.app.DialogKind
import dev.androidagent.desktop.app.QuitDialog
import dev.androidagent.desktop.app.StopAllDialog
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.Intent
import dev.androidagent.node.StopAll
import dev.androidagent.node.UpdatePhase
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DialogsTest {
    private val busy = { _: CoroutineScope -> SampleNodes.busy() }

    /** busy() with the update downloaded and ready. */
    private val ready = { _: CoroutineScope -> SampleNodes.busy().readyUpdate() }

    private fun ScriptedNode.readyUpdate(): ScriptedNode = apply {
        setState { it.copy(update = it.update.copy(phase = UpdatePhase.READY, version = "2.5.0")) }
    }

    private fun AppTest.openDialog(kind: DialogKind) {
        ui.open(Surface.Dialog(kind))
        advance(0)
    }

    private fun AppTest.working(): Int = node.state.value.chats.count { it.inProgress }

    private fun primary(tag: String) = ComponentTags.dialogPrimary(tag)
    private fun secondary(tag: String) = ComponentTags.dialogSecondary(tag)

    @Test
    fun `Stop all shows the number of chats in progress and sends one StopAll`() = appTest(busy) {
        val n = working()
        assertTrue(n > 1)
        keys(Key.Period, ctrl = true, shift = true)
        assertEquals(Surface.Dialog(StopAllDialog), ui.surface)
        assertTrue(node(OverlaysTags.stopAllDialog).texts().contains("Stop $n working chats?"))
        node(primary(OverlaysTags.stopAllDialog)).performClick()
        advance(0)
        assertEquals(1, sent().count { it is StopAll })
        assertNull(ui.surface)
    }

    @Test
    fun `the count follows the state while the dialog is open`() = appTest(busy) {
        openDialog(StopAllDialog)
        val n = working()
        node.removeChat(SampleIds.WORKING)
        advance(0)
        assertEquals(n - 1, working())
        assertTrue(node(OverlaysTags.stopAllDialog).texts().contains("Stop ${n - 1} working chats?"))
        // Every working chat gone: the subject is gone, the dialog closes and sends nothing.
        for (chat in node.state.value.chats.filter { it.inProgress }) node.removeChat(chat.id)
        advance(0)
        assertNull(ui.surface)
        assertTrue(sent().none { it is StopAll })
    }

    @Test
    fun `Delete opens with the focus on Cancel, Enter there cancels, and Delete sends one DeleteChat`() = appTest(busy) {
        openDialog(DeleteChatDialog(SampleIds.IDLE))
        assertTrue(node(OverlaysTags.deleteDialog).texts().contains("Book club reading list"))
        assertTrue(node(secondary(OverlaysTags.deleteDialog)).isFocused())
        keys(Key.Enter)
        assertNull(ui.surface)
        assertTrue(sent().none { it is DeleteChat })
        gone()
        openDialog(DeleteChatDialog(SampleIds.IDLE))
        node(primary(OverlaysTags.deleteDialog)).performClick()
        advance(0)
        assertEquals(1, sent().count { it is DeleteChat })
        assertEquals(SampleIds.IDLE, lastSent<DeleteChat>().chatId)
        assertEquals(listOf("Chat deleted"), ui.toasts.map { it.text })
    }

    @Test
    fun `a refused delete shows the node's message`() = appTest(busy) {
        // A working chat with no pane: the node refuses, and the shell shows its words once.
        openDialog(DeleteChatDialog(SampleIds.WORKING))
        node(primary(OverlaysTags.deleteDialog)).performClick()
        advance(0)
        assertEquals(listOf("Stop the chat before you delete it."), ui.toasts.map { it.text })
        assertNull(ui.surface)
    }

    @Test
    fun `the delete dialog closes when its chat is gone`() = appTest(busy) {
        openDialog(DeleteChatDialog(SampleIds.IDLE))
        assertTrue(has(OverlaysTags.deleteDialog))
        node.removeChat(SampleIds.IDLE)
        advance(0)
        assertNull(ui.surface)
        assertFalse(has(OverlaysTags.deleteDialog))
        assertTrue(sent().none { it is DeleteChat })
    }

    @Test
    fun `quit with nothing working calls quit at once and sends nothing`() = appTest({ SampleNodes.empty() }) {
        keys(Key.Q, ctrl = true)
        assertNull("no dialog", ui.surface)
        assertEquals(Command.QUIT, ui.offered?.command)
        assertEquals(emptyList<Intent>(), sent())
    }

    @Test
    fun `quit with work sends StopAll and then quits`() = appTest(busy) {
        keys(Key.Q, ctrl = true)
        assertEquals(Surface.Dialog(QuitDialog), ui.surface)
        val text = node(OverlaysTags.quitDialog).texts()
        assertTrue(text, text.contains("Quit Mike?") && text.contains("${working()} chats are working."))
        assertNull(ui.offered)
        node(primary(OverlaysTags.quitDialog)).performClick()
        advance(0)
        assertEquals(1, sent().count { it is StopAll })
        assertEquals(Command.QUIT, ui.offered?.command)
        assertNull(ui.surface)
    }

    @Test
    fun `Restart sends InstallUpdate, Later sends nothing`() = appTest(ready) {
        openDialog(RestartToUpdateDialog)
        val text = node(OverlaysTags.restartDialog).texts()
        assertTrue(text, text.contains("Restart to update?") && text.contains("2.5.0") && text.contains("chats are working"))
        node(secondary(OverlaysTags.restartDialog)).performClick()
        advance(0)
        assertNull(ui.surface)
        assertTrue(sent().none { it is InstallUpdate })
        gone()
        openDialog(RestartToUpdateDialog)
        node(primary(OverlaysTags.restartDialog)).performClick()
        advance(0)
        assertEquals(1, sent().count { it is InstallUpdate })
        assertNull(ui.surface)
    }

    @Test
    fun `every dialog opens on its safe button, Enter and Esc there send nothing, and the focus comes back`() = appTest(ready) {
        ui.openChat(SampleIds.IDLE)
        advance(0)
        val field = compose.onNodeWithTag(ComposerTags.field(0))
        val dialogs = listOf(
            StopAllDialog to OverlaysTags.stopAllDialog,
            DeleteChatDialog(SampleIds.DONE) to OverlaysTags.deleteDialog,
            QuitDialog to OverlaysTags.quitDialog,
            RestartToUpdateDialog to OverlaysTags.restartDialog,
        )
        for ((kind, tag) in dialogs) {
            for (key in listOf(Key.Enter, Key.Escape)) {
                field.performClick()
                advance(0)
                assertTrue(field.isFocused())
                openDialog(kind)
                assertTrue("$tag: the safe button has the focus", node(secondary(tag)).isFocused())
                keys(key)
                assertNull("$tag: $key closes", ui.surface)
                gone()
                assertTrue("$tag: $key brings the focus back", field.isFocused())
            }
        }
        assertEquals("nothing but drafts and seen marks was sent", emptyList<Intent>(), sent().filter { it is StopAll || it is DeleteChat || it is InstallUpdate })
        assertNull(ui.offered)
    }

    @Test
    fun `no dialog text holds a forbidden word in either language`() {
        for (language in Language.entries) {
            appTest(ready, language = language) {
                val dialogs = listOf(
                    StopAllDialog to OverlaysTags.stopAllDialog,
                    DeleteChatDialog(SampleIds.DONE) to OverlaysTags.deleteDialog,
                    QuitDialog to OverlaysTags.quitDialog,
                    RestartToUpdateDialog to OverlaysTags.restartDialog,
                )
                for ((kind, tag) in dialogs) {
                    openDialog(kind)
                    val text = node(tag).texts()
                    assertTrue("$language $tag drawn", text.length > 10)
                    Regex("(?i)\\b(cancell?ed|reverted)\\b").find(text)?.let { throw AssertionError("$language $tag: '${it.value}' in '$text'") }
                    Regex("בוטל|שוחזר|הוחזר").find(text)?.let { throw AssertionError("$language $tag: '${it.value}' in '$text'") }
                    val rest = text.replace("Steps that already ran are not undone.", "")
                    Regex("(?i)undone").find(rest)?.let { throw AssertionError("$language $tag: '${it.value}' in '$text'") }
                    ui.closeSurface()
                    gone()
                }
            }
        }
    }
}
