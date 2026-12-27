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
import dev.androidagent.node.ChatFolder
import dev.androidagent.node.ChatIntent
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CheckForUpdate
import dev.androidagent.node.CheckStop
import dev.androidagent.node.ClearMemory
import dev.androidagent.node.CloseBlankChat
import dev.androidagent.node.Compact
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.Consent
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.ContinueInNewChat
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.DownloadUpdate
import dev.androidagent.node.Draft
import dev.androidagent.node.EditAndRun
import dev.androidagent.node.EditQueued
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineDefault
import dev.androidagent.node.EngineState
import dev.androidagent.node.FileEntry
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.ForceStop
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.HelperView
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LimitStage
import dev.androidagent.node.LimitView
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MovePin
import dev.androidagent.node.NodeState
import dev.androidagent.node.PendingPickView
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.PinChat
import dev.androidagent.node.PostStatusNote
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.RefreshModels
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RemoveCodexAccount
import dev.androidagent.node.RenameChat
import dev.androidagent.node.RenameNode
import dev.androidagent.node.RestoreMemoryBackup
import dev.androidagent.node.RepeatHelper
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.RunMemoryReviewNow
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RuntimeStage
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
import dev.androidagent.node.SignIn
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
import java.io.File

/** The account label a completed sign-in shows. */
private const val SIGNED_IN_AS = "personal"

/**
 * The default handling of [intent], as the KDoc of [ScriptedNode] lists it. Runs under the
 * node's lock. The `when` has no `else`: a new intent does not compile until someone decides
 * what the fake does with it.
 */
internal fun ScriptedNode.handleIntent(intent: Intent): IntentResult {
    if (intent.holdsUnknown()) return refused(intent, RefusalCode.INVALID, "This intent holds a value this node does not know.")
    if (intent is ChatIntent && intent.chatId !in chatFlows) return refused(intent, RefusalCode.NOT_FOUND, "This chat does not exist.")
    return when (intent) {
        // ---- Chats ----
        is CreateChat -> {
            val chatId = newChatId()
            val engine = intent.engine ?: state.value.settings.defaultEngine
            val folder = intent.folder?.let { ChatFolder(path = it, name = folderName(it)) }
            updateChat(chatId, create = true) { blankChat(chatId, engine, folder) }
            IntentResult.Accepted(intent.id, chatId)
        }
        is CloseBlankChat -> {
            if (current(intent.chatId).summary?.blank == true) removeChat(intent.chatId)
            accepted(intent)
        }
        is DeleteChat -> {
            if (current(intent.chatId).run.live) return refused(intent, RefusalCode.BUSY, "Stop the chat before you delete it.")
            removeChat(intent.chatId)
            accepted(intent)
        }
        is SetChatFolder -> setChatFolder(intent)
        is RenameChat -> edit(intent) { chat -> chat.summarized { it.copy(title = intent.title, titlePending = false) } }
        is PinChat -> edit(intent) { chat ->
            val order = if (intent.pinned) nextPinOrder(intent.chatId) else 0
            chat.summarized { it.copy(pinned = intent.pinned, pinOrder = order) }
        }
        is MovePin -> movePin(intent)
        is MarkSeen -> edit(intent) { chat -> chat.summarized { it.copy(unread = false) } }
        is MarkUnread -> edit(intent) { chat -> chat.summarized { it.copy(unread = true) } }
        is SaveDraft -> edit(intent) { it.copy(draft = it.draft.copy(text = intent.text)) }
        is SetPlanMode -> edit(intent) { it.copy(planMode = intent.on) }
        is SetPermission -> edit(intent) { it.copy(permission = intent.level) }
        is PickModel -> pick(intent) { it.copy(engine = intent.engine, model = intent.model) }
        is PickEffort -> pick(intent) { it.copy(effort = intent.effort) }
        is StageFiles -> stageFiles(intent)
        is StageChatFile -> {
            if (intent.file.chatId != intent.chatId) return refused(intent, RefusalCode.INVALID, "That file belongs to another chat.")
            edit(intent) { chat -> chat.copy(staged = chat.staged.filterNot { it.sameFile(intent.file) } + intent.file) }
        }
        is UnstageFile -> edit(intent) { chat -> chat.copy(staged = chat.staged.filterNot { it.sameFile(intent.file) }) }
        is PostStatusNote -> edit(intent) { withStatusNote(it) }
        is Submit -> submit(intent).also { if (it is IntentResult.Refused) restoreDraft(intent) }
        is EditAndRun -> editAndRun(intent)
        is ContinueInNewChat -> continueInNewChat(intent)
        is Compact -> compact(intent.id, intent.chatId)

        // ---- Runs and queues ----
        is StopChat -> {
            stopChat(intent.chatId)
            accepted(intent)
        }
        is StopAll -> {
            val chatIds = chatFlows.keys.toList()
            for (chatId in chatIds) stopChat(chatId)
            val queued = chatIds.filter { current(it).queued.isNotEmpty() && !current(it).queueHeld }
            if (queued.isNotEmpty()) updateChats(queued) { held(it) }
            accepted(intent)
        }
        // A stop is decided by the run, never by the status: an earlier status, such as QUEUE_HELD, can hide STOPPING.
        is CheckStop -> {
            val run = current(intent.chatId).run
            if (run.stage != RunStage.STOPPING || run.stopConfirmed != false) return noStop(intent)
            if (stopConfirms) endStop(intent.chatId, RunResult.STOPPED, by = null)
            accepted(intent)
        }
        // Spec, amendment 9: CheckStop and ForceStop are for a stop that could not be confirmed, not one inside its grace.
        is ForceStop -> {
            val run = current(intent.chatId).run
            if (run.stage != RunStage.STOPPING || run.stopConfirmed != false) return noStop(intent)
            endStop(intent.chatId, RunResult.UNCERTAIN, by = null)
            accepted(intent)
        }
        is RepeatHelper -> {
            val old = current(intent.chatId).helpers.firstOrNull { it.id == intent.helperId }
                ?: return refused(intent, RefusalCode.NOT_FOUND, "This subagent is no longer listed.")
            if (!old.repeatable) return refused(intent, RefusalCode.CONFLICT, "This subagent may still be working. Stop it first.")
            val again = HelperView(
                id = "again-${intent.id}", chatId = null, title = old.title, task = old.task, status = HelperStatus.STARTING,
                progress = "Preparing chat", model = old.model, effort = old.effort, active = true, engine = old.engine, createdAt = clock(),
            )
            edit(intent) { it.copy(helpers = it.helpers + again, summary = it.summary?.copy(helperCount = it.helpers.size + 1)) }
        }
        is ResumeQueue -> {
            updateChat(intent.chatId, create = false) { unheld(it) }
            sendNextQueued(intent.chatId)
            accepted(intent)
        }
        is CancelQueued -> {
            if (current(intent.chatId).queued.none { it.id == intent.itemId }) return noSuchTurn(intent)
            edit(intent) { chat -> applyWaitingPick(unheldIfEmpty(chat.copy(queued = chat.queued.filterNot { it.id == intent.itemId }))) }
        }
        is EditQueued -> {
            if (current(intent.chatId).queued.none { it.id == intent.itemId }) return noSuchTurn(intent)
            edit(intent) { chat -> chat.copy(queued = chat.queued.map { if (it.id == intent.itemId) it.copy(text = intent.text) else it }) }
        }
        is SendQueuedNow -> sendQueuedNow(intent)
        is AnswerApproval -> answerApproval(intent)
        is AnswerQuestion -> answerQuestion(intent)
        is AnswerPanel -> answerPanel(intent)

        // ---- Limits ----
        is SaveLimitPlan -> {
            if (!offers(intent.chatId, intent.plan.switchTo)) return notAnOption(intent)
            edit(intent) { it.copy(limit = (it.limit ?: LimitView()).copy(plan = intent.plan)) }
        }
        is ContinueAtReset -> limitStop(intent) { chat ->
            val limit = chat.limit!!
            val stop = limit.stop!!
            val waiting = chat.copy(limit = limit.copy(stop = stop.copy(stage = LimitStage.WAITING, continueAt = stop.resetsAt)))
            withStatus(waiting, ChatStatus.WAITING_FOR_RESET).summarized { it.copy(resumesAt = stop.resetsAt) }
        }
        is CancelLimitWait -> limitStop(intent) { chat ->
            val limit = chat.limit!!
            withStatus(chat.copy(limit = limit.copy(stop = limit.stop!!.copy(stage = LimitStage.STOPPED, continueAt = null))), ChatStatus.LIMIT_REACHED)
        }
        is ContinueAfterLimit -> limitStop(intent) { clearLimit(it) }
        is DismissLimit -> limitStop(intent) { clearLimit(it) }
        is SwitchAfterLimit -> {
            if (current(intent.chatId).limit?.stop != null && !offers(intent.chatId, listOf(intent.target))) return notAnOption(intent)
            limitStop(intent) { chat ->
                clearLimit(chat.copy(selection = chat.selection.copy(engine = intent.target.engine)))
                    .summarized { it.copy(engine = intent.target.engine) }
            }
        }

        // ---- The node ----
        is AcceptConsent -> node(intent) { it.copy(consent = Consent(accepted = true, acceptedAt = clock(), textVersion = intent.textVersion)) }
        is WithdrawConsent -> node(intent) { it.copy(consent = Consent(accepted = false)) }
        is SetDefaultEngine -> node(intent) { it.copy(settings = it.settings.copy(defaultEngine = intent.engine)) }
        is SetEngineDefault -> node(intent) {
            it.copy(settings = it.settings.copy(engineDefaults = it.settings.engineDefaults + (intent.engine to EngineDefault(intent.model, intent.effort))))
        }
        is SetLongContext -> node(intent) { it.copy(settings = it.settings.copy(longContext = intent.on)) }
        is SetDefaultPermission -> node(intent) { it.copy(settings = it.settings.copy(defaultPermission = intent.level)) }
        is RenameNode -> node(intent) { it.copy(settings = it.settings.copy(nodeName = intent.name)) }
        is SetMemoryEnabled -> node(intent) { it.copy(memory = it.memory.copy(enabled = intent.on)) }
        is SetMemoryAutoLearn -> node(intent) { it.copy(memory = it.memory.copy(autoLearn = intent.on)) }
        is SetMemoryNightlyHour -> node(intent) { it.copy(memory = it.memory.copy(nightlyHour = intent.hour)) }
        is WriteMemoryProfile -> {
            memoryText = intent.text
            node(intent) { it.copy(memory = it.memory.copy(hasProfile = intent.text.isNotBlank())) }
        }
        is ClearMemory -> {
            memoryText = ""
            node(intent) { it.copy(memory = it.memory.copy(hasProfile = false)) }
        }
        is PrepareEngine -> engine(intent, intent.engine) { it.copy(runtime = it.runtime.copy(stage = RuntimeStage.READY)) }
        is StartSignIn -> engine(intent, intent.engine) {
            it.copy(
                signIn = SignIn.InProgress(
                    loginUrl = "https://example.invalid/sign-in", userCode = "TEST-CODE", needsPastedCode = intent.engine == Engine.CLAUDE,
                ),
            )
        }
        is CompleteSignIn -> engine(intent, intent.engine) { it.copy(signIn = SignIn.SignedIn(SIGNED_IN_AS)) }
        is CancelSignIn -> engine(intent, intent.engine) { it.copy(signIn = SignIn.SignedOut) }
        is SignOut -> engine(intent, intent.engine) { it.copy(signIn = SignIn.SignedOut) }
        is SwitchCodexAccount -> {
            if (state.value.codexAccounts.accounts.none { it.id == intent.accountId }) {
                return refused(intent, RefusalCode.NOT_FOUND, "There is no such account.")
            }
            node(intent) { it.copy(codexAccounts = it.codexAccounts.copy(activeId = intent.accountId)) }
        }
        is RemoveCodexAccount -> node(intent) { node ->
            val accounts = node.codexAccounts
            node.copy(
                codexAccounts = accounts.copy(
                    accounts = accounts.accounts.filterNot { it.id == intent.accountId },
                    activeId = accounts.activeId.takeUnless { it == intent.accountId },
                    resetCredits = accounts.resetCredits - intent.accountId,
                ),
            )
        }
        is AcknowledgeRequest -> {
            acknowledge(intent.requestId)
            accepted(intent)
        }

        // ---- Accepted and changing nothing, on purpose: a test moves these with setState. ----
        is AddCodexAccount, is RefreshAccount, is RefreshUsage, is RefreshModels,
        is RestoreMemoryBackup, is RunMemoryReviewNow,
        is CheckForUpdate, is DownloadUpdate, is InstallUpdate -> accepted(intent)
    }
}

/** The default answer to [query]. Runs under the node's lock. */
internal fun ScriptedNode.answerQuery(query: Query): QueryResult = when (query) {
    is Query.Outcome -> QueryResult.Outcome(results[query.intentId])
    is Query.Files -> QueryResult.Files(
        localFiles.values
            .filter { (ref, _) -> ref.chatId == query.chatId && ref.root == query.root && ref.path.substringBeforeLast('/', "") == query.folder }
            .sortedBy { (ref, _) -> ref.path }
            .map { (ref, _) -> FileEntry(ref = ref, isDirectory = false, modifiedAt = clock()) },
    )
    Query.MemoryProfile -> QueryResult.MemoryProfile(text = memoryText)
    is Query.SearchChats -> QueryResult.Chats(hits = emptyList())
}

/**
 * Whether the intent holds a value of a contract enum that this reader does not know. The
 * `when` names every intent, as [handleIntent] does, so a new intent with an enum is not missed.
 */
private fun Intent.holdsUnknown(): Boolean {
    fun Engine?.bad() = this == Engine.UNKNOWN
    fun PermissionLevel.bad() = this == PermissionLevel.UNKNOWN
    fun FileRef.bad() = root == FileRoot.UNKNOWN
    fun SwitchTarget.bad() = engine.bad()
    return when (this) {
        is CreateChat -> engine.bad()
        is Submit -> delivery == Delivery.UNKNOWN
        is EditAndRun -> files.any { it.bad() }
        is AnswerApproval -> choice == ApprovalChoice.UNKNOWN
        is PickModel -> engine.bad()
        is SetPermission -> level.bad()
        is SetDefaultPermission -> level.bad()
        is StageChatFile -> file.bad()
        is UnstageFile -> file.bad()
        is SaveLimitPlan -> plan.switchTo.any { it.bad() }
        is SwitchAfterLimit -> target.bad()
        is SetDefaultEngine -> engine.bad()
        is SetEngineDefault -> engine.bad()
        is PrepareEngine -> engine.bad()
        is StartSignIn -> engine.bad()
        is CompleteSignIn -> engine.bad()
        is CancelSignIn -> engine.bad()
        is SignOut -> engine.bad()
        is RefreshAccount -> engine.bad()
        is RefreshUsage -> engine.bad()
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

// ---- Chats ----

/** A new chat with the messages up to [ContinueInNewChat.messageId]; the user's own waits as the draft instead. */
private fun ScriptedNode.continueInNewChat(intent: ContinueInNewChat): IntentResult {
    val chat = current(intent.chatId)
    val index = chat.messages.indexOfFirst { it.id == intent.messageId }
    if (index < 0) return refused(intent, RefusalCode.NOT_FOUND, "This message is no longer in the chat.")
    if (chat.run.live && index > chat.messages.indexOfLast { it.role == MessageRole.USER }) {
        return refused(intent, RefusalCode.BUSY, "This answer is not finished. Wait for it, or stop it first.")
    }
    val from = chat.messages[index]
    val own = from.role == MessageRole.USER
    val title = chat.summary?.title.orEmpty()
    val chatId = newChatId()
    updateChat(chatId, create = true) { new ->
        val kept = chat.messages.take(if (own) index else index + 1).map { it.copy(id = nextId("message")) }
        blankChat(chatId, chat.selection.engine, chat.summary?.folder).copy(
            messages = kept + message(MessageRole.NOTE, "Continued from “$title”. The first chat stays as it was."),
            draft = if (own) Draft(from.text, version = new.draft.version + 1) else new.draft,
            staged = if (own) from.attachments.map { it.copy(chatId = chatId) } else emptyList(),
            selection = chat.selection.copy(pending = null),
            permission = chat.permission,
            planMode = chat.planMode,
        ).let { it.copy(composer = it.composer.copy(canChangeFolder = false)) }
            .summarized { it.copy(title = "$title (2)", blank = false) }
    }
    return IntentResult.Accepted(intent.id, chatId)
}

private fun ScriptedNode.setChatFolder(intent: SetChatFolder): IntentResult {
    val chat = current(intent.chatId)
    if (!chat.composer.canChangeFolder && chat.summary?.folder?.missing != true) {
        return refused(intent, RefusalCode.CONFLICT, "The folder can change only before the first message.")
    }
    val folder = intent.folder?.let { ChatFolder(path = it, name = folderName(it)) }
    return edit(intent) { current ->
        val composer = current.composer.unblocked(ComposerBlock.FOLDER_MISSING)
        // A compact under way keeps the composer blocked.
        val stillBlocked = if (current.compactingSince != null) composer.blockedBy(ComposerBlock.COMPACTING) else composer
        current.copy(composer = stillBlocked).summarized { it.copy(folder = folder) }
    }
}

/**
 * A model pick. A pick for the chat's own engine applies at once, so it goes with the next
 * message. A pick for another engine, while the chat runs or has queued turns, waits as the
 * pending pick with `waitsForIdle`; [applyWaitingPick] applies it once the chat is free and its
 * queue empty.
 */
private fun ScriptedNode.pick(intent: ChatIntent, change: (PendingPickView) -> PendingPickView): IntentResult = edit(intent) { chat ->
    val selection = chat.selection
    val pick = change(selection.pending ?: PendingPickView(engine = selection.engine, model = selection.model, effort = selection.effort))
    if (pick.engine != selection.engine && (chat.run.live || chat.queued.isNotEmpty())) {
        chat.copy(selection = selection.copy(pending = pick.copy(waitsForIdle = true)))
    } else {
        chat.copy(selection = selection.copy(engine = pick.engine, model = pick.model, effort = pick.effort, pending = null))
            .summarized { it.copy(engine = pick.engine) }
    }
}

/**
 * A refused Submit gives its text back as the draft, a text the node sets, so its version goes
 * up: when the draft is empty, and when it still holds the text that was sent (the UI saved it,
 * then sent it). Something else the user typed since is theirs and stays. Runs under the lock.
 */
private fun ScriptedNode.restoreDraft(intent: Submit) {
    val draft = current(intent.chatId).draft.text
    if (intent.text.isBlank() || (draft.isNotBlank() && draft != intent.text)) return
    updateChat(intent.chatId, create = false) { it.copy(draft = Draft(text = intent.text, version = it.draft.version + 1)) }
}

private fun ScriptedNode.movePin(intent: MovePin): IntentResult {
    val pinned = chatFlows.values.mapNotNull { it.value.summary }.filter { it.pinned }
    if (pinned.none { it.id == intent.chatId }) return refused(intent, RefusalCode.INVALID, "Only a pinned chat can move.")
    val before = intent.beforeChatId
    if (before != null && pinned.none { it.id == before }) return refused(intent, RefusalCode.INVALID, "There is no pinned chat to move before.")
    if (before == intent.chatId) return accepted(intent)
    val order = pinned.sortedWith(compareBy({ it.pinOrder }, { it.id })).map { it.id }.toMutableList()
    order.remove(intent.chatId)
    order.add(if (before == null) order.size else order.indexOf(before), intent.chatId)
    updateChats(order) { chat -> chat.summarized { it.copy(pinOrder = order.indexOf(chat.chatId) + 1L) } }
    return accepted(intent)
}

private fun ScriptedNode.stageFiles(intent: StageFiles): IntentResult {
    val files = try {
        intent.paths.map { path ->
            val file = File(path)
            FileRef(
                chatId = intent.chatId, root = FileRoot.CHAT, path = "attachments/${file.name}", name = file.name,
                sizeBytes = if (file.exists()) file.length() else 0,
            ) to file
        }
    } catch (e: IllegalArgumentException) {
        return refused(intent, RefusalCode.INVALID, "One of the paths does not name a file.")
    }
    for ((ref, file) in files) localFiles[ScriptedNode.FileKey(ref)] = ref to file
    return edit(intent) { chat ->
        val refs = files.map { it.first }
        chat.copy(staged = chat.staged.filterNot { staged -> refs.any { it.sameFile(staged) } } + refs)
    }
}

// ---- Limits ----

/** Change a chat stopped at a usage limit; `Refused(CONFLICT)` when it is not. */
private fun ScriptedNode.limitStop(intent: ChatIntent, change: (ChatState) -> ChatState): IntentResult {
    if (current(intent.chatId).limit?.stop == null) return refused(intent, RefusalCode.CONFLICT, "This chat is not stopped at a usage limit.")
    return edit(intent, change)
}

/** Whether every target is one of the chat's `limit.options`. */
private fun ScriptedNode.offers(chatId: String, targets: List<SwitchTarget>): Boolean {
    val options = current(chatId).limit?.options.orEmpty().map { it.target }
    return targets.all { it in options }
}

/** The limit's stop is over: the plan and the options stay, and [ownStatus] makes the chat idle. */
private fun ScriptedNode.clearLimit(chat: ChatState): ChatState {
    val limit = chat.limit?.let { old -> old.plan?.let { LimitView(plan = it, options = old.options) } }
    val cleared = chat.copy(limit = limit)
    return withStatus(cleared, ownStatus(cleared)).summarized { it.copy(resumesAt = null) }
}

// ---- Helpers ----

private fun ScriptedNode.edit(intent: ChatIntent, change: (ChatState) -> ChatState): IntentResult {
    updateChat(intent.chatId, create = false, change)
    return accepted(intent)
}

private fun ScriptedNode.node(intent: Intent, change: (NodeState) -> NodeState): IntentResult {
    setState(change)
    return accepted(intent)
}

private fun ScriptedNode.engine(intent: Intent, kind: Engine, change: (EngineState) -> EngineState): IntentResult {
    if (state.value.engines.none { it.kind == kind }) return refused(intent, RefusalCode.NOT_FOUND, "This node has no such engine.")
    return node(intent) { node -> node.copy(engines = node.engines.map { if (it.kind == kind) change(it) else it }) }
}

private fun ScriptedNode.newChatId(): String {
    var id: String
    do id = nextId("chat") while (id in chatFlows)
    return id
}

private fun ScriptedNode.nextPinOrder(chatId: String): Long =
    (chatFlows.values.mapNotNull { it.value.summary }.filter { it.pinned && it.id != chatId }.maxOfOrNull { it.pinOrder } ?: 0) + 1

internal fun accepted(intent: Intent): IntentResult = IntentResult.Accepted(intent.id)

internal fun refused(intent: Intent, code: RefusalCode, message: String): IntentResult = IntentResult.Refused(intent.id, code, message)

internal fun noSuchTurn(intent: Intent): IntentResult = refused(intent, RefusalCode.NOT_FOUND, "That queued turn does not exist.")

private fun noStop(intent: Intent): IntentResult = refused(intent, RefusalCode.CONFLICT, "No stop of this chat is under way.")

private fun notAnOption(intent: Intent): IntentResult = refused(intent, RefusalCode.INVALID, "That target is not one of the chat's options.")

internal fun FileRef.sameFile(other: FileRef): Boolean = chatId == other.chatId && root == other.root && path == other.path

private fun folderName(path: String): String = path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
