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


package dev.androidagent.desktop.messages

import androidx.compose.ui.layout.layout
import dev.androidagent.desktop.attention.engineName
import dev.androidagent.desktop.theme.LocalMessageTextSize
import dev.androidagent.desktop.components.SelectableArea
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.AbsoluteAlignment
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.uilogic.firstStrongIsRtl
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.KeyScope
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.LazyScrollArea
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.raisedSurface
import dev.androidagent.desktop.components.tooltip
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.components.AgentOrb
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatState
import dev.androidagent.node.MessageRole
import dev.androidagent.uilogic.plainText
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`.
 */

/**
 * The messages of [chat] (DESIGN §4.2): the pane's full width, scrolling, with the readable
 * column inside at most 760 wide and centred, side padding 32 (16 below 600). The column carries
 * [MessagesTags.column].
 *
 * The rows are [messageRows] of [chat]. The list hugs the bottom: it is laid out from the newest
 * row up, so it stays at the end while the user is at the end, and stays where it is when the
 * user has scrolled up; then `Jump to latest` shows, with the count of messages that arrived
 * below. Page Up, Page Down and the arrows scroll. End (and Ctrl+End) jump, Ctrl+Home goes to the top, Ctrl+E opens or closes the activity
 * group nearest the view's end; Ctrl+Shift+C, offered by the shell, copies the last reply. The
 * current find match of `pane.find` is scrolled into view and painted.
 *
 * What only the pointer decides (which row is hovered, the scroll position, the count of new
 * messages) lives here in `remember`; everything else is in [pane] and [ui].
 */
@Composable
fun MessageList(chat: ChatState, pane: PaneModel, paneIndex: Int, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val actions = remember(client, ui, env) { AppActions(client, ui, env) }
    val strings = LocalStrings.current
    val reduced = LocalReducedMotion.current
    val preset = LocalMessagesPreset.current
    val rows = remember(chat) { messageRows(chat) }
    val answers = remember(rows, chat.run.active) { answersOf(rows, chat.run.active) }
    val answerOf = remember(answers) { answers.flatMap { answer -> answer.rows.map { it to answer } }.toMap() }
    // The row under the pointer or with the focus: every row of an answer shows the answer's one line of actions.
    val touched = remember { TouchedRow() }
    // The list is laid out from the end: its first item is the newest row.
    val reversed = rows.asReversed()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = preset?.scrolledTo ?: 0)
    var unseen by remember { mutableIntStateOf(preset?.unseen ?: 0) }
    val tracker = remember { Tracker() }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val lineStep = with(LocalDensity.current) { MikeDimens.space40.toPx() }

    // Read before this frame's layout: whether the user was at the end before these rows came.
    val wasAtEnd = Snapshot.withoutReadObservation { !listState.canScrollBackward }
    SideEffect {
        if (tracker.rows !== rows) {
            val ids = chat.messages.mapTo(HashSet()) { it.id }
            if (tracker.rows != null) {
                if (wasAtEnd) {
                    listState.requestScrollToItem(0)
                } else {
                    unseen += ids.count { it !in tracker.ids }
                }
            }
            tracker.rows = rows
            tracker.ids = ids
        }
    }
    LaunchedEffect(listState) {
        // Back at the end, by any means: nothing below is unseen. The value before the first layout is not a move.
        snapshotFlow { listState.canScrollBackward }.drop(1).collect { if (!it) unseen = 0 }
    }

    fun jumpToLatest() {
        unseen = 0
        scope.launch { if (reduced) listState.scrollToItem(0) else listState.animateScrollToItem(0) }
    }

    /** Plain Page Up, Page Down, Up and Down. The list is laid out from its end, so up is forward. False for another key. */
    fun scrollByKey(event: KeyEvent): Boolean {
        if (event.isCtrlPressed || event.isShiftPressed || event.isAltPressed || event.isMetaPressed) return false
        // A page keeps one line of the last one in view.
        val page = (listState.layoutInfo.viewportSize.height - lineStep).coerceAtLeast(lineStep)
        val by = when (event.key) {
            Key.PageUp -> page
            Key.PageDown -> -page
            Key.DirectionUp -> lineStep
            Key.DirectionDown -> -lineStep
            else -> return false
        }
        scope.launch { if (reduced) listState.scrollBy(by) else listState.animateScrollBy(by) }
        return true
    }

    fun toggleNearestGroup() {
        val visible = listState.layoutInfo.visibleItemsInfo.map { it.index }.toSet()
        val groups = reversed.withIndex().filter { it.value is Row.Activity }
        val last = visible.maxOrNull() ?: -1
        val pick = groups.firstOrNull { it.index in visible } ?: groups.firstOrNull { it.index > last } ?: groups.lastOrNull()
        pick?.let { toggle(pane, (it.value as Row.Activity).id) }
    }

    // Find: the current match is scrolled into view; a step of a closed group opens its group.
    val query = pane.find?.query?.text.orEmpty()
    val matches = remember(chat.messages, query) { findMatches(chat, query) }
    val currentIndex = pane.find?.current?.let { if (matches.isEmpty()) -1 else it.mod(matches.size) } ?: -1
    val current = matches.getOrNull(currentIndex)
    LaunchedEffect(current, query) {
        val match = current ?: return@LaunchedEffect
        val at = reversed.indexOfFirst { row ->
            when (row) {
                is Row.Message -> row.message.id == match.messageId
                is Row.Activity -> row.steps.any { it.id == match.messageId }
                else -> false
            }
        }
        if (at < 0) return@LaunchedEffect
        (reversed[at] as? Row.Activity)?.let { group ->
            if (!group.live && group.id !in pane.expanded) pane.expanded += group.id
        }
        listState.scrollToItem(at)
    }

    // Ctrl+Shift+C: the shell offers it to the focused pane.
    val latest by rememberUpdatedState(chat)
    LaunchedEffect(ui.offered) {
        ui.take(Command.COPY_LAST_REPLY, pane = paneIndex) ?: return@LaunchedEffect
        val reply = answersOf(messageRows(latest), running = false).lastOrNull()
        if (reply != null) actions.copy(plainText(reply.text))
    }

    BoxWithConstraints(
        modifier
            .testTag(MessagesTags.list(paneIndex))
            .fillMaxSize()
            .semantics { contentDescription = strings.messages.messages }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    focus.requestFocus()
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val plainEnd = event.key == Key.MoveEnd && !event.isCtrlPressed && !event.isShiftPressed && !event.isAltPressed
                when (if (plainEnd) Command.SCROLL_LATEST else ui.keyMap.commandFor(event, KeyScope.MESSAGES)) {
                    Command.SCROLL_LATEST -> jumpToLatest()
                    Command.SCROLL_TOP -> scope.launch { listState.scrollToItem(reversed.lastIndex.coerceAtLeast(0)) }
                    Command.TOGGLE_GROUP -> toggleNearestGroup()
                    else -> return@onPreviewKeyEvent false
                }
                true
            }
            // After the children: what is focused in a message keeps its own arrows.
            .onKeyEvent { it.type == KeyEventType.KeyDown && scrollByKey(it) }
            .focusRequester(focus)
            .focusable(),
    ) {
        val side = if (maxWidth < MikeDimens.messageColumnNarrowBelow) MikeDimens.messageColumnPaddingNarrow else MikeDimens.messageColumnPadding
        if (rows.isEmpty() && !chat.run.active && maxHeight >= MikeDimens.heroOrb) {
            AgentOrb(
                LocalMikeColors.current.accent,
                Modifier.align(Alignment.Center).size(MikeDimens.heroOrb),
            )
        }
        // The readable column, behind the list: what the shell measures. The list itself is the pane's full width, so its scrollbar sits at the pane's edge.
        Box(Modifier.testTag(MessagesTags.column(paneIndex)).align(Alignment.TopCenter).widthIn(max = MikeDimens.messageColumnMax).fillMaxWidth().fillMaxHeight())
        // The shared area wraps its list's height; at the bottom of the pane, a short chat hugs the composer (mockup `.msgs`).
        // One selectable area around the whole list (task W, A2): a selection runs across messages, and what is copied
        // has no direction marks. The rows draw their text at the message text size of the settings (A11).
        SelectableArea(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            CompositionLocalProvider(LocalMessageTextSize provides ui.prefs.messageTextSize) {
                LazyScrollArea(
                    Modifier.testTag(MessagesTags.scroller(paneIndex)).fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(top = MikeDimens.space24, bottom = MikeDimens.space8),
                    reverseLayout = true,
                ) {
                    val edited = editedRow(reversed, pane.editing?.messageId)
                    itemsIndexed(reversed, key = { _, it -> it.key }, contentType = { _, it -> it::class }) { at, row ->
                        val gap = when {
                            at == reversed.lastIndex -> 0.dp
                            row is Row.Message && row.kind == MessageKind.USER -> MikeDimens.space24
                            else -> MikeDimens.space12
                        }
                        // Above the first row is the list's own padding: its bar has that room.
                        val room = if (at == reversed.lastIndex) MikeDimens.space24 else gap
                        RowFrame(row, answerOf[row.key], touched, gap, room, side, at < edited, chat, pane, actions, preset?.actionsFor) {
                            RowContent(row, chat, pane, client, ui, env, actions, matches, currentIndex)
                        }
                    }
                }
            }
        }
        if (listState.canScrollBackward) {
            Box(
                Modifier.align(Alignment.BottomCenter).widthIn(max = MikeDimens.messageColumnMax).fillMaxWidth()
                    .padding(horizontal = side).padding(bottom = MikeDimens.space12),
            ) {
                JumpButton(strings.messages.jumpToLatest(unseen), unseen, MessagesTags.jump(paneIndex), ::jumpToLatest, Modifier.align(Alignment.BottomEnd))
            }
        }
    }
}

/** What the list knew at its last change: the rows drawn and the ids of their messages. Read and written in SideEffect only. */
private class Tracker {
    var rows: List<Row>? = null
    var ids: Set<String> = emptySet()
}

/** The keys of the row under the pointer and of the row with the focus. */
private class TouchedRow {
    var hovered by mutableStateOf<String?>(null)
    var focused by mutableStateOf<String?>(null)

    fun isIn(keys: List<String>): Boolean = hovered?.let { it in keys } == true || focused?.let { it in keys } == true
}

/** How much of a message its name for a screen reader holds. */
private const val NAME_MAX = 500

/** How much is left of a row that goes away when the edit is sent. The phone has the same. */
private const val LEAVING_ALPHA = 0.38f

/** Where the message being edited is in [reversed], the rows from the newest up: every row before it goes away when the edit is sent. -1 without one. */
internal fun editedRow(reversed: List<Row>, messageId: String?): Int =
    if (messageId == null) -1 else reversed.indexOfFirst { it is Row.Message && it.message.id == messageId }

/**
 * One row in the readable column, [gap] below the one above it. A message of the user has its hover
 * actions beside it, on top of its neighbours, while the pointer is over the row, the keyboard is
 * inside it, or a picture asks for them ([forced]); the bar may rise by [room]. An [answer] has one
 * line of actions, under its last piece, that shows while any of its rows is [touched]. Its room is
 * always there, so nothing moves when it shows.
 * A row that is [leaving] is dimmed: sending the edit removes it.
 */
@Composable
private fun RowFrame(
    row: Row, answer: Answer?, touched: TouchedRow, gap: Dp, room: Dp, side: Dp, leaving: Boolean, chat: ChatState, pane: PaneModel, actions: AppActions, forced: String?,
    content: @Composable () -> Unit,
) {
    val message = (row as? Row.Message)?.takeIf { hasActions(it.kind) }?.message
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(hovered) { if (hovered) touched.hovered = row.key else if (touched.hovered == row.key) touched.hovered = null }
    LaunchedEffect(focused) { if (focused) touched.focused = row.key else if (touched.focused == row.key) touched.focused = null }
    DisposableEffect(row.key) {
        onDispose {
            if (touched.hovered == row.key) touched.hovered = null
            if (touched.focused == row.key) touched.focused = null
        }
    }
    val shown = message?.role == MessageRole.USER && (hovered || focused || forced == message.id)
    var bubble by remember { mutableIntStateOf(0) }
    val strings = LocalStrings.current.messages
    val name = remember(message, strings) { message?.let { strings.messageName(it.role == MessageRole.USER, plainText(it.text).take(NAME_MAX)) }.orEmpty() }
    Box(
        Modifier
            .testTag(MessagesTags.row(row.key))
            .fillMaxWidth()
            .zIndex(if (shown) 1f else 0f)
            .hoverable(source)
            .onFocusChanged { focused = it.hasFocus }
            .padding(top = gap),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(Modifier.widthIn(max = MikeDimens.messageColumnMax).fillMaxWidth().padding(horizontal = side)) {
            Column(Modifier.fillMaxWidth()) {
                Box((if (leaving) Modifier.alpha(LEAVING_ALPHA) else Modifier).then(if (message != null) Modifier.fillMaxWidth().focusRing(RoundedCornerShape(MikeDimens.radius12)).semantics { contentDescription = name }.focusable() else Modifier.fillMaxWidth())) {
                    CompositionLocalProvider(LocalBubbleWidth provides { bubble = it }) { content() }
                }
                if (message != null && answer?.lastId == message.id) {
                    // At the side the answer's own first line starts from.
                    val start = if (firstStrongIsRtl(answer.text)) AbsoluteAlignment.CenterRight else AbsoluteAlignment.CenterLeft
                    Box(Modifier.fillMaxWidth().padding(top = MikeDimens.space4).heightIn(min = MikeDimens.buttonSmall)) {
                        if (touched.isIn(answer.rows) || forced == message.id) {
                            DisableSelection { HoverActions(message, answer.text, chat, pane, actions, Modifier.align(start), raised = false) }
                        }
                    }
                }
            }
            if (shown) {
                // Beside the bubble, before its first line; a bubble too wide for that has it at its own end,
                // raised into this row's own gap, never over the message above it (task W, B5).
                HoverActions(message!!, message.text, chat, pane, actions, Modifier.align(Alignment.TopEnd).besideBubble({ bubble }, room))
            }
        }
    }
}

/** Puts the bar at the row's end in front of a bubble [width] wide, level with its top; with no room there, over its end and [gap] higher. */
private fun Modifier.besideBubble(width: () -> Int, gap: Dp): Modifier = layout { measurable, constraints ->
    val bar = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(bar.width, bar.height) {
        val before = width() + MikeDimens.space8.roundToPx()
        if (width() > 0 && before + bar.width <= constraints.maxWidth) bar.placeRelative(-before, 0) else bar.placeRelative(0, -gap.roundToPx())
    }
}

/** The content of one row, by its type. */
@Composable
private fun RowContent(
    row: Row,
    chat: ChatState,
    pane: PaneModel,
    client: NodeClient,
    ui: AppState,
    env: AppEnvironment,
    actions: AppActions,
    matches: List<FindMatch>,
    currentIndex: Int,
) {
    when (row) {
        is Row.Message -> {
            val id = row.message.id
            val mine = matches.withIndex().filter { it.value.messageId == id }
            val highlights = Highlights(mine.map { it.value.range }, mine.indexOfFirst { it.index == currentIndex })
            MessageView(row, client, env, highlights, chat.summary?.engine?.let(::engineName)) { ui.open(Surface.Dialog(PictureDialog(pane.chatId, it))) }
        }
        // Steps and run lines are controls and live status, not what was said: a selection skips them.
        is Row.Activity -> DisableSelection { ActivityGroup(row, pane, ui) }
        is Row.Running -> DisableSelection { RunLine(row, env) }
        is Row.TurnFailed -> TurnFailedBlock(row, chat, pane, actions)
        is Row.Uncertain -> UncertainBlock(row, actions)
        Row.Stopped -> StoppedNote()
    }
}

/**
 * `Jump to latest` (DESIGN §4.2, mockup `.jump`): a round 36 `raised` button with a shadow at the
 * bottom end of the column, a chevron down, and the count of new messages in a small badge.
 */
@Composable
private fun JumpButton(label: String, count: Int, tag: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    Box(modifier) {
        Box(
            Modifier
                .testTag(tag)
                .size(MikeDimens.jumpButton)
                .tooltip(label)
                .focusRing(MikeDimens.radiusFull)
                .clickable(source, indication = null, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label }
                .raisedSurface(MikeDimens.radiusFull)
                .background(if (hovered) colors.tint else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            MikeIcon(MikeIcons.expand, contentDescription = null, tint = colors.text2, modifier = Modifier.size(MikeDimens.iconButton))
        }
        if (count > 0) {
            Text(
                count.toString(),
                style = MikeType.keyCapSm,
                color = colors.onPrimary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = MikeDimens.space4, y = -MikeDimens.space4)
                    .clip(MikeDimens.radiusFull)
                    .background(colors.primary)
                    .border(MikeDimens.border, colors.canvas, MikeDimens.radiusFull)
                    .padding(horizontal = MikeDimens.space4),
            )
        }
    }
}
