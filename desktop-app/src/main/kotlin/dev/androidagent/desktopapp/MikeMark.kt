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


package dev.androidagent.desktopapp

/** One path of the mark, in SVG path syntax. [evenOdd] fills by the even-odd rule (the head's face and eyes). */
data class MarkPath(val data: String, val evenOdd: Boolean)

/**
 * The Mike mark: the paths of `app/src/main/res/drawable/ic_agent.xml`, viewport 160, translate (-20, -13).
 * After the translate the mark spans x 6..154 and y 27..133 of the viewport, so its centre is the viewport's.
 */
object MikeMark {
    const val VIEWPORT: Float = 160f
    const val TRANSLATE_X: Float = -20f
    const val TRANSLATE_Y: Float = -13f

    /** The mark's width and height in viewport units, ears included. */
    const val WIDTH: Float = 148f
    const val HEIGHT: Float = 106f

    val PATHS: List<MarkPath> = listOf(
        // The ears.
        MarkPath(
            "M34,84H34A8,8 0 0 1 42,92V106A8,8 0 0 1 34,114H34A8,8 0 0 1 26,106V92A8,8 0 0 1 34,84Z" +
                "M166,84H166A8,8 0 0 1 174,92V106A8,8 0 0 1 166,114H166A8,8 0 0 1 158,106V92A8,8 0 0 1 166,84Z",
            evenOdd = false,
        ),
        // The head, its face cut out, and the two eyes inside the face.
        MarkPath(
            "M78,40H122A42,42 0 0 1 164,82V104A42,42 0 0 1 122,146H78A42,42 0 0 1 36,104V82A42,42 0 0 1 78,40Z" +
                "M78,60H122A28,28 0 0 1 150,88V94A28,28 0 0 1 122,122H78A28,28 0 0 1 50,94V88A28,28 0 0 1 78,60Z" +
                "M82,77H82A8,8 0 0 1 90,85V97A8,8 0 0 1 82,105H82A8,8 0 0 1 74,97V85A8,8 0 0 1 82,77Z" +
                "M118,77H118A8,8 0 0 1 126,85V97A8,8 0 0 1 118,105H118A8,8 0 0 1 110,97V85A8,8 0 0 1 118,77Z",
            evenOdd = true,
        ),
    )
}
