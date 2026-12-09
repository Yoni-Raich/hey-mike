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

package dev.androidagent.desktopapp.shell

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Where the window was: its bounds when not maximised, in logical pixels, and whether it was maximised. */
@Serializable
data class Placement(val x: Int, val y: Int, val width: Int, val height: Int, val maximized: Boolean)

data class ScreenArea(val x: Int, val y: Int, val width: Int, val height: Int)   // a screen's usable bounds, logical pixels

/** Ruling 16: where the window opens. Pure; the caller reads the screens and applies the result. */
object WindowPlace {
    const val DEFAULT_WIDTH = 1280; const val DEFAULT_HEIGHT = 800; const val MIN_WIDTH = 560; const val MIN_HEIGHT = 520

    /** The height of the title strip that must stay on a screen, and how much of it must. */
    private const val STRIP_HEIGHT = 32
    private const val STRIP_MIN_WIDTH = 64

    /**
     * Ruling 16. With nothing saved: the default size capped by the primary screen, centred on it, not maximised.
     * With a saved place: the size is clamped to at least the minimum and at most the largest screen (by area;
     * the minimum wins on a screen smaller than it); the position stays when the title strip `x .. x+width,
     * y .. y+32` overlaps some screen by at least 64 × 32, else the window is centred on the primary screen
     * (its top-left kept on that screen when the window is larger). `maximized` is kept.
     */
    fun restore(saved: Placement?, screens: List<ScreenArea>, primary: ScreenArea): Placement {
        if (saved == null) {
            val width = minOf(DEFAULT_WIDTH, primary.width)
            val height = minOf(DEFAULT_HEIGHT, primary.height)
            return centred(width, height, primary, maximized = false)
        }
        val largest = (screens + primary).maxBy { it.width.toLong() * it.height }
        val width = saved.width.coerceAtMost(largest.width).coerceAtLeast(MIN_WIDTH)
        val height = saved.height.coerceAtMost(largest.height).coerceAtLeast(MIN_HEIGHT)
        val stripOnScreen = screens.any { overlap(saved.x, saved.y, width, STRIP_HEIGHT, it) }
        return if (stripOnScreen) Placement(saved.x, saved.y, width, height, saved.maximized)
        else centred(width, height, primary, saved.maximized)
    }

    private fun centred(width: Int, height: Int, screen: ScreenArea, maximized: Boolean) = Placement(
        x = screen.x + ((screen.width - width) / 2).coerceAtLeast(0),
        y = screen.y + ((screen.height - height) / 2).coerceAtLeast(0),
        width = width,
        height = height,
        maximized = maximized,
    )

    private fun overlap(x: Int, y: Int, width: Int, height: Int, screen: ScreenArea): Boolean {
        val across = minOf(x.toLong() + width, screen.x.toLong() + screen.width) - maxOf(x.toLong(), screen.x.toLong())
        val down = minOf(y.toLong() + height, screen.y.toLong() + screen.height) - maxOf(y.toLong(), screen.y.toLong())
        return across >= STRIP_MIN_WIDTH && down >= STRIP_HEIGHT
    }
}

/** The window's last place, as JSON in [file]. A missing or broken file reads null; a save goes through a temporary file and a move. */
class WindowPlaceStore(private val file: File) {
    fun load(): Placement? = try {
        if (!file.isFile || file.length() > SIZE_LIMIT) null
        else json.decodeFromString(Placement.serializer(), file.readText(Charsets.UTF_8))
    } catch (_: Exception) {
        null
    }

    fun save(placement: Placement) {
        writeFileAtomically(file, json.encodeToString(Placement.serializer(), placement))
    }

    private companion object {
        const val SIZE_LIMIT = 4_096L
        val json = Json { ignoreUnknownKeys = true }
    }
}
