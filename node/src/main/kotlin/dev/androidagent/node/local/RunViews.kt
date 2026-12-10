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

package dev.androidagent.node.local

import dev.androidagent.core.RunOutcome
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView

/** The chat's run while it is live (a stop not confirmed yet is still live); null otherwise. */
internal val ChatFacts.liveRun: RunState? get() = run?.takeIf { it.active }

/**
 * The last run seen since start-up that has ended, and has an outcome; null when none has, and
 * then `meta.lastResult` speaks for the chat. A state that never ran ("Ready") is not a run.
 */
internal val ChatFacts.endedRun: RunState?
    get() = if (liveRun != null) null else (outcome ?: run)?.takeIf { it.outcome != null }

/** The run's stage: a live run's, ERROR for a run that failed on its own, IDLE for anything else. */
internal val ChatFacts.stage: RunStage
    get() {
        liveRun?.let { return it.stage() }
        val ended = endedRun ?: return RunStage.IDLE
        // A run a usage limit ended is FAILED at stage IDLE: its limit stop speaks for it, and
        // once the stop is gone the chat is idle, not failed.
        return if (ended.phase == RunPhase.ERROR && ended.limit == null) RunStage.ERROR else RunStage.IDLE
    }

/** The cards that wait for the user: only those of a live run that is not stopping, as `RunState.interaction` reads them. */
internal val ChatFacts.waitingCards: Cards
    get() = if (liveRun != null && stage != RunStage.STOPPING) cards else Cards()

/** How the chat's last run ended: the run seen since start-up, or the saved result when none was; null while live. */
internal val ChatFacts.result: RunResult?
    get() {
        if (liveRun != null) return null
        endedRun?.outcome?.let { return it.toResult() }
        return meta.lastResult?.outcome?.toResult()
    }

/**
 * The chat's run as a UI sees it. [limitFailure] is the sentence of the usage limit the chat is
 * stopped at, from the limit's own code; without one the run's own words say why it failed.
 */
internal fun runViewOf(facts: ChatFacts, limitFailure: String?): RunView {
    val live = facts.liveRun
    val ended = facts.endedRun
    val saved = facts.meta.lastResult.takeIf { live == null && ended == null }
    val stage = facts.stage
    val cards = facts.waitingCards
    val result = facts.result
    return RunView(
        stage = stage,
        runId = live?.runId ?: ended?.runId ?: saved?.runId,
        // A live run's status is the node's own words; an ended run's may be an engine's error.
        status = live?.status ?: withoutPaths(ended?.status).orEmpty(),
        tool = live?.tool,
        startedAt = (live ?: ended)?.startedAt,
        delegated = live?.delegated == true,
        approval = cards.approval,
        question = cards.question,
        panel = cards.panel,
        result = result,
        stopConfirmed = when {
            live != null -> live.stopConfirmed.takeIf { stage == RunStage.STOPPING }
            // A run whose end is not known (a force stop, or an engine that died under it) was not confirmed stopped.
            ended != null -> if (result == RunResult.UNCERTAIN) false else if (ended.stopped) ended.stopConfirmed ?: true else null
            else -> true.takeIf { saved?.outcome == RunOutcome.STOPPED }
        },
        failure = when {
            live != null -> null
            facts.limit != null && limitFailure != null -> sentence(limitFailure)
            // A run a failure ended says why, also when what it did is not known.
            ended != null -> if (result == RunResult.FAILED || (result == RunResult.UNCERTAIN && ended.phase == RunPhase.ERROR)) {
                sentence(withoutPaths(ended.status)) ?: sentence(withoutPaths(facts.meta.lastResult?.failure))
            } else {
                null
            }
            saved != null -> sentence(withoutPaths(saved.failure)).takeIf { result == RunResult.FAILED || result == RunResult.UNCERTAIN }
            else -> null
        },
    )
}

/** What an absolute path in a failure becomes. */
private const val A_FILE = "a file on this computer"

/** A drive or UNC path in quotes, or a Unix one of at least two names: the quotes are kept. */
private val QUOTED_PATH = Regex("""(["'])(?:[A-Za-z]:[\\/]|\\\\|/[^\s"'/]+/)[^"'\r\n]*\1""")

/** A drive or UNC path to the next space or quote. */
private val WINDOWS_PATH = Regex("""(?<![\w/])(?:[A-Za-z]:[\\/]|\\\\)[^\s"'<>|]*""")

/** A Unix path of at least two names, not a part of a web address or of a word. */
private val UNIX_PATH = Regex("""(?<![\w:/.~-])/(?:[^\s"'/]+/)+[^\s"']*""")

/**
 * [text] with each absolute path of the computer replaced by "a file on this computer" (review
 * M6): an engine's or a runtime's error ("Cannot run program "C:\…"", "in directory …") reaches the
 * user as it is, and must name no path outside the chat's folders nor a user's name in one.
 */
internal fun withoutPaths(text: String?): String? = text
    ?.replace(QUOTED_PATH) { it.groupValues[1] + A_FILE + it.groupValues[1] }
    ?.replace(WINDOWS_PATH, A_FILE)
    ?.replace(UNIX_PATH, A_FILE)

/** Longest failure shown; a longer one is cut. */
private const val MAX_FAILURE = 240

/**
 * [text] as one sentence for the user: its first line, up to the end of its first sentence, cut
 * at [MAX_FAILURE] characters. A stack trace or a second line never comes along. Null for blank.
 */
internal fun sentence(text: String?): String? {
    val line = text?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() } ?: return null
    val end = Regex("[.!?](\\s|$)").find(line)?.range?.first
    val first = if (end != null) line.substring(0, end + 1) else line
    return if (first.length <= MAX_FAILURE) first else first.take(MAX_FAILURE - 1).trimEnd() + "…"
}
