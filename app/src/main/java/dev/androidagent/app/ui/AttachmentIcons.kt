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

package dev.androidagent.app.ui

import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.unit.dp

/** Rounded 24 dp outlines with the same baseline, stroke and optical margins. */
internal object AttachmentIcons {
    private fun glyph(name: String, draw: PathBuilder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f, strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round, pathBuilder = draw)
        }.build()

    val Camera = glyph("Camera") {
        moveTo(6f, 6.5f); lineTo(8f, 4f); horizontalLineTo(16f); lineTo(18f, 6.5f)
        curveTo(21f, 6.5f, 22f, 7.5f, 22f, 10f); verticalLineTo(16f)
        curveTo(22f, 19f, 21f, 20f, 18f, 20f); horizontalLineTo(6f)
        curveTo(3f, 20f, 2f, 19f, 2f, 16f); verticalLineTo(10f)
        curveTo(2f, 7.5f, 3f, 6.5f, 6f, 6.5f); close()
        moveTo(16f, 13f); arcToRelative(4f, 4f, 0f, true, true, -8f, 0f)
        arcToRelative(4f, 4f, 0f, true, true, 8f, 0f)
        moveTo(18.6f, 9.6f); horizontalLineTo(18.8f)
    }

    val Media = glyph("Media") {
        moveTo(6f, 4f); horizontalLineTo(18f)
        curveTo(21f, 4f, 22f, 5f, 22f, 8f); verticalLineTo(16f)
        curveTo(22f, 19f, 21f, 20f, 18f, 20f); horizontalLineTo(6f)
        curveTo(3f, 20f, 2f, 19f, 2f, 16f); verticalLineTo(8f)
        curveTo(2f, 5f, 3f, 4f, 6f, 4f); close()
        moveTo(2.5f, 17f); lineTo(7f, 12.5f); lineTo(14.5f, 20f)
        moveTo(14f, 8f); lineTo(18.5f, 11f); lineTo(14f, 14f); close()
        moveTo(7f, 8.4f); horizontalLineTo(7.3f)
    }

    val Files = glyph("Files") {
        moveTo(2f, 8f); curveTo(2f, 5f, 3f, 4f, 6f, 4f); horizontalLineTo(9f)
        lineTo(12f, 7f); horizontalLineTo(18f); curveTo(21f, 7f, 22f, 8f, 22f, 11f)
        verticalLineTo(16f); curveTo(22f, 19f, 21f, 20f, 18f, 20f)
        horizontalLineTo(6f); curveTo(3f, 20f, 2f, 19f, 2f, 16f); close()
        moveTo(2f, 11f); horizontalLineTo(22f)
    }
}
