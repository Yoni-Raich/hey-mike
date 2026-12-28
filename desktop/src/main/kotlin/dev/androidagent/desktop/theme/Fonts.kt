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

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

/**
 * The bundled fonts (DESIGN §10.2): Heebo for the interface and messages, JetBrains Mono NL
 * (no ligatures) for code, Noto Serif (the phone's serif) for the list's heading. Static files, one per weight, so a weight is never synthesised.
 * Where they come from: `fonts/SOURCES.txt`. Scripts Heebo lacks fall back to the system
 * fonts through Skia.
 */
object MikeFonts {
    private const val DIR = "fonts/"

    private val heeboFiles = listOf(
        "Heebo-Regular.ttf" to FontWeight.W400,
        "Heebo-Medium.ttf" to FontWeight.W500,
        "Heebo-SemiBold.ttf" to FontWeight.W600,
    )
    private val monoFiles = listOf(
        "JetBrainsMonoNL-Regular.ttf" to FontWeight.W400,
        "JetBrainsMonoNL-Medium.ttf" to FontWeight.W500,
    )

    private val serifFiles = listOf("NotoSerif-Medium.ttf" to FontWeight.W500)

    /** The classpath path of every bundled font file. */
    val files: List<String> = (heeboFiles + monoFiles + serifFiles).map { DIR + it.first }

    val heebo: FontFamily = family(heeboFiles)
    val mono: FontFamily = family(monoFiles)
    val serif: FontFamily = family(serifFiles)

    private fun family(files: List<Pair<String, FontWeight>>): FontFamily = FontFamily(
        files.map { (name, weight) ->
            val path = DIR + name
            Font(identity = path, getData = { read(path) }, weight = weight)
        },
    )

    /** Read through this class's loader, so it works whatever the thread's context loader is. */
    private fun read(path: String): ByteArray =
        (MikeFonts::class.java.classLoader.getResourceAsStream(path) ?: error("font missing from the classpath: $path"))
            .use { it.readAllBytes() }
}
