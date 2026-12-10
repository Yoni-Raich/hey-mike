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

@file:OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package dev.androidagent.desktop.overlays

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateSet
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.KeyMap
import dev.androidagent.desktop.app.KeyRouter
import dev.androidagent.desktop.app.LocalKeyRouter
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.Divider
import dev.androidagent.desktop.components.FieldIcon
import dev.androidagent.desktop.components.KeyCap
import dev.androidagent.desktop.components.contentDirection
import dev.androidagent.desktop.components.ScrollArea
import dev.androidagent.desktop.components.StatusGlyph
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatHit
import dev.androidagent.node.CreateChat
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodeState
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import java.util.WeakHashMap
import kotlinx.coroutines.delay

/**
 * What only the palette shows beyond `Surface.Palette` (ruling 4: not in `remember`, so a picture
 * sets it in `arrange`): the node's search hits and the text they are for, and the groups opened
 * with `Show all`. Get it with [paletteView]; change it on the UI thread.
 */
@Stable
class PaletteView {
    /** The node's answer to `SearchChats`, for the text [hitsFor]. */
    var hits: List<ChatHit> by mutableStateOf(emptyList())

    /** The text [hits] answer; null before the first answer. */
    var hitsFor: String? by mutableStateOf(null)

    /** The groups the user opened with `Show all`. */
    val expanded: SnapshotStateSet<PaletteGroupKind> = SnapshotStateSet()

    /** What to do once the palette has left and the focus is back (opening a chat, running a command). */
    internal var afterClose: (() -> Unit)? = null
}

private val views = WeakHashMap<Surface.Palette, PaletteView>()

/** The [PaletteView] of [palette]: one per open palette, gone with it. Pictures may compose on other threads, hence the lock. */
fun paletteView(palette: Surface.Palette): PaletteView = synchronized(views) { views.getOrPut(palette) { PaletteView() } }

/** How long after the last key the palette asks the node to search the messages (task B12). */
const val SEARCH_DELAY_MILLIS = 200L

/** The text the node is asked to search for [query]: none when it is blank or asks for actions only. */
internal fun searchText(query: String): String? =
    query.trim().takeIf { it.isNotEmpty() && !it.startsWith(PaletteModel.ACTIONS_ONLY) }

/**
 * The actions the palette offers, in this order; those that act on a chat only while a pane is
 * open ([withPane]). Not offered: the keys that only make sense held down or in a place
 * (Ctrl+Tab, Shift+F6, the list and card keys). Showing or hiding the list and Next region (F6)
 * run through the shell's own router ([LocalKeyRouter]), which knows the layout (task W, B9).
 */
internal fun paletteCommands(withPane: Boolean): List<Command> = buildList {
    add(Command.NEW_CHAT)
    add(Command.NEW_CHAT_IN_FOLDER)
    if (withPane) add(Command.NEW_CHAT_HERE)
    add(Command.GO_TO_WAITING)
    if (withPane) add(Command.STOP_CHAT)
    add(Command.STOP_ALL)
    if (withPane) {
        add(Command.FIND)
        add(Command.RENAME_CHAT)
        add(Command.COPY_LAST_REPLY)
        add(Command.MODEL_MENU)
        add(Command.PLAN_MODE)
        add(Command.ATTACH_FILES)
        add(Command.FOCUS_COMPOSER)
        add(Command.CLOSE_PANE)
    }
    add(Command.TOGGLE_LIST)
    add(Command.TOGGLE_SIDE)
    add(Command.SIDE_ACTIVITY)
    add(Command.SIDE_FILES)
    add(Command.SIDE_DETAILS)
    add(Command.FOCUS_NEXT_REGION)
    add(Command.SETTINGS)
    add(Command.KEY_MAP)
    add(Command.ZOOM_IN)
    add(Command.ZOOM_OUT)
    add(Command.ZOOM_RESET)
    add(Command.QUIT)
}

/** [paletteCommands] with their names in the UI language and their chords from [keyMap]. */
internal fun paletteActions(strings: OverlaysStrings, keyMap: KeyMap, withPane: Boolean): List<PaletteAction> =
    paletteCommands(withPane).map { PaletteAction(it, strings.commandName(it), keyMap.chord(it)) }

/**
 * The palette (DESIGN §4.7, mockup 15-A): the search field, the groups, the key hints. Keys:
 * ↑/↓ move the selection (round), Enter opens or runs the selected row, Ctrl+Enter opens a chat
 * or starts a chat in a folder in a new pane, Esc closes (the focus goes back where it was).
 * Typing filters at once and asks the node to search the messages [SEARCH_DELAY_MILLIS] after
 * the last key; an answer for an older text is dropped.
 */
@Composable
internal fun PaletteSurface(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, palette: Surface.Palette) {
    val all = LocalStrings.current
    val strings = all.overlays
    val colors = LocalMikeColors.current
    val view = paletteView(palette)
    val keyMap = ui.keyMap
    val router = LocalKeyRouter.current
    val withPane = ui.focused != null
    val actions = remember(strings, keyMap, withPane) { paletteActions(strings, keyMap, withPane) }
    val text = palette.query.text
    val search = searchText(text)
    val hits = if (search != null && view.hitsFor == search) view.hits else emptyList()
    val groups = PaletteModel(actions, view.expanded.toSet()).results(text, node, hits)
    val rows = groups.flatMap { it.rows }
    val selected = if (rows.isEmpty()) -1 else palette.selected.coerceIn(0, rows.lastIndex)
    val searching = search != null && view.hitsFor != search
    val formats = remember(all.language, env.zone) { Formats(all.language, env.zone) }

    LaunchedEffect(search) {
        if (search == null || view.hitsFor == search) return@LaunchedEffect
        delay(SEARCH_DELAY_MILLIS)
        val answer = client.ask(Query.SearchChats(search))
        // A slow answer for an older text is dropped.
        if (searchText(palette.query.text) != search) return@LaunchedEffect
        view.hits = (answer as? QueryResult.Chats)?.hits.orEmpty()
        view.hitsFor = search
    }

    fun close() {
        if (ui.surface === palette) ui.closeSurface()
    }

    fun choose(row: PaletteRow, newPane: Boolean) {
        val inNewPane = (newPane || palette.newPane) && ui.canOpenPane
        when (row) {
            is PaletteRow.Chat -> {
                view.afterClose = {
                    ui.screen = Screen.Main
                    ui.drawerOpen = false
                    ui.openChat(row.chatId, inNewPane && ui.canOpenPane)
                }
                close()
            }
            is PaletteRow.Folder -> {
                close()
                client.perform(CreateChat(env.newId(), folder = row.path)) { result ->
                    val id = (result as? IntentResult.Accepted)?.value ?: return@perform
                    ui.screen = Screen.Main
                    ui.drawerOpen = false
                    ui.openChat(id, inNewPane && ui.canOpenPane)
                }
            }
            is PaletteRow.Action -> {
                // The shell's own router, with the live layout and region focus (B9): Show or hide the
                // list and Next region work as their keys do. Outside the app, a fresh one.
                view.afterClose = { (router ?: KeyRouter(client, ui, env)).run(row.action.command) }
                close()
            }
            is PaletteRow.ShowAll -> view.expanded += row.group
        }
    }

    val field = remember { FocusRequester() }

    val afterClose = {
        val run = view.afterClose
        view.afterClose = null
        run?.invoke()
        Unit
    }
    OverlaySheet(strings.paletteName, OverlaysTags.palette, ::close, MikeDimens.palette, top = true, onLeft = afterClose) {
        // Here, inside the overlay's content, where the field is composed.
        LaunchedEffect(Unit) { field.requestFocus() }
        Row(
            Modifier.fillMaxWidth().height(MikeDimens.paletteInput + MikeDimens.space4).padding(horizontal = MikeDimens.space16),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            FieldIcon(MikeIcons.search)
            // The palette's own field: no box and no ring (mockup 15-A); the caret shows the focus,
            // and the field has it for as long as the palette is open.
            BasicTextField(
                value = palette.query,
                onValueChange = { next ->
                    if (next.text != palette.query.text) palette.selected = 0
                    palette.query = next
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag(OverlaysTags.paletteInput)
                    .focusRequester(field)
                    .semantics { contentDescription = strings.paletteSearch }
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionDown -> {
                                if (rows.isNotEmpty()) palette.selected = (selected + 1).mod(rows.size)
                                true
                            }
                            Key.DirectionUp -> {
                                if (rows.isNotEmpty()) palette.selected = (selected - 1).mod(rows.size)
                                true
                            }
                            Key.Enter, Key.NumPadEnter -> {
                                rows.getOrNull(selected)?.let { choose(it, newPane = event.isCtrlPressed) }
                                true
                            }
                            else -> false
                        }
                    },
                textStyle = MikeType.bodyLg.merge(contentDirection(text)).copy(color = colors.text),
                cursorBrush = SolidColor(colors.text),
                singleLine = true,
                decorationBox = { inner ->
                    Box(
                        Modifier.fillMaxWidth().defaultMinSize(minHeight = MikeDimens.paletteInput),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (text.isEmpty()) {
                            Text(
                                strings.paletteSearch, style = MikeType.bodyLg, color = colors.text3, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = MikeDimens.space2),
                            )
                        }
                        inner()
                    }
                },
            )
            KeyCap("Esc")
        }
        Divider(onRaised = true)
        if (rows.isEmpty()) {
            if (searching) Searching(Modifier.padding(MikeDimens.space24)) else NoMatch()
        } else {
            ScrollArea(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                Column(Modifier.padding(MikeDimens.menuPadding)) {
                    var index = 0
                    for (group in groups) {
                        GroupHeader(group.kind)
                        for (row in group.rows) {
                            val at = index++
                            PaletteRowView(
                                row = row,
                                selected = at == selected,
                                formats = formats,
                                now = env.clock(),
                                newPaneOnEnter = palette.newPane,
                                onClick = {
                                    palette.selected = at
                                    choose(row, newPane = false)
                                },
                            )
                        }
                    }
                }
            }
        }
        Divider(onRaised = true)
        Footer(searching && rows.isNotEmpty())
    }
}

@Composable
private fun GroupHeader(kind: PaletteGroupKind) {
    val all = LocalStrings.current
    val strings = all.overlays
    val text = when (kind) {
        PaletteGroupKind.NEEDS_YOU -> all.core.needsYou
        PaletteGroupKind.CHATS -> strings.groupChats
        PaletteGroupKind.FOLDERS -> strings.groupFolders
        PaletteGroupKind.ACTIONS -> strings.groupActions
    }
    Text(
        Bidi.auto(MikeType.overlineText(text, all.language), all.language),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(OverlaysTags.paletteGroup(kind.key))
            .clearAndSetSemantics {
                this.text = AnnotatedString(text)
                heading()
            }
            .padding(
                start = MikeDimens.menuItemPaddingHorizontal,
                end = MikeDimens.menuItemPaddingHorizontal,
                top = MikeDimens.space8,
                bottom = MikeDimens.space4,
            ),
        style = MikeType.overline,
        color = if (kind == PaletteGroupKind.NEEDS_YOU) LocalMikeColors.current.needs else LocalMikeColors.current.text3,
        maxLines = 1,
    )
}

/**
 * One row (mockup `.mi`): min 34, padding 6/10, radius 8, gap 10; 13.5 title, a 12/16 `text-3`
 * second line, the trailing note in 12 `text-3`. The selected row has the `tint` fill; hover and
 * press wash the others. Rows take no focus: the field keeps it and the arrows move the selection.
 */
@Composable
private fun PaletteRowView(
    row: PaletteRow,
    selected: Boolean,
    formats: Formats,
    now: Long,
    newPaneOnEnter: Boolean,
    onClick: () -> Unit,
) {
    val all = LocalStrings.current
    val strings = all.overlays
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.menuItemRadius)
    val source = remember { MutableInteractionSource() }
    val wash by washColor(source, base = if (selected) colors.tint else Color.Transparent)
    val into = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) { if (selected) into.bringIntoView() }
    val tag = when (row) {
        is PaletteRow.Chat -> OverlaysTags.paletteChat(row.chatId)
        is PaletteRow.Folder -> OverlaysTags.paletteFolder(row.path)
        is PaletteRow.Action -> OverlaysTags.paletteAction(row.action.command.name)
        is PaletteRow.ShowAll -> OverlaysTags.paletteShowAll(row.group.key)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(into)
            .testTag(tag)
            .defaultMinSize(minHeight = MikeDimens.menuItem)
            .focusProperties { canFocus = false }
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .semantics { if (selected) this.selected = true }
            .background(wash, shape)
            .padding(horizontal = MikeDimens.menuItemPaddingHorizontal, vertical = MikeDimens.menuItemPaddingVertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.menuItemPaddingHorizontal),
    ) {
        when (row) {
            is PaletteRow.Chat -> {
                Lead { StatusGlyph(row.status, unread = row.unread) }
                Texts(row.title, row.titleMatch, row.line, row.lineMatch, ltrLine = false)
                if (selected) {
                    EnterHint(newPaneOnEnter)
                } else {
                    Trailing(row.folder ?: formats.ago(row.lastActivityAt, now))
                }
            }
            is PaletteRow.Folder -> {
                Lead { RowIcon(MikeIcons.folder) }
                Texts(row.name, row.match, Bidi.middle(row.path, PATH_MAX), null, ltrLine = true)
                Trailing(strings.newChatHere)
            }
            is PaletteRow.Action -> {
                Lead { RowIcon(actionIcon(row.action.command)) }
                Texts(row.action.name, row.match, null, null, ltrLine = false)
                KeyCap(chordLabel(row.action.chord))
            }
            is PaletteRow.ShowAll -> {
                Lead { RowIcon(MikeIcons.expand, colors.accent) }
                Text(
                    Bidi.auto(strings.showAll(row.hidden), LocalStrings.current.language),
                    modifier = Modifier.weight(1f).clearAndSetSemantics { text = AnnotatedString(strings.showAll(row.hidden)) },
                    style = MikeType.menuItem,
                    color = colors.accent,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun Lead(content: @Composable () -> Unit) {
    Box(Modifier.size(MikeDimens.iconRow), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun RowIcon(icon: ImageVector, tint: Color? = null) {
    Icon(icon, contentDescription = null, tint = tint ?: LocalMikeColors.current.text2, modifier = Modifier.size(MikeDimens.iconRow))
}

/** The title and the second line, each one line, with the query's letters in bold. */
@Composable
private fun RowScope.Texts(title: String, titleMatch: IntRange?, line: String?, lineMatch: IntRange?, ltrLine: Boolean) {
    val colors = LocalMikeColors.current
    val rtl = LocalStrings.current.language.rtl
    Column(Modifier.weight(1f)) {
        Text(
            marked(title, titleMatch, colors.text, rtl),
            modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(title) },
            style = MikeType.menuItem,
            color = colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (line != null) {
            Text(
                if (ltrLine) AnnotatedString(Bidi.ltr(line, rtl)) else marked(line, lineMatch, colors.text, rtl),
                modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(line) },
                style = MikeType.caption,
                color = colors.text3,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Trailing(text: String) {
    Text(
        Bidi.auto(text, LocalStrings.current.language),
        modifier = Modifier.clearAndSetSemantics { this.text = AnnotatedString(text) },
        style = MikeType.caption,
        color = LocalMikeColors.current.text3,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The selected chat's trailing hint (mockup: `Enter · Ctrl Enter new pane`). */
@Composable
private fun EnterHint(newPaneOnEnter: Boolean) {
    val strings = LocalStrings.current.overlays
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
        if (newPaneOnEnter) {
            KeyCap("Enter")
            Trailing(strings.hintNewPane)
        } else {
            KeyCap("Enter")
            Trailing("·")
            KeyCap("Ctrl Enter")
            Trailing(strings.hintNewPane)
        }
    }
}

@Composable
private fun NoMatch() {
    val strings = LocalStrings.current.overlays
    val colors = LocalMikeColors.current
    Column(
        Modifier.fillMaxWidth().testTag(OverlaysTags.paletteEmpty).padding(horizontal = MikeDimens.space24, vertical = MikeDimens.space24),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space4),
    ) {
        Text(strings.noMatch, style = MikeType.body, color = colors.text2)
        Text(strings.noMatchNote, style = MikeType.caption, color = colors.text3)
    }
}

@Composable
private fun Searching(modifier: Modifier = Modifier) {
    val strings = LocalStrings.current.overlays
    Text(
        strings.searchingMessages,
        modifier = modifier.testTag(OverlaysTags.paletteSearching),
        style = MikeType.caption,
        color = LocalMikeColors.current.text3,
        maxLines = 1,
    )
}

/** The key hints (mockup footer: 32 high, 11.5 `text-3`, 14 apart), and the search note while the node searches. */
@Composable
private fun Footer(searching: Boolean) {
    val strings = LocalStrings.current.overlays
    FlowRow(
        Modifier
            .fillMaxWidth()
            .testTag(OverlaysTags.paletteFooter)
            .defaultMinSize(minHeight = MikeDimens.button)
            .padding(horizontal = MikeDimens.space12, vertical = MikeDimens.space4),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space4),
    ) {
        Hint("↑↓", strings.hintMove)
        Hint("Enter", strings.hintOpen)
        Hint("Ctrl Enter", strings.hintNewPane)
        Hint(PaletteModel.ACTIONS_ONLY, strings.hintActionsOnly)
        if (searching) Searching(Modifier.align(Alignment.CenterVertically))
    }
}

@Composable
private fun Hint(keys: String, text: String) {
    Row(
        Modifier.height(MikeDimens.space24),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
    ) {
        KeyCap(keys)
        Text(text, style = MikeType.caption, color = LocalMikeColors.current.text3, maxLines = 1)
    }
}

/** [text] in its own direction in a line that reads right to left when [rtl], with [match] in SemiBold and [ink] (the query's letters, mockup `<b>`). */
private fun marked(text: String, match: IntRange?, ink: Color, rtl: Boolean): AnnotatedString {
    val wrapped = Bidi.auto(text, rtl)
    if (match == null || match.isEmpty() || match.last >= text.length) return AnnotatedString(wrapped)
    // Bidi.auto puts Bidi.LEAD marks before the text: the range moves by as much.
    return AnnotatedString(
        wrapped,
        listOf(AnnotatedString.Range(SpanStyle(fontWeight = FontWeight.W600, color = ink), match.first + Bidi.LEAD, match.last + 1 + Bidi.LEAD)),
    )
}

/** An icon for an action row; the keyboard for any other. */
private fun actionIcon(command: Command): ImageVector = when (command) {
    Command.NEW_CHAT, Command.NEW_CHAT_HERE -> MikeIcons.newChat
    Command.NEW_CHAT_IN_FOLDER -> MikeIcons.folder
    Command.GO_TO_WAITING -> MikeIcons.warning
    Command.STOP_CHAT, Command.STOP_ALL -> MikeIcons.stop
    Command.FIND -> MikeIcons.search
    Command.RENAME_CHAT -> MikeIcons.edit
    Command.COPY_LAST_REPLY -> MikeIcons.copy
    Command.MODEL_MENU -> MikeIcons.engines
    Command.PLAN_MODE -> MikeIcons.thought
    Command.ATTACH_FILES -> MikeIcons.attach
    Command.CLOSE_PANE -> MikeIcons.close
    Command.TOGGLE_SIDE, Command.SIDE_ACTIVITY, Command.SIDE_FILES, Command.SIDE_DETAILS -> MikeIcons.sideArea
    Command.SETTINGS -> MikeIcons.settings
    Command.QUIT -> MikeIcons.openExternal
    else -> MikeIcons.keyboard
}

/** The longest folder path drawn under its name; shortened in the middle, so the drive and the folder show. */
private const val PATH_MAX = 64
