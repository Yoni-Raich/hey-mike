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

import dev.androidagent.problems.Redactor
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A diagnostics bundle the user asked for (Settings → Advanced, ruling 18): the log files, redacted again with
 * the profile path replaced by `~`, and an `about.txt` made the same way. Nothing else: not the lock files
 * `FileHandler` leaves beside the logs, not any other file of the folder.
 */
class DiagnosticsBundle(
    private val logs: File, private val out: File, private val userHome: String,
    private val about: () -> List<String>, private val clock: () -> Long, private val zone: ZoneId,
) {
    /** <out>/mike-diagnostics-<yyyyMMdd-HHmmss>.zip holding logs/<each mike-*.log> through redactForSharing, and about.txt. Nothing else. */
    fun write(): File {
        val stamp = STAMP.format(Instant.ofEpochMilli(clock()).atZone(zone))
        if (!out.isDirectory && !out.mkdirs()) throw IOException("Could not make the diagnostics folder")
        val target = File(out, "mike-diagnostics-$stamp.zip")
        val part = File(out, target.name + ".part")
        val logFiles = logs.listFiles { f -> f.isFile && LOG_NAME.matches(f.name) }.orEmpty().sortedBy { it.name }
        try {
            ZipOutputStream(part.outputStream().buffered()).use { zip ->
                for (f in logFiles) {
                    // A file that vanished between the listing and the read (a roll) is skipped.
                    val text = try { f.readBytes().toString(Charsets.UTF_8) } catch (_: IOException) { null }
                    if (text != null) {
                        zip.putNextEntry(ZipEntry("logs/${f.name}"))
                        zip.write(Redactor.redactForSharing(text, userHome).toByteArray(Charsets.UTF_8))
                        zip.closeEntry()
                    }
                }
                zip.putNextEntry(ZipEntry("about.txt"))
                val lines = about().joinToString("\n", postfix = "\n")
                zip.write(Redactor.redactForSharing(lines, userHome).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (t: Throwable) {
            part.delete()
            throw t
        }
        return target
    }

    private companion object {
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
        val LOG_NAME = Regex("""mike-.*\.log""")
    }
}
