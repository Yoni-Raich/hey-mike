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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.uilogic.containsRtl

/**
 * A text field (DESIGN §10.3: radius 8; 32 high one line): `field` ground, a 1 dp `line-strong`
 * border that turns `line-focus` with the focus, 14/20 text, [placeholder] in `text-3` (aligned
 * with the window). The text sets its own direction with the phone's rule (`containsRtl`): text
 * that holds a Hebrew or Arabic letter reads and aligns right to left, other text left to right,
 * in either window.
 *
 * [label] is the accessible name (the placeholder when null). [singleLine] false lets it grow
 * with its lines from [minLines]. [leading]: an icon of 16 at the start edge (search).
 * [onSubmit]: Enter in a one-line field. The value is the caller's state, so a picture can show
 * any text and selection.
 */
@Composable
fun MikeTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    leading: ImageVector? = null,
    textStyle: TextStyle = MikeType.body,
    onSubmit: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val colors = LocalMikeColors.current
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(MikeDimens.radius8)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .alpha(if (enabled) 1f else MikeColors.disabledAlpha)
            .focusRing(shape)
            .semantics { contentDescription = label ?: placeholder }
            .onPreviewKeyEvent {
                val submit = onSubmit
                if (submit != null && singleLine && it.type == KeyEventType.KeyDown && (it.key == Key.Enter || it.key == Key.NumPadEnter)) {
                    submit()
                    true
                } else {
                    false
                }
            },
        enabled = enabled,
        textStyle = textStyle.merge(contentDirection(value.text)).copy(color = colors.text),
        cursorBrush = SolidColor(colors.text),
        singleLine = singleLine,
        minLines = minLines,
        interactionSource = source,
        decorationBox = { inner ->
            Row(
                Modifier
                    .defaultMinSize(minHeight = MikeDimens.button)
                    .background(colors.field, shape)
                    .border(MikeDimens.border, if (focused) colors.lineFocus else colors.lineStrong, shape)
                    .padding(horizontal = MikeDimens.fieldPadding, vertical = MikeDimens.space4),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            ) {
                if (leading != null) Icon(leading, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconRow))
                // A one-line field's text is only as wide as itself: place it by its own direction.
                val side = when {
                    value.text.isEmpty() -> Alignment.CenterStart
                    containsRtl(value.text) -> AbsoluteAlignment.CenterRight
                    else -> AbsoluteAlignment.CenterLeft
                }
                Box(Modifier.weight(1f), contentAlignment = side) {
                    if (value.text.isEmpty()) {
                        Text(placeholder, style = textStyle, color = colors.text3, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                    }
                    inner()
                }
            }
        },
    )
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
