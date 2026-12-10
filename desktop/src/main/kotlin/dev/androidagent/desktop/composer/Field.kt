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

package dev.androidagent.desktop.composer

import dev.androidagent.desktop.components.clickSafe
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.components.contentDirection
import dev.androidagent.desktop.theme.LocalMikeColors
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.uilogic.containsRtl

/** The most lines the field grows to before it scrolls (task B7). */
const val FIELD_MAX_LINES = 8

/**
 * The composer's field (DESIGN §4.2): 15/24, from one line to [FIELD_MAX_LINES], then it
 * scrolls; no border, fill or focus ring of its own (the composer's box draws them). Its
 * direction follows its text, as `MikeTextField`'s does; in a right-to-left field, each line with no right-to-left letter is
 * isolated left to right ([LineDirections]), so an English line keeps its order, as on the phone.
 * [onKey] sees each key before the field does; true takes it. [error] is said to a screen reader
 * (the composer draws it under the field).
 */
@Composable
internal fun ComposerField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    paneIndex: Int,
    focus: FocusRequester,
    source: MutableInteractionSource,
    error: String?,
    onKey: (KeyEvent) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMikeColors.current
    val style = MikeType.bodyLg
    // No focus ring of its own: the composer's box shows the focus with its `line-focus` border (DESIGN §4.2).
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .testTag(ComposerTags.field(paneIndex))
            .focusRequester(focus)
            .semantics {
                contentDescription = placeholder
                if (error != null) error(error)
            }
            .onPreviewKeyEvent { it.type == KeyEventType.KeyDown && onKey(it) },
        textStyle = style.merge(contentDirection(value.text)).copy(color = colors.text),
        cursorBrush = SolidColor(colors.text),
        singleLine = false,
        minLines = 1,
        maxLines = FIELD_MAX_LINES,
        visualTransformation = clickSafe(LineDirections),
        interactionSource = source,
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth().defaultMinSize(minHeight = MikeDimens.space24).padding(end = MikeDimens.space4 + MikeDimens.space2),
                // The text is only as wide as itself: place it by its own direction, not the window's.
                contentAlignment = when {
                    value.text.isEmpty() -> Alignment.TopStart
                    containsRtl(value.text) -> AbsoluteAlignment.TopRight
                    else -> AbsoluteAlignment.TopLeft
                },
            ) {
                if (value.text.isEmpty()) {
                    Text(
                        placeholder, style = style, color = colors.text3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(start = MikeDimens.space2),
                    )
                }
                inner()
            }
        },
    )
}

/** [value] with [text] in place of its selection, the caret after it. */
fun TextFieldValue.inserting(text: String): TextFieldValue {
    val start = selection.min
    val end = selection.max
    return TextFieldValue(this.text.replaceRange(start, end, text), TextRange(start + text.length))
}

/**
 * Per-line direction in a right-to-left field (facts §4.2 rule 2; the phone's `RtlLines`): one
 * Compose text is one paragraph for direction, so a line with no right-to-left letter in a field
 * that holds one is wrapped in LRI … PDI and reads left to right. A field with no right-to-left
 * letter is left as it is.
 */
object LineDirections : VisualTransformation {
    private const val LRI = '⁦'
    private const val PDI = '⁩'

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (!containsRtl(raw)) return TransformedText(text, OffsetMapping.Identity)
        val out = StringBuilder(raw.length + 8)
        // shift[i]: how many marks stand before original offset i in the output.
        val toOut = IntArray(raw.length + 1)
        var added = 0
        var lineStart = 0
        while (lineStart <= raw.length) {
            val lineEnd = raw.indexOf('\n', lineStart).let { if (it < 0) raw.length else it }
            val line = raw.substring(lineStart, lineEnd)
            val wrap = line.isNotBlank() && !containsRtl(line)
            if (wrap) {
                out.append(LRI)
                added++
            }
            for (i in lineStart until lineEnd) {
                toOut[i] = i + added
                out.append(raw[i])
            }
            toOut[lineEnd] = lineEnd + added
            if (wrap) {
                out.append(PDI)
                added++
            }
            if (lineEnd < raw.length) {
                // The new line keeps its place after the PDI.
                toOut[lineEnd] = lineEnd + added
                out.append('\n')
            }
            lineStart = lineEnd + 1
        }
        val transformed = out.toString()
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = toOut[offset.coerceIn(0, raw.length)]
            override fun transformedToOriginal(offset: Int): Int {
                val at = offset.coerceIn(0, transformed.length)
                // The last original offset whose place is at or before [at].
                var lo = 0
                var hi = raw.length
                while (lo < hi) {
                    val mid = (lo + hi + 1) / 2
                    if (toOut[mid] <= at) lo = mid else hi = mid - 1
                }
                return lo
            }
        }
        return TransformedText(AnnotatedString(transformed), mapping)
    }
}
