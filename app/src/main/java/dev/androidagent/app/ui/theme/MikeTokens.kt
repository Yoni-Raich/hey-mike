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

package dev.androidagent.app.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The colours of docs/release-1.0/DESIGN.md, under the same names as Mike Desktop's.
 * The phone has one dark theme. Never write a colour, a corner or a text size anywhere else:
 * `ThemeTokensTest` compares this with the document and looks for literals in the screens.
 */
object MikeColors {
    /** Chat ground, settings ground. */
    val canvas = Color(0xFF000000)
    /** Computer rail. */
    val chrome = Color(0xFF0F0F0E)
    /** Drawer. */
    val sidebar = Color(0xFF141413)
    /** Cards, sheets, dock. */
    val surface = Color(0xFF202020)
    /** Composer, inputs. */
    val field = Color(0xFF202020)
    /** Menus, dialogs, a card on a sheet. */
    val raised = Color(0xFF2B2B2B)
    /** Code, output. */
    val sunken = Color(0xFF161616)
    /** The person's message. */
    val bubble = Color(0xFF252525)
    /** Tiles in the drawer. */
    val hover = Color(0xFF1F1E1C)
    /** The open chat in the list. */
    val selected = Color(0xFF252422)
    /** Dividers. */
    val line = Color(0xFF2A2A2A)
    /** Dividers on menus and sheets. */
    val lineRaised = Color(0xFF3D3D3D)
    /** Field border, chips. */
    val lineStrong = Color(0xFF5C5C5C)
    /** Border of the field in use. */
    val lineFocus = Color(0xFF9A9A9A)
    /** Main text. */
    val text = Color(0xFFF2F2F2)
    /** Second text. */
    val text2 = Color(0xFFAAAAAA)
    /** Times and hints: the darkest colour for words. */
    val text3 = Color(0xFF969696)
    /** Decoration only. */
    val textFaint = Color(0xFF6C6A64)
    /** Links, chosen. */
    val accent = Color(0xFF83D9CA)
    val onAccent = Color(0xFF003731)
    /** List actions. */
    val warm = Color(0xFFE8C9A0)
    /** Main button. */
    val primary = Color(0xFFF4F4F4)
    val onPrimary = Color(0xFF111111)
    /** Running. */
    val working = Color(0xFF69A7FF)
    val done = Color(0xFF83D9CA)
    /** Needs the person, held. */
    val needs = Color(0xFFF6B86A)
    val failed = Color(0xFFFFB4AB)
    /** Full access. */
    val full = Color(0xFFF2B34C)
    val workingBg = Color(0xFF14233A)
    val needsBg = Color(0xFF2E2416)
    val failedBg = Color(0xFF2B1D1B)
    val doneBg = Color(0xFF163A34)
    /** The round voice button: not [working], so a button never looks like a state. */
    val voice = Color(0xFF2F80ED)
}

object MikeShapes {
    /** Inner chips, thumbnails, small buttons. */
    val small = RoundedCornerShape(8.dp)
    /** Rows, menu items, code blocks. */
    val medium = RoundedCornerShape(12.dp)
    /** Cards, dock, banners. */
    val large = RoundedCornerShape(16.dp)
    /** Messages. */
    val bubble = RoundedCornerShape(20.dp)
    /** Composer, sheets, dialogs. */
    val sheet = RoundedCornerShape(28.dp)
    /** Pills, dots, round buttons. */
    val full = CircleShape
}

/**
 * Every style takes its direction from its own words, not from the phone's language. On a
 * Hebrew phone the layout is still mirrored, but an English sentence reads left to right with
 * its "?" at the end, and a Hebrew reply still reads right to left. Unspecified would follow
 * the layout.
 */
object MikeType {
    /** Empty chat, voice. */
    val display = style(28, 36, FontWeight.SemiBold)
    /** Page title. */
    val titleLg = style(20, 28, FontWeight.SemiBold)
    /** Card title, chat title. */
    val title = style(16, 24, FontWeight.SemiBold)
    /** Messages. */
    val message = style(17, 27)
    /** Row titles, fields. */
    val bodyLg = style(16, 24)
    /** Everything a person must read. */
    val body = style(14, 21)
    /** Buttons. */
    val label = style(14, 20, FontWeight.SemiBold)
    /** Chips, tags. */
    val labelSm = style(12, 16, FontWeight.Medium)
    /** Times, counts, notes. */
    val caption = style(12, 16)

    private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
        TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, textDirection = TextDirection.Content)
}
