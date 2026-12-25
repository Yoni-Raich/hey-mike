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

import androidx.compose.runtime.Immutable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/**
 * Where a key works. A key bound in a scope also works in the scopes inside it: a global key
 * works everywhere, a pane key in its composer, its messages and its cards. Two scopes "meet"
 * when one holds the other; a chord may be used once among scopes that meet, so no key hides
 * another. The card and the composer do not meet, so `Y` is Allow in a card and a letter in the
 * composer.
 */
enum class KeyScope(val parent: KeyScope?) {
    GLOBAL(null),

    /** Anywhere in the focused chat pane. */
    PANE(GLOBAL),

    /** The composer of the focused pane, a text field. */
    COMPOSER(PANE),

    /** The messages of the focused pane, when the focus is in them. */
    MESSAGES(PANE),

    /** A focused approval or question card. */
    CARD(PANE),

    /** The chat list, when the focus is in it. */
    LIST(GLOBAL);

    /** This scope, then the ones around it, innermost first. */
    val chain: List<KeyScope> get() = generateSequence(this) { it.parent }.toList()

    /** One of the two holds the other (or they are the same). */
    fun meets(other: KeyScope): Boolean = other in chain || this in other.chain
}

/**
 * One key with its modifiers. The key is a physical key ([Key] comes from the key code, not
 * the typed letter), so a Hebrew keyboard layout gives the same commands. Meta is not used
 * (`Ctrl` is Cmd on macOS later, DESIGN §6). The stored form is [text], `Ctrl+Shift+N`.
 */
@Immutable
data class Chord(val key: Key, val ctrl: Boolean = false, val shift: Boolean = false, val alt: Boolean = false) {
    /** The stored form: modifiers in the order Ctrl, Shift, Alt, then the key's name, joined by `+`. */
    val text: String
        get() = buildString {
            if (ctrl) append("Ctrl+")
            if (shift) append("Shift+")
            if (alt) append("Alt+")
            append(nameOf(key))
        }

    override fun toString(): String = text

    /** The form a key cap or a tooltip shows: the keys with a space between them, `Ctrl K` (task W, C2). */
    val label: String get() = text.replace('+', ' ')

    companion object {
        /** The chord of a key-down [event]; null for a key up or a key with no name here. The number pad's Enter is Enter. */
        fun of(event: KeyEvent): Chord? {
            if (event.type != KeyEventType.KeyDown) return null
            val key = if (event.key == Key.NumPadEnter) Key.Enter else event.key
            if (key !in names) return null
            return Chord(key, ctrl = event.isCtrlPressed, shift = event.isShiftPressed, alt = event.isAltPressed)
        }

        /** Reads [text] in the stored form; null when it is not one. */
        fun parse(text: String): Chord? {
            if (text.isEmpty()) return null
            // The key itself may be `+`-free names only; `Ctrl++` is not a form we write.
            val parts = text.split('+')
            val keyName = parts.last()
            val key = byName[keyName] ?: return null
            var ctrl = false
            var shift = false
            var alt = false
            for (modifier in parts.dropLast(1)) {
                when (modifier) {
                    "Ctrl" -> if (ctrl) return null else ctrl = true
                    "Shift" -> if (shift) return null else shift = true
                    "Alt" -> if (alt) return null else alt = true
                    else -> return null
                }
            }
            return Chord(key, ctrl, shift, alt)
        }

        /** The stored name of [key]: `A`, `1`, `F6`, `PageDown`, `/`, … */
        fun nameOf(key: Key): String = names[key] ?: "?"

        /** The keys a chord may use, with their stored names. */
        private val names: Map<Key, String> = buildMap {
            ('A'..'Z').forEachIndexed { i, c -> put(LETTERS[i], c.toString()) }
            DIGITS.forEachIndexed { i, k -> put(k, i.toString()) }
            FUNCTION_KEYS.forEachIndexed { i, k -> put(k, "F${i + 1}") }
            put(Key.Enter, "Enter")
            put(Key.Escape, "Escape")
            put(Key.Tab, "Tab")
            put(Key.Spacebar, "Space")
            put(Key.Backspace, "Backspace")
            put(Key.Delete, "Delete")
            put(Key.Insert, "Insert")
            put(Key.MoveHome, "Home")
            put(Key.MoveEnd, "End")
            put(Key.PageUp, "PageUp")
            put(Key.PageDown, "PageDown")
            put(Key.DirectionUp, "Up")
            put(Key.DirectionDown, "Down")
            put(Key.DirectionLeft, "Left")
            put(Key.DirectionRight, "Right")
            put(Key.Menu, "Menu")
            put(Key.Comma, ",")
            put(Key.Period, ".")
            put(Key.Slash, "/")
            put(Key.Backslash, "\\")
            put(Key.Equals, "=")
            put(Key.Minus, "-")
            put(Key.Semicolon, ";")
            put(Key.Apostrophe, "'")
            put(Key.LeftBracket, "[")
            put(Key.RightBracket, "]")
            put(Key.Grave, "`")
        }
        private val byName: Map<String, Key> = names.entries.associate { (k, v) -> v to k }
    }
}

private val LETTERS = listOf(
    Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
    Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
)
private val DIGITS = listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)
private val FUNCTION_KEYS = listOf(Key.F1, Key.F2, Key.F3, Key.F4, Key.F5, Key.F6, Key.F7, Key.F8, Key.F9, Key.F10, Key.F11, Key.F12)

private fun ctrl(key: Key, shift: Boolean = false) = Chord(key, ctrl = true, shift = shift)
private fun plain(key: Key, shift: Boolean = false, alt: Boolean = false) = Chord(key, shift = shift, alt = alt)

/**
 * Every key of DESIGN §6, one command per chord, with the scope it works in and its default.
 * A row of the design with several keys is several commands (`F1` and `Ctrl+/` are [KEY_MAP] and
 * [KEY_MAP_ALT]). Not commands, because the window, the text field or the focus system does them:
 * Alt+F4 (closing the window), Shift+Enter (a new line), Tab and Shift+Tab (between buttons).
 *
 * What a command needs beyond its key is the screen's to check: [SLASH_MENU] only at the start of
 * the field, [RECALL_LAST] and [EDIT_LAST_QUEUED] only in an empty composer, [STOP_BY_ESCAPE] only
 * on the second Esc (`PaneModel.escArmedAt`), [LIST_EXPAND] and [LIST_COLLAPSE] swapped in a
 * right-to-left window, [SEND] and [SEND_OTHER] swapped by `UiPrefs.sendWithCtrlEnter`.
 */
enum class Command(val scope: KeyScope, val default: Chord) {
    // Global.
    PALETTE(KeyScope.GLOBAL, ctrl(Key.K)),
    NEW_CHAT(KeyScope.GLOBAL, ctrl(Key.N)),
    NEW_CHAT_HERE(KeyScope.GLOBAL, ctrl(Key.N, shift = true)),
    NEW_CHAT_IN_FOLDER(KeyScope.GLOBAL, ctrl(Key.O)),
    GO_TO_WAITING(KeyScope.GLOBAL, ctrl(Key.A, shift = true)),
    NEXT_CHAT(KeyScope.GLOBAL, ctrl(Key.PageDown)),
    PREVIOUS_CHAT(KeyScope.GLOBAL, ctrl(Key.PageUp)),
    RECENT_NEXT(KeyScope.GLOBAL, ctrl(Key.Tab)),
    RECENT_PREVIOUS(KeyScope.GLOBAL, ctrl(Key.Tab, shift = true)),
    OPEN_CHAT_1(KeyScope.GLOBAL, ctrl(Key.One)),
    OPEN_CHAT_2(KeyScope.GLOBAL, ctrl(Key.Two)),
    OPEN_CHAT_3(KeyScope.GLOBAL, ctrl(Key.Three)),
    OPEN_CHAT_4(KeyScope.GLOBAL, ctrl(Key.Four)),
    OPEN_CHAT_5(KeyScope.GLOBAL, ctrl(Key.Five)),
    OPEN_CHAT_6(KeyScope.GLOBAL, ctrl(Key.Six)),
    OPEN_CHAT_7(KeyScope.GLOBAL, ctrl(Key.Seven)),
    OPEN_CHAT_8(KeyScope.GLOBAL, ctrl(Key.Eight)),
    OPEN_CHAT_9(KeyScope.GLOBAL, ctrl(Key.Nine)),
    TOGGLE_LIST(KeyScope.GLOBAL, ctrl(Key.B)),
    TOGGLE_SIDE(KeyScope.GLOBAL, ctrl(Key.J)),
    SIDE_ACTIVITY(KeyScope.GLOBAL, ctrl(Key.One, shift = true)),
    SIDE_FILES(KeyScope.GLOBAL, ctrl(Key.Two, shift = true)),
    SIDE_DETAILS(KeyScope.GLOBAL, ctrl(Key.Three, shift = true)),
    SIDE_SUBAGENTS(KeyScope.GLOBAL, ctrl(Key.Four, shift = true)),
    OPEN_IN_NEW_PANE(KeyScope.GLOBAL, ctrl(Key.Backslash)),
    CLOSE_PANE(KeyScope.GLOBAL, ctrl(Key.W)),
    FOCUS_NEXT_REGION(KeyScope.GLOBAL, plain(Key.F6)),
    FOCUS_PREVIOUS_REGION(KeyScope.GLOBAL, plain(Key.F6, shift = true)),
    STOP_ALL(KeyScope.GLOBAL, ctrl(Key.Period, shift = true)),
    SETTINGS(KeyScope.GLOBAL, ctrl(Key.Comma)),
    KEY_MAP(KeyScope.GLOBAL, plain(Key.F1)),
    KEY_MAP_ALT(KeyScope.GLOBAL, ctrl(Key.Slash)),
    ZOOM_IN(KeyScope.GLOBAL, ctrl(Key.Equals)),
    ZOOM_OUT(KeyScope.GLOBAL, ctrl(Key.Minus)),
    ZOOM_RESET(KeyScope.GLOBAL, ctrl(Key.Zero)),
    QUIT(KeyScope.GLOBAL, ctrl(Key.Q)),

    // The focused chat pane.
    FOCUS_COMPOSER(KeyScope.PANE, ctrl(Key.L)),
    STOP_CHAT(KeyScope.PANE, ctrl(Key.Period)),
    MODEL_MENU(KeyScope.PANE, ctrl(Key.M)),
    PLAN_MODE(KeyScope.PANE, ctrl(Key.P, shift = true)),
    ATTACH_FILES(KeyScope.PANE, ctrl(Key.U)),
    FIND(KeyScope.PANE, ctrl(Key.F)),
    FIND_NEXT(KeyScope.PANE, plain(Key.F3)),
    FIND_PREVIOUS(KeyScope.PANE, plain(Key.F3, shift = true)),
    RENAME_CHAT(KeyScope.PANE, plain(Key.F2)),
    COPY_LAST_REPLY(KeyScope.PANE, ctrl(Key.C, shift = true)),

    // The composer.
    SEND(KeyScope.COMPOSER, plain(Key.Enter)),
    SEND_OTHER(KeyScope.COMPOSER, ctrl(Key.Enter)),
    EDIT_LAST_QUEUED(KeyScope.COMPOSER, plain(Key.DirectionUp, alt = true)),
    RECALL_LAST(KeyScope.COMPOSER, plain(Key.DirectionUp)),
    STOP_BY_ESCAPE(KeyScope.COMPOSER, plain(Key.Escape)),
    SLASH_MENU(KeyScope.COMPOSER, plain(Key.Slash)),

    // The messages.
    SCROLL_TOP(KeyScope.MESSAGES, ctrl(Key.MoveHome)),
    SCROLL_LATEST(KeyScope.MESSAGES, ctrl(Key.MoveEnd)),
    TOGGLE_GROUP(KeyScope.MESSAGES, ctrl(Key.E)),

    // Cards.
    ALLOW(KeyScope.CARD, plain(Key.Y)),
    DENY(KeyScope.CARD, plain(Key.N)),
    ALLOW_FOR_CHAT(KeyScope.CARD, plain(Key.S)),
    OPTION_1(KeyScope.CARD, plain(Key.One)),
    OPTION_2(KeyScope.CARD, plain(Key.Two)),
    OPTION_3(KeyScope.CARD, plain(Key.Three)),
    OPTION_4(KeyScope.CARD, plain(Key.Four)),
    OPTION_5(KeyScope.CARD, plain(Key.Five)),
    OPTION_6(KeyScope.CARD, plain(Key.Six)),
    OPTION_7(KeyScope.CARD, plain(Key.Seven)),
    OPTION_8(KeyScope.CARD, plain(Key.Eight)),
    OPTION_9(KeyScope.CARD, plain(Key.Nine)),
    OTHER_ANSWER(KeyScope.CARD, plain(Key.O)),
    SKIP(KeyScope.CARD, plain(Key.K)),
    CARD_BACK(KeyScope.CARD, plain(Key.Escape)),

    // The chat list.
    LIST_UP(KeyScope.LIST, plain(Key.DirectionUp)),
    LIST_DOWN(KeyScope.LIST, plain(Key.DirectionDown)),
    LIST_FIRST(KeyScope.LIST, plain(Key.MoveHome)),
    LIST_LAST(KeyScope.LIST, plain(Key.MoveEnd)),
    LIST_OPEN(KeyScope.LIST, plain(Key.Enter)),
    LIST_OPEN_NEW_PANE(KeyScope.LIST, ctrl(Key.Enter)),
    LIST_RENAME(KeyScope.LIST, plain(Key.F2)),
    LIST_PIN(KeyScope.LIST, plain(Key.P)),
    LIST_MARK_UNREAD(KeyScope.LIST, plain(Key.U)),
    LIST_DELETE(KeyScope.LIST, plain(Key.Delete)),
    LIST_MENU(KeyScope.LIST, plain(Key.F10, shift = true)),
    LIST_MENU_KEY(KeyScope.LIST, plain(Key.Menu)),
    LIST_EXPAND(KeyScope.LIST, plain(Key.DirectionRight)),
    LIST_COLLAPSE(KeyScope.LIST, plain(Key.DirectionLeft)),
    ;

    companion object {
        /** `OPEN_CHAT_1` … `OPEN_CHAT_9`, in order. */
        val openChat: List<Command> = listOf(OPEN_CHAT_1, OPEN_CHAT_2, OPEN_CHAT_3, OPEN_CHAT_4, OPEN_CHAT_5, OPEN_CHAT_6, OPEN_CHAT_7, OPEN_CHAT_8, OPEN_CHAT_9)

        /** `OPTION_1` … `OPTION_9`, in order. */
        val options: List<Command> = listOf(OPTION_1, OPTION_2, OPTION_3, OPTION_4, OPTION_5, OPTION_6, OPTION_7, OPTION_8, OPTION_9)
    }
}

/**
 * The keys as data: each [Command]'s chord. Immutable; [rebind] returns a new map. A command
 * missing from [bindings] has its default. Keep it in `AppState.keyMap`; store it with [toPrefs].
 */
@Immutable
class KeyMap(bindings: Map<Command, Chord>) {
    private val chords: Map<Command, Chord> = Command.entries.associateWith { bindings[it] ?: it.default }
    private val index: Map<Pair<KeyScope, Chord>, Command> = buildMap {
        // The first command of a scope keeps a chord another took by mistake; rebind never lets that happen.
        for ((command, chord) in chords) putIfAbsent(command.scope to chord, command)
    }

    /** The command [event] gives where the focus is ([scope]), looking out from it; null when none. */
    fun commandFor(event: KeyEvent, scope: KeyScope): Command? = Chord.of(event)?.let { commandFor(it, scope) }

    /** The command [chord] gives in [scope], looking out from it; null when none. */
    fun commandFor(chord: Chord, scope: KeyScope): Command? = scope.chain.firstNotNullOfOrNull { index[it to chord] }

    fun chord(command: Command): Chord = chords.getValue(command)

    /**
     * This map with [command] on [chord]; this same map when another command uses [chord] in a
     * scope that meets [command]'s ([KeyScope.meets]), or when nothing changes.
     */
    fun rebind(command: Command, chord: Chord): KeyMap {
        if (chords[command] == chord) return this
        if (holderOf(chord, command) != null) return this
        return KeyMap(chords + (command to chord))
    }

    /** The command other than [command] that uses [chord] in a scope meeting [command]'s, if any. */
    fun holderOf(chord: Chord, command: Command): Command? =
        chords.entries.firstOrNull { (other, c) -> other != command && c == chord && other.scope.meets(command.scope) }?.key

    /** What the user changed, for `UiPrefs.keyBindings`: command names to chord texts, defaults left out. */
    fun toPrefs(): Map<String, String> =
        chords.filter { (command, chord) -> chord != command.default }.map { (command, chord) -> command.name to chord.text }.toMap()

    override fun equals(other: Any?): Boolean = other is KeyMap && other.chords == chords
    override fun hashCode(): Int = chords.hashCode()

    companion object {
        val Default = KeyMap(emptyMap())

        /**
         * The map stored in `UiPrefs.keyBindings`. An unknown command, a chord that does not read,
         * and a chord that clashes with another are left out: that command keeps its default.
         */
        fun fromPrefs(stored: Map<String, String>): KeyMap {
            val changed = HashMap<Command, Chord>()
            for ((name, text) in stored) {
                val command = Command.entries.firstOrNull { it.name == name } ?: continue
                changed[command] = Chord.parse(text) ?: continue
            }
            // All at once, so a swap of two keys reads back; then undo clashes one change at a time.
            while (true) {
                val chords = Command.entries.associateWith { changed[it] ?: it.default }
                val clash = changed.keys.firstOrNull { command ->
                    chords.any { (other, chord) -> other != command && chord == chords[command] && other.scope.meets(command.scope) }
                } ?: return KeyMap(changed)
                changed.remove(clash)
            }
        }
    }
}
