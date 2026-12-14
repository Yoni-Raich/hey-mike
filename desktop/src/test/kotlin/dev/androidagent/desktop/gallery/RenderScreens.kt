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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * The `renderScreens` task: `main(<output folder>, [<id prefix>])`. Draws every case of
 * [Gallery.all] whose id starts with the prefix, prints the number of pictures, and exits with 1,
 * naming each failing case and picture, when a case throws or draws nothing, or with the reason
 * when the folder cannot be written.
 *
 * With no prefix the folder is emptied first. With a prefix only the folders of the groups
 * drawn now are emptied and redrawn; other groups stay as earlier runs left them, and the top
 * page and `manifest.json` list them too.
 */
fun main(args: Array<String>) {
    val code = try {
        renderScreens(args)
    } catch (e: Throwable) {
        System.err.println("renderScreens: failed: ${e.javaClass.simpleName}: ${e.message}")
        1
    }
    // Compose and AWT leave threads behind; end the process instead of waiting for them.
    exitProcess(code)
}

private fun renderScreens(args: Array<String>): Int {
    require(args.isNotEmpty()) { "usage: RenderScreens <output folder> [<id prefix>]" }
    val out = File(args[0])
    val prefix = args.getOrElse(1) { "" }
    val cases = Gallery.all.filter { it.id.startsWith(prefix) }
    if (cases.isEmpty()) {
        System.err.println("renderScreens: no case id starts with \"$prefix\"")
        return 1
    }
    val started = System.nanoTime()
    val result = renderAll(cases, out, whole = prefix.isEmpty())
    val seconds = (System.nanoTime() - started) / 1_000_000_000.0
    println("renderScreens: ${result.pictures} pictures of ${cases.size} cases in %.1f s, in $out".format(seconds))
    if (result.failures.isNotEmpty()) {
        System.err.println("renderScreens: ${result.failures.size} pictures failed:")
        result.failures.forEach { System.err.println("  $it") }
        return 1
    }
    return 0
}

/** How many pictures were written, and one line per picture that failed: `<case id> <file>: <why>`. */
class RenderResult(val pictures: Int, val failures: List<String>)

/**
 * Draws every picture of [cases] into [out] (`<group>/<name>/<file>.png`), with an `index.html`
 * and a `manifest.json` per group, then rebuilds the top `index.html` and `manifest.json` from
 * every group folder on disk. [whole] empties [out] first; otherwise only the folders of the
 * groups of [cases] are emptied. A case that throws or draws nothing does not stop the others:
 * it is a failure in the result.
 */
fun renderAll(cases: List<ScreenCase>, out: File, whole: Boolean = true): RenderResult {
    if (whole) emptyFolder(out) else cases.map { it.group }.distinct().forEach { emptyFolder(File(out, it)) }
    makeFolder(out)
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
            val file = File(out, path)
            makeFolder(file.parentFile)
            file.writeBytes(png)
            files += path
        }
        written[case] = files
    }
    for ((group, groupCases) in written.keys.groupBy { it.group }) {
        makeFolder(File(out, group))
        File(out, "$group/index.html").writeText(groupPage(group, groupCases, written))
        File(out, "$group/$MANIFEST").writeText(manifest(groupCases.map { it to written.getValue(it) }) + "\n")
    }
    writeTop(out)
    return RenderResult(written.values.sumOf { it.size }, failures)
}

private const val MANIFEST = "manifest.json"

private fun emptyFolder(folder: File) {
    if (folder.exists() && !folder.deleteRecursively()) throw java.io.IOException("cannot empty $folder")
}

private fun makeFolder(folder: File) {
    if (!folder.isDirectory && !folder.mkdirs()) throw java.io.IOException("cannot make the folder $folder")
}

private val json = Json { prettyPrint = true }

private fun manifest(entries: List<Pair<ScreenCase, List<String>>>): String = json.encodeToString(
    JsonArray.serializer(),
    JsonArray(
        entries.map { (case, files) ->
            buildJsonObject {
                put("id", case.id)
                put("states", JsonArray(case.states.map(::JsonPrimitive)))
                put("look", JsonArray(case.look.map(::JsonPrimitive)))
                put("files", JsonArray(files.map(::JsonPrimitive)))
            }
        },
    ),
)

/** One group folder as found on disk: its cases from its manifest, or none when it has no manifest. */
private class GroupOnDisk(val name: String, val cases: List<JsonObject>, val pictures: Int, val hasPage: Boolean)

/** The top `index.html` and `manifest.json`, from every group folder on disk, in name order. */
private fun writeTop(out: File) {
    val groups = out.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }.map { dir ->
        val manifest = File(dir, MANIFEST)
        val cases = if (manifest.isFile) json.parseToJsonElement(manifest.readText()).jsonArray.map { it.jsonObject } else emptyList()
        val pictures = dir.walkTopDown().count { it.isFile && it.name.endsWith(".png") }
        GroupOnDisk(dir.name, cases, pictures, File(dir, "index.html").isFile)
    }
    File(out, "index.html").writeText(topPage(groups))
    File(out, MANIFEST).writeText(json.encodeToString(JsonArray.serializer(), JsonArray(groups.flatMap { it.cases })) + "\n")
}

private fun topPage(groups: List<GroupOnDisk>): String = page("Mike Desktop screens") {
    append("<h1>Mike Desktop screens</h1>\n")
    append("<p>${groups.sumOf { it.cases.size }} cases, ${groups.sumOf { it.pictures }} pictures. Each group page shows every case in dark and light, English and Hebrew, wide and narrow.</p>\n<ul>\n")
    for (group in groups) {
        val name = esc(group.name)
        val title = if (group.hasPage) "<a href=\"$name/index.html\">$name</a>" else name
        val note = if (group.cases.isEmpty()) " (no manifest: not drawn by this gallery)" else ""
        append("<li>$title: ${group.cases.size} cases, ${group.pictures} pictures$note</li>\n")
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
