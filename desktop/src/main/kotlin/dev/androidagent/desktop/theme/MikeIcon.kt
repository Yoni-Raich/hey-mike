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

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import dev.androidagent.pulse.PulseIcon
import dev.androidagent.pulse.PulseShape
import dev.androidagent.pulse.PulseTone

/**
 * Draws a Pulse icon. An ordinary icon (`text` or `text-2`) keeps its accent dots. An icon whose
 * colour says something (failed, needs you, disabled, a quiet hint) is all in that colour.
 * [onFill]: the icon stands on the `primary` fill, where the accent is another shade.
 */
@Composable
fun MikeIcon(
    icon: PulseIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalMikeColors.current.text,
    onFill: Boolean = false,
) {
    val colors = LocalMikeColors.current
    val accent = when {
        onFill -> colors.accentOnPrimary
        tint == colors.text || tint == colors.text2 -> colors.accent
        else -> tint
    }
    val vector = remember(icon, tint, accent) { icon.vector(tint, accent) }
    Icon(vector, contentDescription, modifier, tint = Color.Unspecified)
}

/** The dots on the `primary` fill: that fill is light in the dark theme and dark in the light one. */
internal val MikeColors.accentOnPrimary: Color
    get() = if (mode == ThemeMode.DARK) lerp(onAccent, accent, 0.3f) else MikeColors.Dark.accent

private fun PulseIcon.vector(ink: Color, accent: Color): ImageVector {
    val builder = ImageVector.Builder(
        name = "Pulse.$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = autoMirror,
    )
    for (shape in shapes) {
        val paint = SolidColor(if (shape.tone == PulseTone.INK) ink else accent)
        when (shape) {
            is PulseShape.Line -> builder.addPath(
                pathData = addPathNodes(shape.path),
                stroke = paint,
                strokeLineWidth = shape.width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            is PulseShape.Fill -> builder.addPath(
                pathData = addPathNodes(shape.path),
                pathFillType = if (shape.evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
                fill = paint,
            )
            is PulseShape.Dot -> builder.path(fill = paint) {
                val r = shape.radius
                moveTo(shape.x - r, shape.y)
                arcToRelative(r, r, 0f, false, true, r * 2, 0f)
                arcToRelative(r, r, 0f, false, true, -r * 2, 0f)
                close()
            }
        }
    }
    return builder.build()
}
