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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.getTextLayoutResult
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType

/**
 * The one-line label of a component: [text] wrapped with `Bidi.auto`, so it reads in its own
 * direction whatever the window's is and whatever its neutral characters are (a Hebrew label in
 * an English window, `Plan?` in a Hebrew one). The semantics carry [text] as given, without the
 * direction marks, so `onNodeWithText("Save")` finds the control and a screen reader reads it.
 *
 * A label of one direction only, the other way from the window (an English title in a Hebrew
 * window), is laid out as a paragraph of its own direction, aligned with the window's start: so
 * when it does not fit, its `…` falls at its own end and its head shows, not its tail (task C4).
 */
@Composable
internal fun Label(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    val rtl = LocalStrings.current.language.rtl
    val own = Bidi.single(text)
    // The text's own semantics are replaced; its layout is still offered, so a test can tell a cut label from a whole one.
    val laidOut = remember { arrayOfNulls<TextLayoutResult>(1) }
    val semantic = modifier.clearAndSetSemantics {
        this.text = AnnotatedString(Bidi.clean(text))
        getTextLayoutResult { out -> laidOut[0]?.let { out += it } != null }
    }
    if (own != null && own != rtl) {
        val start = if (rtl) TextAlign.Right else TextAlign.Left
        val end = if (rtl) TextAlign.Left else TextAlign.Right
        val align = when (style.textAlign) {
            TextAlign.Center, TextAlign.Left, TextAlign.Right, TextAlign.Justify -> style.textAlign
            TextAlign.End -> end
            else -> start
        }
        Text(
            Bidi.safe(text),
            modifier = semantic,
            style = style.copy(textDirection = if (own) TextDirection.Rtl else TextDirection.Ltr, textAlign = align),
            color = color,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { laidOut[0] = it },
        )
        return
    }
    Text(
        Bidi.auto(text, rtl),
        modifier = semantic,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { laidOut[0] = it },
    )
}

/**
 * A section header (mockup `.sec`, `.mh`): 28 high, overline 11/16 SemiBold, upper case in
 * English and not in Hebrew, `text-3` or [color] (`needs` for Needs you, `working` for
 * Working); a [count] after it. A heading to a screen reader. [text] is plain: the component
 * isolates it in its own direction.
 */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, color: Color? = null, count: Int? = null) {
    val colors = LocalMikeColors.current
    val language = LocalStrings.current.language
    Row(
        modifier.height(MikeDimens.sectionHeader).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
    ) {
        val ink = color ?: colors.text3
        Label(MikeType.overlineText(text, language), MikeType.overline, ink)
        if (count != null) Text(count.toString(), style = MikeType.overline, color = ink)
    }
}

/** A 1 dp `line` across; [onRaised] uses `line-raised`, for a divider on a menu, dialog or popover. */
@Composable
fun Divider(modifier: Modifier = Modifier, onRaised: Boolean = false) {
    val colors = LocalMikeColors.current
    Box(modifier.fillMaxWidth().height(MikeDimens.border).background(if (onRaised) colors.lineRaised else colors.line))
}

/**
 * A settings row (mockup 12): [title] 14/20, a [note] 12.5/18 `text-3` under it, the [trailing]
 * control at the end edge, 16 apart, padding 12 above and below, a `line` under it. The title
 * is not the control's name by itself: pass it to the control too (`Toggle(label = title)`).
 * The title and the note are paragraphs: they take their own direction and alignment.
 */
@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    note: String? = null,
    trailing: @Composable () -> Unit = {},
) {
    val colors = LocalMikeColors.current
    Row(
        modifier
            .fillMaxWidth()
            .drawBehind {
                val y = size.height - MikeDimens.border.toPx() / 2
                drawLine(colors.line, Offset(0f, y), Offset(size.width, y), MikeDimens.border.toPx())
            }
            .padding(vertical = MikeDimens.settingRowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.settingRowGap),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MikeType.body, color = colors.text)
            if (note != null) Text(note, style = MikeType.note, color = colors.text3)
        }
        trailing()
    }
}
