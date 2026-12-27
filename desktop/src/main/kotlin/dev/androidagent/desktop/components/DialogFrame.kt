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

package dev.androidagent.desktop.components

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType

/** A button of a [DialogFrame]. [onClick] does the work and closes the dialog: the frame does not close itself. */
class DialogAction(val text: String, val onClick: () -> Unit, val enabled: Boolean = true)

/**
 * A dialog (DESIGN §4.8, mockup `.dialog`): 440 wide (less in a narrow window), `raised`,
 * radius 16, padding 22/24/18, the [title] in title-lg, [content] (use [DialogText] for its
 * sentences), and the buttons at the trailing edge, [secondary] first, [primary] at the end;
 * mirrored in right-to-left. It is drawn above everything through the [OverlayHost], centred
 * over a scrim, whatever place in the composition calls it, and it is open for as long as it is
 * in the composition.
 *
 * - Keys: Enter runs [primary] (or the focused button, if the focus is on one); Esc calls
 *   [onDismiss], which must take it out of the composition. Tab and Shift+Tab go round its own
 *   controls and never leave it. Nothing under it gets a key or a click.
 * - [destructive]: [primary] is drawn as the danger button and [secondary] as the primary one,
 *   and the focus starts on [secondary], the safe button (DESIGN §4.8, mockup "Quit Mike?").
 *   Otherwise it starts on [primary].
 * - Semantics: the Dialog role, with [title] as its name.
 * - Two at once: a second [DialogFrame] that comes while one shows waits and shows when the
 *   first one leaves the composition. When the last one goes, the focus goes back to where it
 *   was before.
 * - A menu, a select or a tooltip opened inside [content] is drawn above the dialog and belongs
 *   to it: it takes the keys first, Esc and an outside click close only it, and it goes with the
 *   dialog. While it is open the dialog's trap lets the focus into it.
 * - Tall content: the title and the buttons stay put and [content] scrolls between them; the
 *   dialog never leaves the window (16 from its edges).
 * - [title] is plain: the dialog isolates it in its own direction. Tags: [tag] (the Dialog
 *   node), `ComponentTags.dialogTitle(tag)`, `dialogPrimary(tag)`, `dialogSecondary(tag)`.
 * - It fades in and out with the layer (`MikeMotion.menuIn`, `menuOut`).
 */
@Composable
fun DialogFrame(
    title: String,
    onDismiss: () -> Unit,
    primary: DialogAction,
    secondary: DialogAction? = null,
    destructive: Boolean = false,
    tag: String = ComponentTags.dialog,
    content: @Composable () -> Unit,
) {
    OverlayEntryEffect(OverlayKind.DIALOG, anchor = { null }, onDismiss = onDismiss) {
        DialogSurface(title, onDismiss, primary, secondary, destructive, tag, content)
    }
}

/** A sentence of a dialog (mockup `.dialog p`): body, `text-2`, 10 below. */
@Composable
fun DialogText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.fillMaxWidth().padding(bottom = MikeDimens.space8),
        style = MikeType.body,
        color = LocalMikeColors.current.text2,
    )
}

@Composable
private fun DialogSurface(
    title: String,
    onDismiss: () -> Unit,
    primary: DialogAction,
    secondary: DialogAction?,
    destructive: Boolean,
    tag: String,
    content: @Composable () -> Unit,
) {
    val colors = LocalMikeColors.current
    val primaryFocus = remember { FocusRequester() }
    val secondaryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (destructive && secondary != null) secondaryFocus.requestFocus() else primaryFocus.requestFocus()
    }
    Column(
        Modifier
            .padding(MikeDimens.space16)
            .widthIn(max = MikeDimens.dialog)
            .fillMaxWidth()
            .testTag(tag)
            .semantics {
                dialog()
                paneTitle = title
            }
            .raisedSurface(RoundedCornerShape(MikeDimens.radius16))
            .dialogKeys(onDismiss) { if (primary.enabled) primary.onClick() }
            .padding(
                start = MikeDimens.dialogPaddingInline,
                end = MikeDimens.dialogPaddingInline,
                top = MikeDimens.dialogPaddingTop,
                bottom = MikeDimens.dialogPaddingBottom,
            ),
    ) {
        Label(
            title, MikeType.titleLg, colors.text,
            modifier = Modifier.fillMaxWidth().testTag(ComponentTags.dialogTitle(tag)).semantics { heading() },
            maxLines = Int.MAX_VALUE,
        )
        ScrollArea(Modifier.fillMaxWidth().weight(1f, fill = false).padding(top = MikeDimens.space8)) { content() }
        Row(
            Modifier.fillMaxWidth().padding(top = MikeDimens.space16),
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8, androidx.compose.ui.Alignment.End),
        ) {
            if (secondary != null) {
                val m = Modifier.testTag(ComponentTags.dialogSecondary(tag)).focusRequester(secondaryFocus)
                if (destructive) {
                    PrimaryButton(secondary.text, secondary.onClick, m, enabled = secondary.enabled)
                } else {
                    SecondaryButton(secondary.text, secondary.onClick, m, enabled = secondary.enabled)
                }
            }
            val m = Modifier.testTag(ComponentTags.dialogPrimary(tag)).focusRequester(primaryFocus)
            if (destructive) {
                DangerButton(primary.text, primary.onClick, m, enabled = primary.enabled)
            } else {
                PrimaryButton(primary.text, primary.onClick, m, enabled = primary.enabled)
            }
        }
    }
}

/**
 * The keys and the trap of a dialog: Tab goes round inside it, Esc is [onDismiss], Enter that no
 * control took is [onEnter], and the focus never leaves it, by Tab or by any other way; only into
 * a surface opened from inside it, and out when it is leaving.
 */
@Composable
internal fun Modifier.dialogKeys(onDismiss: () -> Unit, onEnter: () -> Unit): Modifier {
    val focusManager = LocalFocusManager.current
    val state = LocalOverlay.current
    val entry = LocalOverlayEntry.current
    return this
        .onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown || it.key != Key.Tab) return@onPreviewKeyEvent false
            tabInside(focusManager, if (it.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
            true
        }
        .onKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
            when (it.key) {
                Key.Escape -> { onDismiss(); true }
                Key.Enter, Key.NumPadEnter -> { onEnter(); true }
                else -> false
            }
        }
        .focusProperties {
            onExit = {
                val open = entry != null && state != null && (entry.leaving || state.hasOpenChild(entry))
                if (!open) cancelFocusChange()
            }
        }
        .focusGroup()
}

/**
 * Tab inside a trap: one step in [direction]; at the last control (the trap refuses the step
 * out) it goes round to the first, and the other way round, by stepping back until it cannot.
 */
private fun tabInside(focusManager: FocusManager, direction: FocusDirection) {
    if (focusManager.moveFocus(direction)) return
    val back = if (direction == FocusDirection.Next) FocusDirection.Previous else FocusDirection.Next
    var steps = 0
    while (steps < MAX_CONTROLS && focusManager.moveFocus(back)) steps++
}

/** More controls than any dialog has; stops the walk round in [tabInside]. */
private const val MAX_CONTROLS = 64
