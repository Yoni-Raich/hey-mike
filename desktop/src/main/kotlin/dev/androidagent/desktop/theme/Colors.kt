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

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class ThemeMode { DARK, LIGHT }

/** One shadow layer of a floating surface (DESIGN §10.3). */
@Immutable
data class MikeShadow(val x: Dp, val y: Dp, val blur: Dp, val color: Color)

/**
 * Every colour of DESIGN §10.1 and the mockup-only tokens (mockup CSS `:root`), under the
 * design's names in camel case: `line-strong` is [lineStrong]. Read them through
 * `LocalMikeColors`; never write a colour anywhere else.
 */
@Immutable
class MikeColors(
    val mode: ThemeMode,
    /** Chat pane ground. */
    val canvas: Color,
    /** Chat list ground. */
    val sidebar: Color,
    /** Title bar, side area, settings nav. */
    val chrome: Color,
    /** Cards, dock. */
    val surface: Color,
    /** Composer, inputs. */
    val field: Color,
    /** Menus, palette, dialogs. */
    val raised: Color,
    /** Code blocks, output. */
    val sunken: Color,
    /** User message. */
    val bubble: Color,
    /** Row hover. */
    val hover: Color,
    /** Selected row. */
    val selected: Color,
    /** Dividers. */
    val line: Color,
    /** Field border, chips. */
    val lineStrong: Color,
    /** Focused field border. */
    val lineFocus: Color,
    /** Dividers and borders on raised surfaces (menus, dialogs, toasts, tooltips). */
    val lineRaised: Color,
    /** Main text. */
    val text: Color,
    /** Secondary text. */
    val text2: Color,
    /** Hints, times, previews: the lightest colour allowed for text that carries meaning. */
    val text3: Color,
    /** Decoration only, never the sole carrier of meaning. */
    val textFaint: Color,
    /** Brand teal: links, focus line of the pane, Plan, Done. */
    val accent: Color,
    /** Text on accent. */
    val onAccent: Color,
    /** List actions (New project, update pill text). */
    val warm: Color,
    /** Send and Steer fill, primary button. */
    val primary: Color,
    val onPrimary: Color,
    /** Working glyph and text. */
    val working: Color,
    /** Done dot, exit 0. */
    val done: Color,
    /** Needs you, stopping, held. */
    val needs: Color,
    /** Failure. */
    val failed: Color,
    /** Full access chip. */
    val full: Color,
    /** Steered tag, M marks. */
    val workingBg: Color,
    /** Held banner. */
    val needsBg: Color,
    /** Error block, removed lines. */
    val failedBg: Color,
    /** Added lines; the update pill. */
    val doneBg: Color,
    /** The 2 dp focus ring with its 2 dp gap. */
    val focus: Color,
    /** Behind the drawer and dialogs. */
    val scrim: Color,
    /** Mockup only: a light wash over a ground (hovered chips and buttons). */
    val tint: Color,
    /** Mockup only: fill of a disabled primary button. */
    val disabledFill: Color,
    /** Mockup only: text and icon of a disabled control. */
    val disabledInk: Color,
    /** Mockup only, code: keyword. */
    val kw: Color,
    /** Mockup only, code: string. */
    val str: Color,
    /** Mockup only, code: comment. */
    val com: Color,
    /** Mockup only, code: function name. */
    val fn: Color,
    /** Mockup only, code: number. */
    val num: Color,
    /** The shadow layers of menus, the palette, dialogs, sheets and toasts (DESIGN §10.3). */
    val shadows: List<MikeShadow>,
) {
    /** The 1 dp border of a raised layer: `line-raised` in dark, none in light (DESIGN §10.3, §10.1). */
    val raisedBorder: Color get() = if (mode == ThemeMode.DARK) lineRaised else Color.Transparent

    /** Every token by the design's name, in the order of DESIGN §10.1 and then the mockup tokens. */
    fun tokens(): Map<String, Color> = linkedMapOf(
        "canvas" to canvas, "sidebar" to sidebar, "chrome" to chrome, "surface" to surface,
        "field" to field, "raised" to raised, "sunken" to sunken, "bubble" to bubble,
        "hover" to hover, "selected" to selected, "line" to line, "line-strong" to lineStrong,
        "line-focus" to lineFocus, "line-raised" to lineRaised, "text" to text, "text-2" to text2, "text-3" to text3,
        "text-faint" to textFaint, "accent" to accent, "on-accent" to onAccent, "warm" to warm,
        "primary" to primary, "on-primary" to onPrimary, "working" to working, "done" to done,
        "needs" to needs, "failed" to failed, "full" to full, "working-bg" to workingBg,
        "needs-bg" to needsBg, "failed-bg" to failedBg, "done-bg" to doneBg, "focus" to focus,
        "scrim" to scrim, "tint" to tint, "disabled-fill" to disabledFill,
        "disabled-ink" to disabledInk, "kw" to kw, "str" to str, "com" to com, "fn" to fn,
        "num" to num,
    )

    override fun toString(): String = "MikeColors($mode)"

    companion object {
        /** Mockup `.btn.dis`: a disabled control is drawn at this opacity. */
        const val disabledAlpha = 0.45f

        /** Mockup glyphs: the faint full ring under a working or stopping arc. */
        const val arcTrackAlpha = 0.25f

        /** DESIGN §11: a filled primary button blends this much `on-primary` into its fill on hover. */
        const val primaryHoverBlend = 0.08f

        /** DESIGN §11: and this much while pressed. */
        const val primaryPressedBlend = 0.16f

        /** Mockup `.k`: a key cap inside a button. */
        const val keyCapInButtonAlpha = 0.75f

        val Dark = MikeColors(
            mode = ThemeMode.DARK,
            canvas = rgb(0x000000),
            sidebar = rgb(0x141413),
            chrome = rgb(0x0F0F0E),
            surface = rgb(0x202020),
            field = rgb(0x202020),
            raised = rgb(0x2B2B2B),
            sunken = rgb(0x161616),
            bubble = rgb(0x252525),
            hover = rgb(0x1F1E1C),
            selected = rgb(0x252422),
            line = rgb(0x2A2A2A),
            lineStrong = rgb(0x5C5C5C),
            lineFocus = rgb(0x9A9A9A),
            lineRaised = rgb(0x3D3D3D),
            text = rgb(0xF2F2F2),
            text2 = rgb(0xAAAAAA),
            text3 = rgb(0x969696),
            textFaint = rgb(0x6C6A64),
            accent = rgb(0x83D9CA),
            onAccent = rgb(0x003731),
            warm = rgb(0xE8C9A0),
            primary = rgb(0xF4F4F4),
            onPrimary = rgb(0x111111),
            working = rgb(0x69A7FF),
            done = rgb(0x83D9CA),
            needs = rgb(0xF6B86A),
            failed = rgb(0xFFB4AB),
            full = rgb(0xF2B34C),
            workingBg = rgb(0x14233A),
            needsBg = rgb(0x2E2416),
            failedBg = rgb(0x2B1D1B),
            doneBg = rgb(0x163A34),
            focus = rgb(0xF2F2F2),
            scrim = rgb(0x000000, percent = 60),
            tint = rgb(0xFFFFFF, percent = 7),
            disabledFill = rgb(0x444444),
            disabledInk = rgb(0x999999),
            kw = rgb(0x8AB4F8),
            str = rgb(0xA8D5A2),
            com = rgb(0x7D7D7D),
            fn = rgb(0xE8C9A0),
            num = rgb(0xF6B86A),
            shadows = listOf(MikeShadow(0.dp, 12.dp, 32.dp, rgb(0x000000, percent = 55))),
        )

        val Light = MikeColors(
            mode = ThemeMode.LIGHT,
            canvas = rgb(0xFFFFFF),
            sidebar = rgb(0xF5F4F0),
            chrome = rgb(0xEBE9E3),
            surface = rgb(0xF4F4F3),
            field = rgb(0xFFFFFF),
            raised = rgb(0xFFFFFF),
            sunken = rgb(0xF3F3F2),
            bubble = rgb(0xEFEFEE),
            hover = rgb(0xEBE9E3),
            selected = rgb(0xE3E0D8),
            line = rgb(0xE2E1DD),
            lineStrong = rgb(0x94938F),
            lineFocus = rgb(0x6B6B6B),
            lineRaised = rgb(0xE2E1DD),
            text = rgb(0x141414),
            text2 = rgb(0x4F4F4F),
            text3 = rgb(0x616161),
            textFaint = rgb(0x9A9891),
            accent = rgb(0x0F7A6C),
            onAccent = rgb(0xFFFFFF),
            warm = rgb(0x8A5A1F),
            primary = rgb(0x141414),
            onPrimary = rgb(0xFFFFFF),
            working = rgb(0x1F64D6),
            done = rgb(0x0F7A6C),
            needs = rgb(0x995700),
            failed = rgb(0xB3261E),
            full = rgb(0x8A5A00),
            workingBg = rgb(0xE7EFFC),
            needsBg = rgb(0xFBF0DC),
            failedBg = rgb(0xFCE9E7),
            doneBg = rgb(0xE1F3EF),
            focus = rgb(0x141414),
            scrim = rgb(0x000000, percent = 32),
            tint = rgb(0x000000, percent = 5),
            disabledFill = rgb(0xD6D6D6),
            disabledInk = rgb(0x6B6B6B),
            kw = rgb(0x1F64D6),
            str = rgb(0x2F7D32),
            com = rgb(0x6B6B6B),
            fn = rgb(0x8A5A1F),
            num = rgb(0xA35F00),
            shadows = listOf(
                MikeShadow(0.dp, 1.dp, 2.dp, rgb(0x000000, percent = 8)),
                MikeShadow(0.dp, 8.dp, 24.dp, rgb(0x000000, percent = 12)),
            ),
        )

        fun of(mode: ThemeMode): MikeColors = when (mode) {
            ThemeMode.DARK -> Dark
            ThemeMode.LIGHT -> Light
        }

        /** An sRGB colour; [percent] is the opacity, rounded to the nearest of 256 steps. */
        private fun rgb(rgb: Int, percent: Int = 100): Color {
            val alpha = (percent * 255 + 50) / 100
            return Color((alpha.toLong() shl 24) or rgb.toLong())
        }
    }
}
