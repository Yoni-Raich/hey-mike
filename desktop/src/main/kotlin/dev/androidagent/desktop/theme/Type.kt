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

package dev.androidagent.desktop.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * The type scale of DESIGN §10.2, one style per row. Every style takes its direction from its
 * own text (`TextDirection.Content`), so a Hebrew paragraph in an English window reads right to
 * left and the other way round. No style sets a colour: take it from `LocalMikeColors`.
 */
object MikeType {
    /** 28/36, 600: the first-run headline. */
    val display = style(28.sp, 36.sp, FontWeight.W600)

    /** 20/28, 600: dialog titles, settings page titles. */
    val titleLg = style(20.sp, 28.sp, FontWeight.W600)

    /** 16/24, 600: pane title, card titles. */
    val title = style(16.sp, 24.sp, FontWeight.W600)

    /** 15/24, 400: messages, composer (the message text size setting changes the size, 14 to 17). */
    val bodyLg = style(15.sp, 24.sp, FontWeight.W400)

    /** 14/20, 400: interface text. */
    val body = style(14.sp, 20.sp, FontWeight.W400)

    /**
     * 14/20, 500: list titles (the body row's own note).
     * An addition, not a row of DESIGN §10.2: the weight-500 title of a chat-list row.
     */
    val listTitle = style(14.sp, 20.sp, FontWeight.W500)

    /** 13/18, 500: buttons, chips, tabs. */
    val label = style(13.sp, 18.sp, FontWeight.W500)

    /**
     * 12.5/18, 500: chips, small buttons, segments (mockup `.chip`, `.btn.sm`, `.seg span`).
     * An addition, not a row of DESIGN §10.2 (facts §3.5: font 12.5 is not in the type scale).
     */
    val labelSm = style(12.5.sp, 18.sp, FontWeight.W500)

    /**
     * 13.5/18, 400: menu items (mockup `.mi`).
     * An addition, not a row of DESIGN §10.2.
     */
    val menuItem = style(13.5.sp, 18.sp, FontWeight.W400)

    /**
     * 12.5/18, 400: the note under a setting (mockup settings rows).
     * An addition, not a row of DESIGN §10.2.
     */
    val note = style(12.5.sp, 18.sp, FontWeight.W400)

    /**
     * 11/16, 500: a key cap (mockup `kbd`). An addition, not a row of DESIGN §10.2.
     */
    val keyCap = style(11.sp, 16.sp, FontWeight.W500)

    /**
     * 10.5/14, 600: a key cap inside a button (mockup `.k`). An addition, not a row of DESIGN §10.2.
     */
    val keyCapSm = style(10.5.sp, 14.sp, FontWeight.W600)

    /** 13/18, 400: a toast's text (mockup `.toastin`). An addition, not a row of DESIGN §10.2. */
    val toast = style(13.sp, 18.sp, FontWeight.W400)

    /** 13/18, 600: a toast's action word (mockup `.toastin b`). An addition, not a row of DESIGN §10.2. */
    val toastAction = style(13.sp, 18.sp, FontWeight.W600)

    /** 12/16, 400: a row's second line, times, notes. */
    val caption = style(12.sp, 16.sp, FontWeight.W400)

    /** 11/16, 600, +0.04 em: section headers. Pass the text through [overlineText]. */
    val overline = style(11.sp, 16.sp, FontWeight.W600, letterSpacing = 0.04.em)

    /** 22/28, 500 serif: the chat list's heading, as on the phone. An addition, not a row of DESIGN §10.2. */
    val listHeading = style(22.sp, 28.sp, FontWeight.W500, MikeFonts.serif, letterSpacing = (-0.01).em)

    /** 12/16, 500 serif: the letter of a project in a row's badge. An addition, not a row of DESIGN §10.2. */
    val monogram = style(12.sp, 16.sp, FontWeight.W500, MikeFonts.serif)

    /** 10.5/14, 500: the name under a rail button. An addition, not a row of DESIGN §10.2. */
    val railLabel = style(10.5.sp, 14.sp, FontWeight.W500)

    /** 11/16 mono, 500: the list's section headings, as on the phone. Pass the text through [overlineText]. */
    val listSection = style(11.sp, 16.sp, FontWeight.W500, MikeFonts.mono, letterSpacing = 0.08.em)

    /** 13/20 mono: code blocks, inline code. */
    val code = style(13.sp, 20.sp, FontWeight.W400, MikeFonts.mono)

    /** 12/18 mono: output, diffs. */
    val codeSm = style(12.sp, 18.sp, FontWeight.W400, MikeFonts.mono)

    /**
     * The smallest and largest message text size the settings offer (DESIGN §4.6).
     * An addition, not a row of DESIGN §10.2: the range of the message-size setting, in sp.
     */
    val messageSizes = 14..17

    /** The message text size [bodyLg] is drawn at: the setting's default, and the size every message style is made for. */
    const val MESSAGE_SIZE_DEFAULT = 15

    /**
     * [style] as a message draws it at the message text size [size] (task W, A11): its size and its
     * line height grow or shrink by `size / 15`, so a reply's paragraphs, headings, lists, tables
     * and code keep their proportions. [size] is kept to [messageSizes].
     */
    fun forMessage(style: TextStyle, size: Int): TextStyle {
        val factor = size.coerceIn(messageSizes).toFloat() / MESSAGE_SIZE_DEFAULT
        if (factor == 1f) return style
        return style.copy(fontSize = style.fontSize * factor, lineHeight = style.lineHeight * factor)
    }

    /** An overline is upper case (DESIGN §10.2); upper-casing Hebrew letters in a title from a chat changes nothing. */
    fun overlineText(text: String): String = text.uppercase(Locale.ROOT)

    private fun style(
        size: TextUnit,
        lineHeight: TextUnit,
        weight: FontWeight,
        family: FontFamily = MikeFonts.heebo,
        letterSpacing: TextUnit = TextUnit.Unspecified,
    ) = TextStyle(
        fontFamily = family,
        fontSize = size,
        lineHeight = lineHeight,
        fontWeight = weight,
        letterSpacing = letterSpacing,
        textDirection = TextDirection.Content,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
}
