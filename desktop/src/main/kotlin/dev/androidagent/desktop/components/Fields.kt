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

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.uilogic.containsRtl

/**
 * A text field. With no options it is the one-line field (DESIGN §10.3: radius 8; 32 high):
 * `field` ground, a 1 dp `line-strong` border that turns `line-focus` with the focus, 14/20
 * text, [placeholder] in `text-3` aligned with the window. The same field, by its parameters, is
 * the composer's (DESIGN §4.2: [shape] radius 20, [contentPadding] 12/16, [minHeight] 56,
 * `MikeType.bodyLg`, several lines) and the palette's (DESIGN §4.7: [minHeight] 48, no border).
 *
 * - Direction: the text sets its own with the phone's rule (`containsRtl`): text that holds a
 *   Hebrew or Arabic letter reads and aligns right to left, other text left to right, in either
 *   window; an empty field follows the window.
 * - [label] is the accessible name (the placeholder when null).
 * - [singleLine], [minLines], [maxLines]: a one-line field scrolls sideways; a several-line one
 *   grows from [minLines] to [maxLines], then scrolls.
 * - [leading], [trailing]: slots at the start and end edges ([FieldIcon] for an icon of 16).
 * - [readOnly], [visualTransformation] (a masked field), [keyboardOptions], [keyboardActions].
 * - [onSubmit]: Enter in a one-line field, before any other handler.
 * - [error]: the sentence the design shows under the field in `failed` 12/16 (DESIGN §5.1, a
 *   refused send); also said to a screen reader.
 * - [bordered] false draws no border (the palette's input sits on its own surface); [fill]
 *   changes the ground. [focusRing] false draws no focus ring of its own: for a field inside a
 *   box that shows the focus itself (the composer's, whose border turns `line-focus`).
 *
 * The value is the caller's state, so a picture can show any text and selection.
 */
@Composable
fun MikeTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    textStyle: TextStyle = MikeType.body,
    shape: Shape = RoundedCornerShape(MikeDimens.radius8),
    minHeight: Dp = MikeDimens.button,
    contentPadding: PaddingValues = PaddingValues(horizontal = MikeDimens.fieldPadding, vertical = MikeDimens.space4),
    bordered: Boolean = true,
    fill: Color? = null,
    error: String? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    onSubmit: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
    focusRing: Boolean = true,
) {
    val colors = LocalMikeColors.current
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val focusManager = LocalFocusManager.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .alpha(if (enabled) 1f else MikeColors.disabledAlpha)
            .then(if (focusRing) Modifier.focusRing(shape) else Modifier)
            .semantics {
                contentDescription = label ?: placeholder
                if (error != null) error(error)
            }
            .onPreviewKeyEvent {
                val submit = onSubmit
                if (!singleLine && it.type == KeyEventType.KeyDown && it.key == Key.Tab && !it.isShiftPressed && !it.isCtrlPressed && !it.isAltPressed) {
                    // A many-line field would write a tab; Tab leaves the field, as Shift+Tab does (no keyboard trap).
                    focusManager.moveFocus(FocusDirection.Next)
                    true
                } else if (submit != null && singleLine && it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.NumPadEnter)) {
                    submit()
                    true
                } else {
                    false
                }
            },
        enabled = enabled,
        readOnly = readOnly,
        textStyle = textStyle.merge(contentDirection(value.text)).copy(color = colors.text),
        cursorBrush = SolidColor(colors.text),
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        visualTransformation = clickSafe(visualTransformation),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        interactionSource = source,
        decorationBox = { inner ->
            Column {
                Row(
                    Modifier
                        .defaultMinSize(minHeight = minHeight)
                        .background(fill ?: colors.field, shape)
                        .then(if (bordered) Modifier.border(MikeDimens.border, if (focused) colors.lineFocus else colors.lineStrong, shape) else Modifier)
                        .padding(contentPadding),
                    verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
                ) {
                    leading?.invoke()
                    // A one-line field's text is only as wide as itself: place it by its own direction.
                    val side = when {
                        value.text.isEmpty() -> if (singleLine) Alignment.CenterStart else Alignment.TopStart
                        containsRtl(value.text) -> if (singleLine) AbsoluteAlignment.CenterRight else AbsoluteAlignment.TopRight
                        else -> if (singleLine) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.TopLeft
                    }
                    Box(Modifier.weight(1f), contentAlignment = side) {
                        if (value.text.isEmpty()) {
                            // Two dp in from the caret, so the caret never touches the first letter.
                            Text(
                                placeholder, style = textStyle, color = colors.text3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth().padding(start = MikeDimens.space2),
                            )
                        }
                        inner()
                    }
                    trailing?.invoke()
                }
                if (error != null) {
                    Text(error, style = MikeType.caption, color = colors.failed, modifier = Modifier.padding(top = MikeDimens.space4))
                }
            }
        },
    )
}

/** An icon of 16 in `text-3` for a field's [MikeTextField] `leading` or `trailing` slot (search). */
@Composable
fun FieldIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, tint = LocalMikeColors.current.text3, modifier = Modifier.size(MikeDimens.iconRow))
}

/**
 * The phone's rule (`containsRtl`): a text with a Hebrew or Arabic letter is right to left and
 * aligns right; other text left; an empty one follows the window, so the caret waits at its start.
 */
internal fun contentDirection(text: String): TextStyle =
    if (text.isEmpty()) {
        TextStyle()
    } else if (containsRtl(text)) {
        TextStyle(textDirection = TextDirection.Rtl, textAlign = TextAlign.Right)
    } else {
        TextStyle(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left)
    }
