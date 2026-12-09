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
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.Chord
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.ChatHit
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.SampleSearch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteTest {
    private val busy = { _: CoroutineScope -> SampleNodes.busy() }

    private fun AppTest.openPalette(newPane: Boolean = false) {
        ui.open(Surface.Palette(newPane = newPane))
        advance(0)
    }

    private fun AppTest.recordSearches(): MutableList<String> {
        val asked = mutableListOf<String>()
        node.onQuery { if (it is Query.SearchChats) asked += it.text; null }
        return asked
    }

    @Test
    fun `typing asks SearchChats once, 200 ms after the last key, with the text`() = appTest(busy) {
        val asked = recordSearches()
        openPalette()
        assertTrue("the field has the focus", node(OverlaysTags.paletteInput).isFocused())
        typeInPalette("bo")
        advance(100)
        typeInPalette("ok")
        advance(SEARCH_DELAY_MILLIS - 1)
        assertEquals(emptyList<String>(), asked)
        advance(1)
        assertEquals(listOf("book"), asked)
        advance(1_000)
        assertEquals("once", listOf("book"), asked)
        // Actions only and a blank text ask nothing.
        (ui.surface as Surface.Palette).query = TextFieldValue("> zoom")
        advance(1_000)
        assertEquals(listOf("book"), asked)
    }

    @Test
    fun `a slow answer for an older text is dropped`() = appTest(busy) {
        node.onQuery { query ->
            if (query !is Query.SearchChats) return@onQuery null
            when (query.text) {
                "zz" -> {
                    delay(1_000)
                    QueryResult.Chats(listOf(ChatHit(SampleIds.DONE, "Plan the vegetable beds", snippet = "zz old", messageId = "m")))
                }
                "zzq" -> QueryResult.Chats(listOf(ChatHit(SampleIds.IDLE, "Book club reading list", snippet = "zzq new", messageId = "m")))
                else -> null
            }
        }
        openPalette()
        typeInPalette("zz")
        advance(SEARCH_DELAY_MILLIS)
        typeInPalette("q")
        advance(SEARCH_DELAY_MILLIS)
        advance(2_000)
        assertTrue(has(OverlaysTags.paletteChat(SampleIds.IDLE)))
        assertFalse("the older answer is not shown", has(OverlaysTags.paletteChat(SampleIds.DONE)))
        assertEquals("zzq", paletteView(ui.surface as Surface.Palette).hitsFor)
    }

    @Test
    fun `a hit in a message shows its matching line`() = appTest(busy) {
        SampleSearch.install(node)
        openPalette()
        typeInPalette("screenshot in the folder")
        assertTrue("searching until the node answers", has(OverlaysTags.paletteSearching))
        advance(SEARCH_DELAY_MILLIS)
        assertTrue(node(OverlaysTags.paletteChat(SampleIds.STOPPING)).texts().contains("Make every screenshot in the folder"))
    }

    @Test
    fun `Enter on a chat opens it and closes the palette, Ctrl+Enter opens it in a new pane`() = appTest(busy) {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        openPalette()
        typeInPalette("vegetable")
        paletteKey(Key.Enter)
        assertNull(ui.surface)
        assertEquals(listOf(SampleIds.DONE), ui.panes.map { it.chatId })
        gone()
        openPalette()
        typeInPalette("Book club")
        paletteKey(Key.Enter, ctrl = true)
        assertNull(ui.surface)
        assertEquals(listOf(SampleIds.DONE, SampleIds.IDLE), ui.panes.map { it.chatId })
        assertEquals(1, ui.focusedPane)
    }

    @Test
    fun `the arrows move the selection round, and Show all opens the rest of a group`() = appTest(busy) {
        openPalette()
        // The empty query: Needs you is cut at five in the busy sample.
        val needs = PaletteGroupKind.NEEDS_YOU.key
        assertTrue(has(OverlaysTags.paletteShowAll(needs)))
        repeat(5) { paletteKey(Key.DirectionDown) }
        assertEquals(5, (ui.surface as Surface.Palette).selected)
        paletteKey(Key.Enter)
        assertTrue("the palette stays", ui.surface is Surface.Palette)
        assertFalse(has(OverlaysTags.paletteShowAll(needs)))
        paletteKey(Key.DirectionUp)
        assertEquals(4, (ui.surface as Surface.Palette).selected)
        (ui.surface as Surface.Palette).selected = 0
        advance(0)
        paletteKey(Key.DirectionUp)
        assertTrue("Up from the first goes to the last", (ui.surface as Surface.Palette).selected > 5)
    }

    @Test
    fun `Enter on an action runs the command`() = appTest(busy) {
        openPalette()
        typeInPalette("> keyboard")
        paletteKey(Key.Enter)
        assertEquals(Surface.KeyMapSheet, ui.surface)
        ui.closeSurface()
        gone()
        openPalette()
        typeInPalette(">settings")
        node(OverlaysTags.paletteAction(Command.SETTINGS.name)).performClick()
        advance(0)
        assertEquals(Screen.Settings(), ui.screen)
    }

    @Test
    fun `an action's chord is the key map's current one`() = appTest(busy) {
        ui.keyMap = ui.keyMap.rebind(Command.SETTINGS, Chord(Key.F9))
        openPalette()
        typeInPalette(">settings")
        val row = node(OverlaysTags.paletteAction(Command.SETTINGS.name)).texts()
        assertTrue(row, row.contains("F9"))
        assertFalse(row, row.contains("Ctrl ,"))
        (ui.surface as Surface.Palette).query = TextFieldValue("> keyboard")
        advance(0)
        assertTrue("a default stays", node(OverlaysTags.paletteAction(Command.KEY_MAP.name)).texts().contains("F1"))
    }

    @Test
    fun `a folder row starts a new chat there`() = appTest(busy) {
        openPalette()
        typeInPalette("garden")
        val folder = node.state.value.recentFolders.first { it.name == "garden-planner" }.path
        node(OverlaysTags.paletteFolder(folder)).performClick()
        advance(0)
        assertEquals(folder, lastSent<CreateChat>().folder)
        assertNull(ui.surface)
        val created = node.state.value.chats.single { it.folder?.path == folder && it.blank }
        assertEquals(created.id, ui.focused?.chatId)
    }

    @Test
    fun `Esc closes and the focus returns`() = appTest(busy) {
        ui.openChat(SampleIds.IDLE)
        advance(0)
        val field = compose.onNodeWithTag(ComposerTags.field(0))
        field.performClick()
        advance(0)
        assertTrue(field.isFocused())
        keys(Key.K, ctrl = true)
        assertTrue(ui.surface is Surface.Palette)
        assertTrue(node(OverlaysTags.paletteInput).isFocused())
        paletteKey(Key.Escape)
        assertNull(ui.surface)
        gone()
        assertTrue("the composer has the focus again", field.isFocused())
    }

    @Test
    fun `Hebrew text finds Hebrew titles`() = appTest(busy, language = Language.HEBREW) {
        openPalette()
        typeInPalette("טיול")
        assertTrue(has(OverlaysTags.paletteChat(SampleIds.QUESTION)))
        assertFalse(has(OverlaysTags.paletteChat(SampleIds.WORKING)))
        (ui.surface as Surface.Palette).query = TextFieldValue("טופס")
        advance(0)
        assertTrue("a word inside the title", has(OverlaysTags.paletteChat(SampleIds.WORKING)))
        assertTrue(has(OverlaysTags.paletteGroup(PaletteGroupKind.CHATS.key)))
    }

    @Test
    fun `every enum's UNKNOWN and an unknown string draws the neutral branch`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) { chat -> chat.copy(summary = chat.summary?.copy(status = ChatStatus.UNKNOWN)) }
        node.setState { it.copy(update = it.update.copy(phase = dev.androidagent.node.UpdatePhase.UNKNOWN)) }
        openPalette()
        typeInPalette("Book club")
        assertTrue("a chat of a status this build does not know is a plain row", has(OverlaysTags.paletteChat(SampleIds.IDLE)))
        paletteKey(Key.Enter)
        assertEquals(SampleIds.IDLE, ui.focused?.chatId)
        gone()
        // An update phase this build does not know: there is nothing to restart into, so no dialog.
        ui.open(Surface.Dialog(RestartToUpdateDialog))
        advance(0)
        assertFalse(has(OverlaysTags.restartDialog))
        assertNull(ui.surface)
        assertTrue(sent().none { it is dev.androidagent.node.InstallUpdate })
    }
}
