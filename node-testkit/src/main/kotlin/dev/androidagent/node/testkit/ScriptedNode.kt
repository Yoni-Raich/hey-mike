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
import dev.androidagent.core.LimitStop
import dev.androidagent.core.LimitTarget
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.RunPhase
import dev.androidagent.core.UserQuestion
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.CancelQueued
import dev.androidagent.node.ChatFolder
import dev.androidagent.node.ChatIntent
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.ComposerState
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.EditQueued
import dev.androidagent.node.FileEntry
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LimitView
import dev.androidagent.node.LocalNode
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.ModelSelection
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.PinChat
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RenameChat
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.RunView
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.SetChatFolder
import dev.androidagent.node.SetPermission
import dev.androidagent.node.SetPlanMode
import dev.androidagent.node.StageChatFile
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.UiRequest
import dev.androidagent.node.UnstageFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.io.File

/**
 * A fake [LocalNode] that a test or a UI preview scripts. It is not a model of the real
 * node's rules: its default handling exists so that a UI can be clicked through.
 *
 * Every read gives a snapshot. All state changes happen under one lock, so concurrent
 * callers never see a half-made change, and an intent id acts once however many callers
 * perform it at the same time. Handlers given to [onIntent] and [onQuery] run outside that
 * lock and may call any method of the node.
 *
 * `NodeState.chats` and `NodeState.queue` are always made from the chats: [setState] cannot
 * change them, and [setChat] keeps them in step. A chat's `summary.id` and
 * `summary.queuedCount` are kept equal to its id and its queued items.
 */
class ScriptedNode(
    override val info: NodeInfo = NodeInfo(id = "node-test", kind = NodeKind.DESKTOP, appVersion = "0.0.0-test"),
    initial: NodeState = NodeState(phase = NodePhase.READY),
    private val clock: () -> Long = { 0L },
) : LocalNode {
    private val lock = Any()
    private val chatFlows = HashMap<String, MutableStateFlow<ChatState>>()
    /** Chat ids, newest first; the order among chats with the same `lastActivityAt`. */
    private val chatOrder = mutableListOf<String>()
    private val nodeState = MutableStateFlow(initial)
    private val performedList = mutableListOf<Intent>()
    private val pending = HashMap<String, CompletableDeferred<IntentResult>>()
    private val results = HashMap<String, IntentResult>()
    private val intentHandlers = mutableListOf<suspend ScriptedNode.(Intent) -> IntentResult?>()
    private val queryHandlers = mutableListOf<suspend ScriptedNode.(Query) -> QueryResult?>()
    private val localFiles = LinkedHashMap<FileKey, Pair<FileRef, File>>()
    private val playing = HashMap<String, PlayingRun>()
    private val requestChannel = Channel<UiRequest>(Channel.UNLIMITED)
    private var sequence = 0L

    init {
        require(initial.queue.all { item -> initial.chats.any { it.id == item.chatId } }) { "Every queued item belongs to a chat of the state" }
        for (summary in initial.chats) {
            val chat = ChatState(chatId = summary.id, summary = summary, queued = initial.queue.filter { it.chatId == summary.id })
            chatFlows[summary.id] = MutableStateFlow(normalize(summary.id, chat, null))
            chatOrder += summary.id
        }
        publish()
    }

    override val state: StateFlow<NodeState> = nodeState.asStateFlow()

    /** What the node asks a UI to do. Each request goes to one collector, and waits in a buffer until one collects. */
    override val requests: Flow<UiRequest> = requestChannel.receiveAsFlow()

    /** Every intent received, in order, including ones refused. A repeated id is listed once. */
    val performed: List<Intent>
        get() = synchronized(lock) { performedList.toList() }

    override fun chat(chatId: String): Flow<ChatState> = flow {
        val chat = synchronized(lock) { chatFlows[chatId] }
        if (chat == null) {
            emit(ChatState(chatId = chatId, gone = true))
        } else {
            emitAll(chat.transformWhile { emit(it); !it.gone })
        }
    }

    /** Change the node's state. `chats` and `queue` are made from the chats again afterwards; change them with [setChat]. */
    fun setState(change: (NodeState) -> NodeState) {
        synchronized(lock) {
            nodeState.value = change(nodeState.value)
            publish()
        }
    }

    /** Change one chat. Creates it when absent, and keeps `NodeState.chats` equal to the chats' summaries. */
    fun setChat(chatId: String, change: (ChatState) -> ChatState) {
        updateChat(chatId, create = true, change)
    }

    /** Remove a chat as a delete does: a script it plays ends, and its collectors get `gone = true`. */
    fun removeChat(chatId: String) {
        synchronized(lock) {
            playing.remove(chatId)?.job?.cancel()
            val chat = chatFlows.remove(chatId) ?: return
            chatOrder.remove(chatId)
            chat.value = ChatState(chatId = chatId, gone = true)
            publish()
        }
    }

    /** Send [request] to a UI through [requests]. */
    fun request(request: UiRequest) {
        requestChannel.trySend(request)
    }

    /** Runs before the default handling. Returning null lets the default handle the intent. Handlers run in the order given. */
    fun onIntent(handler: suspend ScriptedNode.(Intent) -> IntentResult?) {
        synchronized(lock) { intentHandlers += handler }
    }

    /** Runs before the default answer. Returning null lets the default answer. Handlers run in the order given. */
    fun onQuery(handler: suspend ScriptedNode.(Query) -> QueryResult?) {
        synchronized(lock) { queryHandlers += handler }
    }

    /** Files that `localFile` answers, by reference: the chat, root and path of [ref]. */
    fun putLocalFile(ref: FileRef, file: File) {
        synchronized(lock) { localFiles[FileKey(ref)] = ref to file }
    }

    override fun localFile(ref: FileRef): File? = synchronized(lock) { localFiles[FileKey(ref)]?.second }

    /**
     * Play [script] as the run of [chatId], creating the chat when absent. Suspends until the
     * script ends, is stopped, or waits for the user. The script runs on the caller's
     * dispatcher, so under `runTest` its time is the test's virtual time; once it waits for the
     * user it goes on by itself after the answer. Cancelling the caller before then ends the
     * script and leaves the chat as it was at that moment. A chat plays one script at a time.
     */
    suspend fun play(chatId: String, script: ScriptedRun) {
        val run = PlayingRun(chatId)
        val scope = CoroutineScope(currentCoroutineContext().minusKey(Job) + Job())
        run.job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                runScript(run, script)
            } finally {
                run.released.complete(Unit)
                synchronized(lock) { if (playing[chatId] === run) playing.remove(chatId) }
            }
        }
        synchronized(lock) {
            check(chatId !in playing) { "The chat $chatId already plays a script" }
            playing[chatId] = run
            updateChat(chatId, create = true) { started(it, nextId("run")) }
        }
        run.job.start()
        try {
            run.released.await()
        } catch (e: CancellationException) {
            run.job.cancel()
            throw e
        }
    }

    override suspend fun perform(intent: Intent): IntentResult {
        var first = false
        val answer = synchronized(lock) {
            pending.getOrPut(intent.id) {
                first = true
                performedList += intent
                CompletableDeferred()
            }
        }
        if (!first) return answer.await()
        val result = try {
            val handlers = synchronized(lock) { intentHandlers.toList() }
            var handled: IntentResult? = null
            for (handler in handlers) {
                handled = handler(this, intent)
                if (handled != null) break
            }
            handled ?: synchronized(lock) { handle(intent) }
        } catch (t: Throwable) {
            answer.completeExceptionally(t)
            throw t
        }
        synchronized(lock) { results[intent.id] = result }
        answer.complete(result)
        return result
    }

    override suspend fun ask(query: Query): QueryResult {
        val handlers = synchronized(lock) { queryHandlers.toList() }
        for (handler in handlers) handler(this, query)?.let { return it }
        return synchronized(lock) {
            when (query) {
                is Query.Outcome -> QueryResult.Outcome(results[query.intentId])
                is Query.Files -> QueryResult.Files(
                    localFiles.values
                        .filter { (ref, _) -> ref.chatId == query.chatId && ref.root == query.root && ref.path.substringBeforeLast('/', "") == query.folder }
                        .sortedBy { (ref, _) -> ref.path }
                        .map { (ref, file) -> FileEntry(ref = ref, isDirectory = false, modifiedAt = file.lastModified()) },
                )
                Query.MemoryProfile -> QueryResult.MemoryProfile(text = "")
                is Query.SearchChats -> QueryResult.Chats(hits = emptyList())
            }
        }
    }

    // ---- Default handling. Runs under the lock. ----

    private fun handle(intent: Intent): IntentResult {
        if (intent is ChatIntent && intent.chatId !in chatFlows) return refused(intent, RefusalCode.NOT_FOUND, "This chat does not exist.")
        val accepted = IntentResult.Accepted(intent.id)
        return when (intent) {
            is CreateChat -> {
                val chatId = newChatId()
                val engine = intent.engine ?: nodeState.value.settings.defaultEngine
                val folder = intent.folder?.let { ChatFolder(path = it, name = folderName(it)) }
                updateChat(chatId, create = true) { blankChat(chatId, engine, folder) }
                IntentResult.Accepted(intent.id, chatId)
            }
            is DeleteChat -> {
                removeChat(intent.chatId)
                accepted
            }
            is RenameChat -> edit(intent) { chat -> chat.summarized { it.copy(title = intent.title, titlePending = false) } }
            is PinChat -> edit(intent) { chat ->
                val order = if (intent.pinned) nextPinOrder(intent.chatId) else 0
                chat.summarized { it.copy(pinned = intent.pinned, pinOrder = order) }
            }
            is MarkSeen -> edit(intent) { chat -> chat.summarized { it.copy(unread = false) } }
            is MarkUnread -> edit(intent) { chat -> chat.summarized { it.copy(unread = true) } }
            is SaveDraft -> edit(intent) { it.copy(draft = it.draft.copy(text = intent.text)) }
            is SetPlanMode -> edit(intent) { it.copy(planMode = intent.on) }
            is SetChatFolder -> {
                if (!current(intent.chatId).composer.canChangeFolder) {
                    return refused(intent, RefusalCode.CONFLICT, "The folder can change only before the first message.")
                }
                val folder = intent.folder?.let { ChatFolder(path = it, name = folderName(it)) }
                edit(intent) { chat -> chat.summarized { it.copy(folder = folder) } }
            }
            is SetPermission -> edit(intent) { it.copy(permission = intent.level) }
            is PickModel -> edit(intent) { it.copy(models = it.models.copy(engine = intent.engine, model = intent.model)) }
            is PickEffort -> edit(intent) { it.copy(models = it.models.copy(effort = intent.effort)) }
            is StageChatFile -> {
                if (intent.file.chatId != intent.chatId) return refused(intent, RefusalCode.INVALID, "That file belongs to another chat.")
                edit(intent) { chat ->
                    if (chat.staged.any { it.sameFile(intent.file) }) chat else chat.copy(staged = chat.staged + intent.file)
                }
            }
            is UnstageFile -> edit(intent) { chat -> chat.copy(staged = chat.staged.filterNot { it.sameFile(intent.file) }) }
            is Submit -> submit(intent)
            is StopChat -> {
                stop(intent.chatId)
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
            else -> accepted
        }
    }

    private fun submit(intent: Submit): IntentResult {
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

    private fun stop(chatId: String) {
        val run = playing.remove(chatId)
        run?.job?.cancel()
        updateChat(chatId, create = false) { chat ->
            val live = chat.run.active || run != null
            val queued = chat.queued.map { it.copy(held = true) }
            val held = queued.isNotEmpty()
            var next = chat.copy(queued = queued, queueHeld = held)
            if (live) {
                next = next.copy(
                    run = chat.run.copy(
                        phase = RunPhase.IDLE, outcome = RunOutcome.STOPPED, stopConfirmed = true, status = "Stopped",
                        tool = null, approval = null, question = null, panel = null,
                    ),
                    messages = chat.messages.map { if (it.state == MessageState.STREAMING) it.copy(state = MessageState.INTERRUPTED) else it },
                    composer = chat.composer.idle(),
                )
            }
            val status = when {
                held -> ChatStatus.QUEUE_HELD
                live -> ChatStatus.STOPPED
                else -> null
            }
            val now = clock()
            next.summarized { if (status == null || it.status == status) it else it.copy(status = status, statusDetail = null, statusSince = now) }
        }
    }

    private fun answerApproval(intent: AnswerApproval): IntentResult {
        val card = current(intent.chatId).run.approval
        if (card == null || card.requestId != intent.requestId) return refused(intent, RefusalCode.NOT_FOUND, "No approval waits for that answer.")
        if (intent.choice !in card.choices) return refused(intent, RefusalCode.INVALID, "That choice was not offered.")
        if (intent.choice == ApprovalChoice.DENY) {
            playing.remove(intent.chatId)?.job?.cancel()
            val note = message(MessageRole.NOTE, "You denied: ${card.title}")
            updateChat(intent.chatId, create = false) { chat ->
                completed(chat.copy(messages = chat.messages + note, run = chat.run.copy(approval = null)))
            }
        } else {
            updateChat(intent.chatId, create = false) { chat -> resumed(chat.copy(run = chat.run.copy(approval = null))) }
            playing[intent.chatId]?.let { run -> run.waiting?.complete(Unit); run.waiting = null }
        }
        return IntentResult.Accepted(intent.id)
    }

    private fun answerQuestion(intent: AnswerQuestion): IntentResult {
        val question = current(intent.chatId).run.question
        if (question == null || question.id != intent.questionId) return refused(intent, RefusalCode.NOT_FOUND, "No question waits for that answer.")
        updateChat(intent.chatId, create = false) { chat ->
            resumed(chat.copy(run = chat.run.copy(question = null), composer = chat.composer.copy(answersRequest = false)))
        }
        playing[intent.chatId]?.let { run -> run.waiting?.complete(Unit); run.waiting = null }
        return IntentResult.Accepted(intent.id)
    }

    // ---- Scripts ----

    private class PlayingRun(val chatId: String) {
        lateinit var job: Job
        /** Completed when [ScriptedNode.play] may return. */
        val released = CompletableDeferred<Unit>()
        /** Completed by the user's answer; set under the lock. */
        var waiting: CompletableDeferred<Unit>? = null
    }

    private suspend fun runScript(run: PlayingRun, script: ScriptedRun) {
        for (step in script.steps) {
            when (step) {
                is ScriptedRun.Step.Thinking -> {
                    write(run) { it.working(RunPhase.THINKING, "Thinking", detail = null) }
                    delay(step.millis)
                }
                is ScriptedRun.Step.Activity -> {
                    write(run) { chat ->
                        chat.copy(messages = chat.messages + message(MessageRole.TOOL, step.text)).working(RunPhase.TOOL, step.text, detail = step.text)
                    }
                    delay(step.millis)
                }
                is ScriptedRun.Step.Approval -> park(run) { chat ->
                    val now = clock()
                    val card = ApprovalCard(
                        requestId = nextId("approval"), title = step.title, summary = step.command ?: step.title,
                        command = step.command, choices = step.choices, waitingSince = now,
                    )
                    chat.copy(run = chat.run.copy(approval = card))
                        .summarized { it.copy(status = ChatStatus.NEEDS_APPROVAL, statusDetail = step.command ?: step.title, statusSince = now) }
                }
                is ScriptedRun.Step.Question -> park(run) { chat ->
                    val now = clock()
                    val question = UserQuestion(id = nextId("question"), question = step.question, options = step.options)
                    chat.copy(run = chat.run.copy(question = question), composer = chat.composer.copy(answersRequest = true))
                        .summarized { it.copy(status = ChatStatus.NEEDS_ANSWER, statusDetail = step.question, statusSince = now) }
                }
                is ScriptedRun.Step.Reply -> stream(run, step)
                is ScriptedRun.Step.Fail -> {
                    write(run, ends = true) { failed(it, step.message) }
                    return
                }
                is ScriptedRun.Step.LimitReached -> {
                    write(run, ends = true) { limited(it, step.resetsAt) }
                    return
                }
            }
        }
        write(run, ends = true) { completed(it) }
    }

    private suspend fun park(run: PlayingRun, change: (ChatState) -> ChatState) {
        val answered = CompletableDeferred<Unit>()
        write(run) { chat ->
            run.waiting = answered
            change(chat)
        }
        run.released.complete(Unit)
        answered.await()
    }

    private suspend fun stream(run: PlayingRun, step: ScriptedRun.Step.Reply) {
        val id = nextId("message")
        val createdAt = clock()
        for (part in 1..step.chunks) {
            val last = part == step.chunks
            val message = ChatMessageView(
                id = id, role = MessageRole.ASSISTANT, text = step.text.substring(0, step.text.length * part / step.chunks),
                createdAt = createdAt, state = if (last) MessageState.COMPLETE else MessageState.STREAMING,
            )
            write(run) { chat ->
                val messages = if (chat.messages.any { it.id == id }) chat.messages.map { if (it.id == id) message else it } else chat.messages + message
                chat.copy(messages = messages).working(RunPhase.THINKING, "Writing", detail = null)
            }
            if (!last) yield()
        }
    }

    /** Change the chat for [run], or end the script when [run] no longer plays. */
    private fun write(run: PlayingRun, ends: Boolean = false, change: (ChatState) -> ChatState) {
        synchronized(lock) {
            if (playing[run.chatId] !== run) throw CancellationException("The run of ${run.chatId} no longer plays")
            updateChat(run.chatId, create = false, change)
            if (ends) playing.remove(run.chatId)
        }
    }

    // ---- Chat states ----

    private fun started(chat: ChatState, runId: String): ChatState {
        val now = clock()
        return chat.copy(
            run = RunView(phase = RunPhase.STARTING, runId = runId, status = "Starting", startedAt = now),
            composer = chat.composer.copy(
                canStop = true, delivery = Delivery.STEER, choices = setOf(Delivery.STEER, Delivery.QUEUE),
                forced = null, answersRequest = false, canChangeFolder = false,
            ),
            limit = chat.limit?.plan?.let { LimitView(plan = it) },
        ).summarized {
            it.copy(status = ChatStatus.WORKING, statusDetail = null, statusSince = now, lastActivityAt = now, blank = false, resumesAt = null)
        }
    }

    private fun ChatState.working(phase: RunPhase, status: String, detail: String?): ChatState {
        val now = clock()
        return copy(run = run.copy(phase = phase, status = status))
            .summarized { it.copy(status = ChatStatus.WORKING, statusDetail = detail, lastActivityAt = now) }
    }

    /** The chat after the user answered a waiting card: working again. */
    private fun resumed(chat: ChatState): ChatState {
        val now = clock()
        return chat.summarized { it.copy(status = ChatStatus.WORKING, statusDetail = null, statusSince = now) }
    }

    private fun completed(chat: ChatState): ChatState {
        val now = clock()
        val preview = chat.messages.lastOrNull { it.role == MessageRole.ASSISTANT }?.text?.lineSequence()?.firstOrNull()
        return chat.copy(
            run = chat.run.ended(RunPhase.IDLE, RunOutcome.COMPLETED, "Done"),
            composer = chat.composer.idle(),
        ).summarized {
            it.copy(
                status = ChatStatus.DONE, statusDetail = null, statusSince = now, lastActivityAt = now, unread = true,
                preview = preview ?: it.preview,
            )
        }
    }

    private fun failed(chat: ChatState, message: String): ChatState {
        val now = clock()
        return chat.copy(
            run = chat.run.ended(RunPhase.ERROR, RunOutcome.FAILED, "Failed").copy(failure = message),
            messages = chat.messages.map { if (it.state == MessageState.STREAMING) it.copy(state = MessageState.ERROR) else it },
            composer = chat.composer.idle(),
        ).summarized {
            it.copy(status = ChatStatus.FAILED, statusDetail = message, statusSince = now, lastActivityAt = now, unread = true)
        }
    }

    private fun limited(chat: ChatState, resetsAt: Long): ChatState {
        val now = clock()
        val stop = LimitStop(sessionId = chat.chatId, target = LimitTarget(chat.models.engine), resetsAt = resetsAt, stoppedAt = now)
        return chat.copy(
            run = chat.run.ended(RunPhase.IDLE, RunOutcome.FAILED, "Usage limit reached"),
            composer = chat.composer.idle(),
            limit = LimitView(plan = chat.limit?.plan, stop = stop),
        ).summarized {
            it.copy(status = ChatStatus.LIMIT_REACHED, statusDetail = null, statusSince = now, lastActivityAt = now, resumesAt = resetsAt)
        }
    }

    private fun RunView.ended(phase: RunPhase, outcome: RunOutcome, status: String): RunView =
        copy(phase = phase, outcome = outcome, status = status, tool = null, approval = null, question = null, panel = null)

    private fun ComposerState.idle(): ComposerState =
        copy(canStop = false, delivery = Delivery.SEND, choices = setOf(Delivery.SEND), forced = null, answersRequest = false)

    /** After a queued item left: an empty queue is no longer held. */
    private fun ChatState.queueSettled(): ChatState =
        if (queued.isNotEmpty() || !queueHeld) {
            this
        } else {
            copy(queueHeld = false).summarized { if (it.status == ChatStatus.QUEUE_HELD) it.copy(status = ChatStatus.STOPPED) else it }
        }

    private fun blankChat(chatId: String, engine: EngineKind, folder: ChatFolder?): ChatState {
        val now = clock()
        return ChatState(
            chatId = chatId,
            summary = ChatSummary(
                id = chatId, title = "New chat", homeNodeId = info.id, engine = engine,
                createdAt = now, lastActivityAt = now, folder = folder, blank = true,
            ),
            composer = ComposerState(canChangeFolder = true),
            models = ModelSelection(engine = engine),
            permission = nodeState.value.settings.defaultPermission,
        )
    }

    // ---- Bookkeeping. Every function below runs under the lock. ----

    private fun updateChat(chatId: String, create: Boolean, change: (ChatState) -> ChatState): ChatState? = synchronized(lock) {
        val existing = chatFlows[chatId]
        val current = existing?.value ?: if (create) blankChat(chatId, nodeState.value.settings.defaultEngine, null) else return null
        val next = normalize(chatId, change(current), current.summary)
        if (existing == null) {
            chatFlows[chatId] = MutableStateFlow(next)
            chatOrder.add(0, chatId)
        } else {
            existing.value = next
        }
        publish()
        next
    }

    private fun normalize(chatId: String, chat: ChatState, previous: ChatSummary?): ChatState {
        val summary = chat.summary ?: previous ?: blankChat(chatId, nodeState.value.settings.defaultEngine, null).summary!!
        return chat.copy(chatId = chatId, gone = false, summary = summary.copy(id = chatId, queuedCount = chat.queued.size))
    }

    private fun publish() {
        val chats = chatOrder.map { chatFlows.getValue(it).value }.sortedByDescending { it.summary!!.lastActivityAt }
        nodeState.value = nodeState.value.copy(chats = chats.map { it.summary!! }, queue = chats.flatMap { it.queued })
    }

    private fun current(chatId: String): ChatState = chatFlows.getValue(chatId).value

    private fun edit(intent: ChatIntent, change: (ChatState) -> ChatState): IntentResult {
        updateChat(intent.chatId, create = false, change)
        return IntentResult.Accepted(intent.id)
    }

    private fun nextId(prefix: String): String = synchronized(lock) { "$prefix-${++sequence}" }

    private fun newChatId(): String {
        var id: String
        do id = nextId("chat") while (id in chatFlows)
        return id
    }

    private fun nextPinOrder(chatId: String): Long =
        (chatFlows.values.mapNotNull { it.value.summary }.filter { it.pinned && it.id != chatId }.maxOfOrNull { it.pinOrder } ?: 0) + 1

    private fun message(role: String, text: String, attachments: List<FileRef> = emptyList()): ChatMessageView =
        ChatMessageView(id = nextId("message"), role = role, text = text, createdAt = clock(), attachments = attachments)

    private fun refused(intent: Intent, code: RefusalCode, message: String): IntentResult = IntentResult.Refused(intent.id, code, message)

    private fun noSuchTurn(intent: Intent): IntentResult = refused(intent, RefusalCode.NOT_FOUND, "That queued turn does not exist.")

    private inline fun ChatState.summarized(change: (ChatSummary) -> ChatSummary): ChatState = copy(summary = summary?.let(change))

    private fun FileRef.sameFile(other: FileRef): Boolean = chatId == other.chatId && root == other.root && path == other.path

    private data class FileKey(val chatId: String, val root: FileRoot, val path: String) {
        constructor(ref: FileRef) : this(ref.chatId, ref.root, ref.path)
    }

    private fun folderName(path: String): String = path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
}
