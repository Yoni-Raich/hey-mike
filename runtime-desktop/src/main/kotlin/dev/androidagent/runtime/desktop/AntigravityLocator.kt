/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package dev.androidagent.runtime.desktop

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

/** Discovered Antigravity CLI executable and reported version. */
data class AntigravityInstall(val executable: File, val version: String)

/**
 * Locates the user's installed `agy` CLI without installing or modifying it.
 *
 * On Windows only real `.exe` binaries are accepted (never `.cmd`, `.bat`, or `.ps1` shims).
 */
class AntigravityLocator(
    private val env: () -> Map<String, String> = System::getenv,
    private val windows: Boolean = EngineProcesses.isWindows,
    private val version: (File) -> String? = { executable -> readVersion(executable, env()) },
) {
    fun candidates(): List<File> {
        val environment = env()
        val found = if (windows) windowsCandidates(environment) else otherCandidates(environment)
        val seen = HashSet<String>()
        val result = ArrayList<File>()
        for (candidate in found) {
            val real = realProgram(candidate) ?: continue
            val key = if (windows) real.toString().lowercase(Locale.ROOT) else real.toString()
            if (seen.add(key)) result += real.toFile()
        }
        return result
    }

    fun locate(): AntigravityInstall? {
        for (candidate in candidates()) {
            val read = versionOf(candidate) ?: continue
            return AntigravityInstall(candidate, read)
        }
        return null
    }

    fun versionOf(executable: File): String? = runCatching { version(executable) }.getOrNull()

    private fun windowsCandidates(environment: Map<String, String>): List<File> = buildList {
        for (folder in pathFolders(environment, ';')) {
            val exe = File(folder, "agy.exe")
            if (exe.isFile) add(exe)
        }
        value(environment, "LOCALAPPDATA")?.let { add(File(File(File(it, "agy"), "bin"), "agy.exe")) }
        value(environment, "USERPROFILE")?.let { add(File(File(File(it, ".local"), "bin"), "agy.exe")) }
    }

    private fun otherCandidates(environment: Map<String, String>): List<File> = buildList {
        for (folder in pathFolders(environment, ':')) add(File(folder, "agy"))
        value(environment, "HOME")?.let { add(File(File(File(it, ".local"), "bin"), "agy")) }
    }

    private fun realProgram(candidate: File): Path? {
        if (!candidate.isAbsolute) return null
        val real = try {
            candidate.toPath().toRealPath()
        } catch (_: Exception) {
            return null
        }
        if (!Files.isRegularFile(real)) return null
        return if (windows) {
            real.fileName.toString().lowercase(Locale.ROOT).takeIf { it.endsWith(".exe") }?.let { real }
        } else {
            real.takeIf { Files.isExecutable(it) }
        }
    }

    private fun pathFolders(environment: Map<String, String>, separator: Char): List<File> =
        value(environment, "PATH").orEmpty()
            .split(separator)
            .map { it.trim().removeSurrounding("\"") }
            .filter { it.isNotEmpty() }
            .map(::File)
            .filter { it.isAbsolute }

    companion object {
        private const val VERSION_LIMIT_MILLIS = 10_000L
        private val VERSION = Regex("[0-9]+\\.[0-9]+\\.[0-9]+")

        private fun value(environment: Map<String, String>, name: String): String? =
            (environment[name] ?: environment.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value)
                ?.takeIf { it.isNotBlank() }

        internal fun parseVersion(text: String): String? = VERSION.find(text)?.value

        internal fun readVersion(
            executable: File,
            inherited: Map<String, String>,
            command: (File) -> List<String> = { listOf(it.path, "--version") },
            limitMillis: Long = VERSION_LIMIT_MILLIS,
        ): String? {
            val process = EngineProcesses.start(
                command(executable),
                executable.absoluteFile.parentFile,
                inherited + ("NO_COLOR" to "1"),
            )
            val run = EngineProcesses.runToEnd(process, limitMillis) ?: return null
            if (run.exitCode != 0) return null
            return parseVersion(run.output) ?: run.output.trim().take(40).takeIf { it.isNotEmpty() }
        }
    }
}
