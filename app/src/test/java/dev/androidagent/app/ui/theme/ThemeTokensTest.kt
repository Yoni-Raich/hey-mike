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

import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The phone's tokens are the ones docs/release-1.0/DESIGN.md names, and no screen writes its own. */
class ThemeTokensTest {
    private val doc = root().resolve("docs/release-1.0/DESIGN.md").readText()

    private fun root() = generateSequence(File("").absoluteFile) { it.parentFile }.first { it.resolve("settings.gradle.kts").isFile }

    /** The rows of the table under [heading]: name to the other cells. */
    private fun table(heading: String) = doc.substringAfter("### $heading").substringAfter("| --- |").substringAfter("\n")
        .lineSequence().map { it.trim() }.takeWhile { it.startsWith("|") }
        .map { row -> row.trim('|').split('|').map { it.trim() } }.associate { it[0] to it.drop(1) }

    private fun camel(name: String) = name.split('-').let { it[0] + it.drop(1).joinToString("") { part -> part.replaceFirstChar(Char::uppercase) } }

    private inline fun <reified T> tokens(of: Any) = of.javaClass.methods
        .filter { it.name.startsWith("get") && it.parameterCount == 0 && it.name != "getClass" }
        .associate { it.name.removePrefix("get").substringBefore('-').replaceFirstChar(Char::lowercase) to it.invoke(of) }
        .also { found -> assertTrue(found.toString(), found.isNotEmpty() && found.values.all { it is T }) }

    @Test fun coloursMatchTheDocument() {
        val inCode = tokens<Long>(MikeColors).mapValues { "%06X".format(Color((it.value as Long).toULong()).toArgb() and 0xFFFFFF) }
        assertEquals(table("Colour").entries.associate { camel(it.key) to it.value[0] } + ("voice" to "2F80ED"), inCode)
    }

    @Test fun cornersMatchTheDocument() {
        val inCode = tokens<RoundedCornerShape>(MikeShapes).mapValues { (_, shape) ->
            val size: CornerSize = (shape as RoundedCornerShape).topStart
            if (shape == MikeShapes.full) "round" else size.toPx(Size(1000f, 1000f), Density(1f)).toInt().toString()
        }
        assertEquals(table("Corners").mapValues { it.value[0] }, inCode)
    }

    @Test fun textSizesMatchTheDocument() {
        val inCode = tokens<TextStyle>(MikeType).mapValues { (_, style) ->
            (style as TextStyle).run { listOf("${fontSize.value.toInt()} / ${lineHeight.value.toInt()}", fontWeight!!.weight.toString()) }
        }
        assertEquals(table("Type on the phone").mapValues { it.value.take(2) }, inCode)
    }

    @Test fun noScreenWritesItsOwnColourCornerOrTextSize() {
        val literal = Regex(
            """0x(?!00FFFFFF)[0-9A-Fa-f]{8}\b|parseColor\("#|RoundedCornerShape\(\s*(?:\w+ = )?[\d.]+|(?:fontSize|lineHeight) = [\d.]+\.sp""",
        )
        val found = root().resolve("app/src/main/java").walkTopDown()
            .filter { it.extension == "kt" && it.parentFile.name != "theme" && it.name !in OWN_COLOURS }
            .flatMap { file -> file.readLines().mapIndexedNotNull { n, line -> literal.find(line)?.let { "${file.name}:${n + 1} ${it.value}" } } }
            .toList()
        assertEquals("Use a name from MikeTokens.kt", emptyList<String>(), found)
    }

    private companion object {
        /** Drawings, and colours a person or Mike gives a panel or a chart. */
        val OWN_COLOURS = setOf("AgentOrb.kt", "VoiceSphere.kt", "EdgeGlowView.kt", "PanelActionTiles.kt", "LiveCardView.kt", "AssistantPanelView.kt")
    }
}
