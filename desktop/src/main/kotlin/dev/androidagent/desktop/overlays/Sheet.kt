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

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import dev.androidagent.desktop.components.LocalOverlay
import dev.androidagent.desktop.components.LocalOverlayEntry
import dev.androidagent.desktop.components.OverlayEntryEffect
import dev.androidagent.desktop.components.OverlayKind
import dev.androidagent.desktop.components.raisedSurface
import dev.androidagent.desktop.theme.MikeDimens

/**
 * A wide surface of this group above a scrim, drawn through the overlay layer as a dialog (so
 * nothing under it gets a key or a click, and the focus goes back where it was when it closes):
 * the palette at 12 % from the top ([top]), the key map in the middle. It is [width] wide at
 * most and 16 in from the window's edges; `raised`, radius 16.
 *
 * Esc and a press outside it call [onDismiss], which must take it out of the composition. Tab
 * and Shift+Tab go round its own controls and never leave it. It has the Dialog role with
 * [name] as its name, and the tag [tag]. [content] puts the focus where it wants it first.
 *
 * [onLeft] runs once, after the sheet has started to leave and the overlay layer gave the focus
 * back: work that moves the focus itself (opening a chat, a pane command) goes there, or the
 * layer's focus return would undo it.
 *
 * `DialogFrame` cannot be used: it is 440 wide and centred. This uses the overlay layer's
 * internal entry point the same way `DialogFrame` does (see the report: a public frame for wide
 * sheets is wanted in `components`).
 */
@Composable
internal fun OverlaySheet(
    name: String,
    tag: String,
    onDismiss: () -> Unit,
    width: Dp,
    top: Boolean,
    onLeft: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val left = rememberUpdatedState(onLeft)
    OverlayEntryEffect(OverlayKind.DIALOG, anchor = { null }, onDismiss = onDismiss) {
        SheetSurface(name, tag, onDismiss, width, top, { left.value() }, content)
    }
}

@Composable
private fun SheetSurface(
    name: String,
    tag: String,
    onDismiss: () -> Unit,
    width: Dp,
    top: Boolean,
    onLeft: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val entry = LocalOverlayEntry.current
    val state = LocalOverlay.current
    // Once leaving (the focus is back by then), or when the content goes, whichever comes first.
    val ran = remember { booleanArrayOf(false) }
    fun leftOnce() {
        if (!ran[0]) {
            ran[0] = true
            onLeft()
        }
    }
    LaunchedEffect(entry?.leaving) { if (entry?.leaving == true) leftOnce() }
    DisposableEffect(Unit) { onDispose { leftOnce() } }
    val focusManager = LocalFocusManager.current
    val dismiss = rememberUpdatedState(onDismiss)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // A press outside the surface closes it; the surface itself keeps its presses.
        Box(
            Modifier
                .matchParentSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false).consume()
                        if (entry?.leaving != true) dismiss.value()
                    }
                },
        )
        val topGap = if (top) maxHeight * MikeDimens.paletteTopFraction else MikeDimens.space16
        Column(
            Modifier
                .align(if (top) Alignment.TopCenter else Alignment.Center)
                .padding(start = MikeDimens.space16, end = MikeDimens.space16, top = topGap, bottom = MikeDimens.space16)
                .widthIn(max = width)
                .fillMaxWidth()
                .heightIn(max = maxHeight - topGap - MikeDimens.space16)
                .testTag(tag)
                .semantics {
                    dialog()
                    paneTitle = name
                }
                .raisedSurface(RoundedCornerShape(MikeDimens.paletteRadius))
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
                .onPreviewKeyEvent {
                    if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (it.key) {
                        Key.Tab -> {
                            tabInside(focusManager, if (it.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
                            true
                        }
                        Key.Escape -> {
                            if (entry?.leaving != true) dismiss.value()
                            true
                        }
                        else -> false
                    }
                }
                // The trap: the focus stays inside, unless the surface is leaving or opened one of its own.
                .focusProperties {
                    onExit = {
                        val open = entry != null && state != null && (entry.leaving || state.hasOpenChild(entry))
                        if (!open) cancelFocusChange()
                    }
                }
                .focusGroup(),
            content = content,
        )
    }
}

/** Tab inside the trap: one step in [direction], round to the other end at the last control. */
private fun tabInside(focusManager: FocusManager, direction: FocusDirection) {
    if (focusManager.moveFocus(direction)) return
    val back = if (direction == FocusDirection.Next) FocusDirection.Previous else FocusDirection.Next
    var steps = 0
    while (steps < MAX_CONTROLS && focusManager.moveFocus(back)) steps++
}

/** More controls than a sheet has; stops the walk round in [tabInside]. */
private const val MAX_CONTROLS = 64
