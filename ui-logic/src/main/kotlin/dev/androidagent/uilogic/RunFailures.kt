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

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.FAILED_RUN
import dev.androidagent.core.FAILED_STEP
import dev.androidagent.core.VoiceNotes
import dev.androidagent.problems.ProblemKind
import dev.androidagent.problems.Problems
import java.time.ZoneId

/** The row that says why a run failed. */
val ChatMessage.isRunFailure: Boolean get() = role.equals("system", true) && state.equals(FAILED_RUN, true)

/** The row on a step that failed while its run went on. */
val ChatMessage.isStepFailure: Boolean get() = role.equals("system", true) && state.equals(FAILED_STEP, true)

/**
 * The failure the chat stands at now: the last one, when nothing was sent after it. It is shown in full,
 * and every older one as a single line. A usage limit has its own card, so it is never shown in full here.
 */
fun currentFailure(messages: List<ChatMessage>, running: Boolean): ChatMessage? {
    if (running) return null
    val last = messages.lastOrNull { it.isRunFailure || it.role.equals("user", true) } ?: return null
    return last.takeIf { it.isRunFailure && Problems.kindOf(it.text) != ProblemKind.LIMIT }
}

/** The text of the message whose run failed, to edit and send again. Null when it had files, which cannot be put back. */
fun failedPrompt(messages: List<ChatMessage>, failure: ChatMessage): String? =
    messages.takeWhile { it.id != failure.id }.lastOrNull { it.role.equals("user", true) }
        ?.takeIf { it.attachmentPaths.all(VoiceNotes::isRecording) }?.text?.takeIf { it.isNotBlank() }

/** The recording of the message whose run failed, when nothing in the chat says what is on it: only the recording can go again. */
fun failedRecording(messages: List<ChatMessage>, failure: ChatMessage): String? =
    messages.takeWhile { it.id != failure.id }.lastOrNull { it.role.equals("user", true) }
        ?.takeIf(VoiceNotes::wordless)?.let(VoiceNotes::of)

/**
 * What the banner over a chat says: one readable headline, what to do when Mike knows it, and the raw text.
 * A usage limit says only that and when it ends: the engine's own sentence is long and holds addresses.
 */
data class BannerText(
    val headline: String,
    val next: String?,
    val detail: String?,
    val canPrepare: Boolean,
    val limit: Boolean = false,
    /** When the usage comes back, in epoch millis, if the engine said it. */
    val resetsAt: Long? = null,
)

fun bannerText(raw: String, nowMillis: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): BannerText {
    val problem = Problems.ofRun(raw)
    if (problem.kind == ProblemKind.LIMIT) return BannerText(
        "Usage limit reached", "Choose another account or model, or try again later.", null, canPrepare = false,
        limit = true, resetsAt = limitResetIn(raw, nowMillis, zone),
    )
    val known = problem.kind != ProblemKind.RUN
    val said = Problems.sentenceIn(raw)
    val headline = said ?: if (known) problem.title else "Something in Mike did not work"
    return BannerText(
        headline = headline,
        next = problem.next.takeIf { known },
        detail = problem.detail.takeIf { it.isNotBlank() && it != headline },
        canPrepare = problem.kind in setOf(ProblemKind.NETWORK, ProblemKind.ENGINE, ProblemKind.ENGINE_MISSING),
    )
}
