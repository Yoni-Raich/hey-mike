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

import dev.androidagent.core.EngineKind
import dev.androidagent.node.AcceptConsent
import dev.androidagent.node.CheckForUpdate
import dev.androidagent.node.ClearMemory
import dev.androidagent.node.DownloadUpdate
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MemorySummary
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RestoreMemoryBackup
import dev.androidagent.node.RunMemoryReviewNow
import dev.androidagent.node.SetMemoryAutoLearn
import dev.androidagent.node.SetMemoryEnabled
import dev.androidagent.node.SetMemoryNightlyHour
import dev.androidagent.node.WithdrawConsent
import dev.androidagent.node.WriteMemoryProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/**
 * Memory, consent and the app's update, rows 54–65 of facts §1 (task 14).
 *
 * **Memory.** Each memory intent calls [store] (`UserMemoryStore`) and answers when the store has
 * the change. [memory] is `NodeState.memory`: the store's settings and profile, the nightly switch
 * of the settings file (`SetMemoryNightlyHour(null)` turns the review off there and leaves the
 * store's hour, ruling 27), and the review's [MemoryReview.busy] and [MemoryReview.nextRunAt]. It
 * is rebuilt after each intent and whenever one of its sources changes (the agent's memory tool
 * writes the store too).
 *
 * **The review.** [review] has no runner here: `:core` has no one-shot engine call (see
 * [MemoryReview]). So `RunMemoryReviewNow` is `UNSUPPORTED` and `nextRunAt` stays null.
 *
 * **Consent** is saved in the settings file with the time (`consentVersion`, `consentAt`);
 * withdrawing clears both and stops nothing that runs (submits are refused by task 10). Both are
 * `LOCAL_ONLY`, which the gate checks.
 *
 * **Update.** The three update intents go to `platform.updater`, in the node's scope; the intent
 * is accepted when the work starts and the updater's state is `NodeState.update` (`ChatStates`
 * reads it). A platform with no updater answers them `UNSUPPORTED`.
 *
 * State: [memory] is set only under [memoryLock], from the sources read inside it, so the last
 * write holds the latest values. The collector runs in the node's scope.
 */
internal class OtherIntents(private val core: NodeCore) {
    private val store = core.platform.memory
    private val memoryLock = Any()

    val review = MemoryReview(
        scope = core.scope,
        store = store,
        sessions = core.platform.sessions,
        // No one-shot engine call in `:core`: the review cannot run on this node yet.
        runner = null,
        nightlyOff = { core.settings.state.value.memoryNightlyOff },
        defaultEngine = { core.settings.state.value.defaultEngine.toKind() ?: EngineKind.CODEX },
        clock = core.clock,
    )

    val memory = MutableStateFlow(summary())

    /** Called once at start-up, after the node fixed the runs Mike closed under, before the first projection. */
    suspend fun start() {
        review.arm()
        refreshMemory()
        core.scope.launch {
            merge(store.state, core.settings.state, review.busy, review.nextRunAt).collect { refreshMemory() }
        }
    }

    /** Called once by `LocalMikeNode.close`, before the node's scope ends. */
    suspend fun close() {
        review.close()
    }

    suspend fun perform(intent: Intent, origin: Origin): IntentResult = when (intent) {
        is SetMemoryEnabled -> memoryChange(intent) { store.setEnabled(intent.on) }
        is SetMemoryAutoLearn -> memoryChange(intent) { store.setAutoLearn(intent.on) }
        is SetMemoryNightlyHour -> nightlyHour(intent)
        is WriteMemoryProfile -> try {
            memoryChange(intent) { store.write(intent.text) }
        } catch (_: IllegalArgumentException) {
            refused(intent, RefusalCode.INVALID, "Memory can hold at most 8,000 characters. Make it shorter.")
        }
        is ClearMemory -> memoryChange(intent) { store.clear() }
        is RestoreMemoryBackup -> restore(intent)
        is RunMemoryReviewNow -> when (review.runNow()) {
            MemoryReview.Start.STARTED -> accepted(intent)
            MemoryReview.Start.BUSY -> refused(intent, RefusalCode.BUSY, "The memory review is already running.")
            MemoryReview.Start.UNSUPPORTED -> refused(intent, RefusalCode.UNSUPPORTED, "Mike cannot review its memory on this computer yet.")
        }
        is AcceptConsent -> {
            val at = core.clock()
            core.settings.update { it.copy(consentVersion = intent.textVersion, consentAt = at) }
            accepted(intent)
        }
        is WithdrawConsent -> {
            core.settings.update { it.copy(consentVersion = null, consentAt = null) }
            accepted(intent)
        }
        is CheckForUpdate -> update(intent) { it.check() }
        is DownloadUpdate -> update(intent) { it.download() }
        is InstallUpdate -> update(intent) { it.install() }
        else -> notThisGroup(intent)
    }

    private fun memoryChange(intent: Intent, change: () -> Unit): IntentResult {
        change()
        review.arm()
        refreshMemory()
        return accepted(intent)
    }

    private suspend fun nightlyHour(intent: SetMemoryNightlyHour): IntentResult {
        val hour = intent.hour
        if (hour == null) {
            core.settings.update { it.copy(memoryNightlyOff = true) }
        } else {
            if (hour !in 0..23) return refused(intent, RefusalCode.INVALID, "The hour must be from 0 to 23.")
            store.setNightlyHour(hour)
            core.settings.update { it.copy(memoryNightlyOff = false) }
        }
        review.arm()
        refreshMemory()
        return accepted(intent)
    }

    private fun restore(intent: RestoreMemoryBackup): IntentResult {
        if (store.listBackups().none { it.id == intent.backupId }) return refused(intent, RefusalCode.NOT_FOUND, BACKUP_GONE)
        return try {
            memoryChange(intent) { store.restoreBackup(intent.backupId) }
        } catch (_: IllegalArgumentException) {
            // It went between the check and the restore.
            refused(intent, RefusalCode.NOT_FOUND, BACKUP_GONE)
        }
    }

    private fun update(intent: Intent, action: suspend (NodeUpdater) -> Unit): IntentResult {
        val updater = core.platform.updater
        if (updater === NodeUpdater.None) return refused(intent, RefusalCode.UNSUPPORTED, "Mike cannot update itself on this computer.")
        core.scope.launch {
            try {
                action(updater)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // The updater's own state tells the user; its exception may name a path.
            }
        }
        return accepted(intent)
    }

    private fun refreshMemory() {
        synchronized(memoryLock) { memory.value = summary() }
    }

    private fun summary(): MemorySummary = store.state.value.toSummary(
        nightlyOff = core.settings.state.value.memoryNightlyOff,
        busy = review.busy.value,
        nextRunAt = review.nextRunAt.value,
    )

    private fun accepted(intent: Intent): IntentResult = IntentResult.Accepted(intent.id)

    private fun refused(intent: Intent, code: RefusalCode, message: String): IntentResult = IntentResult.Refused(intent.id, code, message)

    private companion object {
        const val BACKUP_GONE = "This memory backup is gone."
    }
}
