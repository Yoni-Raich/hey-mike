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

import dev.androidagent.core.EngineKind
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RuntimePhase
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
import dev.androidagent.node.ClearMemory
import dev.androidagent.node.CloseBlankChat
import dev.androidagent.node.Compact
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.Consent
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.DownloadUpdate
import dev.androidagent.node.EditQueued
import dev.androidagent.node.EngineDefault
import dev.androidagent.node.EngineState
import dev.androidagent.node.FileEntry
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LimitView
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.MovePin
import dev.androidagent.node.NodeState
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.PinChat
import dev.androidagent.node.PostStatusNote
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.RefreshModels
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RemoveCodexAccount
import dev.androidagent.node.RenameChat
import dev.androidagent.node.RenameNode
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
    if (intent is ChatIntent && intent.chatId !in chatFlows) return refused(intent, RefusalCode.NOT_FOUND, "This chat does not exist.")
    val accepted = IntentResult.Accepted(intent.id)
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
            accepted
        }
        is DeleteChat -> {
            removeChat(intent.chatId)
            accepted
        }
        is SetChatFolder -> {
            if (!current(intent.chatId).composer.canChangeFolder) {
                return refused(intent, RefusalCode.CONFLICT, "The folder can change only before the first message.")
            }
            val folder = intent.folder?.let { ChatFolder(path = it, name = folderName(it)) }
            edit(intent) { chat -> chat.summarized { it.copy(folder = folder) } }
        }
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
        is PickModel -> edit(intent) { it.copy(models = it.models.copy(engine = intent.engine, model = intent.model)) }
        is PickEffort -> edit(intent) { it.copy(models = it.models.copy(effort = intent.effort)) }
        is StageFiles -> stageFiles(intent)
        is StageChatFile -> {
            if (intent.file.chatId != intent.chatId) return refused(intent, RefusalCode.INVALID, "That file belongs to another chat.")
            edit(intent) { chat -> chat.copy(staged = chat.staged.filterNot { it.sameFile(intent.file) } + intent.file) }
        }
        is UnstageFile -> edit(intent) { chat -> chat.copy(staged = chat.staged.filterNot { it.sameFile(intent.file) }) }
        is PostStatusNote -> edit(intent) { chat ->
            val models = chat.models
            val text = "Engine: ${models.engine}, model: ${models.model ?: "default"}, effort: ${models.effort ?: "default"}"
            chat.copy(messages = chat.messages + message(MessageRole.NOTE, text))
        }
        is Submit -> submit(intent)

        // ---- Runs and queues ----
        is StopChat -> {
            stopChat(intent.chatId)
            accepted
        }
        is StopAll -> {
            for (chatId in chatFlows.keys.toList()) stopChat(chatId)
            accepted
        }
        is ResumeQueue -> edit(intent) { chat ->
            chat.copy(queued = chat.queued.map { it.copy(held = false) }, queueHeld = false)
                .summarized { if (it.status == ChatStatus.QUEUE_HELD) it.copy(status = ChatStatus.STOPPED) else it }
        }
        is CancelQueued -> {
            if (current(intent.chatId).queued.none { it.id == intent.turnId }) return noSuchTurn(intent)
            edit(intent) { chat -> chat.copy(queued = chat.queued.filterNot { it.id == intent.turnId }).queueSettled() }
        }
        is EditQueued -> {
            if (current(intent.chatId).queued.none { it.id == intent.turnId }) return noSuchTurn(intent)
            edit(intent) { chat -> chat.copy(queued = chat.queued.map { if (it.id == intent.turnId) it.copy(text = intent.text) else it }) }
        }
        is SendQueuedNow -> {
            val item = current(intent.chatId).queued.firstOrNull { it.id == intent.turnId } ?: return noSuchTurn(intent)
            val message = message(MessageRole.USER, item.text, item.attachments)
            edit(intent) { chat ->
                chat.copy(queued = chat.queued - item, messages = chat.messages + message).queueSettled()
                    .summarized { it.copy(blank = false, lastActivityAt = message.createdAt) }
            }
        }
        is AnswerApproval -> answerApproval(intent)
        is AnswerQuestion -> answerQuestion(intent)
        is AnswerPanel -> answerPanel(intent)
        is Compact -> accepted

        // ---- Limits ----
        is SaveLimitPlan -> edit(intent) { it.copy(limit = (it.limit ?: LimitView()).copy(plan = intent.plan)) }
        is ContinueAtReset -> edit(intent) { withStatus(it, ChatStatus.WAITING_FOR_RESET) }
        is CancelLimitWait -> edit(intent) { withStatus(it, ChatStatus.LIMIT_REACHED) }
        is ContinueAfterLimit -> clearLimit(intent)
        is SwitchAfterLimit -> clearLimit(intent)
        is DismissLimit -> clearLimit(intent)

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
        is PrepareEngine -> engine(intent, intent.engine) { it.copy(runtime = it.runtime.copy(phase = RuntimePhase.READY)) }
        is StartSignIn -> engine(intent, intent.engine) {
            it.copy(
                signIn = SignIn.InProgress(
                    loginUrl = "https://example.invalid/sign-in", userCode = "TEST-CODE", needsPastedCode = intent.engine == EngineKind.CLAUDE,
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

        // ---- Accepted and changing nothing, on purpose: a test moves these with setState. ----
        is AddCodexAccount, is RefreshAccount, is RefreshUsage, is RefreshModels,
        is RestoreMemoryBackup, is RunMemoryReviewNow,
        is CheckForUpdate, is DownloadUpdate, is InstallUpdate,
        is AcknowledgeRequest -> accepted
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

// ---- Chats ----

private fun ScriptedNode.submit(intent: Submit): IntentResult {
    val chat = current(intent.chatId)
    if (!chat.composer.canSubmit) return refused(intent, RefusalCode.NOT_READY, "This chat cannot take a message now.")
    if (intent.delivery != Delivery.AUTO && intent.delivery !in chat.composer.choices) {
        return refused(intent, RefusalCode.INVALID, "This chat does not offer that delivery now.")
    }
    val delivery = if (intent.delivery == Delivery.AUTO) chat.composer.delivery else intent.delivery
    if (delivery == Delivery.QUEUE) {
        val item = QueuedItem(
            id = nextId("queued"), chatId = intent.chatId, text = intent.text, attachments = chat.staged,
            engine = chat.models.engine, model = chat.models.model, effort = chat.models.effort,
            planMode = chat.planMode, held = chat.queueHeld,
        )
        updateChat(intent.chatId, create = false) {
            it.copy(queued = it.queued + item, staged = emptyList(), draft = it.draft.copy(text = ""))
        }
        return IntentResult.Accepted(intent.id, item.id)
    }
    val message = message(MessageRole.USER, intent.text, chat.staged)
    updateChat(intent.chatId, create = false) { current ->
        current.copy(
            messages = current.messages + message,
            staged = emptyList(),
            draft = current.draft.copy(text = ""),
            composer = current.composer.copy(canChangeFolder = false),
        ).summarized { it.copy(blank = false, lastActivityAt = message.createdAt) }
    }
    return IntentResult.Accepted(intent.id, message.id)
}

private fun ScriptedNode.movePin(intent: MovePin): IntentResult {
    val pinned = chatFlows.values.mapNotNull { it.value.summary }.filter { it.pinned }
    if (pinned.none { it.id == intent.chatId }) return refused(intent, RefusalCode.INVALID, "Only a pinned chat can move.")
    val before = intent.beforeChatId
    if (before != null && pinned.none { it.id == before }) return refused(intent, RefusalCode.INVALID, "There is no pinned chat to move before.")
    if (before == intent.chatId) return IntentResult.Accepted(intent.id)
    val order = pinned.sortedWith(compareBy({ it.pinOrder }, { it.id })).map { it.id }.toMutableList()
    order.remove(intent.chatId)
    order.add(if (before == null) order.size else order.indexOf(before), intent.chatId)
    order.forEachIndexed { index, chatId ->
        updateChat(chatId, create = false) { chat -> chat.summarized { it.copy(pinOrder = index + 1L) } }
    }
    return IntentResult.Accepted(intent.id)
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

// ---- Runs and queues ----

/** Stop the chat's run, as `StopChat` does. The stopped state is written before the script is cancelled. */
private fun ScriptedNode.stopChat(chatId: String) {
    val run = playing.remove(chatId)
    updateChat(chatId, create = false) { chat ->
        val live = chat.run.active || run != null || chat.summary?.status == ChatStatus.STOP_UNCONFIRMED
        val queued = chat.queued.map { it.copy(held = true) }
        val held = queued.isNotEmpty()
        var next = chat.copy(queued = queued, queueHeld = held)
        if (live) {
            next = next.copy(
                run = chat.run.ended(RunPhase.IDLE, RunOutcome.STOPPED, "Stopped").copy(stopConfirmed = true),
                messages = chat.messages.map { if (it.state == MessageState.STREAMING) it.copy(state = MessageState.INTERRUPTED) else it },
                composer = chat.composer.idle(),
            )
        }
        when {
            held -> withStatus(next, ChatStatus.QUEUE_HELD)
            live -> withStatus(next, ChatStatus.STOPPED)
            else -> next
        }
    }
    run?.job?.cancel()
}

private fun ScriptedNode.answerApproval(intent: AnswerApproval): IntentResult {
    val card = current(intent.chatId).run.approval
    if (card == null || card.requestId != intent.requestId) return refused(intent, RefusalCode.NOT_FOUND, "No approval waits for that answer.")
    if (intent.choice !in card.choices) return refused(intent, RefusalCode.INVALID, "That choice was not offered.")
    val scripted = intent.chatId in playing
    if (intent.choice == ApprovalChoice.DENY) {
        val note = message(MessageRole.NOTE, "You denied: ${card.title}")
        val run = playing.remove(intent.chatId)
        updateChat(intent.chatId, create = false) { chat ->
            val denied = chat.copy(messages = chat.messages + note, run = chat.run.copy(approval = null))
            if (scripted) completed(denied) else settled(denied, stopped = true)
        }
        run?.job?.cancel()
    } else {
        answered(intent.chatId, scripted) { it.copy(run = it.run.copy(approval = null)) }
    }
    return IntentResult.Accepted(intent.id)
}

private fun ScriptedNode.answerQuestion(intent: AnswerQuestion): IntentResult {
    val question = current(intent.chatId).run.question
    if (question == null || question.id != intent.questionId) return refused(intent, RefusalCode.NOT_FOUND, "No question waits for that answer.")
    answered(intent.chatId, intent.chatId in playing) { it.copy(run = it.run.copy(question = null), composer = it.composer.copy(answersRequest = false)) }
    return IntentResult.Accepted(intent.id)
}

private fun ScriptedNode.answerPanel(intent: AnswerPanel): IntentResult {
    val panel = current(intent.chatId).run.panel
    if (panel == null || panel.id != intent.panelId) return refused(intent, RefusalCode.NOT_FOUND, "No panel waits for that answer.")
    answered(intent.chatId, intent.chatId in playing) { it.copy(run = it.run.copy(panel = null)) }
    return IntentResult.Accepted(intent.id)
}

/** A card was answered: a playing script goes on; without one the run ends as done. */
private fun ScriptedNode.answered(chatId: String, scripted: Boolean, clearCard: (ChatState) -> ChatState) {
    updateChat(chatId, create = false) { chat ->
        val cleared = clearCard(chat)
        if (scripted) resumed(cleared) else settled(cleared, stopped = false)
    }
    if (scripted) wake(chatId)
}

/** The run of a chat with no playing script, ended after the user answered its card. */
private fun ScriptedNode.settled(chat: ChatState, stopped: Boolean): ChatState {
    val run = if (stopped) {
        chat.run.ended(RunPhase.IDLE, RunOutcome.STOPPED, "Stopped").copy(stopConfirmed = true)
    } else {
        chat.run.ended(RunPhase.IDLE, RunOutcome.COMPLETED, "Done")
    }
    val settled = chat.copy(run = run, composer = chat.composer.idle())
    return withStatus(settled, if (stopped) ChatStatus.STOPPED else ChatStatus.DONE).summarized { it.copy(unread = false) }
}

/** After a queued item left: an empty queue is no longer held. */
private fun ChatState.queueSettled(): ChatState =
    if (queued.isNotEmpty() || !queueHeld) {
        this
    } else {
        copy(queueHeld = false).summarized { if (it.status == ChatStatus.QUEUE_HELD) it.copy(status = ChatStatus.STOPPED) else it }
    }

// ---- Limits ----

private fun ScriptedNode.clearLimit(intent: ChatIntent): IntentResult = edit(intent) { chat ->
    withStatus(chat.copy(limit = null), ChatStatus.IDLE).summarized { it.copy(resumesAt = null) }
}

// ---- Helpers ----

private fun ScriptedNode.withStatus(chat: ChatState, status: ChatStatus): ChatState {
    val now = clock()
    return chat.summarized { if (it.status == status) it else it.copy(status = status, statusDetail = null, statusSince = now) }
}

private fun ScriptedNode.edit(intent: ChatIntent, change: (ChatState) -> ChatState): IntentResult {
    updateChat(intent.chatId, create = false, change)
    return IntentResult.Accepted(intent.id)
}

private fun ScriptedNode.node(intent: Intent, change: (NodeState) -> NodeState): IntentResult {
    setState(change)
    return IntentResult.Accepted(intent.id)
}

private fun ScriptedNode.engine(intent: Intent, kind: EngineKind, change: (EngineState) -> EngineState): IntentResult {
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

private fun refused(intent: Intent, code: RefusalCode, message: String): IntentResult = IntentResult.Refused(intent.id, code, message)

private fun noSuchTurn(intent: Intent): IntentResult = refused(intent, RefusalCode.NOT_FOUND, "That queued turn does not exist.")

private fun FileRef.sameFile(other: FileRef): Boolean = chatId == other.chatId && root == other.root && path == other.path

private fun folderName(path: String): String = path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
