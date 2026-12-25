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

/** What went wrong, as far as the user needs to know it. Stored by name: do not rename one. */
enum class ProblemKind {
    CRASH, NATIVE_CRASH, NOT_RESPONDING, LOW_MEMORY, SYSTEM_STOP,
    SIGN_IN, LIMIT, MODEL, NETWORK, ENGINE_MISSING, ENGINE,
    TOOL, STORAGE, SYNC, CHILD, BACKGROUND, RUN,
}

/**
 * One problem in the words both apps show. [title] says what failed, [done] what Mike did about it and
 * [next] what the user can do. [said] is the engine's own sentence when it is readable and adds something.
 * [detail] is the raw text without its secrets: it is shown and copied only when the user asks for it.
 */
data class Problem(
    val kind: ProblemKind,
    val title: String,
    val done: String,
    val next: String,
    val said: String? = null,
    val detail: String = "",
)

/** The one place that turns a failure into words. */
object Problems {
    /**
     * The failure [raw] of a run on [engine] (its name as the user knows it). [kind] is what the caller
     * already knows; the text is read only when it is null. [uncertain]: the last step may have happened.
     */
    fun ofRun(raw: String, engine: String? = null, kind: ProblemKind? = null, uncertain: Boolean = false): Problem {
        val known = kind ?: kindOf(raw)
        val words = words(known, engine)
        return Problem(
            kind = known,
            title = words.title,
            done = if (uncertain) UNCERTAIN else words.done,
            next = if (uncertain && known in SENT_AGAIN) CHECK_FIRST else words.next,
            said = if (known in SPOKEN) sentenceIn(raw) else null,
            detail = Redactor.redact(raw.trim()),
        )
    }

    /** The words for a [kind] with no text of its own, as the Problems page lists it. */
    fun of(kind: ProblemKind, engine: String? = null): Problem =
        words(kind, engine).let { Problem(kind, it.title, it.done, it.next) }

    /** What [raw] describes. Whole phrases only: a word such as "limit" or "file" alone decides nothing. */
    fun kindOf(raw: String): ProblemKind {
        val text = raw.take(READ).lowercase()
        return RULES.firstOrNull { (_, pattern) -> pattern.containsMatchIn(text) }?.first ?: ProblemKind.RUN
    }

    /**
     * One readable sentence from [raw], or null. The `message` of a JSON error counts; the rest of the JSON,
     * a stack trace, an exception's class name and the end of a process ("exited with code 137") never do.
     */
    fun sentenceIn(raw: String): String? {
        val inner = jsonMessage(raw.take(READ))
        val text = (inner ?: raw.take(READ)).trim().lineSequence().firstOrNull().orEmpty().trim()
            .replace(CLASS_PREFIX, "").replace(SPACES, " ")
        if (text.length < 4 || text.any { it == '{' || it == '}' || it == '<' || it == '>' }) return null
        if (STACK_FRAME.containsMatchIn(text) || PROCESS.containsMatchIn(text) || text.none { it.isLetter() }) return null
        val clean = Redactor.redact(text)
        if (clean.length <= SENTENCE) return clean
        return clean.take(SENTENCE).substringBeforeLast(' ') + "…"
    }

    /** The value of the last `"message"` field, also when the JSON sits inside a JSON string. Null when there is none. */
    private fun jsonMessage(raw: String): String? {
        val field = MESSAGE_FIELD.findAll(raw).lastOrNull() ?: return null
        val escaped = field.groupValues[1].isNotEmpty()
        val out = StringBuilder()
        var i = field.range.last + 1
        while (i < raw.length && out.length < 2 * SENTENCE) {
            val c = raw[i]
            if (c == '"') break
            if (c != '\\') { out.append(c); i++; continue }
            var end = i
            while (end < raw.length && raw[end] == '\\') end++
            val quote = end < raw.length && raw[end] == '"'
            // In plain JSON one backslash keeps the quote inside the value; one level deeper it ends it.
            if (quote && escaped && end - i == 1) break
            if (quote) out.append('"') else out.append(if (end < raw.length && raw[end] == 'n') ' ' else '\\')
            i = if (quote || (end < raw.length && raw[end] == 'n')) end + 1 else end
        }
        return out.toString()
    }

    private class Words(val title: String, val done: String, val next: String)

    private fun words(kind: ProblemKind, engine: String?): Words {
        val name = engine?.takeIf { it.isNotBlank() }
        val it = name ?: "The AI service"
        return when (kind) {
            ProblemKind.CRASH -> Words("Mike closed after an error", SAVED, "Open the chat and check its last step. If it happens again, share the report.")
            ProblemKind.NATIVE_CRASH -> Words("Mike closed after an error in a built-in part", SAVED, "Open the chat and check its last step. If it happens again, share the report.")
            ProblemKind.NOT_RESPONDING -> Words("Mike stopped responding", "The system closed it. $SAVED", "Open the chat and check its last step. If it happens again, share the report.")
            ProblemKind.LOW_MEMORY -> Words("The system closed Mike to free memory", SAVED, "Close other heavy apps, then continue the chat.")
            ProblemKind.SYSTEM_STOP -> Words("The system closed Mike while it was working", SAVED, "Open the chat and check its last step.")
            ProblemKind.SIGN_IN -> Words("$it needs you to sign in again", STOPPED, "Open Settings, sign in to ${name ?: "the service"}, then send the message again.")
            ProblemKind.LIMIT -> Words("$it reached its usage limit", STOPPED, "Wait until the limit resets, or choose another account or model.")
            ProblemKind.MODEL -> Words("$it does not accept this model", STOPPED, "Choose another model, then send the message again.")
            ProblemKind.NETWORK -> Words("Mike lost the connection to ${name ?: "the service"}", STOPPED, "Check the internet connection, then send the message again.")
            ProblemKind.ENGINE_MISSING -> Words("$it is not ready on this device", "The run did not start.", "Open Settings and set up ${name ?: "the service"}.")
            ProblemKind.ENGINE -> Words("$it stopped working", STOPPED, "Send the message again. Mike starts ${name ?: "it"} anew.")
            ProblemKind.TOOL -> Words("A step on this device failed", "Mike did not repeat it.", "Check the last step, then tell Mike how to go on.")
            ProblemKind.STORAGE -> Words("Mike could not save to this device", "The newest messages may be missing from this chat.", "Free some space on the device, then try again.")
            ProblemKind.SYNC -> Words("Chats did not sync with a linked device", "Mike keeps the changes here and tries again.", "Check that both devices are on and connected.")
            ProblemKind.CHILD -> Words("A subagent's run failed", "The main chat keeps what the subagent finished.", "Open the subagent's chat, or ask Mike to try again.")
            ProblemKind.BACKGROUND -> Words("Something Mike does in the background failed", "Your chats are not affected.", "If it happens again, share the report.")
            ProblemKind.RUN -> Words(if (name == null) "The run failed" else "$name could not finish", STOPPED, "Send the message again. If it keeps failing, try another model.")
        }
    }

    private const val STOPPED = "The run stopped. What was already done stays done."
    private const val UNCERTAIN = "The run ended before Mike could confirm the last step, so it may have happened."
    private const val CHECK_FIRST = "Check what was done. Then send the message again only if it is still needed."

    /** Kinds whose next step is to send the message again, which an unconfirmed step makes a risk. */
    private val SENT_AGAIN = setOf(ProblemKind.RUN, ProblemKind.ENGINE)
    private const val SAVED = "Your chats are saved. A step that was running may be unfinished."
    private const val SENTENCE = 200

    /** An error text longer than this holds a log or a page; its start says what failed. */
    private const val READ = 20_000

    /** Kinds whose fixed words do not say enough, so the engine's own sentence is shown too. */
    private val SPOKEN = setOf(ProblemKind.RUN, ProblemKind.MODEL, ProblemKind.ENGINE, ProblemKind.ENGINE_MISSING, ProblemKind.TOOL)

    private val MESSAGE_FIELD = Regex("(\\\\?)\"message\\\\?\"\\s*:\\s*\\\\?\"")
    private val CLASS_PREFIX = Regex("^(?:[a-z][A-Za-z0-9_]*\\.)*[A-Z][A-Za-z0-9_]*(?:Exception|Error):\\s*")
    private val STACK_FRAME = Regex("\\bat [A-Za-z0-9_.$]+\\(")
    private val PROCESS = Regex("\\bexit(?:ed)?(?: with)?(?: code| status)?\\s*[=:]?\\s*-?\\d+|\\bsig(?:kill|sys|segv|abrt|term)\\b|app-server", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("\\s+")

    /** In order: a limit or a sign-in error often also names a status code or a lost connection. */
    private val RULES: List<Pair<ProblemKind, Regex>> = listOf(
        ProblemKind.LIMIT to Regex("usage limit|usage_limit|rate.?limit|quota (?:exceeded|exhausted)|insufficient_quota|too many requests|\\b429\\b|hit your (?:\\w+ )?limit|out of (?:credits|usage)|credit balance is too low"),
        ProblemKind.STORAGE to Regex("enospc|no space left|disk (?:is )?full|sqlite_full|database or disk is full|not enough (?:free )?space|read-only file system|could not save all of this chat"),
        ProblemKind.SIGN_IN to Regex("sign.?in (?:has )?(?:expired|required|again)|not signed in|not logged in|please (?:run /login|log in|sign in)|log ?in (?:again|required|expired)|token (?:has )?expired|invalid_grant|invalid (?:api key|credentials|bearer|authentication)|unauthori[sz]ed|authentication_error|authentication failed|\\b401\\b|refresh token"),
        ProblemKind.MODEL to Regex("model[^.\\n]{0,80}(?:not supported|not found|does not exist|not available|no access|unavailable)|unknown model|invalid model|model_not_found|unsupported model"),
        ProblemKind.ENGINE_MISSING to Regex("not installed|command not found|could not find (?:codex|claude)|(?:codex|claude)[^.\\n]{0,40}(?:not found|is missing)|runtime is not ready|prepare the runtime|no such file or directory"),
        ProblemKind.NETWORK to Regex("network|unknown host|unable to resolve|failed to resolve|getaddrinfo|dns|econn|enotfound|timed? ?out|connection (?:was )?(?:lost|reset|refused|closed|aborted|failed)|disconnected|lost (?:the )?connection|error sending request|stream closed|broken pipe|offline|no route to host|failed to connect|could not connect|ssl|certificate|\\b50[234]\\b|overloaded"),
        ProblemKind.ENGINE to Regex("app-server|process (?:exited|ended|died|stopped)|exited with|exit code|(?:codex|claude) (?:exited|ended|stopped|closed|crashed)|sigkill|sigsys|killed"),
    )
}
