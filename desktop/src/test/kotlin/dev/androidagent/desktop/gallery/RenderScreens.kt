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

import dev.androidagent.desktop.testing.picture
import java.io.File
import kotlin.system.exitProcess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The `renderScreens` task: `main(<output folder>, [<id prefix>])`. Empties the folder, draws
 * every case of [Gallery.all] whose id starts with the prefix, prints the number of pictures, and
 * exits with 1, naming each failing case and picture, when a case throws or draws nothing.
 */
fun main(args: Array<String>) {
    require(args.isNotEmpty()) { "usage: RenderScreens <output folder> [<id prefix>]" }
    val out = File(args[0])
    val prefix = args.getOrElse(1) { "" }
    val cases = Gallery.all.filter { it.id.startsWith(prefix) }
    if (cases.isEmpty()) {
        System.err.println("renderScreens: no case id starts with \"$prefix\"")
        exitProcess(1)
    }
    out.deleteRecursively()
    val started = System.nanoTime()
    val result = renderAll(cases, out)
    val seconds = (System.nanoTime() - started) / 1_000_000_000.0
    println("renderScreens: ${result.pictures} pictures of ${cases.size} cases in %.1f s, in $out".format(seconds))
    if (result.failures.isNotEmpty()) {
        System.err.println("renderScreens: ${result.failures.size} pictures failed:")
        result.failures.forEach { System.err.println("  $it") }
        exitProcess(1)
    }
    // Compose and AWT leave threads behind; end the process instead of waiting for them.
    exitProcess(0)
}

/** How many pictures were written, and one line per picture that failed: `<case id> <file>: <why>`. */
class RenderResult(val pictures: Int, val failures: List<String>)

/**
 * Draws every picture of [cases] into [out] (`<group>/<name>/<file>.png`) and writes one
 * `index.html` per group, a top `index.html` and `manifest.json`. A case that throws or draws
 * nothing does not stop the others: it is a failure in the result.
 */
fun renderAll(cases: List<ScreenCase>, out: File): RenderResult {
    out.mkdirs()
    val failures = mutableListOf<String>()
    val written = linkedMapOf<ScreenCase, List<String>>()
    for (case in cases) {
        val files = mutableListOf<String>()
        for (shot in case.shots()) {
            val path = "${case.group}/${case.name}/${shot.file}"
            val png = try {
                renderShot(case, shot)
            } catch (e: Throwable) {
                failures += "${case.id} ${shot.file}: ${e.javaClass.simpleName}: ${e.message}"
                continue
            }
            if (picture(png).argb.distinct().size <= 2) {
                failures += "${case.id} ${shot.file}: draws nothing (two colours or fewer)"
                continue
            }
            File(out, path).apply { parentFile.mkdirs() }.writeBytes(png)
            files += path
        }
        written[case] = files
    }
    writePages(written, out)
    return RenderResult(written.values.sumOf { it.size }, failures)
}

private fun writePages(written: Map<ScreenCase, List<String>>, out: File) {
    val byGroup = written.keys.groupBy { it.group }
    for ((group, cases) in byGroup) {
        File(out, "$group/index.html").apply { parentFile.mkdirs() }.writeText(groupPage(group, cases, written))
    }
    File(out, "index.html").writeText(topPage(byGroup, written))
    File(out, "manifest.json").writeText(manifest(written) + "\n")
}

private val json = Json { prettyPrint = true }

private fun manifest(written: Map<ScreenCase, List<String>>): String = json.encodeToString(
    JsonArray.serializer(),
    JsonArray(
        written.map { (case, files) ->
            buildJsonObject {
                put("id", case.id)
                put("states", JsonArray(case.states.map(::JsonPrimitive)))
                put("look", JsonArray(case.look.map(::JsonPrimitive)))
                put("files", JsonArray(files.map(::JsonPrimitive)))
            }
        },
    ),
)

private fun topPage(byGroup: Map<String, List<ScreenCase>>, written: Map<ScreenCase, List<String>>): String = page("Mike Desktop screens") {
    val total = written.values.sumOf { it.size }
    append("<h1>Mike Desktop screens</h1>\n")
    append("<p>${written.size} cases, $total pictures. Each group page shows every case in dark and light, English and Hebrew, wide and narrow.</p>\n<ul>\n")
    for ((group, cases) in byGroup) {
        val pictures = cases.sumOf { written.getValue(it).size }
        append("<li><a href=\"${esc(group)}/index.html\">${esc(group)}</a>: ${cases.size} cases, $pictures pictures</li>\n")
    }
    append("</ul>\n")
}

private fun groupPage(group: String, cases: List<ScreenCase>, written: Map<ScreenCase, List<String>>): String = page("Screens: $group") {
    append("<p><a href=\"../index.html\">All groups</a></p>\n")
    append("<h1>Group: ${esc(group)}</h1>\n")
    for (case in cases) {
        append("<section>\n<h2>${esc(case.id)}</h2>\n")
        append("<p>States: ${if (case.states.isEmpty()) "none" else esc(case.states.joinToString(", "))}</p>\n")
        append("<p>Look for:</p>\n<ul>\n")
        case.look.forEach { append("<li dir=\"auto\">${esc(it)}</li>\n") }
        append("</ul>\n<div class=\"shots\">\n")
        val files = written.getValue(case).toSet()
        for (shot in case.shots()) {
            val path = "${case.group}/${case.name}/${shot.file}"
            val hebrew = shot.language.rtl
            val label = "${shot.mode.name.lowercase()}, ${if (hebrew) "HEBREW (right to left)" else "English"}, ${shot.file.substringAfterLast('-').removeSuffix(".png")}, ${shot.widthPx}x${shot.heightPx}"
            append("<figure class=\"${if (hebrew) "he" else "en"}\">")
            if (path in files) {
                val src = "${esc(case.name)}/${esc(shot.file)}"
                append("<a href=\"$src\"><img src=\"$src\" alt=\"${esc(case.id)} ${esc(label)}\"></a>")
            } else {
                append("<p class=\"failed\">Not drawn: this picture failed.</p>")
            }
            append("<figcaption>${esc(label)}</figcaption></figure>\n")
        }
        append("</div>\n</section>\n")
    }
}

private fun page(title: String, body: StringBuilder.() -> Unit): String = buildString {
    append("<!doctype html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n")
    append("<title>${esc(title)}</title>\n<style>\n")
    append("body { font-family: system-ui, sans-serif; margin: 24px; background: #fafafa; color: #111; }\n")
    append("section { border-top: 1px solid #ccc; padding: 12px 0 24px; }\n")
    append(".shots { display: grid; grid-template-columns: 2fr 1fr; gap: 16px; align-items: start; }\n")
    append("figure { margin: 0; padding: 6px; background: #fff; border: 1px solid #ddd; }\n")
    append("figure.he { border: 3px solid #c47b00; }\n")
    append("figure img { width: 100%; height: auto; display: block; }\n")
    append("figcaption { font-size: 13px; padding-top: 4px; }\n")
    append(".failed { color: #b00020; }\n")
    append("</style>\n</head>\n<body>\n")
    body()
    append("</body>\n</html>\n")
}

private fun esc(text: String): String = buildString {
    for (c in text) when (c) {
        '&' -> append("&amp;")
        '<' -> append("&lt;")
        '>' -> append("&gt;")
        '"' -> append("&quot;")
        else -> append(c)
    }
}
