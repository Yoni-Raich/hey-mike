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

import dev.androidagent.node.AcceptConsent
import dev.androidagent.node.AcknowledgeRequest
import dev.androidagent.node.AddCodexAccount
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerPanel
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.CancelLimitWait
import dev.androidagent.node.CancelQueued
import dev.androidagent.node.CancelSignIn
import dev.androidagent.node.ChatIntent
import dev.androidagent.node.CheckForUpdate
import dev.androidagent.node.CheckStop
import dev.androidagent.node.ClearMemory
import dev.androidagent.node.CloseBlankChat
import dev.androidagent.node.Compact
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.ContinueInNewChat
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.DownloadUpdate
import dev.androidagent.node.EditAndRun
import dev.androidagent.node.EditQueued
import dev.androidagent.node.Engine
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.ForceStop
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.MovePin
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.PinChat
import dev.androidagent.node.PostStatusNote
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.RecentFolder
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.RefreshModels
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RemoveCodexAccount
import dev.androidagent.node.RenameChat
import dev.androidagent.node.RenameNode
import dev.androidagent.node.RepeatHelper
import dev.androidagent.node.RestoreMemoryBackup
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.RunMemoryReviewNow
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SaveLimitPlan
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.SetChatFolder
import dev.androidagent.node.SetDefaultEngine
import dev.androidagent.node.SetDefaultPermission
import dev.androidagent.node.SetEngineDefault
import dev.androidagent.node.SetLongContext
import dev.androidagent.node.SetMemoryAutoLearn
import dev.androidagent.node.SetMemoryEnabled
import dev.androidagent.node.SetMemoryNightlyHour
import dev.androidagent.node.SetPermission
import dev.androidagent.node.SetPlanMode
import dev.androidagent.node.SignOut
import dev.androidagent.node.StageChatFile
import dev.androidagent.node.StageFiles
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.StopAll
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.SwitchAfterLimit
import dev.androidagent.node.SwitchCodexAccount
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.UnstageFile
import dev.androidagent.node.WithdrawConsent
import dev.androidagent.node.WriteMemoryProfile
import dev.androidagent.node.allowedFrom
import dev.androidagent.node.folderAllowedFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The one way into the node (ruling 19). Every intent goes through one coroutine in the node's
 * [scope], taken from an unlimited channel, so the intents of one UI take effect in the order it
 * performs them, and once.
 *
 * **Stops have a lane of their own.** `StopChat`, `StopAll`, `CheckStop` and `ForceStop` go
 * through a second coroutine, so a stop never waits behind a slow intent (a copy, an engine that
 * does not answer). They only hold queues, stop runs or end a process, which the queue and the
 * runs guard themselves. A stop may so overtake an intent that is about to start a run in the
 * chat it stops (a `Submit`, a turn sent now): when a `StopChat` or `StopAll` ran while an intent
 * of the main lane ran, it runs once more right after that intent ends (only about that chat, or
 * any for `StopAll`), so the run it would have stopped had it waited is stopped too. That second
 * run has no id of its own and no remembered result; a stop with nothing to stop has no effect.
 *
 * Before [handle] runs, in this order:
 * - an intent that holds an `UNKNOWN` value of a contract enum is `Refused(INVALID)` (the fake's list);
 * - an intent this build cannot name answers `IntentResult.Unrecognized` (see [inspect]);
 * - a `LOCAL_ONLY` intent from a remote UI is `Refused(LOCAL_ONLY)`;
 * - a folder named by a remote UI that [folderAllowedFrom] forbids is `Refused(NOT_ALLOWED)`.
 *
 * A handler that throws answers `Refused(FAILED)` with one fixed sentence, never the exception's
 * text (it may hold a path), and the next intent runs. A caller cancelled while it waits cancels
 * only its wait: the intent runs once, and [outcome] has its result. An id seen before answers
 * the first result and does nothing else, also while the first is still waiting its turn.
 *
 * Memory: a result is kept while it is younger than [KEEP_MILLIS] or among the latest
 * [KEEP_LATEST]; never more than [MAX_KEPT] results are kept.
 *
 * Once [close] is called, every intent that has not started and every later one answers
 * `Refused(FAILED, "Mike has closed.")`. The one whose handler runs is left to end and keeps its
 * real answer; the node waits for it, bounded, and then [abandonRunning] answers it with a
 * sentence that says it may have taken effect. Once [scope] ends the same holds.
 *
 * State: [entries], [closed] and [running] are guarded by [lock]; [inFlight] is a state flow written under it.
 * No lock is held across a suspension or a call to [handle].
 */
internal class IntentGate(
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val handle: suspend (Intent, Origin) -> IntentResult,
    /** The node's recent folders, the only ones a remote UI may name. */
    private val recentFolders: () -> List<RecentFolder> = { emptyList() },
) {
    private class Entry(val intentId: String, val answer: CompletableDeferred<IntentResult>) {
        /** The result, once given; written under the gate's lock, before [answer] completes. */
        var result: IntentResult? = null
        /** When the result was given, epoch milliseconds. */
        var at: Long = 0
    }

    private class Work(val intent: Intent, val origin: Origin, val entry: Entry, val again: Boolean = false)

    private val lock = Any()
    /** Every intent id the gate knows, in the order it was performed (and so answered). */
    private val entries = LinkedHashMap<String, Entry>()
    private var closed = false
    /** The entries whose handler runs now: at most one per lane. */
    private val running = HashSet<Entry>()
    /** The intent of the main lane whose handler runs now. */
    private var mainIntent: Intent? = null
    /** Stops that ran while [mainIntent] ran, to run again after it. */
    private val overtaken = ArrayList<Pair<Intent, Origin>>()
    /** Intents taken and not answered yet. */
    private val inFlight = MutableStateFlow(0)
    private val inbox = Channel<Work>(Channel.UNLIMITED)
    private val stopInbox = Channel<Work>(Channel.UNLIMITED)

    init {
        scope.launch {
            try {
                for (work in inbox) {
                    runOne(work, main = true)
                    againAfter(work.intent)
                }
            } finally {
                close()
            }
        }
        scope.launch {
            try {
                for (work in stopInbox) runOne(work, main = false)
            } finally {
                close()
            }
        }
    }

    /** The stops that overtook [ran] and concern it, sent once more through the stop lane. */
    private fun againAfter(ran: Intent) {
        val again = synchronized(lock) {
            mainIntent = null
            val list = overtaken.filter { (stop, _) -> stop is StopAll || (stop is StopChat && (ran !is ChatIntent || ran.chatId == stop.chatId)) }
            overtaken.clear()
            if (closed) return
            list.map { (stop, origin) ->
                inFlight.value += 1
                Work(stop, origin, Entry(stop.id, CompletableDeferred()), again = true)
            }
        }
        for (work in again) if (stopInbox.trySend(work).isFailure) answer(work.entry, closedAnswer(work.intent))
    }

    suspend fun perform(intent: Intent, origin: Origin): IntentResult {
        var first = false
        val entry = synchronized(lock) {
            entries[intent.id] ?: run {
                if (closed || !scope.isActive) return closedAnswer(intent)
                first = true
                inFlight.value += 1
                Entry(intent.id, CompletableDeferred()).also { entries[intent.id] = it }
            }
        }
        val lane = if (isStop(intent)) stopInbox else inbox
        if (first && lane.trySend(Work(intent, origin, entry)).isFailure) answer(entry, closedAnswer(intent))
        return entry.answer.await()
    }

    /** The result of [intentId], when it was answered and is still remembered; null otherwise. */
    fun outcome(intentId: String): IntentResult? = synchronized(lock) { entries[intentId]?.result }

    /** Returns once no intent waits in the gate or runs. */
    suspend fun idle() {
        inFlight.first { it == 0 }
    }

    /** Whether no intent waits in the gate or runs, now. */
    val isIdle: Boolean get() = inFlight.value == 0

    private suspend fun runOne(work: Work, main: Boolean) {
        val intent = work.intent
        synchronized(lock) {
            // Answered already: the gate closed before this one started.
            if (work.entry.result != null) return
            running += work.entry
            if (main) mainIntent = intent
            // A stop that runs beside an intent of the main lane runs once more after it.
            else if (!work.again && mainIntent != null && (intent is StopChat || intent is StopAll)) overtaken += intent to work.origin
        }
        val result = try {
            check(intent, work.origin) ?: handle(intent, work.origin)
        } catch (e: CancellationException) {
            if (!scope.isActive) {
                answer(work.entry, IntentResult.Refused(intent.id, RefusalCode.FAILED, CLOSED_MIDWAY))
                throw e
            }
            IntentResult.Refused(intent.id, RefusalCode.FAILED, FAILED)
        } catch (e: NoWhenBranchMatchedException) {
            // An exhaustive `when` met an intent this build was not compiled with.
            IntentResult.Unrecognized(intent.id)
        } catch (e: Throwable) {
            IntentResult.Refused(intent.id, RefusalCode.FAILED, FAILED)
        }
        answer(work.entry, result)
        synchronized(lock) { running -= work.entry }
    }

    /** The checks every intent passes before its handler; null when it may go on. */
    private fun check(intent: Intent, origin: Origin): IntentResult? {
        val remote = origin is Origin.Remote
        if (inspect(intent)) return IntentResult.Refused(intent.id, RefusalCode.INVALID, "This intent holds a value this node does not know.")
        if (!intent.allowedFrom(remote)) return IntentResult.Refused(intent.id, RefusalCode.LOCAL_ONLY, "Only Mike on the machine it runs on can do this.")
        val folder = when (intent) {
            is CreateChat -> intent.folder
            is SetChatFolder -> intent.folder
            else -> null
        }
        if (!folderAllowedFrom(folder, remote, recentFolders())) {
            return IntentResult.Refused(intent.id, RefusalCode.NOT_ALLOWED, "Choose this folder in Mike on its own machine first.")
        }
        return null
    }

    /** Give [entry] its [result], once. The caller is resumed outside the lock. */
    private fun answer(entry: Entry, result: IntentResult) {
        synchronized(lock) {
            if (entry.result != null) return
            entry.result = result
            entry.at = clock()
            inFlight.value -= 1
            prune()
        }
        entry.answer.complete(result)
    }

    /** Under [lock]: drop the answered results that are neither young nor among the latest, oldest first. */
    private fun prune() {
        val now = clock()
        val iterator = entries.values.iterator()
        while (iterator.hasNext() && entries.size > KEEP_LATEST) {
            val oldest = iterator.next()
            if (oldest.result == null) return
            if (entries.size > MAX_KEPT || now - oldest.at >= KEEP_MILLIS) iterator.remove() else return
        }
    }

    /**
     * Take no more intents: every one that has not started and every later one answers
     * `Refused(FAILED)`. The one that runs now goes on; see [abandonRunning]. Safe to call more than once.
     */
    fun close() {
        val waiting = synchronized(lock) {
            closed = true
            entries.values.filter { it.result == null && it !in running }
        }
        inbox.close()
        stopInbox.close()
        for (entry in waiting) answer(entry, IntentResult.Refused(entry.intentId, RefusalCode.FAILED, CLOSED))
    }

    /**
     * After [close], when the node will wait no longer: the intent whose handler still runs is
     * answered that Mike closed while doing it and that it may have taken effect. No effect when none runs.
     */
    fun abandonRunning() {
        val left = synchronized(lock) { running.filter { it.result == null } }
        for (entry in left) answer(entry, IntentResult.Refused(entry.intentId, RefusalCode.FAILED, CLOSED_MIDWAY))
    }

    private fun closedAnswer(intent: Intent) = IntentResult.Refused(intent.id, RefusalCode.FAILED, CLOSED)

    internal companion object {
        const val KEEP_MILLIS = 10 * 60 * 1000L
        const val KEEP_LATEST = 1_000
        const val MAX_KEPT = 20_000
        const val FAILED = "Mike could not do this because of an error."
        const val CLOSED = "Mike has closed."
        const val CLOSED_MIDWAY = "Mike closed while doing this. It may have taken effect: look before you try again."

        /** The intents of the stop lane. */
        fun isStop(intent: Intent): Boolean = intent is StopChat || intent is StopAll || intent is CheckStop || intent is ForceStop

        /**
         * Whether [intent] holds an `UNKNOWN` value of a contract enum, as the fake's `bad()` list.
         * The `when` names every intent and has no `else`, so a new intent does not compile until
         * someone decides; an intent this build was not compiled with makes it throw
         * [NoWhenBranchMatchedException], which the gate answers as `Unrecognized`.
         */
        fun inspect(intent: Intent): Boolean {
            fun Engine?.bad() = this == Engine.UNKNOWN
            fun PermissionLevel.bad() = this == PermissionLevel.UNKNOWN
            fun FileRef.bad() = root == FileRoot.UNKNOWN
            fun SwitchTarget.bad() = engine.bad()
            return when (intent) {
                is CreateChat -> intent.engine.bad()
                is Submit -> intent.delivery == Delivery.UNKNOWN
                is EditAndRun -> intent.files.any { it.bad() }
                is AnswerApproval -> intent.choice == ApprovalChoice.UNKNOWN
                is PickModel -> intent.engine.bad()
                is SetPermission -> intent.level.bad()
                is SetDefaultPermission -> intent.level.bad()
                is StageChatFile -> intent.file.bad()
                is UnstageFile -> intent.file.bad()
                is SaveLimitPlan -> intent.plan.switchTo.any { it.bad() }
                is SwitchAfterLimit -> intent.target.bad()
                is SetDefaultEngine -> intent.engine.bad()
                is SetEngineDefault -> intent.engine.bad()
                is PrepareEngine -> intent.engine.bad()
                is StartSignIn -> intent.engine.bad()
                is CompleteSignIn -> intent.engine.bad()
                is CancelSignIn -> intent.engine.bad()
                is SignOut -> intent.engine.bad()
                is RefreshAccount -> intent.engine.bad()
                is RefreshUsage -> intent.engine.bad()
                // No contract enum in these.
                is CloseBlankChat, is DeleteChat, is SetChatFolder, is RenameChat, is PinChat, is MovePin, is MarkSeen, is MarkUnread,
                is ContinueInNewChat, is SaveDraft, is StageFiles, is SetPlanMode, is Compact, is PostStatusNote, is StopChat, is CheckStop, is ForceStop,
                is StopAll, is RepeatHelper, is CancelQueued, is EditQueued, is SendQueuedNow, is ResumeQueue, is AnswerQuestion, is AnswerPanel,
                is PickEffort, is ContinueAtReset, is CancelLimitWait, is ContinueAfterLimit, is DismissLimit, is SetLongContext,
                is RenameNode, is AddCodexAccount, is SwitchCodexAccount, is RemoveCodexAccount, is RefreshModels,
                is SetMemoryEnabled, is SetMemoryAutoLearn, is SetMemoryNightlyHour, is WriteMemoryProfile, is ClearMemory,
                is RestoreMemoryBackup, is RunMemoryReviewNow, is AcceptConsent, is WithdrawConsent, is CheckForUpdate,
                is DownloadUpdate, is InstallUpdate, is AcknowledgeRequest -> false
            }
        }
    }
}
