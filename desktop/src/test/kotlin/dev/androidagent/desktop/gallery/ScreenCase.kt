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

package dev.androidagent.desktop.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.testing.renderToPng
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.ThemeMode

/** What a case is drawn in: the whole window, or one region or card alone. */
sealed interface Frame {
    /** The window: 1440x900 wide, 640x900 narrow. */
    data object Window : Frame

    /** A region or a card drawn alone, at its own wide and narrow size. */
    data class Part(val wide: DpSize, val narrow: DpSize) : Frame

    /** The whole window at another wide size (`1100x800`, `1600x900`); narrow is 640x900 as for [Window]. */
    data class SizedWindow(val wide: DpSize, val narrow: DpSize = ScreenCase.WINDOW_NARROW) : Frame
}

/** What a case's content may ask while it is drawn. */
interface CaseScope {
    val mode: ThemeMode
    val language: Language

    /** True for the wide picture and for an extra size wider than the narrow one. */
    val wide: Boolean
}

/**
 * One state of the design as a picture: rendered dark and light, English and Hebrew, wide and
 * narrow (eight pictures), plus each of [extraSizes] in the four themes and languages.
 */
class ScreenCase(
    /** `<group>/<kebab-name>`, e.g. `list/row-approval`; the group is the owner in [Inventory]. */
    val id: String,
    /** The inventory ids it shows, e.g. `listOf("L06")`. */
    val states: List<String>,
    /** What a reviewer must see, one short line each; never empty. */
    val look: List<String>,
    val frame: Frame = Frame.Window,
    val extraSizes: List<DpSize> = emptyList(),
    val content: @Composable CaseScope.() -> Unit,
) {
    init {
        val names = extraSizes.map { sizeName(it) }
        val twice = names.groupBy { it }.filterValues { it.size > 1 }.keys
        require(twice.isEmpty()) { "$id: extra sizes of the same pixel size give one file name twice: $twice" }
    }

    val group: String get() = id.substringBefore('/')
    val name: String get() = id.substringAfter('/')

    val wideSize: DpSize get() = when (frame) {
        Frame.Window -> WINDOW_WIDE
        is Frame.Part -> frame.wide
        is Frame.SizedWindow -> frame.wide
    }
    val narrowSize: DpSize get() = when (frame) {
        Frame.Window -> WINDOW_NARROW
        is Frame.Part -> frame.narrow
        is Frame.SizedWindow -> frame.narrow
    }

    /** The wide or narrow picture in one theme and language. */
    fun shot(mode: ThemeMode, language: Language, wide: Boolean): Shot =
        Shot(mode, language, if (wide) wideSize else narrowSize, wide, if (wide) "wide" else "narrow")

    /** Every picture of the case, in a fixed order: dark before light, English before Hebrew, wide, narrow, then the extra sizes. */
    fun shots(): List<Shot> = ThemeMode.entries.flatMap { mode ->
        Language.entries.flatMap { language ->
            listOf(shot(mode, language, wide = true), shot(mode, language, wide = false)) +
                extraSizes.map { size ->
                    Shot(mode, language, size, size.width > narrowSize.width, sizeName(size))
                }
        }
    }

    override fun toString(): String = "ScreenCase($id)"

    companion object {
        val WINDOW_WIDE = DpSize(1440.dp, 900.dp)
        val WINDOW_NARROW = DpSize(640.dp, 900.dp)
    }
}

/** One picture of a case. Pictures are drawn at density 1, so one dp is one pixel. */
data class Shot(
    override val mode: ThemeMode,
    override val language: Language,
    val size: DpSize,
    override val wide: Boolean,
    private val sizeName: String,
) : CaseScope {
    val widthPx: Int get() = px(size.width.value)
    val heightPx: Int get() = px(size.height.value)

    /** `dark-he-wide.png`, `light-en-1600x900.png`. */
    val file: String get() = "${mode.name.lowercase()}-${if (language.rtl) "he" else "en"}-$sizeName.png"
}

private fun px(dp: Float): Int = Math.round(dp)

/** `1600x900`: the file-name part of an extra size, in pixels at density 1. */
private fun sizeName(size: DpSize): String = "${px(size.width.value)}x${px(size.height.value)}"

/**
 * The PNG of one picture of [case]: its content inside [MikeTheme], on the canvas colour of the
 * theme, at the size of [shot]. A picture is drawn with reduced motion: time stands still in it,
 * so a change that would take time (a menu fading in, a hover wash) is shown done, as reduced
 * motion shows it; nothing else differs in a still picture.
 */
fun renderShot(case: ScreenCase, shot: Shot): ByteArray =
    renderToPng(shot.widthPx, shot.heightPx) {
        MikeTheme(shot.mode, shot.language, reducedMotion = true) {
            Box(Modifier.fillMaxSize().background(LocalMikeColors.current.canvas)) {
                case.content(shot)
            }
        }
    }
