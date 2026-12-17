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

package dev.androidagent.desktop.list

import dev.androidagent.uilogic.RLM
import dev.androidagent.uilogic.LRM
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import dev.androidagent.uilogic.containsRtl
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.KeyScope
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.StatusGlyph
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.overlayAnchor
import dev.androidagent.desktop.components.tooltip
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeType
import kotlinx.coroutines.launch
import java.awt.datatransfer.DataFlavor
import java.io.File

/** The indent of a helper row under its parent (DESIGN §4.1). */
internal val helperIndent = MikeDimens.space20

/**
 * One row of the list (DESIGN §4.1, mockup 04): the status glyph, the title and the time, the
 * second line and the folder chip. 56 high, radius 12.
 *
 * - **Looks:** under the pointer (`ListView.hovered`) the `hover` fill, and the pin and ⋯
 *   buttons in place of the time; open in the focused pane the `selected` fill; open in another
 *   pane a 2 dp `text-3` bar at the start edge; keyboard focus the focus ring. Unread: the title
 *   in SemiBold, and "Unread" to a screen reader.
 * - **Pointer:** a click opens the chat; a middle click opens it in a new pane; a right click
 *   opens the row menu. Files dropped on it go to that chat ([ListActions.onFilesDropped]).
 * - **Keys (LIST scope):** Up, Down, Home, End move the focus over the rows of every section
 *   ([order]); Enter opens, Ctrl+Enter opens in a new pane; F2 renames, P pins, U marks unread,
 *   Del asks before deleting; Shift+F10 or the Menu key opens the row menu; Right and Left (the
 *   other way round in a right-to-left window) show and hide a parent's helpers.
 * - **Movement:** when its place changes it slides there in `MikeMotion.rowMove`, unless
 *   [animate] is false (reduced motion; the row under the pointer or with the focus is held in
 *   place by the list instead).
 * - The focus follows `ListModel.focusedChatId`: setting it moves the focus here.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun ChatRow(
    row: ListRow,
    model: RowModel,
    ui: AppState,
    actions: ListActions,
    order: () -> List<String>,
    animate: Boolean,
    modifier: Modifier = Modifier,
) {
    val id = model.chatId
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.list
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val view = ui.listView
    val requester = remember { FocusRequester() }
    val source = remember { MutableInteractionSource() }
    val pointerOver by source.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    var dragOver by remember { mutableStateOf(false) }
    val renaming = ui.list.renaming == id
    val hovered = view.hovered == id || (ui.surface as? Surface.RowMenu)?.chatId == id
    val paneIndex = ui.paneOf(id)
    val selected = paneIndex >= 0 && paneIndex == ui.focusedPane
    val otherPane = paneIndex >= 0 && !selected
    val shape = RoundedCornerShape(MikeDimens.rowRadius)

    // The pointer drives `ListView.hovered`; a picture sets it directly.
    // Only a change of the pointer moves it: at first the row leaves a hover set by a picture alone.
    val wasOver = remember { BooleanArray(1) }
    LaunchedEffect(pointerOver) {
        if (pointerOver) view.hovered = id else if (wasOver[0] && view.hovered == id) view.hovered = null
        wasOver[0] = pointerOver
    }
    // `focusedChatId` is the source: setting it (the keys, a picture) moves the focus here.
    LaunchedEffect(ui.list.focusedChatId == id, renaming) {
        if (ui.list.focusedChatId != id || renaming) return@LaunchedEffect
        // Once now, and once after the next frame: a field that held the focus (rename) lets go of it only then.
        repeat(2) {
            if (!focused) requester.requestFocus()
            withFrameNanos { }
        }
    }

    // The slide (FLIP): when the row is placed elsewhere, it starts from where it was and moves home.
    val slide = remember { Animatable(0f) }
    val lastY = remember { FloatArray(1) { Float.NaN } }
    val scope = rememberCoroutineScope()
    val canAnimate by rememberUpdatedState(animate)
    val distance = with(LocalDensity.current) { MikeDimens.row.toPx() }

    val dropTarget = remember(id) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) {
                dragOver = true
            }

            override fun onExited(event: DragAndDropEvent) {
                dragOver = false
            }

            override fun onEnded(event: DragAndDropEvent) {
                dragOver = false
            }

            override fun onDrop(event: DragAndDropEvent): Boolean {
                dragOver = false
                val paths = droppedFiles(event)
                actions.onFilesDropped(id, paths)
                return paths.isNotEmpty()
            }
        }
    }

    fun handle(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown || renaming) return false
        val command = ui.keyMap.commandFor(event, KeyScope.LIST) ?: return false
        fun moveTo(target: String?) {
            if (target != null) ui.list.focusedChatId = target
        }
        val ids = order()
        val at = ids.indexOf(id)
        when (command) {
            Command.LIST_DOWN -> moveTo(ids.getOrNull(at + 1))
            Command.LIST_UP -> moveTo(ids.getOrNull(at - 1))
            Command.LIST_FIRST -> moveTo(ids.firstOrNull())
            Command.LIST_LAST -> moveTo(ids.lastOrNull())
            Command.LIST_OPEN -> actions.open(id)
            Command.LIST_OPEN_NEW_PANE -> actions.openInNewPane(id)
            Command.LIST_RENAME -> actions.startRename(id)
            Command.LIST_PIN -> actions.togglePin(id)
            Command.LIST_MARK_UNREAD -> actions.toggleUnread(id)
            Command.LIST_DELETE -> actions.delete(id)
            Command.LIST_MENU, Command.LIST_MENU_KEY -> actions.openRowMenu(id)
            Command.LIST_EXPAND, Command.LIST_COLLAPSE -> {
                // In a right-to-left window the arrow that points to the end is Left.
                val expand = (command == Command.LIST_EXPAND) != rtl
                if (expand) ui.list.expandedHelpers.add(id) else ui.list.expandedHelpers.remove(id)
            }
            else -> return false
        }
        return true
    }

    val fill = when {
        dragOver -> colors.hover
        selected -> colors.selected
        hovered -> colors.hover
        else -> Color.Transparent
    }

    Box(
        modifier
            .padding(start = if (row.depth > 0) helperIndent else 0.dp)
            .fillMaxWidth()
            .onPlaced { coordinates ->
                val y = coordinates.positionInParent().y
                val was = lastY[0]
                lastY[0] = y
                if (!was.isNaN() && was != y && canAnimate) {
                    // Never slide farther than a screenful of rows: a row from far away comes in short.
                    val from = (slide.value + was - y).coerceIn(-distance * MAX_SLIDE_ROWS, distance * MAX_SLIDE_ROWS)
                    scope.launch {
                        slide.snapTo(from)
                        slide.animateTo(0f, tween(MikeMotion.rowMove, easing = MikeMotion.standard))
                    }
                }
            }
            .graphicsLayer { translationY = slide.value }
            .overlayAnchor(ListTags.chatRow(id))
            .pointerInput(id) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type != PointerEventType.Press) continue
                        when {
                            event.buttons.isSecondaryPressed -> {
                                event.changes.forEach { it.consume() }
                                actions.openRowMenu(id)
                            }
                            event.buttons.isTertiaryPressed -> {
                                event.changes.forEach { it.consume() }
                                actions.openInNewPane(id)
                            }
                        }
                    }
                }
            }
            .dragAndDropTarget(shouldStartDragAndDrop = { hasFiles(it) }, target = dropTarget)
            .tooltip(model.title)
            .focusRing(shape)
            .focusRequester(requester)
            .onFocusChanged {
                val was = focused
                focused = it.isFocused
                // The focus left the row for elsewhere (not for its rename field): the list has no focused row.
                if (it.isFocused) ui.list.focusedChatId = id else if (was && !it.hasFocus && ui.list.focusedChatId == id) ui.list.focusedChatId = null
            }
            // Before the clickable, which takes Enter itself; only while the row, not a control in it, has the focus.
            .onPreviewKeyEvent { focused && handle(it) }
            .hoverable(source)
            .clickable(source, indication = null, role = Role.Button) { actions.open(id) }
            .semantics(mergeDescendants = true) {
                if (model.unread) stateDescription = s.unread
                if (selected) this.selected = true
                if (otherPane) contentDescription = s.openInOtherPane
            }
            .background(fill, shape),
    ) {
        if (otherPane) {
            Box(Modifier.matchParentSize().padding(vertical = MikeDimens.space12)) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .width(MikeDimens.space2)
                        .fillMaxHeight()
                        .background(colors.text3, RoundedCornerShape(MikeDimens.space2)),
                )
            }
        }
        Row(
            Modifier.padding(
                start = MikeDimens.rowPaddingInline,
                end = MikeDimens.rowPaddingInline,
                top = MikeDimens.rowPaddingTop,
                bottom = MikeDimens.rowPaddingBottom,
            ),
            horizontalArrangement = Arrangement.spacedBy(ROW_GAP),
        ) {
            StatusGlyph(model.status, Modifier.padding(top = MikeDimens.space2), unread = model.unread)
            Column(Modifier.weight(1f)) {
                Row(
                    Modifier.fillMaxWidth().height(TITLE_LINE),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
                ) {
                    when {
                        renaming -> RenameField(id, ui, actions, Modifier.weight(1f))
                        model.titlePending -> PendingTitle(id, s.titlePending, Modifier.weight(1f))
                        else -> RowTitle(model, Modifier.weight(1f))
                    }
                    if (!renaming) {
                        if (hovered) {
                            HoverButtons(model, actions)
                        } else if (model.trailing.isNotEmpty()) {
                            Text(
                                model.trailing,
                                modifier = Modifier.testTag(ListTags.time(id)),
                                style = MikeType.caption,
                                color = colors.text3,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(MikeDimens.space2))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                    // The status keeps most of the room; the folder chip shrinks first (mockup `.fchip`, flex 0 3).
                    LineText(model, Modifier.weight(STATUS_SHARE, fill = false))
                    if (model.line.resume != null) {
                        Text(
                            model.line.resume,
                            modifier = Modifier
                                .testTag(ListTags.resume(id))
                                .focusRing(RoundedCornerShape(MikeDimens.radius6))
                                .clickable(role = Role.Button) { actions.resume(id) },
                            style = MikeType.caption.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.needs,
                            maxLines = 1,
                        )
                    }
                    Spacer(Modifier.weight(SPACER_SHARE))
                    if (model.phonePinned) {
                        Icon(MikeIcons.pin, contentDescription = "Pinned on phone", tint = colors.text3,
                            modifier = Modifier.size(MikeDimens.iconChip).tooltip("Pinned on phone"))
                    }
                    if (model.folder != null) FolderMark(model, if (model.folderMissing) Modifier else Modifier.weight(1f, fill = false))
                }
            }
        }
    }
}

/** The title, shortened in the middle to the room it has; its direction by its own letters, aligned with the layout. */
@Composable
private fun RowTitle(model: RowModel, modifier: Modifier) {
    val colors = LocalMikeColors.current
    val style = if (model.bold) MikeType.listTitle.copy(fontWeight = FontWeight.SemiBold) else MikeType.listTitle
    val measurer = rememberTextMeasurer()
    // The window is left to right; a title with Hebrew or Arabic in it reads and aligns right to left (the phone's rule).
    val rtl = remember(model.title) { containsRtl(model.title) }
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        val shown = remember(model.title, room, style, rtl) {
            fitMiddle(model.title) { candidate -> measurer.measure(Bidi.auto(candidate, rtl), style, maxLines = 1, softWrap = false).size.width <= room }
        }
        Text(
            Bidi.auto(shown, rtl),
            modifier = Modifier.fillMaxWidth().testTag(ListTags.title(model.chatId)),
            style = style,
            color = colors.text,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A quiet line where a title is still being made; it breathes unless motion is reduced. */
@Composable
private fun PendingTitle(chatId: String, label: String, modifier: Modifier) {
    val colors = LocalMikeColors.current
    val reduced = dev.androidagent.desktop.theme.LocalReducedMotion.current
    val alpha = if (reduced) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "pendingTitle")
        transition.animateFloat(1f, MikeMotion.pulseLowAlpha, infiniteRepeatable(tween(MikeMotion.pulse / 2), RepeatMode.Reverse), label = "pendingTitle").value
    }
    Box(modifier.height(TITLE_LINE), contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier
                .testTag(ListTags.titlePending(chatId))
                .semantics { contentDescription = label }
                .fillMaxWidth(PENDING_WIDTH)
                .height(MikeDimens.space8 + MikeDimens.space2)
                .graphicsLayer { this.alpha = alpha }
                .background(colors.tint, RoundedCornerShape(MikeDimens.radius6)),
        )
    }
}

/** The second line: the status words in their colour, a seen failure's `Failed` before the preview. */
@Composable
private fun LineText(model: RowModel, modifier: Modifier) {
    val colors = LocalMikeColors.current
    val line = model.line
    val ink = when (line.tone) {
        LineTone.NEEDS -> colors.needs
        LineTone.FAILED -> colors.failed
        LineTone.WORKING -> colors.working
        LineTone.DONE -> colors.done
        LineTone.QUIET -> colors.text3
    }
    // The line reads left to right, as a label, unless it is only a preview that reads right to left (the phone's rule): a
    // mark of that direction leads it, and the values in it (a question, a command) come wrapped in their own direction by `Bidi`.
    val rtl = line.rtl
    val failed = colors.failed
    fun build(body: String) = buildAnnotatedString {
        append(if (rtl) RLM else LRM)
        if (line.lead != null) {
            withStyle(SpanStyle(color = failed)) { append(line.lead) }
            if (body.isNotEmpty()) append(SecondLine.SEPARATOR)
        }
        append(body)
        if (line.resume != null) append(SecondLine.SEPARATOR.trimEnd())
    }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val room = constraints.maxWidth
        // The node's value is shortened before layout (DESIGN §5.10): a command or a path in the middle, so its head and
        // end stay, a question or a preview at its own end; the words around it stay. The end ellipsis is left for the rest.
        val text = remember(line, room, rtl, failed) {
            fun fits(body: String) = measurer.measure(build(body), MikeType.caption, maxLines = 1, softWrap = false).size.width <= room
            val value = line.value
            if (value == null || value.length < 2 || value !in line.text || fits(line.text)) {
                build(line.text)
            } else {
                val fit = if (line.middle) ::fitMiddle else ::fitEnd
                build(line.text.replace(value, fit(value) { fits(line.text.replace(value, it)) }))
            }
        }
        Text(
            text,
            modifier = Modifier.fillMaxWidth().testTag(ListTags.line(model.chatId)),
            style = MikeType.caption,
            color = ink,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The folder chip (`hey-mike`), or the quiet `Folder missing` mark; nothing for a general chat. */
@Composable
private fun FolderMark(model: RowModel, modifier: Modifier = Modifier) {
    val name = model.folder ?: return
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.list
    val missing = model.folderMissing
    Row(
        modifier
            .testTag(ListTags.folder(model.chatId))
            .widthIn(max = MikeDimens.folderChipMax)
            .then(if (missing) Modifier.tooltip(name) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FOLDER_GAP),
    ) {
        Icon(if (missing) MikeIcons.warning else MikeIcons.folder, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconChip))
        Text(
            if (missing) s.folderMissing else Bidi.auto(name),
            style = MikeType.caption,
            color = colors.text3,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The pin and ⋯ buttons a hovered row shows in place of its time; they stand out of the title line, not making it taller. */
@Composable
private fun HoverButtons(model: RowModel, actions: ListActions) {
    val s = LocalStrings.current
    Row(Modifier.requiredHeight(HOVER_BUTTON), horizontalArrangement = Arrangement.spacedBy(MikeDimens.space2)) {
        IconButton(
            MikeIcons.pin,
            label = if (model.pinned) s.list.unpin else s.core.pin,
            onClick = { actions.togglePin(model.chatId) },
            modifier = Modifier.testTag(ListTags.pinButton(model.chatId)),
            selected = model.pinned,
            key = "P",
            size = HOVER_BUTTON,
        )
        IconButton(
            MikeIcons.more,
            label = s.list.moreActions,
            onClick = { actions.openRowMenu(model.chatId) },
            modifier = Modifier.testTag(ListTags.moreButton(model.chatId)),
            size = HOVER_BUTTON,
        )
    }
}

/** F2: the title becomes a field. Enter renames, Esc leaves, leaving the field renames too (as Explorer does). */
@Composable
private fun RenameField(chatId: String, ui: AppState, actions: ListActions, modifier: Modifier) {
    val s = LocalStrings.current.list
    val requester = remember { FocusRequester() }
    var hadFocus by remember { mutableStateOf(false) }
    LaunchedEffect(chatId) { requester.requestFocus() }
    MikeTextField(
        value = ui.list.renameText,
        onValueChange = { ui.list.renameText = it },
        placeholder = s.renameField,
        label = s.renameField,
        modifier = modifier
            .testTag(ListTags.renameField)
            .focusRequester(requester)
            .onFocusChanged {
                if (it.isFocused) {
                    hadFocus = true
                } else if (hadFocus && ui.list.renaming == chatId) {
                    actions.commitRename()
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    actions.leaveRename()
                    ui.list.focusedChatId = chatId
                    true
                } else {
                    false
                }
            },
        textStyle = MikeType.listTitle,
        minHeight = MikeDimens.denseTarget,
        contentPadding = PaddingValues(horizontal = MikeDimens.space4, vertical = 0.dp),
        onSubmit = {
            actions.commitRename()
            ui.list.focusedChatId = chatId
        },
    )
}

@OptIn(ExperimentalComposeUiApi::class)
private fun hasFiles(event: DragAndDropEvent): Boolean = event.awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)

/** The absolute paths of the files in a drop; none when it holds no files or cannot be read. */
@OptIn(ExperimentalComposeUiApi::class)
private fun droppedFiles(event: DragAndDropEvent): List<String> = try {
    val data = event.awtTransferable
    if (!data.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
        emptyList()
    } else {
        (data.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>).orEmpty().filterIsInstance<File>().map { it.absolutePath }
    }
} catch (_: java.awt.datatransfer.UnsupportedFlavorException) {
    emptyList()
} catch (_: java.io.IOException) {
    emptyList()
}

private val ROW_GAP = MikeDimens.space8 + MikeDimens.space2
private val TITLE_LINE = MikeDimens.space20
private val HOVER_BUTTON = MikeDimens.space24 + MikeDimens.space2
private val FOLDER_GAP = MikeDimens.space2
private const val PENDING_WIDTH = 0.55f
private const val STATUS_SHARE = 2.5f
private const val SPACER_SHARE = 0.001f
private const val MAX_SLIDE_ROWS = 6
