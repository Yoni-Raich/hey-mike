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

import dev.androidagent.desktop.theme.LocalStrings
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType

/**
 * A key or a chord as the keyboard shows it (mockup `kbd`): [keys] such as `Ctrl K` or
 * `Ctrl Shift P`, in Latin letters, always left to right, also in a Hebrew window (DESIGN §5.10).
 * The keys are data, not a translated string. 11/16 Medium, `text-3`, a 1 dp `line-strong`
 * border, radius 4.
 *
 * [inButton] is the smaller cap inside a button (mockup `.k`): 10.5/14 SemiBold in [color], the
 * button's text colour, at 75 % and outlined in it. It is decoration: a screen reader reads the
 * control's own name.
 */
@Composable
fun KeyCap(keys: String, modifier: Modifier = Modifier, inButton: Boolean = false, color: Color? = null) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.keyCapRadius)
    if (inButton) {
        val ink = color ?: colors.text
        Box(
            modifier
                .alpha(MikeColors.keyCapInButtonAlpha)
                .border(MikeDimens.border, ink, shape)
                .padding(horizontal = MikeDimens.keyCapSmallPadding),
        ) { Text(Bidi.ltr(keys, LocalStrings.current.language), style = MikeType.keyCapSm, color = ink, maxLines = 1) }
    } else {
        val ink = color ?: colors.text3
        Box(
            modifier
                .border(MikeDimens.border, colors.lineStrong, shape)
                .padding(horizontal = MikeDimens.keyCapPadding),
        ) { Text(Bidi.ltr(keys, LocalStrings.current.language), style = MikeType.keyCap, color = ink, maxLines = 1) }
    }
}
