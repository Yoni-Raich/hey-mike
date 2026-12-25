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

package dev.androidagent.uilogic

/** What one step of an engine was doing. Each engine names its steps in English; the kind comes from that name. */
enum class ActivityKind { THINKING, COMMAND, READ, FILES, TOOL, SEARCH, OTHER }

/** [STOPPED] is a step that never reported an end because its run did. */
enum class StepState { RUNNING, DONE, FAILED, STOPPED }

data class ActivityStep(
    val id: String,
    val kind: ActivityKind,
    /** One line that says what happened: "Ran ls -la", not "Command execution". */
    val label: String,
    /** The full command, the changed paths, the reasoning summary. */
    val detail: String,
    val state: StepState,
)

/** The group's header: [failed] is kept apart so it can be shown in the error color. */
data class ActivityHeader(val text: String, val failed: String?) {
    val spoken: String get() = if (failed == null) text else "$text, $failed"
}

private const val LABEL_LIMIT = 160

private const val LOAD_SKILL = "Load skill"
private val FILE_SEARCHES = setOf("Find files", "Search files")

/**
 * One stored `remote_activity` row as a step, the same on the phone and on the
 * computer. [text] is "title\n\ndetail", and [live] says whether its run is
 * still going: a step left "streaming" by a run that ended was stopped, not
 * still running. An interrupted step was stopped too: nothing in it failed.
 */
fun activityStep(id: String, text: String, storedState: String, live: Boolean): ActivityStep {
    val title = text.substringBefore("\n\n").trim()
    val detail = text.substringAfter("\n\n", "").trim()
    val state = when (storedState.lowercase()) {
        "streaming" -> if (live) StepState.RUNNING else StepState.STOPPED
        "interrupted" -> StepState.STOPPED
        "failed", "error" -> StepState.FAILED
        else -> StepState.DONE
    }
    val kind = when {
        title == "Thinking" -> ActivityKind.THINKING
        // Codex names a command and an edit one way, Claude Code another.
        title == "Command execution" || title == "Run command" -> ActivityKind.COMMAND
        title == "Read file" -> ActivityKind.READ
        title == "File change" || title == "Edit file" || title == "Write file" -> ActivityKind.FILES
        title.startsWith("Tool: ") || title == LOAD_SKILL -> ActivityKind.TOOL
        title == "Web search" || title in FILE_SEARCHES -> ActivityKind.SEARCH
        else -> ActivityKind.OTHER
    }
    return ActivityStep(id, kind, stepLabel(kind, title, detail, state), detail, state)
}

private fun stepLabel(kind: ActivityKind, title: String, detail: String, state: StepState): String {
    fun by(done: String, running: String, failed: String, stopped: String = done) = when (state) {
        StepState.DONE -> done
        StepState.RUNNING -> running
        StepState.FAILED -> failed
        StepState.STOPPED -> stopped
    }
    return when (kind) {
        ActivityKind.THINKING -> by("Thought", "Thinking…", "Thinking stopped")
        ActivityKind.COMMAND -> {
            val command = shortCommand(commandOf(detail))
            if (command.isEmpty()) {
                by("Ran a command", "Running a command", "A command failed", "A command was stopped")
            } else {
                by("Ran $command", "Running $command", "Failed: $command", "Stopped: $command")
            }
        }
        ActivityKind.READ -> {
            val what = folderName(detail).ifEmpty { "a file" }
            by("Read $what", "Reading $what", "Could not read $what", "Stopped reading $what")
        }
        ActivityKind.FILES -> {
            val paths = detail.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val what = when (paths.size) {
                0 -> "files"
                1 -> folderName(paths[0])
                else -> "${paths.size} files"
            }
            by("Changed $what", "Changing $what", "Could not change $what", "Stopped changing $what")
        }
        ActivityKind.TOOL -> if (title == LOAD_SKILL) {
            val skill = if (detail.isEmpty()) "a skill" else "the $detail skill"
            by("Loaded $skill", "Loading $skill", "Could not load $skill", "Stopped loading $skill")
        } else {
            val tool = title.removePrefix("Tool: ").trim().ifEmpty { "a tool" }
            by("Used $tool", "Using $tool", "$tool failed", "Stopped using $tool")
        }
        ActivityKind.SEARCH -> {
            val query = detail.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            if (title in FILE_SEARCHES) {
                if (query.isEmpty()) {
                    by("Searched the files", "Searching the files", "The file search failed")
                } else {
                    by("Searched files for $query", "Searching files for $query", "The file search failed: $query", "Stopped searching files for $query")
                }
            } else if (query.isEmpty()) {
                by("Searched the web", "Searching the web", "The web search failed")
            } else {
                by("Searched for $query", "Searching for $query", "The web search failed: $query", "Stopped searching for $query")
            }
        }
        ActivityKind.OTHER -> {
            val name = title.ifEmpty { "Activity" }
            if (state == StepState.FAILED) "$name failed" else name
        }
    }
}

/** A command's text without the trailing "Exit code: N" line the engine adds once it ends. */
private fun commandOf(detail: String): String {
    val lines = detail.lines()
    val body = if (lines.lastOrNull()?.trim()?.startsWith("Exit code:") == true) lines.dropLast(1) else lines
    return body.joinToString("\n").trim()
}

// `bash -lc '...'`, `powershell.exe -NoProfile -Command "..."`, `cmd /c ...`:
// the shell an engine wraps a command in says nothing about what it did.
private val SHELL_WRAPPER = Regex(
    // The shell, with or without its folder (quoted, as Windows paths with spaces are) ...
    "^(?:\"[^\"]*[\\\\/]|\\S*[\\\\/])?(?:bash|zsh|sh|dash|powershell|pwsh|cmd)(?:\\.exe)?\"?\\s+" +
        // ... any switches before the one that carries the command ...
        "(?:-{1,2}[A-Za-z]+\\s+)*?" +
        // ... and that switch.
        "(?:-lc|-c|-Command|/c)\\s+",
    RegexOption.IGNORE_CASE,
)

/** The command as a person would name it: no shell wrapper, no quotes around it, one line. */
internal fun shortCommand(raw: String): String {
    val unwrapped = unquote(SHELL_WRAPPER.replaceFirst(raw.trim(), "")).trim()
    val lines = unwrapped.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val first = lines.firstOrNull()?.replace(Regex("\\s+"), " ").orEmpty()
    val capped = if (first.length > LABEL_LIMIT) first.take(LABEL_LIMIT - 1) + "…" else first
    return if (lines.size > 1 && !capped.endsWith("…")) "$capped …" else capped
}

private fun unquote(text: String): String {
    val t = text.trim()
    val quote = t.firstOrNull()
    return if (t.length >= 2 && (quote == '\'' || quote == '"') && t.last() == quote) t.substring(1, t.length - 1) else t
}

/**
 * What the collapsed group says. While it works it names the computer; when it
 * is done it counts what was done, so "Worked on Server · 4 commands" answers
 * the question the seven identical rows never did.
 */
fun activityHeader(steps: List<ActivityStep>, where: String?, live: Boolean): ActivityHeader {
    val at = where?.let { " on $it" }.orEmpty()
    if (live) return ActivityHeader("Working$at", null)
    val parts = listOfNotNull(
        counted(steps, ActivityKind.COMMAND, "command", "commands"),
        counted(steps, ActivityKind.FILES, "file change", "file changes"),
        counted(steps, ActivityKind.READ, "file read", "files read"),
        counted(steps, ActivityKind.TOOL, "tool call", "tool calls"),
        counted(steps, ActivityKind.SEARCH, "search", "searches"),
    )
    val text = when {
        parts.isNotEmpty() -> "Worked$at · ${parts.joinToString(", ")}"
        steps.all { it.kind == ActivityKind.THINKING } -> "Thought"
        else -> "Worked$at"
    }
    val failed = steps.count { it.state == StepState.FAILED }
    return ActivityHeader(text, if (failed > 0) "$failed failed" else null)
}

private fun counted(steps: List<ActivityStep>, kind: ActivityKind, one: String, many: String): String? {
    val n = steps.count { it.kind == kind }
    return if (n == 0) null else "$n ${if (n == 1) one else many}"
}
