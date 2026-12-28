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

import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.ChatFolder
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.CommandView
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Draft
import dev.androidagent.node.Engine
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LocalNode
import dev.androidagent.node.ModelSelection
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.UiRequest
import dev.androidagent.node.inProgress
import dev.androidagent.node.needsYou
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import java.io.File

/**
 * A fake [LocalNode] that a test or a UI preview scripts. It is not a model of every rule of
 * the real node, but every state it shows is one a real node can show: [nodeViolations]
 * states what that means, and the tests check it after every change.
 *
 * Every read gives a snapshot. All state changes happen under one lock, so concurrent
 * callers never see a half-made change, and an intent id acts once however many callers
 * perform it at the same time. A reader of a chat never sees `NodeState.chats` behind it.
 * Handlers given to [onIntent] and [onQuery] run outside that lock and may call any method
 * of the node, except [perform] with the id they are handling.
 *
 * `NodeState.chats` and `NodeState.queue` are always made from the chats: [setState] cannot
 * change them, and [setChat] keeps them in step. A chat's `summary.id`, `queuedCount`,
 * `needsYou` and `inProgress` are always set from its id, its queue and its status.
 *
 * Time. [perform] answers at once and the effect follows, as on a real node. A stop and a
 * compact take [settleMillis]. They are finished by the coroutine of [play] when a script
 * plays in that chat, else by [scope] when there is one, else only when a test calls
 * [settle]. The fake never cancels [scope]. A script given to [play] runs on its caller's
 * dispatcher; an [autoReply] script runs in [scope].
 *
 * Default handling of [perform], after the handlers of [onIntent]:
 * - An id seen before returns the first result again and changes nothing. An id whose first
 *   handling was cancelled is forgotten and runs again. An intent that holds an `UNKNOWN`
 *   value is `Refused(INVALID)`; an intent about a chat that does not exist
 *   `Refused(NOT_FOUND)`.
 * - Runs. A run starts as `STARTING`, offering `QUEUE` only; the script's first step makes it
 *   `WORKING`. `StopChat` makes a live run `STOPPING` and holds its queued turns at once
 *   (`STOPPED`; a turn queued while it stops joins the hold); new tool work of its script
 *   does not start. When the stop finishes the run ends `STOPPED` with its queue held
 *   (`QUEUE_HELD` while it holds items), or, with [stopConfirms] false, the chat is left
 *   `STOP_UNCONFIRMED`. `CheckStop` ends an unconfirmed stop once [stopConfirms] is true;
 *   `ForceStop` ends it as `UNCERTAIN` with `stopConfirmed` false. Both are
 *   `Refused(CONFLICT)` unless a stop could not be confirmed. A stop is
 *   found by the run's stage and its `stopConfirmed` mark, never by the status, which an
 *   earlier status can hide. A stop of a chat with no live run changes nothing; `StopAll`
 *   stops every live run and holds the queue of every chat that has queued items, idle ones
 *   included. A hold ends on `ResumeQueue`, on `SendQueuedNow`, or when the queue empties.
 *   When a run ends, a pending model pick becomes the current one, unless it waits for a
 *   queue that is not empty; such a pick applies once the chat is free and its queue empty.
 * - Statuses follow the contract's precedence: a card, a held queue, or a helper in
 *   `helpers` that waits for the user can hide the run's own status; `fromHelper` is true
 *   when a helper's need is what shows. A chat has at most one pending settle; [settle],
 *   a new stop or compact, and [removeChat] cancel the old one.
 * - `Submit`: while a question waits it answers it. A `/` text whose first word is a listed
 *   command adds no message; of the built-in commands every new chat lists, `/compact`
 *   compacts, `/plan` turns plan mode over, `/status` posts the status note and `/rename`
 *   renames (`Refused(INVALID)` with no name). Otherwise it follows `composer.delivery`
 *   for AUTO: SEND appends a user message, STEER one marked `steered`, QUEUE adds a queued
 *   item. A refused `Submit` puts its text in the draft, raising `draft.version`, when the
 *   draft is empty or still holds that text. With [autoReply] and an active [scope], a SEND,
 *   and the first queued item when a run completes or `ResumeQueue` frees an idle chat's
 *   queue, start the script [autoReply] returns.
 * - `EditAndRun`: with a free chat, the user's message and all after it go and the text is sent in
 *   their place, as a SEND that leaves the draft alone. `Refused(BUSY)` with a live run, a compact,
 *   queued items, a limit that waits or a helper that runs; `Refused(NOT_FOUND)` for a message that
 *   is gone and `Refused(INVALID)` for one that is not the user's. `ContinueInNewChat` adds a chat
 *   with the messages up to there and a note, and answers its id; a message of the user's own waits
 *   as its draft. The reply still being written is `Refused(BUSY)`.
 * - `AnswerApproval`, `AnswerQuestion` and `AnswerPanel` clear the card. With a playing
 *   script, the script goes on, and a DENY appends a note and ends the run as `DONE`: a deny
 *   also ends a waiting script. Without one, the run ends: `DONE` with `unread = false`, or
 *   `STOPPED` after a DENY.
 * - Chats: `CreateChat` adds a blank chat with the node's default permission and answers its
 *   id; `DeleteChat` removes it (`Refused(BUSY)` with a live run); `CloseBlankChat` removes
 *   a blank chat and is accepted with no change for any other. `SetChatFolder` works before
 *   the first message, or when the folder is missing. `PickModel` and `PickEffort` for the
 *   chat's engine apply at once; for another engine, while the chat runs or has queued
 *   turns, they set the pending pick with `waitsForIdle`, which applies when the chat is
 *   free and its queue empty. `Compact` marks the chat compacting until it settles
 *   (`Refused(BUSY)` with a live run). The other chat intents change the matching field;
 *   `StageFiles` stages each path as `attachments/<name>` and makes [localFile] answer it;
 *   `PostStatusNote` appends a note.
 * - Limits need a `limit.stop` (else `Refused(CONFLICT)`) and a target in `limit.options`
 *   (else `Refused(INVALID)`). A script's limit stop offers the other ready engines and, for
 *   a Codex chat, the other saved Codex accounts.
 * - The node: consent, settings, memory, engine runtimes and sign-ins, and Codex accounts
 *   change as their intents say. A sign-in in progress shows `https://example.invalid/sign-in`
 *   and `TEST-CODE`; a completed one is signed in as `personal`. `AcknowledgeRequest` ends a
 *   pending request. `AddCodexAccount`, `RefreshAccount`, `RefreshUsage`, `RefreshModels`,
 *   `RestoreMemoryBackup`, `RunMemoryReviewNow`, `CheckForUpdate`, `DownloadUpdate` and
 *   `InstallUpdate` are accepted and change nothing: a test moves them with [setState].
 *
 * Default answers of [ask]: `Outcome` answers the recorded result (null while the first
 * handling runs), `Files` the files given to [putLocalFile] directly in that folder,
 * `MemoryProfile` the text of the last `WriteMemoryProfile`, and `SearchChats` nothing.
 */
class ScriptedNode(
    override val info: NodeInfo = NodeInfo(id = "node-test", kind = NodeKind.DESKTOP, appVersion = "0.0.0-test", contractVersion = CONTRACT_VERSION),
    initial: NodeState = NodeState(phase = NodePhase.READY),
    internal val clock: () -> Long = { 0L },
    /** Where the fake does work nobody awaits: a stop or compact that settles, an [autoReply]. The caller's; never cancelled here. */
    internal val scope: CoroutineScope? = null,
    /** How long a stop or a compact takes. */
    internal val settleMillis: Long = 0,
) : LocalNode {
    internal val lock = Any()
    internal val chatFlows = HashMap<String, MutableStateFlow<ChatState>>()
    /** Chat ids, newest first; the order among chats with the same `lastActivityAt`. */
    private val chatOrder = mutableListOf<String>()
    private val nodeState = MutableStateFlow(initial)
    private val performedList = mutableListOf<Intent>()
    private val pending = HashMap<String, CompletableDeferred<IntentResult>>()
    internal val results = HashMap<String, IntentResult>()
    private val intentHandlers = mutableListOf<suspend ScriptedNode.(Intent) -> IntentResult?>()
    private val queryHandlers = mutableListOf<suspend ScriptedNode.(Query) -> QueryResult?>()
    internal val localFiles = LinkedHashMap<FileKey, Pair<FileRef, File>>()
    internal val playing = HashMap<String, PlayingRun>()
    /** Jobs made under the lock, started once it is released. */
    internal val launched = mutableListOf<Job>()
    /** The one pending settle of each chat, in [scope]. */
    internal val settleJobs = HashMap<String, Job>()
    /** The text of the last `WriteMemoryProfile`. */
    internal var memoryText = ""
    /** The pending requests, each with the number of the send that made it, so a request sent again is told apart. */
    private val waitingRequests = MutableStateFlow<List<Pair<Long, UiRequest>>>(emptyList())
    private var sequence = 0L
    private var requestSends = 0L
    /** Called under the lock after every change, for the tests of this module. */
    internal var onChange: (() -> Unit)? = null

    /** Whether a stop that finishes is confirmed. When false it leaves the chat `STOP_UNCONFIRMED`. */
    @Volatile
    var stopConfirms: Boolean = true

    /**
     * The script of the turn a `Submit` starts in an idle chat, or null for none. Used only with
     * a [scope]. Runs under the node's lock.
     */
    @Volatile
    var autoReply: ((chatId: String, text: String) -> ScriptedRun?)? = null

    init {
        require(settleMillis >= 0) { "settleMillis must not be negative" }
        require(initial.queue.all { item -> initial.chats.any { it.id == item.chatId } }) { "Every queued item belongs to a chat of the state" }
        for (summary in initial.chats) {
            val chat = ChatState(chatId = summary.id, summary = summary, queued = initial.queue.filter { it.chatId == summary.id })
            chatFlows[summary.id] = MutableStateFlow(normalize(summary.id, chat, null))
            chatOrder += summary.id
        }
        publish(initial, emptyMap())
    }

    override val state: StateFlow<NodeState> = nodeState.asStateFlow()

    /**
     * What the node asks a UI to do. A request stays pending until `AcknowledgeRequest` names
     * it; every collector gets each pending request once, the ones pending when it starts first.
     * A request sent again with the id of a pending one replaces it and reaches every collector
     * again.
     */
    override val requests: Flow<UiRequest> = flow {
        val sent = HashSet<Long>()
        waitingRequests.collect { pending ->
            sent.retainAll(pending.map { it.first }.toSet())
            for ((send, request) in pending) if (sent.add(send)) emit(request)
        }
    }

    /** The requests not acknowledged yet, oldest first. */
    val pendingRequests: List<UiRequest>
        get() = waitingRequests.value.map { it.second }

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

    /** Change the node's state. `chats` and `queue` are made from the chats again before anyone sees it; change them with [setChat]. */
    fun setState(change: (NodeState) -> NodeState) {
        synchronized(lock) {
            publish(change(nodeState.value), emptyMap())
            onChange?.invoke()
        }
    }

    /** Change one chat. Creates it when absent, and keeps `NodeState.chats` equal to the chats' summaries. */
    fun setChat(chatId: String, change: (ChatState) -> ChatState) {
        updateChat(chatId, create = true, change)
    }

    /** Remove a chat as a delete does: a script it plays ends, and its collectors get `gone = true`. */
    fun removeChat(chatId: String) {
        synchronized(lock) {
            val chat = chatFlows.remove(chatId) ?: return
            chatOrder.remove(chatId)
            publish(nodeState.value, emptyMap())
            chat.value = ChatState(chatId = chatId, gone = true)
            playing.remove(chatId)?.job?.cancel()
            settleJobs.remove(chatId)?.cancel()
            onChange?.invoke()
        }
    }

    /**
     * Send [request] to the UIs through [requests]; it stays pending until acknowledged. A
     * request with the id of a pending one takes its place and is delivered again. A
     * `SeedDraft` also sets that chat's draft and raises `draft.version`.
     */
    fun request(request: UiRequest) {
        synchronized(lock) {
            if (request is UiRequest.SeedDraft && request.chatId in chatFlows) {
                updateChat(request.chatId, create = false) { it.copy(draft = Draft(text = request.text, version = it.draft.version + 1)) }
            }
            val entry = ++requestSends to request
            val waiting = waitingRequests.value
            val index = waiting.indexOfFirst { it.second.id == request.id }
            waitingRequests.value = if (index < 0) waiting + entry else waiting.toMutableList().also { it[index] = entry }
        }
    }

    /**
     * Finishes what waits for time in this chat: a stop, a compact. Does nothing when nothing
     * waits. A settle that [scope] would do later is cancelled.
     */
    fun settle(chatId: String) {
        locked {
            settleJobs.remove(chatId)?.cancel()
            settleChat(chatId, by = null)
        }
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
     * script ends, waits for the user, or is stopped and the stop has finished, and rethrows
     * what the script throws before then. The script runs on the caller's dispatcher, so under
     * `runTest` its time is the test's virtual time. Once it waits for the user it no longer
     * belongs to the caller: it goes on by itself after the answer, and a script left waiting
     * is ended only by a stop, a deny or [removeChat]. Cancelling the caller
     * before then ends the script and leaves the chat as it was at that moment. A chat plays
     * one script at a time.
     */
    suspend fun play(chatId: String, script: ScriptedRun) {
        playScript(chatId, script)
    }

    override suspend fun perform(intent: Intent): IntentResult {
        var first = false
        val answer = synchronized(lock) {
            pending.getOrPut(intent.id) {
                first = true
                if (performedList.none { it.id == intent.id }) performedList += intent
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
            handled ?: locked { handleIntent(intent) }
        } catch (e: CancellationException) {
            synchronized(lock) { if (pending[intent.id] === answer) pending.remove(intent.id) }
            answer.cancel(e)
            throw e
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
        return synchronized(lock) { answerQuery(query) }
    }

    // ---- Bookkeeping, for the default handling and the scripts. Every function runs under the lock. ----

    /** Run [block] under the lock, then start what it launched, outside the lock. */
    internal inline fun <T> locked(block: () -> T): T {
        val result = synchronized(lock) { block() }
        startLaunched()
        return result
    }

    /** Start the jobs made under the lock. Does nothing while this thread holds the lock: the outer caller starts them. */
    internal fun startLaunched() {
        if (Thread.holdsLock(lock)) return
        val jobs = synchronized(lock) { launched.toList().also { launched.clear() } }
        for (job in jobs) job.start()
    }

    internal fun acknowledge(requestId: String) {
        waitingRequests.value = waitingRequests.value.filterNot { it.second.id == requestId }
    }

    internal fun updateChat(chatId: String, create: Boolean, change: (ChatState) -> ChatState): ChatState? = synchronized(lock) {
        if (chatId !in chatFlows && !create) return null
        updateChats(listOf(chatId)) { change(it) }.single()
    }

    /** Change several chats in one step, so that nobody sees some changed and others not. Creates the absent ones. */
    internal fun updateChats(chatIds: List<String>, change: (ChatState) -> ChatState): List<ChatState> = synchronized(lock) {
        val next = LinkedHashMap<String, ChatState>()
        for (chatId in chatIds) {
            val current = chatFlows[chatId]?.value ?: blankChat(chatId, nodeState.value.settings.defaultEngine, null)
            next[chatId] = normalize(chatId, change(current), current.summary)
        }
        for (chatId in chatIds) if (chatId !in chatFlows) chatOrder.add(0, chatId)
        // The list first, so that a reader of a chat never finds the list behind it.
        publish(nodeState.value, next)
        for ((chatId, chat) in next) {
            val flow = chatFlows[chatId]
            if (flow == null) chatFlows[chatId] = MutableStateFlow(chat) else flow.value = chat
        }
        onChange?.invoke()
        next.values.toList()
    }

    internal fun current(chatId: String): ChatState = chatFlows.getValue(chatId).value

    internal fun nextId(prefix: String): String = synchronized(lock) { "$prefix-${++sequence}" }

    internal fun blankChat(chatId: String, engine: Engine, folder: ChatFolder?): ChatState {
        val now = clock()
        return ChatState(
            chatId = chatId,
            summary = ChatSummary(
                id = chatId, title = "New chat", homeNodeId = info.id, engine = engine,
                createdAt = now, lastActivityAt = now, folder = folder, blank = true,
            ),
            composer = ComposerState(canChangeFolder = true),
            selection = ModelSelection(engine = engine),
            permission = nodeState.value.settings.defaultPermission,
            commands = BUILT_IN_COMMANDS,
        )
    }

    private fun normalize(chatId: String, chat: ChatState, previous: ChatSummary?): ChatState {
        val summary = chat.summary ?: previous ?: blankChat(chatId, nodeState.value.settings.defaultEngine, null).summary!!
        return chat.copy(
            chatId = chatId,
            gone = false,
            summary = summary.copy(
                id = chatId,
                queuedCount = chat.queued.size,
                needsYou = summary.status.needsYou(summary.unread),
                inProgress = summary.status.inProgress,
            ),
        )
    }

    /** Emit [base] with `chats` and `queue` made from the chats, [pending] standing in for their chats' present values. */
    private fun publish(base: NodeState, pending: Map<String, ChatState>) {
        val chats = chatOrder
            .map { id -> pending[id] ?: chatFlows.getValue(id).value }
            .sortedByDescending { it.summary!!.lastActivityAt }
        nodeState.value = base.copy(chats = chats.map { it.summary!! }, queue = chats.flatMap { it.queued },
            helpers = chats.flatMap { chat -> chat.helpers.map { it.copy(parentChatId = chat.chatId) } }.sortedBy { it.createdAt })
    }

    internal companion object {
        /** The commands every chat lists, as the spec names them; `/new` and `/model` are the UI's. */
        val BUILT_IN_COMMANDS = listOf(
            CommandView("compact", "Compact the chat's history", builtIn = true),
            CommandView("plan", "Turn plan mode on or off", builtIn = true),
            CommandView("rename", "Rename the chat", argumentHint = "<name>", builtIn = true),
            CommandView("status", "Write the engine, model and usage into the chat", builtIn = true),
            CommandView("limits", "Show the usage limits", builtIn = true),
            CommandView("new", "Start a new chat", builtIn = true),
            CommandView("model", "Pick the model", builtIn = true),
        )
    }

    internal data class FileKey(val chatId: String, val root: FileRoot, val path: String) {
        constructor(ref: FileRef) : this(ref.chatId, ref.root, ref.path)
    }
}
