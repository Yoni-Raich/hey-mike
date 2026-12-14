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


package dev.androidagent.desktop.side

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType

/**
 * One line of [text], shortened in the middle with one `…` to fit its width (a path keeps its
 * drive and its file name, DESIGN §5.10). [ltr] isolates it left to right (paths, commands, ids,
 * a step's line); otherwise it takes the direction of its own first letter (a name).
 *
 * A screen reader and a test read what is shown; when it is shortened, the whole text is its
 * content description.
 */
@Composable
internal fun MiddleText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    ltr: Boolean = false,
    decoration: TextDecoration? = null,
) {
    val measurer = rememberTextMeasurer()
    val drawn = if (ltr) style.copy(textDirection = TextDirection.Ltr) else style
    // A left-to-right line holds the text alone; another takes the window's direction and the text its own.
    val rtl = dev.androidagent.desktop.theme.LocalStrings.current.language.rtl
    fun wrap(s: String) = if (ltr) Bidi.ltr(Bidi.path(s), rtl = false) else Bidi.auto(s, rtl)
    BoxWithConstraints(modifier) {
        val max = constraints.maxWidth
        val shown = remember(text, max, drawn, rtl) {
            fun fits(s: String) = measurer.measure(wrap(s), drawn, maxLines = 1, softWrap = false).size.width <= max
            if (max == Constraints.Infinity || fits(text)) {
                text
            } else {
                // The longest middle-shortened text that fits.
                var low = 1
                var high = text.length - 1
                while (low < high) {
                    val mid = (low + high + 1) / 2
                    if (fits(Bidi.middle(text, mid))) low = mid else high = mid - 1
                }
                Bidi.middle(text, low)
            }
        }
        Text(
            wrap(shown),
            modifier = Modifier.clearAndSetSemantics {
                this.text = AnnotatedString(shown)
                if (shown != text) contentDescription = text
            },
            style = drawn,
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            textDecoration = decoration,
        )
    }
}

/** A label of a block (mockup `.det .dl`): the overline, `text-3`, upper case in English only. */
@Composable
internal fun Overline(text: String, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val language = dev.androidagent.desktop.theme.LocalStrings.current.language
    Text(
        Bidi.auto(MikeType.overlineText(text, language), language),
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(text) },
        style = MikeType.overline,
        color = colors.text3,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** The quiet sentence of an empty tab, centred a little above the middle; [action] under it. */
@Composable
internal fun EmptyNote(text: String, modifier: Modifier = Modifier, tag: String? = null, action: (@Composable () -> Unit)? = null) {
    val colors = LocalMikeColors.current
    Column(
        modifier.fillMaxSize().padding(MikeDimens.space24).then(if (tag != null) Modifier.testTag(tag) else Modifier),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space12, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MikeType.body, color = colors.text3, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

/** The first line of [text], without the white space around it. */
fun firstLine(text: String): String = text.trim().lineSequence().firstOrNull().orEmpty().trim()
