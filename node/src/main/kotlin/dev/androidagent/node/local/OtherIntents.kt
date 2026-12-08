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
import dev.androidagent.node.CheckForUpdate
import dev.androidagent.node.ClearMemory
import dev.androidagent.node.DownloadUpdate
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MemorySummary
import dev.androidagent.node.RestoreMemoryBackup
import dev.androidagent.node.RunMemoryReviewNow
import dev.androidagent.node.SetMemoryAutoLearn
import dev.androidagent.node.SetMemoryEnabled
import dev.androidagent.node.SetMemoryNightlyHour
import dev.androidagent.node.WithdrawConsent
import dev.androidagent.node.WriteMemoryProfile
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Memory, consent and the app's update, rows 54–65 of facts §1 (task 14).
 *
 * What this group adds to the state lives here, and `ChatStates` already reads it: [memory] is
 * `NodeState.memory`, at first the store's settings as they were at start. Consent is read from
 * the settings file (`SavedSettings.consentVersion`, `consentAt`) and the update from
 * `platform.updater.state`, both by `ChatStates`.
 */
internal class OtherIntents(private val core: NodeCore) {
    val memory = MutableStateFlow(
        core.platform.memory.state.value.toSummary(nightlyOff = core.settings.state.value.memoryNightlyOff, busy = false, nextRunAt = null),
    )

    /** Called once at start-up, after the node fixed the runs Mike closed under, before the first projection. */
    suspend fun start() = Unit

    /** Called once by `LocalMikeNode.close`, before the node's scope ends. */
    suspend fun close() = Unit

    suspend fun perform(intent: Intent, origin: Origin): IntentResult = when (intent) {
        is SetMemoryEnabled, is SetMemoryAutoLearn, is SetMemoryNightlyHour, is WriteMemoryProfile, is ClearMemory,
        is RestoreMemoryBackup, is RunMemoryReviewNow, is AcceptConsent, is WithdrawConsent, is CheckForUpdate,
        is DownloadUpdate, is InstallUpdate -> notBuilt(intent)
        else -> notThisGroup(intent)
    }
}
