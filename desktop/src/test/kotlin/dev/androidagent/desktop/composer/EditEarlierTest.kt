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

package dev.androidagent.desktop.composer

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextReplacement
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.chips.chipsModel
import dev.androidagent.desktop.messages.MessagesTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.ChatState
import dev.androidagent.node.ContinueInNewChat
import dev.androidagent.node.Draft
import dev.androidagent.node.EditAndRun
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RunStage
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.UnstageFile
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import dev.androidagent.uilogic.ChatWords
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Edit and run again" and "Continue in a new chat" on the messages of a chat. */
class EditEarlierTest {
    private val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }
    private val asked = "${SampleIds.IDLE}-m1"
    private val reply = "${SampleIds.IDLE}-m2"

    @Test
    fun `an edit puts the message in the field, and cancel brings the draft back with nothing sent`() = appTest(busy) {
        open(SampleIds.IDLE)
        val words = chat().messages.first().text
        type("My draft")
        advance(DraftSync.WAIT_MILLIS + 50)
        val before = sent().size
        startEditing()
        assertEquals(words, text())
        compose.onNodeWithTag(ComposerTags.editing(0)).assertExists()
        type(" and more")
        advance(DraftSync.WAIT_MILLIS + 50)
        compose.onNodeWithTag(ComposerTags.cancelEdit(0)).performClick()
        advance(DraftSync.WAIT_MILLIS + 50)
        assertEquals("My draft", text())
        compose.onNodeWithTag(ComposerTags.editing(0)).assertDoesNotExist()
        assertEquals("neither the edit nor the draft was saved again", before, sent().size)
    }

    @Test
    fun `Esc leaves the edit and never stops the chat`() = appTest(busy) {
        open(SampleIds.IDLE)
        startEditing()
        field().performTextReplacement("")
        advance(0)
        focusField()
        press(Key.Escape)
        advance(0)
        assertNull(ui.panes[0].editing)
        assertNull(ui.panes[0].escArmedAt)
        assertTrue(sent().none { it is StopChat })
    }

    @Test
    fun `sending an edit replaces the message and what followed, and the draft is back in the field`() = appTest(busy) {
        open(SampleIds.IDLE)
        type("My draft")
        startEditing()
        field().performTextReplacement("Something else")
        advance(0)
        chipsModel(ui.panes[0]).skill = chat().skills.first().name
        focusField()
        press(Key.Enter)
        advance(0)
        advance(0)
        val edit = lastSent<EditAndRun>()
        assertEquals(asked, edit.messageId)
        assertEquals("Something else", edit.text)
        assertEquals(chat().skills.first().name, edit.skill)
        assertNull(chipsModel(ui.panes[0]).skill)
        assertTrue(sent().none { it is Submit })
        assertEquals("Something else", chat().messages.first().text)
        assertTrue(chat().messages.none { it.id == asked || it.id == reply })
        assertEquals("My draft", text())
        assertNull(ui.panes[0].editing)
    }

    @Test
    fun `while the node has not answered the edit stays, and nothing can be changed or sent twice`() = appTest(busy) {
        val answer = CompletableDeferred<IntentResult>()
        node.onIntent { if (it is EditAndRun) answer.await() else null }
        open(SampleIds.IDLE)
        startEditing()
        field().performTextReplacement("Something else")
        advance(0)
        focusField()
        press(Key.Enter)
        advance(0)
        press(Key.Enter)
        press(Key.Escape)
        field().performTextReplacement("Too late")
        advance(0)
        assertEquals("Something else", text())
        assertEquals(1, sent().count { it is EditAndRun })
        compose.onNodeWithTag(ComposerTags.cancelEdit(0)).assertIsNotEnabled()
        compose.onNodeWithTag(ComposerTags.send(0)).assertIsNotEnabled()

        answer.complete(IntentResult.Refused(lastSent<EditAndRun>().id, RefusalCode.FAILED, "Nothing was changed."))
        advance(0)
        advance(0)
        assertEquals("a refusal keeps the edit", "Something else", text())
        assertEquals(asked, ui.panes[0].editing?.messageId)
        compose.onNodeWithTag(ComposerTags.refusal(0)).assertTextContains("Nothing was changed.", substring = true)
        compose.onNodeWithTag(ComposerTags.send(0)).assertIsEnabled()
    }

    @Test
    fun `the message's files stay with it until they are taken off, and staged files stay staged`() = appTest(busy) {
        val old = file("old.txt")
        val gone = file("gone.txt")
        val new = file("new.txt")
        node.setChat(SampleIds.IDLE) { chat ->
            chat.copy(messages = chat.messages.map { if (it.id == asked) it.copy(attachments = listOf(old, gone)) else it }, staged = listOf(new, old))
        }
        open(SampleIds.IDLE)
        startEditing()
        compose.onNodeWithTag(ComposerTags.unstage(0, gone.path)).performClick()
        advance(0)
        assertTrue("a sent file is not staged", sent().none { it is UnstageFile })
        // The old file is staged again too: it shows once and goes once.
        compose.onNodeWithTag(ComposerTags.staged(0, old.path)).assertExists()
        field().performTextReplacement("")
        advance(0)
        compose.onNodeWithTag(ComposerTags.send(0)).performClick()
        advance(0)
        assertEquals("files alone are enough", emptyList<FileRef>(), lastSent<EditAndRun>().files)
        assertEquals(listOf(new, old), chat().messages.first().attachments)
    }

    @Test
    fun `while Mike works nothing earlier can be edited, but the chat can go on in a new one`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) { it.copy(run = it.run.copy(stage = RunStage.THINKING)) }
        open(SampleIds.IDLE)
        hover(asked)
        compose.onNodeWithTag(MessagesTags.editEarlier(asked)).assertIsNotEnabled()
        compose.onNodeWithTag(MessagesTags.continueFrom(asked)).assertIsEnabled()
        assertEquals(ChatWords.EDIT_WHILE_WORKING, whyNoEdit(chat()))
    }

    @Test
    fun `a run that starts during the edit turns Send off and says why`() = appTest(busy) {
        open(SampleIds.IDLE)
        startEditing()
        node.setChat(SampleIds.IDLE) { it.copy(run = it.run.copy(stage = RunStage.THINKING)) }
        advance(0)
        compose.onNodeWithTag(ComposerTags.send(0)).assertIsNotEnabled()
        compose.onNodeWithTag(ComposerTags.blocked(0)).assertTextContains(ChatWords.EDIT_WHILE_WORKING, substring = true)
        press(Key.Enter)
        advance(0)
        assertTrue(sent().none { it is EditAndRun || it is Submit })
    }

    @Test
    fun `only the user's own messages offer the edit`() = appTest(busy) {
        open(SampleIds.IDLE)
        hover(reply)
        compose.onNodeWithTag(MessagesTags.editEarlier(reply)).assertDoesNotExist()
        compose.onNodeWithTag(MessagesTags.continueFrom(reply)).assertExists()
    }

    @Test
    fun `a message that begins with a slash opens no menu, and the node's draft waits for the edit to end`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) { chat -> chat.copy(messages = chat.messages.map { if (it.id == asked) it.copy(text = "/etc/hosts is wrong") else it }) }
        open(SampleIds.IDLE)
        startEditing()
        assertFalse(ui.surface is Surface.SlashMenu)
        node.setChat(SampleIds.IDLE) { it.copy(draft = Draft("From the phone", it.draft.version + 1)) }
        advance(0)
        assertEquals("/etc/hosts is wrong", text())
        press(Key.Escape)
        advance(DraftSync.WAIT_MILLIS + 50)
        assertEquals("From the phone", text())
        assertTrue(sent().none { it is SaveDraft })
    }

    @Test
    fun `when the message goes away the typed text stays, after the draft`() = appTest(busy) {
        open(SampleIds.IDLE)
        type("My draft")
        startEditing()
        field().performTextReplacement("Something else")
        advance(0)
        node.setChat(SampleIds.IDLE) { chat -> chat.copy(messages = chat.messages.filterNot { it.id == asked }) }
        advance(0)
        advance(DraftSync.WAIT_MILLIS + 50)
        assertNull(ui.panes[0].editing)
        assertEquals("My draft\n\nSomething else", text())
        assertEquals("My draft\n\nSomething else", lastSent<SaveDraft>().text)
    }

    @Test
    fun `Continue in a new chat opens the new chat once it is there, and leaves this one`() = appTest(busy) {
        open(SampleIds.IDLE)
        val before = chat().messages
        hover(reply)
        compose.onNodeWithTag(MessagesTags.continueFrom(reply)).performClick()
        repeat(3) { advance(0) }
        val fork = lastSent<ContinueInNewChat>()
        assertEquals(reply, fork.messageId)
        assertNull(ui.panes[0].continuingFrom)
        assertTrue("the new chat opened", ui.panes.any { it.chatId != SampleIds.IDLE })
        assertEquals(before, chat().messages)
    }

    @Test
    fun `a refused Continue says why and can be pressed again`() = appTest(busy) {
        node.onIntent { if (it is ContinueInNewChat) IntentResult.Refused(it.id, RefusalCode.FAILED, "Not now.") else null }
        open(SampleIds.IDLE)
        hover(reply)
        compose.onNodeWithTag(MessagesTags.continueFrom(reply)).performClick()
        advance(0)
        advance(0)
        assertEquals(SampleIds.IDLE, ui.panes[0].chatId)
        compose.onNodeWithTag(ComposerTags.refusal(0)).assertTextContains("Not now.", substring = true)
        hover(reply)
        compose.onNodeWithTag(MessagesTags.continueFrom(reply)).assertIsEnabled()
    }

    private fun file(name: String) = FileRef(SampleIds.IDLE, FileRoot.CHAT, "uploads/$name", name, 1_200)

    private fun AppTest.chat(): ChatState {
        var out: ChatState? = null
        node.setChat(SampleIds.IDLE) { it.also { chat -> out = chat } }
        return out!!
    }

    private fun AppTest.hover(messageId: String) {
        compose.onNodeWithTag(MessagesTags.row(messageId)).performMouseInput { moveTo(center) }
        advance(0)
    }

    private fun AppTest.startEditing() {
        hover(asked)
        compose.onNodeWithTag(MessagesTags.editEarlier(asked)).performClick()
        advance(0)
        advance(0)
    }
}
