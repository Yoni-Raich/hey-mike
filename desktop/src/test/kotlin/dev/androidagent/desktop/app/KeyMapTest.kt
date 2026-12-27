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

package dev.androidagent.desktop.app

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import dev.androidagent.desktop.env.FileUiPrefsStore
import dev.androidagent.desktop.env.UiPrefs
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// Building a KeyEvent by hand is marked internal; a test has no window to type into.
@OptIn(InternalComposeUiApi::class)
class KeyMapTest {
    private fun down(key: Key, ctrl: Boolean = false, shift: Boolean = false, alt: Boolean = false) =
        KeyEvent(key = key, type = KeyEventType.KeyDown, isCtrlPressed = ctrl, isShiftPressed = shift, isAltPressed = alt)

    /** Every key of DESIGN §6, as the design writes it, with where it works. */
    private val design = listOf(
        "Ctrl+K", "Ctrl+N", "Ctrl+Shift+N", "Ctrl+O", "Ctrl+Shift+A", "Ctrl+PageDown", "Ctrl+PageUp",
        "Ctrl+Tab", "Ctrl+Shift+Tab", "Ctrl+1", "Ctrl+2", "Ctrl+3", "Ctrl+4", "Ctrl+5", "Ctrl+6", "Ctrl+7",
        "Ctrl+8", "Ctrl+9", "Ctrl+B", "Ctrl+J", "Ctrl+Shift+1", "Ctrl+Shift+2", "Ctrl+Shift+3", "Ctrl+Shift+4", "Ctrl+\\",
        "Ctrl+W", "F6", "Shift+F6", "Ctrl+Shift+.", "Ctrl+,", "F1", "Ctrl+/", "Ctrl+=", "Ctrl+-", "Ctrl+0", "Ctrl+Q",
    ).map { it to KeyScope.GLOBAL } + listOf(
        "Ctrl+L", "Ctrl+.", "Ctrl+M", "Ctrl+Shift+P", "Ctrl+U", "Ctrl+F", "F3", "Shift+F3", "F2", "Ctrl+Shift+C",
    ).map { it to KeyScope.PANE } + listOf(
        "Enter", "Ctrl+Enter", "Alt+Up", "Up", "Escape", "/",
    ).map { it to KeyScope.COMPOSER } + listOf(
        "Ctrl+Home", "Ctrl+End", "Ctrl+E",
    ).map { it to KeyScope.MESSAGES } + listOf(
        "Y", "N", "S", "1", "2", "3", "4", "5", "6", "7", "8", "9", "O", "K", "Escape",
    ).map { it to KeyScope.CARD } + listOf(
        "Up", "Down", "Home", "End", "Enter", "Ctrl+Enter", "F2", "P", "U", "Delete", "Shift+F10", "Menu", "Right", "Left",
    ).map { it to KeyScope.LIST }

    @Test
    fun `every command of the design has a default chord and no two in one scope share a chord`() {
        val map = KeyMap.Default
        for ((text, scope) in design) {
            val chord = Chord.parse(text)
            assertNotNull("$text parses", chord)
            val command = map.commandFor(chord!!, scope)
            assertNotNull("$text works in $scope", command)
            assertEquals("$text belongs to $scope itself", scope, command!!.scope)
        }
        assertEquals("one command per key of the design", design.size, Command.entries.size)
        for (command in Command.entries) {
            assertEquals(command.default, map.chord(command))
            assertEquals("the stored form reads back", command.default, Chord.parse(command.default.text))
        }
        for (a in Command.entries) for (b in Command.entries) {
            if (a != b && a.scope.meets(b.scope)) {
                assertTrue("$a and $b share ${a.default.text}", a.default != b.default)
            }
        }
    }

    @Test
    fun `a chord resolves by scope`() {
        val map = KeyMap.Default
        assertEquals(Command.ALLOW, map.commandFor(down(Key.Y), KeyScope.CARD))
        assertNull("a letter in the composer is typed", map.commandFor(down(Key.Y), KeyScope.COMPOSER))
        assertNull(map.commandFor(down(Key.Y), KeyScope.LIST))
        assertEquals(Command.SEND, map.commandFor(down(Key.Enter), KeyScope.COMPOSER))
        assertEquals("the number pad's Enter is Enter", Command.SEND, map.commandFor(down(Key.NumPadEnter), KeyScope.COMPOSER))
        assertEquals(Command.LIST_OPEN, map.commandFor(down(Key.Enter), KeyScope.LIST))
        assertEquals("a global key works in the composer", Command.PALETTE, map.commandFor(down(Key.K, ctrl = true), KeyScope.COMPOSER))
        assertEquals("a pane key works in a card", Command.STOP_CHAT, map.commandFor(down(Key.Period, ctrl = true), KeyScope.CARD))
        assertNull("a pane key does not work in the list", map.commandFor(down(Key.L, ctrl = true), KeyScope.LIST))
        assertEquals(Command.RENAME_CHAT, map.commandFor(down(Key.F2), KeyScope.PANE))
        assertEquals(Command.LIST_RENAME, map.commandFor(down(Key.F2), KeyScope.LIST))
        assertEquals(Command.STOP_ALL, map.commandFor(down(Key.Period, ctrl = true, shift = true), KeyScope.GLOBAL))
        assertNull("a key up is no command", map.commandFor(KeyEvent(Key.K, KeyEventType.KeyUp, isCtrlPressed = true), KeyScope.GLOBAL))
    }

    @Test
    fun `rebind refuses a chord in use and returns a new map otherwise`() {
        val map = KeyMap.Default
        val palette = map.chord(Command.PALETTE)
        assertSame("in use in the same scope", map, map.rebind(Command.NEW_CHAT, palette))
        assertSame("in use by a global key the pane would hide", map, map.rebind(Command.FIND, palette))
        assertSame("in use by a pane key a global key would hide", map, map.rebind(Command.PALETTE, map.chord(Command.FIND)))

        val chord = Chord(Key.G, ctrl = true)
        val next = map.rebind(Command.PALETTE, chord)
        assertEquals(chord, next.chord(Command.PALETTE))
        assertEquals("the old map is unchanged", palette, map.chord(Command.PALETTE))
        assertEquals(Command.PALETTE, next.commandFor(down(Key.G, ctrl = true), KeyScope.GLOBAL))
        assertNull(next.commandFor(down(Key.K, ctrl = true), KeyScope.GLOBAL))

        val inCard = map.rebind(Command.ALLOW, Chord(Key.A))
        assertEquals(Chord(Key.A), inCard.chord(Command.ALLOW))
        // The same chord in a scope that never meets the card's: Y in the list.
        val listY = map.rebind(Command.LIST_PIN, Chord(Key.Y))
        assertEquals(Chord(Key.Y), listY.chord(Command.LIST_PIN))
        assertSame("rebinding to its own chord changes nothing", map, map.rebind(Command.ALLOW, map.chord(Command.ALLOW)))
    }

    @Test
    fun `bindings survive a round trip through UiPrefs`() {
        val map = KeyMap.Default
            .rebind(Command.PALETTE, Chord(Key.G, ctrl = true))
            .rebind(Command.ALLOW, Chord(Key.A))
            .rebind(Command.STOP_ALL, Chord(Key.Period, ctrl = true, shift = true, alt = true))
        val prefs = UiPrefs(keyBindings = map.toPrefs())
        assertEquals("only what the user changed is stored", 3, prefs.keyBindings.size)

        val dir = Files.createTempDirectory("mike keys").toFile()
        try {
            val store = FileUiPrefsStore(dir.resolve("ui.json"))
            store.save(prefs)
            val back = KeyMap.fromPrefs(store.load().keyBindings)
            for (command in Command.entries) assertEquals(command.name, map.chord(command), back.chord(command))
        } finally {
            dir.deleteRecursively()
        }

        // What cannot be read, and a swap that clashes with a default, fall back to the defaults.
        val broken = KeyMap.fromPrefs(mapOf("NO_SUCH_COMMAND" to "Ctrl+G", "PALETTE" to "Ctrl+Nothing", "NEW_CHAT" to "Ctrl+B"))
        for (command in Command.entries) assertEquals(command.name, command.default, broken.chord(command))
    }
}
