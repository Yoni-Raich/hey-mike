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

package dev.androidagent.node.testkit

import dev.androidagent.node.ApprovalChoice

/**
 * A run of one chat, step by step, for [ScriptedNode.play]. A run that does not end with
 * [Builder.fail] or [Builder.limitReached] ends as completed.
 */
class ScriptedRun private constructor(
    /** The steps in the order they play. A node other than [ScriptedNode], such as a fake engine, plays them itself. */
    val steps: List<Step>,
) {
    /** One step of a run; [Builder] says what each one means. Times are milliseconds. */
    sealed interface Step {
        data class Thinking(val millis: Long) : Step
        data class Activity(val text: String, val millis: Long, val detail: String = "", val failed: Boolean = false) : Step
        data class Approval(val title: String, val command: String?, val choices: Set<ApprovalChoice>) : Step
        data class Question(val question: String, val options: List<String>) : Step
        data class Reply(val text: String, val chunks: Int) : Step
        data class Fail(val message: String) : Step
        data class LimitReached(val resetsAt: Long) : Step
    }

    companion object {
        fun build(block: Builder.() -> Unit): ScriptedRun = ScriptedRun(Builder().apply(block).steps.toList())
    }

    /** Steps in the order they play. [fail] and [limitReached] end the run, so nothing may follow them. */
    class Builder internal constructor() {
        internal val steps = mutableListOf<Step>()

        private fun add(step: Step) {
            val last = steps.lastOrNull()
            check(last !is Step.Fail && last !is Step.LimitReached) { "Nothing may follow fail or limitReached" }
            steps += step
        }

        /** The agent thinks for [millis]. */
        fun thinking(millis: Long = 0) {
            require(millis >= 0) { "millis must not be negative" }
            add(Step.Thinking(millis))
        }

        /** One activity message, then [millis] of work. [detail] is what the step worked on; a [failed] step does not end the run. */
        fun step(text: String, millis: Long = 0, detail: String = "", failed: Boolean = false) {
            require(millis >= 0) { "millis must not be negative" }
            add(Step.Activity(text, millis, detail, failed))
        }

        /** Wait for the user to answer an approval. A DENY ends the run. */
        fun approval(title: String, command: String?, choices: Set<ApprovalChoice> = setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY)) {
            require(choices.isNotEmpty()) { "An approval offers at least one choice" }
            add(Step.Approval(title, command, choices))
        }

        /** Wait for the user to answer a question. */
        fun question(question: String, options: List<String> = emptyList()) {
            add(Step.Question(question, options))
        }

        /** An assistant message, streamed in [chunks] parts of nearly equal length. */
        fun reply(text: String, chunks: Int = 1) {
            require(chunks >= 1 && chunks <= maxOf(1, text.length)) { "chunks must be between 1 and the text's length" }
            add(Step.Reply(text, chunks))
        }

        /** The run fails with [message]. */
        fun fail(message: String) {
            add(Step.Fail(message))
        }

        /** The run stops at a usage limit that resets at [resetsAt], epoch milliseconds. */
        fun limitReached(resetsAt: Long) {
            add(Step.LimitReached(resetsAt))
        }
    }
}
