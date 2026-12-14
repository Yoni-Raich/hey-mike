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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Chord
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.KeyMap
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.FieldIcon
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.KeyCap
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.ScrollArea
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import java.util.WeakHashMap

/** The columns of the key map (mockup 15-B). [key] names it in tags. */
enum class KeyGroup(val key: String) { GLOBAL("global"), CHAT("chat"), CARDS("cards"), LIST("list") }

/**
 * One row of the key map: one or more [commands] that read as one thing (`Next / previous
 * chat`), named by [name]. Every [Command] is in exactly one row ([keyRows]).
 */
class KeyRow(val group: KeyGroup, val commands: List<Command>, private val named: (OverlaysStrings.() -> String)? = null) {
    /** The row's name in the UI language: its own, or its one command's. */
    fun name(strings: OverlaysStrings): String = named?.invoke(strings) ?: strings.commandName(commands.first())

    /** The keys as the key map shows them, from [keyMap] (the user's, not the defaults). */
    fun keys(keyMap: KeyMap): String {
        val chords = commands.map(keyMap::chord)
        if (commands == listOf(Command.STOP_BY_ESCAPE)) return chordLabel(chords.single()).let { "$it $it" }
        if (chords.size == 1) return chordLabel(chords.single())
        val mods = chords.map { Triple(it.ctrl, it.shift, it.alt) }.distinct()
        if (mods.size != 1) return chords.joinToString(" / ", transform = ::chordLabel)
        val prefix = modifiersOf(chords.first())
        val names = chords.map { keyName(it) }
        // Ctrl 1 … Ctrl 9 in order read as `Ctrl 1…9`.
        if (names == (1..9).map(Int::toString)) return (prefix + "1…9").trim()
        return (prefix + names.joinToString(" / ")).trim()
    }

    /** The user changed a key of this row. */
    fun rebound(keyMap: KeyMap): Boolean = commands.any { keyMap.chord(it) != it.default }
}

/** Every command of DESIGN §6, once, in the key map's order. */
val keyRows: List<KeyRow> = buildList {
    fun row(group: KeyGroup, vararg commands: Command, named: (OverlaysStrings.() -> String)? = null) {
        add(KeyRow(group, commands.toList(), named))
    }
    val global = KeyGroup.GLOBAL
    row(global, Command.PALETTE)
    row(global, Command.NEW_CHAT)
    row(global, Command.NEW_CHAT_HERE)
    row(global, Command.NEW_CHAT_IN_FOLDER)
    row(global, Command.GO_TO_WAITING)
    row(global, Command.NEXT_CHAT, Command.PREVIOUS_CHAT) { rowNextPreviousChat }
    row(global, Command.RECENT_NEXT, Command.RECENT_PREVIOUS)
    row(global, *Command.openChat.toTypedArray()) { rowOpenNth }
    row(global, Command.TOGGLE_LIST)
    row(global, Command.TOGGLE_SIDE)
    row(global, Command.SIDE_ACTIVITY, Command.SIDE_FILES, Command.SIDE_DETAILS) { rowSideTabs }
    row(global, Command.OPEN_IN_NEW_PANE)
    row(global, Command.CLOSE_PANE)
    row(global, Command.FOCUS_NEXT_REGION, Command.FOCUS_PREVIOUS_REGION) { rowRegions }
    row(global, Command.STOP_ALL)
    row(global, Command.SETTINGS)
    row(global, Command.KEY_MAP, Command.KEY_MAP_ALT)
    row(global, Command.ZOOM_IN, Command.ZOOM_OUT, Command.ZOOM_RESET) { rowZoom }
    row(global, Command.QUIT)

    val chat = KeyGroup.CHAT
    row(chat, Command.SEND)
    row(chat, Command.SEND_OTHER)
    row(chat, Command.EDIT_LAST_QUEUED)
    row(chat, Command.RECALL_LAST)
    row(chat, Command.STOP_CHAT)
    row(chat, Command.STOP_BY_ESCAPE)
    row(chat, Command.FOCUS_COMPOSER)
    row(chat, Command.MODEL_MENU)
    row(chat, Command.PLAN_MODE)
    row(chat, Command.ATTACH_FILES)
    row(chat, Command.SLASH_MENU)
    row(chat, Command.FIND, Command.FIND_NEXT, Command.FIND_PREVIOUS)
    row(chat, Command.RENAME_CHAT)
    row(chat, Command.COPY_LAST_REPLY)
    row(chat, Command.SCROLL_TOP, Command.SCROLL_LATEST) { rowScroll }
    row(chat, Command.TOGGLE_GROUP)

    val cards = KeyGroup.CARDS
    row(cards, Command.ALLOW)
    row(cards, Command.DENY)
    row(cards, Command.ALLOW_FOR_CHAT)
    row(cards, *Command.options.toTypedArray()) { rowOptions }
    row(cards, Command.OTHER_ANSWER)
    row(cards, Command.SKIP)
    row(cards, Command.CARD_BACK)

    val list = KeyGroup.LIST
    row(list, Command.LIST_UP, Command.LIST_DOWN) { rowListMove }
    row(list, Command.LIST_FIRST, Command.LIST_LAST) { rowListEnds }
    row(list, Command.LIST_OPEN)
    row(list, Command.LIST_OPEN_NEW_PANE)
    row(list, Command.LIST_RENAME)
    row(list, Command.LIST_PIN)
    row(list, Command.LIST_MARK_UNREAD)
    row(list, Command.LIST_DELETE)
    row(list, Command.LIST_MENU, Command.LIST_MENU_KEY)
    row(list, Command.LIST_EXPAND, Command.LIST_COLLAPSE) { rowListHelpers }
}

/**
 * The rows of [keyRows] that [filter] finds: in the row's name in the UI language ([strings]),
 * or in its keys as shown; case does not count. A blank filter finds all.
 */
fun keyRowsMatching(filter: String, strings: OverlaysStrings, keyMap: KeyMap): List<KeyRow> {
    val text = filter.trim()
    if (text.isEmpty()) return keyRows
    return keyRows.filter { it.name(strings).contains(text, ignoreCase = true) || it.keys(keyMap).contains(text, ignoreCase = true) }
}

/** A chord as the keyboard shows it (mockup `kbd`): `Ctrl Shift N`, `Ctrl PgDn`, `Alt ↑`, `Esc`. */
fun chordLabel(chord: Chord): String = (modifiersOf(chord) + keyName(chord)).trim()

private fun modifiersOf(chord: Chord): String = buildString {
    if (chord.ctrl) append("Ctrl ")
    if (chord.shift) append("Shift ")
    if (chord.alt) append("Alt ")
}

private fun keyName(chord: Chord): String = when (val name = Chord.nameOf(chord.key)) {
    "PageDown" -> "PgDn"
    "PageUp" -> "PgUp"
    "Escape" -> "Esc"
    "Delete" -> "Del"
    "Insert" -> "Ins"
    "Up" -> "↑"
    "Down" -> "↓"
    "Left" -> "←"
    "Right" -> "→"
    else -> name
}

/** What only the key map shows (ruling 4): its filter. One per window; it is emptied when the sheet closes. */
@Stable
class KeyMapView {
    var filter: TextFieldValue by mutableStateOf(TextFieldValue(""))
}

private val keyMapViews = WeakHashMap<AppState, KeyMapView>()

/** The [KeyMapView] of [ui]. Pictures may compose on other threads, hence the lock. */
fun keyMapView(ui: AppState): KeyMapView = synchronized(keyMapViews) { keyMapViews.getOrPut(ui) { KeyMapView() } }

/** The key map's width in a wide window (mockup 15-B: 1080). Not in `MikeDimens`. */
private val KEY_MAP_WIDTH = 1080.dp

/** The filter field's width (mockup 15-B: 240). */
private val KEY_MAP_FILTER = 240.dp

/** Gap between the columns (mockup 15-B: 36). */
private val KEY_MAP_COLUMN_GAP = 36.dp

/** Padding of the sheet (mockup 15-B: 20 / 28). */
private val KEY_MAP_PADDING_INLINE = 28.dp

/** One row of keys (mockup 15-B: 28). */
private val KEY_ROW = 28.dp

/**
 * The key map (DESIGN §6, mockup 15-B): every command by group with its current chord, a filter
 * field that has the focus first, a close button, and a link to Settings → Keyboard. Four
 * columns when there is room, two, then one. A row the user rebound shows its key in `accent`
 * with `Changed`. Esc closes; the focus goes back where it was.
 */
@Composable
internal fun KeyMapSurface(ui: AppState) {
    val strings = LocalStrings.current.overlays
    val colors = LocalMikeColors.current
    val view = keyMapView(ui)
    val keyMap = ui.keyMap
    val rows = keyRowsMatching(view.filter.text, strings, keyMap)
    fun close() {
        if (ui.surface == Surface.KeyMapSheet) ui.closeSurface()
    }
    DisposableEffect(view) { onDispose { view.filter = TextFieldValue("") } }
    val field = remember { FocusRequester() }

    OverlaySheet(strings.keyMapTitle, OverlaysTags.keyMapSheet, ::close, KEY_MAP_WIDTH, top = false) {
        // Here, inside the overlay's content, where the field is composed.
        LaunchedEffect(Unit) { field.requestFocus() }
        Row(
            Modifier.fillMaxWidth().padding(start = KEY_MAP_PADDING_INLINE, end = MikeDimens.space16, top = MikeDimens.space20),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12),
        ) {
            Text(
                strings.keyMapTitle,
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MikeType.titleLg,
                color = colors.text,
                maxLines = 1,
            )
            MikeTextField(
                value = view.filter,
                onValueChange = { view.filter = it },
                placeholder = strings.keyMapSearch,
                modifier = Modifier.width(KEY_MAP_FILTER).testTag(OverlaysTags.keyMapFilter).focusRequester(field),
                leading = { FieldIcon(MikeIcons.search) },
            )
            IconButton(MikeIcons.close, strings.keyMapClose, ::close, Modifier.testTag(OverlaysTags.keyMapClose), key = "Esc")
        }
        ScrollArea(Modifier.weight(1f, fill = false).fillMaxWidth().padding(top = MikeDimens.space12)) {
            if (rows.isEmpty()) {
                Text(
                    strings.keyMapNoMatch,
                    modifier = Modifier.testTag(OverlaysTags.keyMapEmpty).padding(horizontal = KEY_MAP_PADDING_INLINE, vertical = MikeDimens.space24),
                    style = MikeType.body,
                    color = colors.text2,
                )
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = KEY_MAP_PADDING_INLINE)) {
                    val columns = when {
                        maxWidth >= FOUR_COLUMNS -> KeyGroup.entries.map { listOf(it) }
                        maxWidth >= TWO_COLUMNS -> listOf(listOf(KeyGroup.GLOBAL, KeyGroup.CARDS), listOf(KeyGroup.CHAT, KeyGroup.LIST))
                        else -> listOf(KeyGroup.entries.toList())
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(KEY_MAP_COLUMN_GAP)) {
                        for (groups in columns) {
                            Column(Modifier.weight(1f)) {
                                for (group in groups) {
                                    val inGroup = rows.filter { it.group == group }
                                    if (inGroup.isEmpty()) continue
                                    GroupTitle(group)
                                    for (row in inGroup) KeyRowView(row, row.name(strings), row.keys(keyMap), row.rebound(keyMap))
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = KEY_MAP_PADDING_INLINE, end = MikeDimens.space16, top = MikeDimens.space12, bottom = MikeDimens.space16),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12),
        ) {
            Text(strings.keyMapNote, modifier = Modifier.weight(1f), style = MikeType.caption, color = colors.text3)
            QuietButton(
                strings.keyMapOpenSettings,
                onClick = {
                    close()
                    ui.screen = Screen.Settings(SettingsSection.KEYBOARD)
                },
                modifier = Modifier.testTag(OverlaysTags.keyMapSettings),
                icon = MikeIcons.keyboard,
                small = true,
            )
        }
    }
}

@Composable
private fun GroupTitle(group: KeyGroup) {
    val all = LocalStrings.current
    val strings = all.overlays
    val text = when (group) {
        KeyGroup.GLOBAL -> strings.keyMapGlobal
        KeyGroup.CHAT -> strings.keyMapChat
        KeyGroup.CARDS -> strings.keyMapCards
        KeyGroup.LIST -> strings.keyMapList
    }
    Text(
        Bidi.auto(MikeType.overlineText(text, all.language), all.language),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(OverlaysTags.keyMapGroup(group.key))
            .clearAndSetSemantics {
                this.text = AnnotatedString(text)
                heading()
            }
            .padding(top = MikeDimens.space8, bottom = MikeDimens.space4),
        style = MikeType.overline,
        color = LocalMikeColors.current.text3,
        maxLines = 1,
    )
}

/** A row (mockup: 28 high, 13 text, the key at the end edge); a rebound key in `accent` with `Changed`. */
@Composable
private fun KeyRowView(row: KeyRow, name: String, keys: String, rebound: Boolean) {
    val strings = LocalStrings.current.overlays
    val colors = LocalMikeColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = KEY_ROW)
            .testTag(OverlaysTags.keyMapRow(row.commands.first().name))
            .semantics(mergeDescendants = true) { if (rebound) stateDescription = strings.keyMapChanged },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Text(
            Bidi.auto(name, LocalStrings.current.language),
            modifier = Modifier.weight(1f).clearAndSetSemantics { text = AnnotatedString(name) },
            style = MikeType.menuItem,
            color = colors.text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (rebound) {
            Text(strings.keyMapChanged, style = MikeType.caption, color = colors.accent, maxLines = 1)
            Spacer(Modifier.width(MikeDimens.space2))
        }
        KeyCap(keys, color = if (rebound) colors.accent else null)
    }
}

/** At least this wide for four columns, and for two (the sheet's inner width). */
private val FOUR_COLUMNS = 900.dp
private val TWO_COLUMNS = 520.dp
