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

/**
 * The words the phone and the desktop put on the same moments of a chat. A word that belongs to one app
 * alone (a key hint, a phone permission) stays in that app.
 */
object ChatWords {
    const val STARTING = "Starting…"
    const val THINKING = "Thinking…"
    const val WRITING = "Writing…"
    const val WORKING = "Working…"
    const val STOPPING = "Stopping…"

    /** On a run whose call waits for another chat's screen. The agent names this button too. */
    const val USE_SCREEN = "Use screen here"

    /** Who has the screen. The name is last, so a long one is cut and the sentence is not. */
    fun screenUsedBy(title: String?): String =
        title?.trim()?.takeIf { it.isNotEmpty() }?.let { "In use by \u2068$it\u2069" } ?: "In use by another task"

    /** Over a question of the run. */
    const val ASKING = "Mike is asking"
    const val SKIP = "Skip"

    /** Puts the message of a failed run back into the composer; it never sends by itself. */
    const val USE_AGAIN = "Edit and send again"
    /** For a voice message: there are no words to edit. */
    const val SEND_AGAIN = "Send again"

    /** On an earlier message of the user's: it goes back into the composer, and sending replaces it and what followed. */
    const val EDIT_EARLIER = "Edit and run again"
    const val EDITING = "Editing an earlier message"
    const val EDITING_NOTE = "Sending deletes everything after it. What Mike already did stays done."
    const val CANCEL_EDITING = "Cancel editing"

    /** Why an earlier message cannot be changed now. */
    const val EDIT_WHILE_COMPACTING = "Wait for compaction to finish first."
    const val EDIT_WHILE_WORKING = "Mike is working in this chat. Stop it first, or continue in a new chat."
    const val EDIT_WHILE_QUEUED = "Remove the queued messages of this chat first."
    const val EDIT_WHILE_LIMITED = "This chat waits for its usage limit. Cancel the wait first."
    const val EDIT_WHILE_SUBAGENTS = "Stop this chat's subagents first."

    /** On any message: the chat up to there goes on in a new one. */
    const val CONTINUE_FROM = "Continue in a new chat"
    fun continuedFrom(title: String): String = "Continued from “$title”. The first chat stays as it was."
    /** Files too large to copy into the new chat. */
    fun leftOut(files: List<String>): String = "Too large to copy here: ${named(files)}."
    /** Files of the message that waits in the new chat, which are not there any more. */
    fun filesGone(files: List<String>): String = "Not found any more: ${named(files)}."
    private fun named(files: List<String>): String =
        files.take(3).joinToString(", ") + (if (files.size > 3) " and ${files.size - 3} more" else "")

    const val DETAILS = "Details"
    const val HIDE_DETAILS = "Hide details"
    const val COPY_DETAILS = "Copy details"

    /** Under a question that typed text answers. */
    fun answerHint(options: Int): String = if (options == 0) "Type your answer below" else "Or type your own answer below"
}

/** How long a run goes, as it counts: "3:12", "1:03:12". */
fun runClock(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    val rest = "${(seconds / 60 % 60).toString().padStart(if (seconds >= 3600) 2 else 1, '0')}:${(seconds % 60).toString().padStart(2, '0')}"
    return if (seconds >= 3600) "${seconds / 3600}:$rest" else rest
}

/** Where a run stands, as far as its line needs to know. */
enum class RunMoment { STARTING, WORKING, STOPPING }

/**
 * The one line under the last message while a run goes. [status] is what the coordinator says: a tool by its
 * name ("read ui"), an engine's step by its title ("Run command"), or a sentence of its own. [writing]: the
 * reply is being written right above the line.
 */
fun runLine(moment: RunMoment, status: String, writing: Boolean = false): String {
    val said = status.trim()
    val label = runStatusLabel(said)
    return when {
        moment == RunMoment.STARTING -> ChatWords.STARTING
        moment == RunMoment.STOPPING -> ChatWords.STOPPING
        said.isEmpty() || said == "Ready" || said == "Working" || said == "Thinking" ->
            if (writing) ChatWords.WRITING else if (said == "Working") ChatWords.WORKING else ChatWords.THINKING
        // A tool or a card that waits says more than the text above it.
        writing && label == said && !said.startsWith("Waiting") -> ChatWords.WRITING
        else -> label
    }
}

/**
 * The composer's text after [ChatWords.USE_AGAIN]: [text], after whatever is typed there already. What the
 * person typed is never replaced, and pressing twice adds nothing.
 */
fun intoDraft(draft: String, text: String): String = when {
    draft.isBlank() -> text
    text in draft -> draft
    else -> draft.trimEnd() + "\n\n" + text
}

private val TOOL_ACTIONS = mapOf(
    // tool name to (done, in progress)
    "tap" to ("Tapped" to "Tapping"),
    "tap_node" to ("Tapped" to "Tapping"),
    "swipe" to ("Swiped" to "Swiping"),
    "scroll_node" to ("Scrolled" to "Scrolling"),
    "type_text" to ("Typed text" to "Typing"),
    "set_text" to ("Typed text" to "Typing"),
    "key" to ("Pressed a key" to "Pressing a key"),
    "read_ui" to ("Read the screen" to "Reading the screen"),
    "screenshot" to ("Looked at the screen" to "Looking at the screen"),
    "open_app" to ("Opened an app" to "Opening an app"),
    "open_intent" to ("Opened a link" to "Opening a link"),
    "resolve_intent" to ("Found the right app" to "Finding the right app"),
    "wait_for_change" to ("Waited for the screen" to "Waiting for the screen"),
    "act_and_observe" to ("Acted on the screen" to "Working on the screen"),
    "shell" to ("Ran a command" to "Running a command"),
    "copy_file" to ("Copied a file" to "Copying a file"),
    "install_apk" to ("Installed an app" to "Installing an app"),
    "device_status" to ("Checked the phone" to "Checking the phone"),
    "run_workflow" to ("Ran a workflow" to "Running a workflow"),
    "workflow_runner" to ("Ran a workflow" to "Running a workflow"),
    "act_plan" to ("Ran a sequence" to "Working through a sequence"),
    "jev" to ("Asked Jev" to "Working with Jev"),
    "ask_user" to ("Asked you" to "Waiting for your answer"),
    "show_ui" to ("Showed a panel" to "Showing a panel"),
    "show_media" to ("Showed a file" to "Showing a file"),
    "set_chat_title" to ("Named the chat" to "Naming the chat"),
    "session_agents" to ("Worked with subagents" to "Working with subagents"),
    "user_memory" to ("Used its memory" to "Using its memory"),
    "system_controls" to ("Used the phone's controls" to "Using the phone's controls"),
    "connected_apps" to ("Checked the connected apps" to "Checking the connected apps"),
    "account_read" to ("Read from a connected app" to "Reading from a connected app"),
)

/** "read_ui" as a finished step: "Read the screen". Unknown tools read as their name. */
fun toolStepLabel(name: String): String =
    TOOL_ACTIONS[toolKey(name)]?.first ?: plainName(name)

/**
 * A run's status in words. The coordinator reports a tool by its name ("read ui") and an engine's step by
 * its title ("Command execution"); anything else it reports is already a sentence.
 */
fun runStatusLabel(status: String): String {
    val said = status.trim()
    TOOL_ACTIONS[toolKey(said)]?.let { return it.second }
    // A tool the table does not know: names are lower case, sentences are not.
    if (TOOL_NAME.matches(said)) return "Using ${said.replace('_', ' ')}"
    val step = activityStep("", said, "streaming", live = true)
    return if (step.kind == ActivityKind.OTHER || step.kind == ActivityKind.THINKING) said else step.label
}

/** A stored step of one of Mike's own tools, saved as "name: result": its name, or null for a text that is a sentence. */
fun storedToolName(text: String): String? = STORED_TOOL.find(text)?.groupValues?.get(1)

private val TOOL_NAME = Regex("[a-z][a-z0-9]*(?:[ _][a-z0-9]+)*")
private val STORED_TOOL = Regex("^([a-z][a-z0-9]*(?:_[a-z0-9]+)*):(?:\\s|$)")

/** The key of a tool in the tables above, from its name or from the coordinator's "read ui". */
fun toolKey(name: String): String = name.trim().lowercase().replace(' ', '_')

private fun plainName(name: String): String =
    name.trim().replace('_', ' ').replaceFirstChar { it.uppercase() }.ifEmpty { "Device action" }
