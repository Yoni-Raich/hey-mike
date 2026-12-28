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

package dev.androidagent.problems

import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * One problem as kept on the device. [facts] hold only what Mike's own code writes: class names, stack frames
 * and system codes. [detail] is the raw text without its secrets. It can quote a chat or a file name, so it
 * stays on the device and is never part of a report.
 */
data class ProblemEntry(
    val id: String,
    val at: Long,
    val kind: ProblemKind,
    /** Where in Mike it happened, as the code names it. */
    val source: String,
    val version: String,
    val engine: String? = null,
    /** How often it came in a row; [at] is the last time. */
    val times: Int = 1,
    val facts: List<String> = emptyList(),
    val detail: String = "",
) {
    /** What the user reads about it. */
    val problem: Problem get() = Problems.of(kind, engine).copy(detail = detail)
}

/**
 * The newest problems, one small file each in [folder]. Writing is synchronous and needs no other part of
 * Mike, so a crash handler can use it. Nothing here throws: a disk that is full keeps the entry in memory
 * until Mike closes.
 */
class ProblemLog(
    private val folder: File,
    private val version: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private val unsaved = mutableListOf<ProblemEntry>()

    /** Keeps a problem. [facts] must not hold any text from a chat, an engine or a file; put that in [detail]. */
    fun record(
        kind: ProblemKind, source: String, engine: String? = null, facts: List<String> = emptyList(),
        detail: String = "", at: Long = clock(),
    ) {
        try {
            synchronized(lock) {
                val entry = ProblemEntry(
                    "", at, kind, source.oneLine(), version.oneLine(), engine?.oneLine(), 1,
                    bounded(facts.map { Redactor.redact(it.oneLine()) }), Redactor.redact(detail.take(MAX_DETAIL * 2)).take(MAX_DETAIL),
                )
                val last = read().firstOrNull()
                val same = last != null && at - last.at in 0..REPEAT_WINDOW && last.copy(id = "", at = at, times = 1) == entry
                if (same) replace(last!!, entry.copy(times = last.times + 1)) else save(entry)
            }
        } catch (_: Throwable) {
            // The place that keeps problems must not make another one.
        }
    }

    /** Keeps [error] with its class names and stack frames as facts; its messages go to the detail. */
    fun recordError(kind: ProblemKind, source: String, error: Throwable, engine: String? = null) {
        val facts = try { factsOf(error) } catch (_: Throwable) { listOf(error.javaClass.name) }
        val detail = try { messagesOf(error) } catch (_: Throwable) { "" }
        record(kind, source, engine, facts, detail)
    }

    /** Newest first. */
    fun entries(): List<ProblemEntry> = try { synchronized(lock) { read() } } catch (_: Throwable) { emptyList() }

    fun clear() {
        synchronized(lock) {
            unsaved.clear()
            files().forEach { it.delete() }
        }
    }

    /**
     * The report the user can copy or share: [about] (lines on versions and the device) and every entry
     * without its detail. No chat text, message or file name is in it.
     */
    fun report(about: List<String>, zone: ZoneId = ZoneId.systemDefault()): String = buildString {
        append("Mike problem report\n")
        about.forEach { append(Redactor.redact(it.oneLine())).append('\n') }
        val all = entries()
        if (all.isEmpty()) append("\nNo problems are recorded.\n")
        for (entry in all) {
            append('\n').append(TIME.format(Instant.ofEpochMilli(entry.at).atZone(zone)))
            append("  ").append(entry.kind)
            if (entry.times > 1) append(" (").append(entry.times).append(" times)")
            append('\n').append(entry.source).append(", Mike ").append(entry.version)
            entry.engine?.let { append(", ").append(it) }
            append('\n')
            entry.facts.forEach { append("  ").append(it).append('\n') }
        }
    }

    private fun read(): List<ProblemEntry> =
        (files().mapNotNull { file -> try { parse(file) } catch (_: Exception) { null } } + unsaved).sortedByDescending { it.at }

    private fun files(): List<File> = folder.listFiles { f -> f.isFile && f.name.startsWith(PREFIX) && f.name.endsWith(SUFFIX) }.orEmpty().toList()

    private fun save(entry: ProblemEntry) {
        val taken = files().mapTo(HashSet()) { it.name }
        var number = 0
        while ("$PREFIX${entry.at}-$number$SUFFIX" in taken) number++
        val id = "${entry.at}-$number"
        val target = File(folder, "$PREFIX$id$SUFFIX")
        val part = File(folder, ".$PREFIX$id.part")
        try {
            if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException("no folder")
            part.writeText(write(entry))
            if (!part.renameTo(target)) throw IOException("not renamed")
        } catch (_: Exception) {
            part.delete()
            unsaved += entry.copy(id = id)
            while (unsaved.size > KEPT) unsaved.removeAt(0)
            return
        }
        files().sortedByDescending { it.name.removePrefix(PREFIX).substringBefore('-').toLongOrNull() ?: 0 }.drop(KEPT).forEach { it.delete() }
    }

    private fun replace(old: ProblemEntry, entry: ProblemEntry) {
        save(entry)
        unsaved.removeAll { it.id == old.id }
        File(folder, "$PREFIX${old.id}$SUFFIX").delete()
    }

    private fun write(entry: ProblemEntry): String = buildString {
        append("at=").append(entry.at).append("\nkind=").append(entry.kind).append("\nsource=").append(entry.source)
        append("\nversion=").append(entry.version).append("\ntimes=").append(entry.times)
        entry.engine?.let { append("\nengine=").append(it) }
        entry.facts.forEach { append("\nfact=").append(it) }
        append("\n\n").append(entry.detail)
    }

    private fun parse(file: File): ProblemEntry? {
        if (file.length() > MAX_FILE) return null
        val text = file.readText()
        val head = text.substringBefore("\n\n").lines().map { it.substringBefore('=') to it.substringAfter('=', "") }
        fun value(name: String) = head.firstOrNull { it.first == name }?.second
        return ProblemEntry(
            file.name.removePrefix(PREFIX).removeSuffix(SUFFIX), value("at")?.toLongOrNull() ?: return null,
            ProblemKind.entries.firstOrNull { it.name == value("kind") } ?: return null,
            value("source").orEmpty(), value("version").orEmpty(), value("engine"), value("times")?.toIntOrNull() ?: 1,
            head.filter { it.first == "fact" }.map { it.second }, text.substringAfter("\n\n", ""),
        )
    }

    private fun bounded(facts: List<String>): List<String> {
        var left = MAX_FACTS
        return facts.takeWhile { fact -> left -= fact.length + 1; left >= 0 }
    }

    private fun String.oneLine() = replace('\n', ' ').replace('\r', ' ').trim()

    companion object {
        const val KEPT = 40
        internal const val MAX_DETAIL = 4_000
        internal const val MAX_FACTS = 8_000
        private const val MAX_FILE = 64_000L
        private const val REPEAT_WINDOW = 10 * 60_000L
        private const val PREFIX = "problem-"
        private const val SUFFIX = ".txt"
        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        /** Class names and frames of [error] and its causes. No message: one can quote a chat. */
        internal fun factsOf(error: Throwable): List<String> = buildList {
            causes(error).forEachIndexed { index, cause ->
                add((if (index == 0) "" else "caused by ") + cause.javaClass.name)
                cause.stackTrace.take(if (index == 0) 40 else 12).forEach { add("at ${it.className}.${it.methodName}(${it.fileName ?: "?"}:${it.lineNumber})") }
            }
        }

        private fun messagesOf(error: Throwable): String =
            causes(error).joinToString("\n") { "${it.javaClass.name}: ${it.message.orEmpty()}" }

        private fun causes(error: Throwable): List<Throwable> {
            val seen = mutableListOf<Throwable>()
            var next: Throwable? = error
            while (next != null && seen.size < 5 && seen.none { it === next }) {
                seen += next
                next = next.cause
            }
            return seen
        }
    }
}
