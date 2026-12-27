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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.PrintStream
import java.util.logging.FileHandler
import java.util.logging.Formatter
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

/**
 * The log (ruling 18, facts §9): `java.util.logging` to `<logs>/mike-<n>.log`, 2 MB × 5 files, UTF-8, every
 * record through [Redactor]. While installed, the root logger has only this handler (the JDK's console
 * handler would print records unredacted), and `System.out` / `System.err` are loggers `stdout` / `stderr`.
 *
 * All state is guarded by [lock]. JUL's own shutdown hook resets the loggers at JVM exit, so a record logged
 * after that hook ran (in another shutdown hook) is dropped; [Lifecycle.stop] runs its steps before exit.
 */
object MikeLog {
    internal const val LIMIT_BYTES = 2_000_000
    internal const val FILE_COUNT = 5

    private val lock = Any()
    private var handler: FileHandler? = null
    private var folder: File? = null
    private var savedRootHandlers: List<Handler> = emptyList()
    private var savedRootLevel: Level? = null
    private var originalOut: PrintStream? = null
    private var originalErr: PrintStream? = null
    private var outLines: LineLogStream? = null
    private var errLines: LineLogStream? = null

    /** Sends java.util.logging to <logs>/mike-%g.log (2_000_000 bytes x 5, UTF-8, appending) through [Redactor]; System.out and System.err become loggers "stdout"/"stderr". Idempotent; a second call with another folder moves the log there. */
    fun install(logs: File, level: Level = Level.INFO): Unit = synchronized(lock) {
        val dir = logs.absoluteFile
        val root = Logger.getLogger("")
        val current = handler
        if (current != null && dir == folder) {
            current.level = level
            root.level = level
            return
        }
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Could not make the log folder")
        // The new file opens before the old one closes: a move that fails keeps the old log.
        val next = FileHandler(pattern(dir), LIMIT_BYTES, FILE_COUNT, true).apply {
            encoding = "UTF-8"
            formatter = RedactingFormatter()
            this.level = level
        }
        if (current != null) {
            root.removeHandler(current)
            current.close()
        } else {
            savedRootLevel = root.level
            savedRootHandlers = root.handlers.toList()
            savedRootHandlers.forEach(root::removeHandler)
        }
        root.addHandler(next)
        root.level = level
        handler = next
        folder = dir
        if (originalOut == null) {
            val out = System.out
            val err = System.err
            val o = LineLogStream("stdout", Level.INFO, err)
            val e = LineLogStream("stderr", Level.WARNING, err)
            originalOut = out
            originalErr = err
            outLines = o
            errLines = e
            System.setOut(PrintStream(o, true, Charsets.UTF_8))
            System.setErr(PrintStream(e, true, Charsets.UTF_8))
        }
    }

    fun logger(name: String): Logger = Logger.getLogger(name)

    fun flush() {
        synchronized(lock) { handler }?.flush()
    }

    /** For tests: undo install, restore System.out and System.err. */
    fun uninstall(): Unit = synchronized(lock) {
        val out = originalOut
        val err = originalErr
        if (out != null && err != null) {
            System.out.flush()
            System.err.flush()
            System.setOut(out)
            System.setErr(err)
        }
        // Their last partial lines are logged before the handler goes.
        outLines?.drain()
        errLines?.drain()
        val root = Logger.getLogger("")
        handler?.let {
            root.removeHandler(it)
            it.close()
        }
        if (handler != null) {
            savedRootHandlers.forEach(root::addHandler)
            root.level = savedRootLevel
        }
        handler = null
        folder = null
        savedRootHandlers = emptyList()
        savedRootLevel = null
        originalOut = null
        originalErr = null
        outLines = null
        errLines = null
    }

    /** `FileHandler` reads `%` in its pattern, so a `%` in the folder's own path is written `%%`. */
    internal fun pattern(dir: File): String = dir.path.replace("%", "%%") + File.separator + "mike-%g.log"
}

/** `<ISO instant> <LEVEL> <logger>: <message>`, then a throwable's class, message and stack; all redacted. */
internal class RedactingFormatter : Formatter() {
    private val newline = System.lineSeparator()

    override fun format(record: LogRecord): String {
        val head = "${record.instant} ${record.level.name}"
        val redacted = try {
            val sb = StringBuilder().append(head).append(' ').append(record.loggerName ?: "").append(": ")
                .append(formatMessage(record) ?: "")
            record.thrown?.let { sb.append(newline).append(it.stackTraceToString().trimEnd()) }
            Redactor.redactOrNull(sb.toString())
        } catch (_: Throwable) {
            null
        }
        // Neither the logger name nor any part of the message is safe to show if redaction failed.
        return (redacted ?: "$head <unredactable record>") + newline
    }
}

/**
 * The bytes of `System.out` or `System.err`, logged one line at a time. A line is logged only at its `\n`
 * (or when it passes [MAX_LINE] bytes), never at a flush: `PrintStream` flushes after every `print`, and a
 * secret printed in pieces must reach the redactor whole. A write made while this thread is already logging
 * (a handler reporting its own error to `System.err`) goes, redacted, to [fallback] instead of looping.
 */
internal class LineLogStream(
    private val loggerName: String,
    private val level: Level,
    private val fallback: PrintStream,
) : OutputStream() {
    private val buffer = ByteArrayOutputStream()   // guarded by this

    override fun write(b: Int) {
        val line = synchronized(this) {
            if (b == '\n'.code) take() else {
                buffer.write(b)
                if (buffer.size() >= MAX_LINE) take() else null
            }
        }
        line?.let(::emit)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        val lines = ArrayList<String>(1)
        synchronized(this) {
            for (i in off until off + len) {
                if (b[i] == '\n'.code.toByte()) {
                    lines += take()
                } else {
                    buffer.write(b[i].toInt())
                    if (buffer.size() >= MAX_LINE) lines += take()
                }
            }
        }
        lines.forEach(::emit)
    }

    /** Logs a last partial line; for [MikeLog.uninstall]. */
    fun drain() {
        val line = synchronized(this) { if (buffer.size() > 0) take() else null }
        line?.let(::emit)
    }

    private fun take(): String {
        val text = buffer.toString(Charsets.UTF_8).removeSuffix("\r")
        buffer.reset()
        return text
    }

    private fun emit(line: String) {
        if (inside.get()) {
            fallback.println(Redactor.redact(line))
            return
        }
        inside.set(true)
        try {
            Logger.getLogger(loggerName).log(level, line)
        } finally {
            inside.set(false)
        }
    }

    companion object {
        const val MAX_LINE = 256 * 1024
        private val inside = ThreadLocal.withInitial { false }
    }
}
