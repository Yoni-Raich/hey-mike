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

package dev.androidagent.desktop.gallery.cases

import dev.androidagent.desktop.theme.LocalStrings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.CaseScope
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType

/** The tokens themselves: colours, type and icons. They name no state of the inventory. */
object ThemeCases : CaseList {
    override val all: List<ScreenCase> = listOf(
        ScreenCase(
            id = "theme/colours",
            states = emptyList(),
            look = listOf(
                "Every colour token is a swatch with its design name, ${MikeColors.Dark.tokens().size} in all.",
                "Dark and light swatches differ; text and line tokens are visible on the canvas.",
                "Names are in Latin letters, left to right, also in the Hebrew pictures.",
            ),
        ) { Colours() },
        ScreenCase(
            id = "theme/type",
            states = emptyList(),
            look = listOf(
                "Every style of the type scale, with its name, an English line and a Hebrew line.",
                "The Hebrew line is right-aligned and reads right to left, the number in its place.",
                "No letter is a missing-glyph box; code styles are in the mono font.",
            ),
        ) { Type() },
        ScreenCase(
            id = "theme/icons",
            states = emptyList(),
            look = listOf(
                "Every icon of MikeIcons with its name.",
                "The mirrored icons are marked and point the other way in the Hebrew pictures.",
            ),
        ) { Icons() },
    )
}

@Composable
private fun CaseScope.Colours() {
    val colors = LocalMikeColors.current
    val columns = if (wide) 4 else 2
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        colors.tokens().entries.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (name, colour) ->
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(width = 56.dp, height = 32.dp)
                                .background(colour, RoundedCornerShape(4.dp))
                                .border(1.dp, colors.lineStrong, RoundedCornerShape(4.dp)),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(Bidi.ltr(name, LocalStrings.current.language), style = MikeType.body, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private val typeStyles: List<Pair<String, TextStyle>> = listOf(
    "display 28/36" to MikeType.display,
    "titleLg 20/28" to MikeType.titleLg,
    "title 16/24" to MikeType.title,
    "bodyLg 15/24" to MikeType.bodyLg,
    "body 14/20" to MikeType.body,
    "listTitle 14/20" to MikeType.listTitle,
    "label 13/18" to MikeType.label,
    "caption 12/16" to MikeType.caption,
    "overline 11/16" to MikeType.overline,
    "code 13/20" to MikeType.code,
    "codeSm 12/18" to MikeType.codeSm,
)

@Composable
private fun CaseScope.Type() {
    val colors = LocalMikeColors.current
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        typeStyles.forEach { (name, style) ->
            val overline = style == MikeType.overline
            Column(Modifier.fillMaxWidth()) {
                Text(Bidi.ltr(name, LocalStrings.current.language), style = MikeType.caption, color = colors.text3)
                Text(
                    if (overline) MikeType.overlineText("Chats in progress, 2 steps", language) else "Chats in progress, 2 steps",
                    style = style, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "צ'אטים בעבודה, 2 שלבים",
                    style = style, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun CaseScope.Icons() {
    val colors = LocalMikeColors.current
    val columns = if (wide) 6 else 3
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MikeIcons.all.entries.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (name, icon) ->
                    val mirrored = icon in MikeIcons.mirrored
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, contentDescription = null, tint = if (mirrored) colors.accent else colors.text, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            Bidi.ltr(if (mirrored) "$name (mirrored)" else name, LocalStrings.current.language),
                            style = MikeType.caption,
                            color = if (mirrored) colors.accent else colors.text2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
