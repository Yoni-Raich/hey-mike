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
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.DownloadUpdate
import dev.androidagent.node.EditAndRun
import dev.androidagent.node.EditQueued
import dev.androidagent.node.ForceStop
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.MovePin
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.PinChat
import dev.androidagent.node.PostStatusNote
import dev.androidagent.node.PrepareEngine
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
import dev.androidagent.node.UnstageFile
import dev.androidagent.node.WithdrawConsent
import dev.androidagent.node.WriteMemoryProfile

/**
 * Where each intent goes, after the gate's checks (`IntentGate`). The `when` names every intent
 * and has no `else`, so a new intent does not compile until someone gives it a group.
 *
 * Before a group sees it, an intent about a chat (`ChatIntent`) whose chat is not in the store is
 * `Refused(NOT_FOUND)`: no handler needs to look for the chat again, only for what it names in it.
 * `AcknowledgeRequest` is answered here; it is accepted also for an id no longer pending, as
 * another UI may have acknowledged it first.
 *
 * Before the user accepted the terms, an intent that would fetch something, or start or ask an
 * engine ([needsConsent]), is `Refused(NOT_ALLOWED)` with the sentence a `Submit` gets (`Submit`
 * checks it itself, after a typed answer to a card).
 *
 * Each group file owns its intents: filling one never needs an edit here.
 */
internal suspend fun NodeCore.dispatch(intent: Intent, origin: Origin): IntentResult {
    if (intent is ChatIntent && !chatExists(intent.chatId)) {
        return IntentResult.Refused(intent.id, RefusalCode.NOT_FOUND, "This chat does not exist.")
    }
    if (needsConsent(intent) && !consented()) return IntentResult.Refused(intent.id, RefusalCode.NOT_ALLOWED, ACCEPT_TERMS_FIRST)
    return when (intent) {
        // Task 9: ChatIntents.kt.
        is CreateChat, is CloseBlankChat, is SetChatFolder, is RenameChat, is DeleteChat, is PinChat, is MovePin,
        is MarkSeen, is MarkUnread, is SaveDraft, is SetPlanMode, is SetPermission, is ContinueInNewChat -> chatIntents.perform(intent, origin)

        // Task 10: SubmitIntents.kt.
        is Submit, is EditAndRun, is StageFiles, is StageChatFile, is UnstageFile, is PostStatusNote -> submitIntents.perform(intent, origin)

        // Task 11: RunIntents.kt.
        is Compact, is StopChat, is CheckStop, is ForceStop, is StopAll, is RepeatHelper, is CancelQueued, is EditQueued,
        is SendQueuedNow, is ResumeQueue, is AnswerApproval, is AnswerQuestion -> runIntents.perform(intent, origin)

        // Task 15: Panels.kt answers the panel it shows.
        is AnswerPanel -> panels.answer(intent)

        // Task 12: PickLimitIntents.kt.
        is PickModel, is PickEffort, is SaveLimitPlan, is ContinueAtReset, is CancelLimitWait, is ContinueAfterLimit,
        is SwitchAfterLimit, is DismissLimit -> pickLimitIntents.perform(intent, origin)

        // Task 13: EngineIntents.kt.
        is SetDefaultEngine, is SetEngineDefault, is SetLongContext, is SetDefaultPermission, is RenameNode, is PrepareEngine,
        is StartSignIn, is CompleteSignIn, is CancelSignIn, is SignOut, is AddCodexAccount, is SwitchCodexAccount,
        is RemoveCodexAccount, is RefreshAccount, is RefreshUsage, is RefreshModels -> engineIntents.perform(intent, origin)

        // Task 14: OtherIntents.kt.
        is SetMemoryEnabled, is SetMemoryAutoLearn, is SetMemoryNightlyHour, is WriteMemoryProfile, is ClearMemory,
        is RestoreMemoryBackup, is RunMemoryReviewNow, is AcceptConsent, is WithdrawConsent, is CheckForUpdate,
        is DownloadUpdate, is InstallUpdate -> otherIntents.perform(intent, origin)

        // The node's own: requests.
        is AcknowledgeRequest -> {
            requests.acknowledge(intent.requestId)
            IntentResult.Accepted(intent.id)
        }
    }
}

/** The sentence of an intent refused because the terms are not accepted. */
internal const val ACCEPT_TERMS_FIRST = "Accept the terms first."

/** Whether the user accepted the terms now. */
internal fun NodeCore.consented(): Boolean = settings.state.value.consentVersion != null

/**
 * The intents that fetch something, or start or ask an engine, and so wait for the terms: the
 * engines' runtime, sign-in, account, usage and models, the Codex accounts, a compaction, a new chat
 * from an earlier message (the engine's history is read), and every way a waiting turn starts (send
 * now, resume, a limit's continue or switch). `EditAndRun` checks it itself, as `Submit` does.
 */
internal fun needsConsent(intent: Intent): Boolean = when (intent) {
    is PrepareEngine, is StartSignIn, is CompleteSignIn, is SignOut, is RefreshAccount, is RefreshUsage, is RefreshModels,
    is AddCodexAccount, is SwitchCodexAccount, is Compact, is SendQueuedNow, is ResumeQueue, is RepeatHelper,
    is ContinueAtReset, is ContinueAfterLimit, is SwitchAfterLimit, is ContinueInNewChat -> true
    else -> false
}

/** A group was handed an intent of another group: a mistake in [dispatch]; the gate answers it FAILED. */
internal fun notThisGroup(intent: Intent): Nothing = throw IllegalArgumentException("${intent::class.simpleName} belongs to another group.")
