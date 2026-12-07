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
import dev.androidagent.node.ChatFolder
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.ComposerState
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.transformWhile
import java.io.File

/**
 * A fake [LocalNode] that a test or a UI preview scripts. It is not a model of the real
 * node's rules: its default handling exists so that a UI can be clicked through.
 *
 * Every read gives a snapshot. All state changes happen under one lock, so concurrent
 * callers never see a half-made change, and an intent id acts once however many callers
 * perform it at the same time. A reader of a chat never sees `NodeState.chats` behind it.
 * Handlers given to [onIntent] and [onQuery] run outside that lock and may call any method
 * of the node, except [perform] with the id they are handling.
 *
 * `NodeState.chats` and `NodeState.queue` are always made from the chats: [setState] cannot
 * change them, and [setChat] keeps them in step. A chat's `summary.id` and
 * `summary.queuedCount` are kept equal to its id and its queued items.
 *
 * Default handling of [perform], after the handlers of [onIntent]:
 * - An id seen before returns the first result again and changes nothing. An id whose first
 *   handling was cancelled is forgotten and runs again.
 * - An intent about a chat that does not exist is `Refused(NOT_FOUND)`.
 * - Chats: `CreateChat` adds a blank chat and answers its id; `DeleteChat` removes it (its
 *   collectors get `gone = true`); `CloseBlankChat` removes a blank chat and leaves any
 *   other. `RenameChat`, `PinChat`, `MarkSeen`, `MarkUnread`, `SaveDraft` (not
 *   `draft.version`), `SetPlanMode`, `SetPermission`, `PickModel`, `PickEffort`,
 *   `StageChatFile` and `UnstageFile` change the matching field. `SetChatFolder` does too,
 *   and is `Refused(CONFLICT)` after the first message. `MovePin` renumbers the pinned chats
 *   (`Refused(INVALID)` for a chat that is not pinned or an unknown `beforeChatId`).
 *   `StageFiles` stages each path as `attachments/<name>` of the chat's own files and makes
 *   [localFile] answer it. `PostStatusNote` appends one note.
 * - `Submit` follows `composer.delivery` for AUTO (a delivery not in `composer.choices` is
 *   `Refused(INVALID)`, a composer that cannot submit `Refused(NOT_READY)`): SEND and STEER
 *   append a user message with the staged files, QUEUE adds a queued item; both clear the
 *   staged files and the draft's text, and answer the new id.
 * - `StopChat` ends the playing script, sets a live run's outcome to `STOPPED` (status
 *   `STOPPED`, also from `STOP_UNCONFIRMED`) and holds the chat's queue (status `QUEUE_HELD`
 *   while held items remain). `StopAll` does that for every chat. `ResumeQueue` clears the
 *   hold; `CancelQueued`, `EditQueued` and `SendQueuedNow` change the item.
 * - `AnswerApproval`, `AnswerQuestion` and `AnswerPanel` clear the card. With a playing
 *   script, the script goes on, and a DENY appends a note and ends the run as `DONE`.
 *   Without one, the run ends: `DONE` with `unread = false`, or `STOPPED` after a DENY.
 * - Limits: `SaveLimitPlan` sets the plan, `ContinueAtReset` makes the chat
 *   `WAITING_FOR_RESET`, `CancelLimitWait` makes it `LIMIT_REACHED`, and `DismissLimit`,
 *   `ContinueAfterLimit` and `SwitchAfterLimit` clear the limit and leave the chat `IDLE`.
 * - The node: consent, settings, memory, engine runtimes and sign-ins, and Codex accounts
 *   change as their intents say. A sign-in in progress shows `https://example.invalid/sign-in`
 *   and `TEST-CODE`; a completed one is signed in as `personal`. An engine that is not in
 *   `NodeState.engines`, or an unknown Codex account to switch to, is `Refused(NOT_FOUND)`.
 * - Accepted and changing nothing: `Compact`, `AddCodexAccount`, `RefreshAccount`,
 *   `RefreshUsage`, `RefreshModels`, `RestoreMemoryBackup`, `RunMemoryReviewNow`,
 *   `CheckForUpdate`, `DownloadUpdate`, `InstallUpdate`, `AcknowledgeRequest`. A test
 *   moves what they stand for with [setState].
 *
 * Default answers of [ask]: `Outcome` answers the recorded result (null while the first
 * handling runs), `Files` the files given to [putLocalFile] directly in that folder,
 * `MemoryProfile` the text of the last `WriteMemoryProfile`, and `SearchChats` nothing.
 */
class ScriptedNode(
    override val info: NodeInfo = NodeInfo(id = "node-test", kind = NodeKind.DESKTOP, appVersion = "0.0.0-test"),
    initial: NodeState = NodeState(phase = NodePhase.READY),
    internal val clock: () -> Long = { 0L },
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
    /** The text of the last `WriteMemoryProfile`. */
    internal var memoryText = ""
    private val requestChannel = Channel<UiRequest>(Channel.UNLIMITED)
    private var sequence = 0L

    init {
        require(initial.queue.all { item -> initial.chats.any { it.id == item.chatId } }) { "Every queued item belongs to a chat of the state" }
        for (summary in initial.chats) {
            val chat = ChatState(chatId = summary.id, summary = summary, queued = initial.queue.filter { it.chatId == summary.id })
            chatFlows[summary.id] = MutableStateFlow(normalize(summary.id, chat, null))
            chatOrder += summary.id
        }
        publish(initial)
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

    /** Change the node's state. `chats` and `queue` are made from the chats again before anyone sees it; change them with [setChat]. */
    fun setState(change: (NodeState) -> NodeState) {
        synchronized(lock) { publish(change(nodeState.value)) }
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
            publish(nodeState.value)
            chat.value = ChatState(chatId = chatId, gone = true)
            playing.remove(chatId)?.job?.cancel()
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
     * script ends, is stopped, or waits for the user, and rethrows what the script throws
     * before then. The script runs on the caller's dispatcher, so under `runTest` its time is
     * the test's virtual time. Once it waits for the user it no longer belongs to the caller:
     * it goes on by itself after the answer, and a script left waiting is ended only by
     * `StopChat`, `StopAll`, `DeleteChat` or [removeChat]. Cancelling the caller before then
     * ends the script and leaves the chat as it was at that moment. A chat plays one script
     * at a time.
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
            handled ?: synchronized(lock) { handleIntent(intent) }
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

    internal fun updateChat(chatId: String, create: Boolean, change: (ChatState) -> ChatState): ChatState? = synchronized(lock) {
        val existing = chatFlows[chatId]
        val current = existing?.value ?: if (create) blankChat(chatId, nodeState.value.settings.defaultEngine, null) else return null
        val next = normalize(chatId, change(current), current.summary)
        if (existing == null) chatOrder.add(0, chatId)
        // The list first, so that a reader of the chat never finds the list behind it.
        publish(nodeState.value, next)
        if (existing == null) chatFlows[chatId] = MutableStateFlow(next) else existing.value = next
        next
    }

    internal fun current(chatId: String): ChatState = chatFlows.getValue(chatId).value

    internal fun nextId(prefix: String): String = synchronized(lock) { "$prefix-${++sequence}" }

    internal fun blankChat(chatId: String, engine: EngineKind, folder: ChatFolder?): ChatState {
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

    private fun normalize(chatId: String, chat: ChatState, previous: ChatSummary?): ChatState {
        val summary = chat.summary ?: previous ?: blankChat(chatId, nodeState.value.settings.defaultEngine, null).summary!!
        return chat.copy(chatId = chatId, gone = false, summary = summary.copy(id = chatId, queuedCount = chat.queued.size))
    }

    /** Emit [base] with `chats` and `queue` made from the chats, [pending] standing in for its chat's present value. */
    private fun publish(base: NodeState, pending: ChatState? = null) {
        val chats = chatOrder
            .map { id -> if (pending?.chatId == id) pending else chatFlows.getValue(id).value }
            .sortedByDescending { it.summary!!.lastActivityAt }
        nodeState.value = base.copy(chats = chats.map { it.summary!! }, queue = chats.flatMap { it.queued })
    }

    internal data class FileKey(val chatId: String, val root: FileRoot, val path: String) {
        constructor(ref: FileRef) : this(ref.chatId, ref.root, ref.path)
    }
}
