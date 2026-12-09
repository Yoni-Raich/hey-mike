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

package dev.androidagent.desktop.chips

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.composer.press
import dev.androidagent.desktop.composer.text
import dev.androidagent.desktop.composer.type
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.CommandView
import dev.androidagent.node.SkillView
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlashMenuTest {
    private val busy = { _: CoroutineScope -> SampleNodes.busy() }

    private val skills = listOf(
        SkillView(name = "book-notes", label = "Book notes", summary = "Notes on a book"),
        SkillView(name = "reading-plan", label = "Reading plan", summary = "A plan"),
        SkillView(name = "summary", label = "Sum up a book", summary = "Short"),
    )
    private val commands = listOf(
        CommandView(name = "compact", description = "Compact"),
        CommandView(name = "review", description = "Review", argumentHint = "[file]"),
        CommandView(name = "prebook", description = "Contains book"),
        CommandView(name = "Bookmark", description = "Starts with book"),
    )

    private fun names(items: List<SlashItem>) = items.map {
        when (it) {
            is SlashItem.Skill -> "skill:" + it.skill.name
            is SlashItem.Command -> "command:" + it.command.name
        }
    }

    @Test
    fun `slashMatches filters by prefix then by contained text, skills before commands, case-insensitive`() {
        assertEquals(
            "an empty query lists all, skills first, each in its own order",
            listOf("skill:book-notes", "skill:reading-plan", "skill:summary", "command:compact", "command:review", "command:prebook", "command:Bookmark"),
            names(slashMatches(skills, commands, "")),
        )
        assertEquals(
            listOf("skill:book-notes", "skill:summary", "command:Bookmark", "command:prebook"),
            names(slashMatches(skills, commands, "BOOK")),
        )
        assertEquals(listOf("skill:reading-plan", "command:review", "command:prebook"), names(slashMatches(skills, commands, "re")))
        assertEquals(emptyList<String>(), names(slashMatches(skills, commands, "zzz")))
        // The matched letters: in the label of a skill, in the name of a command.
        val book = slashMatches(skills, commands, "book")
        assertEquals(0 until 4, book[0].match)
        assertEquals(9 until 13, book[1].match)
        assertEquals(0 until 4, book[2].match)
        assertEquals(3 until 7, book[3].match)
        // A skill found by its name only has no letters to mark in its label.
        assertEquals(null, slashMatches(listOf(SkillView("zeta-skill", "Other words", "")), emptyList(), "zeta")[0].match)
        assertEquals("what follows a space is not part of the name", listOf("command:review"), names(slashMatches(skills, commands, "review src/a.kt")))
    }

    @Test
    fun `typing slash opens the menu and typing further filters`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        type("/")
        assertEquals(Surface.SlashMenu(0), ui.surface)
        assertTrue(shows(ChipsTags.slashMenu))
        // chat-idle: two skills, then three commands.
        assertTrue(tagged(ChipsTags.slashItem(0)).allText().contains("Book notes"))
        assertTrue(tagged(ChipsTags.slashItem(4)).allText().contains("/review"))
        assertFalse(shows(ChipsTags.slashItem(5)))
        tagged(ChipsTags.slashInput).performTextInput("re")
        advance(0)
        assertTrue(tagged(ChipsTags.slashItem(0)).allText().contains("Reading plan"))
        assertTrue(tagged(ChipsTags.slashItem(1)).allText().contains("/review"))
        assertFalse(shows(ChipsTags.slashItem(2)))
        // Text that does not start with a slash opens nothing.
        pressOn(ChipsTags.slashInput, Key.Escape)
        afterMenuOut()
        ui.panes[0].composer = androidx.compose.ui.text.input.TextFieldValue("")
        advance(0)
        type("a/b")
        assertNull(ui.surface)
    }

    @Test
    fun `Enter on a skill puts its name as a chip in the field's row and the next Submit carries skill`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        type("/")
        tagged(ChipsTags.slashInput).performTextInput("book")
        advance(0)
        pressOn(ChipsTags.slashInput, Key.Enter)
        afterMenuOut()
        assertNull(ui.surface)
        assertTrue(shows(ChipsTags.skillChip(0)))
        assertTrue(tagged(ChipsTags.skillChip(0)).allText().contains("Book notes"))
        assertEquals("the skill's default prompt fills the empty field", "Write notes on ", text())
        assertEquals("book-notes", chipsModel(ui.panes[0]).skill)
        // The next Submit carries it. The composer builds its Submit through submitWithSkill (see the report).
        type("Dune")
        press(Key.Enter)
        advance(0)
        val sent = submitWithSkill(ui.panes[0], lastSent<Submit>())
        assertEquals("book-notes", sent.skill)
        assertEquals("Write notes on Dune", sent.text)
        advance(0)
        assertFalse("the chip goes with the message", shows(ChipsTags.skillChip(0)))
        // A disabled skill cannot be picked.
        type("/")
        tagged(ChipsTags.slashInput).performTextInput("reading")
        advance(0)
        pressOn(ChipsTags.slashInput, Key.Enter)
        assertEquals(Surface.SlashMenu(0), ui.surface)
        assertNull(chipsModel(ui.panes[0]).skill)
    }

    @Test
    fun `a picked command runs as the contract says, with a Submit of its text`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        type("/")
        tagged(ChipsTags.slashInput).performTextInput("stat")
        advance(0)
        pressOn(ChipsTags.slashInput, Key.Enter)
        assertEquals("/status", lastSent<Submit>().text)
        assertNull(lastSent<Submit>().skill)
        assertEquals("", text())
        afterMenuOut()
        // A command with an argument goes into the field for its argument instead.
        type("/")
        tagged(ChipsTags.slashInput).performTextInput("rev")
        advance(0)
        pressOn(ChipsTags.slashInput, Key.Enter)
        assertEquals("/review ", text())
        assertEquals("/status", lastSent<Submit>().text)
    }

    @Test
    fun `Esc closes and the text stays`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        type("/")
        tagged(ChipsTags.slashInput).performTextInput("boo")
        advance(0)
        pressOn(ChipsTags.slashInput, Key.Escape)
        afterMenuOut()
        assertNull(ui.surface)
        assertFalse(shows(ChipsTags.slashMenu))
        assertEquals("/boo", text())
        assertNull(chipsModel(ui.panes[0]).skill)
    }

    @Test
    fun `an empty list says No skills or commands`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        tagged(ChipsTags.skillsChip(0)).performClick()
        advance(0)
        assertEquals(Surface.SlashMenu(0), ui.surface)
        tagged(ChipsTags.slashInput).performTextInput("zzz")
        advance(0)
        assertTrue(tagged(ChipsTags.slashEmpty).allText().contains("No skills or commands"))
        assertFalse(shows(ChipsTags.slashItem(0)))
        pressOn(ChipsTags.slashInput, Key.Escape)
        afterMenuOut()
        assertEquals("opened from the chip, the field is left as it was", "", text())
    }
}
