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

package dev.androidagent.core

/**
 * What keeps saved rules from running on this device now, in words, by the part that failed.
 *
 * A rule that cannot run looks the same as one whose moment has not come. The host reports each
 * failure here and clears it when the same part works again, so a screen or Mike can say it.
 */
class AutomationTroubles(
    /** Told once when a part starts to fail, not at each new try. */
    private val onError: (source: String, error: Throwable) -> Unit = { _, _ -> },
) {
    enum class Part(val source: String, val line: String) {
        ALARM("rule alarm", "The phone refused the alarm, so rules with a time may not run."),
        PLACES("rule places", "The phone refused location updates, so rules about places do not run now."),
        SIGNALS("rule signals", "Mike could not listen for charging, screen, Wi-Fi or Bluetooth changes, so rules that wait for them may not run."),
        RULES("rule check", "The last check of the rules failed, so a rule may have missed its moment."),
    }

    private val failing = linkedSetOf<Part>()

    fun report(part: Part, error: Throwable?) {
        val started = synchronized(failing) {
            if (error == null) { failing.remove(part); false } else failing.add(part)
        }
        if (started && error != null) runCatching { onError(part.source, error) }
    }

    fun lines(): List<String> = synchronized(failing) { failing.sorted().map { it.line } }
}

/**
 * The latest thing that came of one rule: it is running (or waiting for the phone), it ran, a step
 * stopped it, or its own limits held it back. [text] is a sentence without the rule's name.
 */
data class AutomationLastOutcome(val at: Long, val state: State, val text: String) {
    enum class State(val wire: String) { RUNNING("running"), RAN("ran"), STOPPED("stopped"), HELD("held") }

    companion object {
        fun running(at: Long) = AutomationLastOutcome(at, State.RUNNING, "It is running, or waiting for a chat to finish with the phone.")

        fun of(at: Long, report: AutomationRunReport) = if (report.ok) {
            AutomationLastOutcome(at, State.RAN, "Every action ran.")
        } else {
            AutomationLastOutcome(at, State.STOPPED, report.message?.trim()?.takeIf { it.isNotEmpty() } ?: "A step failed.")
        }

        /**
         * A rule held back by itself, or null when there is nothing to say: another event was not
         * meant for it. A condition that did not hold is only news to the person who asked.
         */
        fun of(at: Long, skipped: AutomationEvaluator.Outcome.Skipped, asked: Boolean): AutomationLastOutcome? = when (skipped.reason) {
            AutomationEvaluator.Skip.TRIGGER, AutomationEvaluator.Skip.DISABLED -> null
            AutomationEvaluator.Skip.CONDITION -> if (asked) AutomationLastOutcome(at, State.HELD, skipped.detail) else null
            else -> AutomationLastOutcome(at, State.HELD, skipped.detail)
        }
    }
}

/** What came of asking for one rule now, as one sentence for the person who asked. */
object AutomationRunWords {
    fun ran(name: String, report: AutomationRunReport): String = when {
        report.ok -> "\"$name\" ran"
        else -> "\"$name\" stopped: " + (report.message?.trim()?.takeIf { it.isNotEmpty() } ?: "a step failed.")
    }

    fun skipped(name: String, outcome: AutomationEvaluator.Outcome.Skipped): String = "\"$name\" did not run. ${outcome.detail}"

    fun gone(name: String): String = "\"$name\" did not run. This rule no longer exists."

    fun failed(name: String): String = "\"$name\" could not run because of an error in Mike. Try again."
}
