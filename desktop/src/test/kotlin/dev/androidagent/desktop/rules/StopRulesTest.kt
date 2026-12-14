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

package dev.androidagent.desktop.rules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.app.StopAllDialog
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.attention.TrayAction
import dev.androidagent.desktop.attention.TrayActions
import dev.androidagent.desktop.attention.TrayItem
import dev.androidagent.desktop.attention.TrayModel
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.dock.DockTags
import dev.androidagent.desktop.gallery.Gallery
import dev.androidagent.desktop.list.ListTags
import dev.androidagent.desktop.messages.MessagesTags
import dev.androidagent.desktop.overlays.OverlaysTags
import dev.androidagent.desktop.pane.PaneTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.ThemeMode
import dev.androidagent.node.CheckStop
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ForceStop
import dev.androidagent.node.StopAll
import dev.androidagent.node.StopChat
import dev.androidagent.node.inProgress
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Stop, end to end on the whole app (task C2; rules 24 to 28 of `2d-facts.md`): every way to
 * stop, the confirmation of Stop all, the words a stop may use, an unconfirmed stop, and what the
 * pill, the row and the composer say while a stop settles.
 */
class StopRulesTest {
    private val busy: (CoroutineScope) -> dev.androidagent.node.testkit.ScriptedNode = { SampleNodes.busy() }
    private val live: (CoroutineScope) -> dev.androidagent.node.testkit.ScriptedNode = { SampleNodes.live(it) }

    private fun AppTest.stops(): List<StopChat> = sent().filterIsInstance<StopChat>()

    private fun AppTest.exists(tag: String): Boolean = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun AppTest.focused(tag: String): Boolean = compose.onNodeWithTag(tag).isFocused()

    private fun AppTest.chatNow(id: String): ChatState = runBlocking { node.chat(id).first() }

    private fun AppTest.key(key: Key, ctrl: Boolean = false, shift: Boolean = false) {
        compose.onRoot().performKeyInput {
            when {
                ctrl && shift -> withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(key) } }
                ctrl -> withKeyDown(Key.CtrlLeft) { pressKey(key) }
                shift -> withKeyDown(Key.ShiftLeft) { pressKey(key) }
                else -> pressKey(key)
            }
        }
        advance(0)
    }

    private fun AppTest.open(chatId: String, newPane: Boolean = false) {
        ui.openChat(chatId, newPane = newPane)
        advance(0)
    }

    /** All the text a tree node and its children show, with its descriptions. */
    private fun SemanticsNode.allTexts(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty().let { listOf(it) } +
            config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            listOfNotNull(config.getOrNull(SemanticsProperties.StateDescription)) +
            children.flatMap { it.allTexts() }

    private fun AppTest.textOf(tag: String): String =
        compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.allTexts()?.joinToString(" ").orEmpty()

    // ---- 24: every way to stop ----

    @Test
    fun `Ctrl+period, Esc Esc, the row menu, the palette action and the tray model's item each send StopChat for the focused or chosen chat and the tray one confirms StopAll`() {
        // Ctrl+. stops the chat of the focused pane, and no other.
        appTest(busy) {
            open(SampleIds.WORKING)
            open(SampleIds.APPROVAL, newPane = true)
            assertEquals("pane 1 has the focus", 1, ui.focusedPane)
            assertTrue(chatNow(SampleIds.APPROVAL).composer.canStop)
            key(Key.Period, ctrl = true)
            assertEquals(listOf(SampleIds.APPROVAL), stops().map { it.chatId })
            ui.focusedPane = 0
            advance(0)
            key(Key.Period, ctrl = true)
            assertEquals(listOf(SampleIds.APPROVAL, SampleIds.WORKING), stops().map { it.chatId })
        }
        // Esc, Esc in the empty composer: the first arms, the second stops, once.
        appTest(busy) {
            open(SampleIds.WORKING)
            assertTrue(focused(ComposerTags.field(0)))
            key(Key.Escape)
            assertTrue(stops().isEmpty())
            key(Key.Escape)
            assertEquals(listOf(SampleIds.WORKING), stops().map { it.chatId })
        }
        // The row menu stops the chat the menu was opened on, not the focused one.
        appTest(busy) {
            open(SampleIds.IDLE)
            ui.open(Surface.RowMenu(SampleIds.WORKING))
            advance(0)
            compose.onNode(hasText("Stop") and hasAnyAncestor(hasTestTag(ListTags.rowMenu)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Role)).performClick()
            advance(0)
            assertEquals(listOf(SampleIds.WORKING), stops().map { it.chatId })
            assertNull(ui.surface)
        }
        // The palette's action stops the focused pane's chat.
        appTest(busy) {
            open(SampleIds.WORKING)
            key(Key.K, ctrl = true)
            compose.onNodeWithTag(OverlaysTags.paletteInput).performTextInput("> Stop this chat")
            advance(0)
            compose.onNodeWithTag(OverlaysTags.paletteInput).performKeyInput { pressKey(Key.Enter) }
            advance(MikeMotion.menuOut.toLong())
            assertEquals(listOf(SampleIds.WORKING), stops().map { it.chatId })
        }
        // The tray model offers Stop all… (the design's tray item): it opens the confirmation, and only its button sends StopAll.
        appTest(busy) {
            val words = MikeStrings.of(Language.ENGLISH)
            val item = TrayModel(node.state.value, words, SampleNodes.NOW, ui.prefs.notifications).items
                .filterIsInstance<TrayItem.Action>().single { it.action == TrayAction.STOP_ALL }
            TrayActions(ui, { SampleNodes.NOW }, showWindow = {}, quit = {}).run(item, node.state.value)
            advance(0)
            assertEquals(Surface.Dialog(StopAllDialog), ui.surface)
            assertTrue("nothing is sent before the answer", sent().none { it is StopAll || it is StopChat })
            compose.onNodeWithTag(ComponentTags.dialogPrimary(OverlaysTags.stopAllDialog)).performClick()
            advance(0)
            assertEquals(1, sent().count { it is StopAll })
        }
    }

    // ---- 25: Stop all ----

    @Test
    fun `Ctrl+Shift+period opens the dialog with the number of working chats, and Stop all sends one StopAll`() = appTest(busy) {
        val working = node.state.value.chats.count { it.inProgress }
        assertTrue(working > 1)
        key(Key.Period, ctrl = true, shift = true)
        assertEquals(Surface.Dialog(StopAllDialog), ui.surface)
        val said = textOf(OverlaysTags.stopAllDialog)
        assertTrue(said, "Stop $working working chats?" in said)
        assertTrue(said, "Steps that already ran are not undone." in said)
        assertTrue("the key itself sends nothing", sent().none { it is StopAll })
        // The same twice quickly: still one dialog, and one answer.
        compose.onNodeWithTag(ComponentTags.dialogPrimary(OverlaysTags.stopAllDialog)).performClick()
        advance(0)
        assertEquals(1, sent().count { it is StopAll })
        assertNull(ui.surface)
    }

    // ---- 26: the words ----

    @Test
    fun `no text reachable in any gallery case holds a forbidden word, in English or Hebrew`() {
        val found = mutableListOf<String>()
        var cases = 0
        var sawOwn = false
        for (case in Gallery.all) {
            for (language in Language.entries) {
                val shot = case.shot(if (language.rtl) ThemeMode.LIGHT else ThemeMode.DARK, language, wide = true)
                uiTest(shot.widthPx, shot.heightPx) {
                    setContent {
                        MikeTheme(shot.mode, shot.language, reducedMotion = true) {
                            Box(Modifier.fillMaxSize().background(LocalMikeColors.current.canvas)) { case.content(shot) }
                        }
                    }
                    val roots = compose.onAllNodes(SemanticsMatcher("root") { it.parent == null }, useUnmergedTree = true).fetchSemanticsNodes()
                    for (text in roots.flatMap { it.allTexts() }) {
                        if ("Steps that already ran are not undone." in text) sawOwn = true
                        for (word in forbidden(text)) found += "${case.id} ${if (language.rtl) "he" else "en"}: $word in \"${text.take(80)}\""
                    }
                }
                cases++
            }
        }
        assertTrue("walked $cases pictures", cases > 100)
        assertTrue("the walk reads real text: the design's own sentence is among it", sawOwn)
        assertEquals("forbidden words", emptyList<String>(), found.distinct())
    }

    /**
     * The words a text about a stop never uses (DESIGN §5.4): cancelled, undone (but for the design's own
     * sentence), reverted; and in Hebrew בוטל, שוחזר, הוחזר.
     */
    private fun forbidden(text: String): List<String> {
        val clean = text.filterNot { it in '\u200E'..'\u200F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }
        val withoutOwn = clean.replace("Steps that already ran are not undone.", "")
        val english = Regex("""\b(cancelled|canceled|undone|reverted)\b""", RegexOption.IGNORE_CASE).findAll(withoutOwn).map { it.value }
        val hebrew = listOf("בוטל", "שוחזר", "הוחזר").filter { it in clean }
        return english.toList() + hebrew
    }

    // ---- 27 and 28: an unconfirmed stop ----

    @Test
    fun `with stopConfirms false the stop card appears, Check again and Force end work, and after Force end the uncertain block is drawn`() = appTest(busy) {
        node.stopConfirms = false
        open(SampleIds.WORKING)
        compose.onNodeWithTag(PaneTags.stop(0)).performClick()
        advance(0)
        node.settle(SampleIds.WORKING)
        advance(0)
        advance(500)
        assertEquals(ChatStatus.STOP_UNCONFIRMED, node.state.value.chats.first { it.id == SampleIds.WORKING }.status)
        assertTrue("the stop card", exists(DockTags.stopCard))
        assertTrue(textOf(DockTags.stopText), textOf(DockTags.stopText).startsWith("Mike sent Stop but could not confirm it."))
        assertFalse("not drawn as stopped", exists(MessagesTags.stopped))
        compose.onNodeWithTag(DockTags.checkAgain).performClick()
        advance(0)
        assertEquals(listOf(SampleIds.WORKING), sent().filterIsInstance<CheckStop>().map { it.chatId })
        assertTrue("a check that could not confirm leaves the card", exists(DockTags.stopCard))
        compose.onNodeWithTag(DockTags.forceEnd).performClick()
        advance(0)
        advance(500)
        assertEquals(listOf(SampleIds.WORKING), sent().filterIsInstance<ForceStop>().map { it.chatId })
        assertFalse("the card is gone", exists(DockTags.stopCard))
        assertTrue("the uncertain block", exists(MessagesTags.uncertain))
        assertTrue(textOf(MessagesTags.uncertain), "Ended. The outcome of the last step is unknown." in textOf(MessagesTags.uncertain))
        assertTrue(exists(MessagesTags.uncertainCopy))
        assertFalse("never claimed as a clean stop", exists(MessagesTags.stopped))
    }

    @Test
    fun `after a stop the pill, the row and the composer all follow the state, with no moment where Stop is enabled while canStop is false`() = appTest(live) {
        // A chat with no queue: a queued message would hold the chat's status at QUEUE_HELD from the moment of the stop.
        open(SampleIds.APPROVAL_TOOL)
        val before = chatNow(SampleIds.APPROVAL_TOOL)
        assertTrue(before.composer.canStop)
        compose.onNodeWithTag(PaneTags.stop(0)).performClick()
        // Every 100 ms across the stop's settle time, in the pane and the list.
        var sawStopping = false
        var sawStopped = false
        repeat(25) { step ->
            advance(if (step == 0) 0 else 100)
            val chat = chatNow(SampleIds.APPROVAL_TOOL)
            val canStop = chat.composer.canStop
            // The header's Stop is there while the chat runs or stops, and gone after; it is enabled exactly when canStop says.
            val header = compose.onAllNodesWithTag(PaneTags.stop(0)).fetchSemanticsNodes().firstOrNull()
            if (header != null) {
                assertEquals("step $step: the header's Stop follows canStop", canStop, !header.config.contains(SemanticsProperties.Disabled))
            } else {
                assertFalse("step $step: no Stop button while canStop is true", canStop)
            }
            val composerStop = compose.onAllNodesWithTag(ComposerTags.stop(0)).fetchSemanticsNodes().firstOrNull()
            if (composerStop != null) {
                assertEquals("step $step: the composer's Stop follows canStop", canStop, !composerStop.config.contains(SemanticsProperties.Disabled))
            }
            val pill = textOf(PaneTags.pill(0))
            val row = textOf(ListTags.chatRow(SampleIds.APPROVAL_TOOL))
            val status = node.state.value.chats.first { it.id == SampleIds.APPROVAL_TOOL }.status
            when (status) {
                ChatStatus.STOPPING -> {
                    sawStopping = true
                    assertTrue("step $step: pill $pill", "Stopping" in pill)
                    assertTrue("step $step: row $row", "Stopping" in row)
                }
                ChatStatus.STOPPED -> {
                    sawStopped = true
                    assertFalse("step $step: pill $pill", "Stopping" in pill)
                    assertFalse("step $step: row $row", "Stopping" in row)
                    assertTrue("the stop note", exists(MessagesTags.stopped))
                    assertTrue(textOf(MessagesTags.stopped).contains("Stopped by you."))
                    assertTrue(textOf(MessagesTags.stopped).contains("Steps that already ran are not undone."))
                }
                else -> Unit
            }
        }
        assertTrue("the node showed STOPPING", sawStopping)
        assertTrue("the node showed STOPPED", sawStopped)
        assertEquals("one StopChat", 1, stops().size)
    }
}
