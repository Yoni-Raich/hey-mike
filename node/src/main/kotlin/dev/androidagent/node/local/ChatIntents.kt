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

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatSession
import dev.androidagent.core.EarlierMessages
import dev.androidagent.core.EngineKind
import dev.androidagent.core.capabilities
import dev.androidagent.node.ChatIntent
import dev.androidagent.node.CloseBlankChat
import dev.androidagent.node.ContinueInNewChat
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Draft
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MovePin
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.PinChat
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RenameChat
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SetChatFolder
import dev.androidagent.node.SetPermission
import dev.androidagent.node.SetPlanMode
import dev.androidagent.uilogic.ChatWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID

/**
 * The chat intents, rows 1–10, 15 and 31 of facts §1 (task 9). [Dispatch] hands each of them to
 * [perform] after the gate's checks (an `UNKNOWN` value, `LOCAL_ONLY` and a remote UI's folder
 * outside `recentFolders` are refused there) and after it found the chat of a `ChatIntent`.
 *
 * What this group adds to the state lives here, and `ChatStates` already reads it:
 * [drafts] is each chat's `ChatState.draft`; [missingFolders] marks the chats whose project folder
 * is gone (`ChatFolder.missing`, the `FOLDER_MISSING` block).
 *
 * - **Chats.** A new chat's id is a random UUID, the same plain form on every store, made by
 *   `createSession(engine, id)`; its permission is signed for it before any intent can run it:
 *   the node's default from a local UI, ASK from a remote one. A blank chat (no message, no
 *   thread, no parked thread, no parent, nothing queued, not running) goes on `CloseBlankChat`,
 *   and at start-up every blank chat from the last run goes unless it holds a saved draft.
 * - **Continue in a new chat.** The store copies the chat up to the message, with its folder and plan
 *   mode; the level is signed for the new chat as above, the first chat's from a local UI. A message
 *   of the user's own waits as the new chat's draft with its files staged. A note says where the chat
 *   came from. When any of it fails the new chat goes again, and the first is never changed.
 * - **Folders.** A project folder must be absolute, exist, be a folder, and neither lie in nor
 *   hold Mike's own folders (the store's and the node's data folder), nor be, lie in or hold a
 *   folder of an engine's own settings (`NodePlatform.engineSettings`); see [checkProjectFolder].
 *   A chat saved with such a folder before this rule takes no new turn ([folderRefusal]).
 *   It is kept by its canonical path and joins `recentFolders` (the latest [MAX_RECENT_FOLDERS],
 *   newest first). It changes only before the first message, or while it is missing. Whether a
 *   chat's folder is missing is read at start-up and again on every intent of this group about
 *   that chat; [refreshFolder] lets another group read it again (before a turn, for example).
 * - **Delete.** BUSY while the chat or a chat of its family runs, or while a helper of it has not
 *   ended. Then its queued turns are cancelled, the stop hooks forget what they keep (a limit
 *   stop), an idle Claude process of the chat is ended, each engine's platform forgets the chat,
 *   its draft goes, and the store deletes it with its private folder (never a project folder).
 * - **Pins.** Orders are unique among pinned chats and at least 1; a move takes the middle of its
 *   neighbours, so one write is the usual case, and renumbers all pinned chats in steps of
 *   [PIN_STEP] only when there is no room.
 * - **Seen.** Ruling 22: `MarkSeen` sets `seenUntil` to now (or to the last result's time, if
 *   later) and clears the mark; `MarkUnread` sets it.
 * - **Permission.** `SetPermission` signs the level for the chat. When the seal's key could not
 *   be read, this explicit choice first makes a new key (every older value then reads ASK). Then
 *   the chat's thread is opened again with the new level when it is idle, so the engine learns it
 *   with no turn running; while it runs the level applies to its next turn.
 *
 * State: [drafts] belongs to [draftBook]; [missingFolders] is a state flow changed with `update`.
 * The handlers run one at a time on the gate; [refreshFolder] may be called from any coroutine.
 */
internal class ChatIntents(private val core: NodeCore) {
    /** Each chat's unsent text as `ChatState.draft`; a chat with none reads `Draft()`. */
    val drafts = MutableStateFlow<Map<String, Draft>>(emptyMap())

    /** The chats whose project folder is not on the node any more. */
    val missingFolders = MutableStateFlow<Set<String>>(emptySet())

    private val platform = core.platform
    private val draftBook = ChatDrafts(core.scope, platform.sessions, drafts)

    /** Mike's own folders, which no project folder may lie in or hold. */
    private val ownFolders: List<File> = listOfNotNull(platform.dataRoot, platform.storeRoot)

    /** Why the chat's saved project folder may not be used now (it holds an engine's settings); null when it may. */
    fun folderRefusal(chatId: String): String? =
        platform.meta.meta.value[chatId]?.folder
            ?.let { engineSettingsRefusal(it, platform.engineSettings) }
            ?.let { FolderSentences.CHAT_IN_ENGINE_SETTINGS }

    /**
     * Called once at start-up, after the node fixed the runs Mike closed under, before the first
     * projection: read the drafts, remove the blank chats of the last run, read which folders are missing.
     */
    suspend fun start() {
        val startedAt = core.clock()
        val chats = platform.sessions.sessions.value
        draftBook.load(chats.map { it.id }, startedAt)
        // Without the saved queue no chat can be called blank: none is removed.
        val queued = try {
            platform.sessions.loadQueuedTurns().map { it.sessionId }.toSet()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (queued != null) {
            val metas = platform.meta.meta.value
            for (chat in chats) {
                if (!isBlank(chat, queued) || draftBook.of(chat.id).text.isNotEmpty()) continue
                // A chat that has run is not blank, whatever its messages say.
                if (metas[chat.id]?.let { it.lastResult != null || it.liveRun != null } == true) continue
                runCatching { remove(chat) }.onFailure { if (it is CancellationException) throw it }
            }
        }
        val folders = platform.meta.meta.value
        missingFolders.value = platform.sessions.sessions.value
            .mapNotNull { chat -> folders[chat.id]?.folder?.takeIf(::folderIsMissing)?.let { chat.id } }
            .toSet()
    }

    /** Called once by `LocalMikeNode.close`, before the node's scope ends: the drafts not yet written are written now. */
    suspend fun close() = draftBook.flush()

    suspend fun perform(intent: Intent, origin: Origin): IntentResult {
        if (intent is ChatIntent) refreshFolder(intent.chatId)
        return handle(intent, origin)
    }

    private suspend fun handle(intent: Intent, origin: Origin): IntentResult {
        return when (intent) {
            is CreateChat -> create(intent, origin)
            is ContinueInNewChat -> continueInNewChat(intent, origin)
            is CloseBlankChat -> closeBlank(intent)
            is SetChatFolder -> setFolder(intent)
            is RenameChat -> rename(intent)
            is DeleteChat -> delete(intent)
            is PinChat -> pin(intent)
            is MovePin -> movePin(intent)
            is MarkSeen -> {
                core.editMeta(intent.chatId) { it.copy(seenUntil = maxOf(core.clock(), it.lastResult?.at ?: 0L, it.seenUntil), markedUnread = false) }
                IntentResult.Accepted(intent.id)
            }
            is MarkUnread -> {
                core.editMeta(intent.chatId) { it.copy(markedUnread = true) }
                IntentResult.Accepted(intent.id)
            }
            is SaveDraft -> {
                draftBook.save(intent.chatId, intent.text)
                IntentResult.Accepted(intent.id)
            }
            is SetPlanMode -> setPlanMode(intent)
            is SetPermission -> setPermission(intent)
            else -> notThisGroup(intent)
        }
    }

    // ---- For other groups ----

    /** Read again whether [chatId]'s project folder is missing, and show it; true when it is. */
    fun refreshFolder(chatId: String): Boolean {
        val folder = platform.meta.meta.value[chatId]?.folder
        val missing = folder != null && folderIsMissing(folder)
        missingFolders.update { if (missing) it + chatId else it - chatId }
        return missing
    }

    /**
     * Before a run of [chatId] reaches its engine, however it started: its project folder is read
     * again, and a folder that is gone, or holds an engine's settings, stops it with the sentence.
     */
    fun checkBeforeRun(chatId: String) {
        check(!refreshFolder(chatId)) { FolderSentences.FOLDER_GONE }
        folderRefusal(chatId)?.let { throw IllegalStateException(it) }
    }

    /** Text the node itself puts in the composer (a refused message given back): the draft's version goes up. */
    fun setDraftByNode(chatId: String, text: String) = draftBook.setByNode(chatId, text)

    // ---- Create and close ----

    private suspend fun create(intent: CreateChat, origin: Origin): IntentResult {
        val kind = (intent.engine ?: core.settings.state.value.defaultEngine).toKind()
        if (kind == null || kind !in platform.engines) {
            return IntentResult.Refused(intent.id, RefusalCode.UNSUPPORTED, "Mike cannot run this engine here.")
        }
        val folder = intent.folder?.let { path ->
            when (val check = checkProjectFolder(path, ownFolders, platform.engineSettings)) {
                is FolderCheck.Refused -> return IntentResult.Refused(intent.id, RefusalCode.INVALID, check.message)
                is FolderCheck.Taken -> check.path
            }
        }
        val session = newSession(kind)
        val level = if (origin is Origin.Local) core.seal.readDefault(core.settings.state.value.defaultPermission) else PermissionLevel.ASK
        try {
            core.editMeta(session.id) { it.copy(folder = folder, permission = core.seal.sign(session.id, level)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            // The store's own folder rule refused it: no chat is left behind.
            platform.sessions.deleteSession(session.id)
            return IntentResult.Refused(intent.id, RefusalCode.INVALID, FolderSentences.INSIDE_MIKE)
        }
        draftBook.add(session.id)
        if (folder != null) remember(folder)
        refreshFolder(session.id)
        return IntentResult.Accepted(intent.id, session.id)
    }

    /** A chat with a new random id; an id the store already holds (in any case) is drawn again. */
    private suspend fun newSession(kind: EngineKind): ChatSession {
        var failure: IllegalArgumentException? = null
        repeat(ID_ATTEMPTS) {
            try {
                return platform.sessions.createSession(kind, UUID.randomUUID().toString())
            } catch (e: IllegalArgumentException) {
                failure = e
            }
        }
        throw failure!!
    }

    private suspend fun continueInNewChat(intent: ContinueInNewChat, origin: Origin): IntentResult {
        val chatId = intent.chatId
        fun refused(code: RefusalCode, message: String) = IntentResult.Refused(intent.id, code, message)
        val source = session(chatId) ?: return refused(RefusalCode.NOT_FOUND, "This chat does not exist.")
        val messages = platform.sessions.messages(chatId).first()
        val index = messages.indexOfFirst { it.id == intent.messageId }
        if (index < 0) return refused(RefusalCode.NOT_FOUND, "This message is no longer in the chat.")
        // What the run now going has said so far may still change, and its turn has no end to go on from.
        if (core.runs.stateOf(chatId) != null && index > messages.indexOfLast { it.role == MessageRole.USER }) {
            return refused(RefusalCode.BUSY, "This answer is not finished. Wait for it, or stop it first.")
        }
        val level = if (origin is Origin.Local) core.permissionOf(chatId) else PermissionLevel.ASK
        var made: String? = null
        try {
            val continued = EarlierMessages(platform.sessions, core.router).continueFrom(chatId, intent.messageId)
            val id = continued.copy.session.id
            made = id
            core.editMeta(id) { it.copy(permission = core.seal.sign(id, level)) }
            draftBook.add(id)
            if (continued.draft.isNotEmpty()) draftBook.setByNode(id, continued.draft)
            val gone = (continued.pictures + continued.files).filterNot { path ->
                val ref = core.refs.refOf(id, File(path))
                ref != null && core.submitIntents.files.stageChatFile(id, ref) == null
            }
            val left = continued.copy.leftOut
            // A file too large to copy is named once, as that.
            val missing = gone.map { File(it).name }.filterNot { name -> left.any { it.substringAfterLast('/') == name } }
            val note = listOfNotNull(
                ChatWords.continuedFrom(source.title),
                left.takeIf { it.isNotEmpty() }?.let(ChatWords::leftOut),
                missing.takeIf { it.isNotEmpty() }?.let(ChatWords::filesGone),
            ).joinToString("\n")
            // Last in the chat, also when another device's clock wrote the messages.
            val at = maxOf(core.clock(), platform.sessions.messages(id).first().maxOfOrNull { it.createdAt } ?: 0)
            platform.sessions.append(ChatMessage(UUID.randomUUID().toString(), id, MessageRole.NOTE, note, at))
            refreshFolder(id)
            return IntentResult.Accepted(intent.id, id)
        } catch (e: Exception) {
            made?.let { id -> withContext(NonCancellable) { runCatching { session(id)?.let { remove(it) } } } }
            if (e is CancellationException) throw e
            return refused(RefusalCode.FAILED, e.sentence() ?: "Mike could not open a new chat from this message. Try again.")
        }
    }

    private suspend fun closeBlank(intent: CloseBlankChat): IntentResult {
        val chat = session(intent.chatId) ?: return IntentResult.Accepted(intent.id)
        val queued = core.queue.turns.value.mapTo(HashSet()) { it.sessionId }
        if (isBlank(chat, queued)) remove(chat)
        return IntentResult.Accepted(intent.id)
    }

    /** Nothing was sent in [chat] and nothing will be: no message, thread, parked thread, parent, queued turn or run. */
    private fun isBlank(chat: ChatSession, queued: Set<String>): Boolean =
        !chat.hasMessages && chat.engineThreadId == null && chat.parked.isEmpty() && chat.parentSessionId == null &&
            chat.id !in queued && core.runs.stateOf(chat.id) == null

    // ---- Folder ----

    private suspend fun setFolder(intent: SetChatFolder): IntentResult {
        val facts = core.states.factsNow(intent.chatId) ?: return IntentResult.Refused(intent.id, RefusalCode.NOT_FOUND, "This chat does not exist.")
        val missing = intent.chatId in missingFolders.value
        if (!composerOf(facts).canChangeFolder && !missing) {
            return IntentResult.Refused(intent.id, RefusalCode.CONFLICT, "The folder can change only before the first message.")
        }
        val folder = intent.folder?.let { path ->
            when (val check = checkProjectFolder(path, ownFolders, platform.engineSettings)) {
                is FolderCheck.Refused -> return IntentResult.Refused(intent.id, RefusalCode.INVALID, check.message)
                is FolderCheck.Taken -> check.path
            }
        }
        try {
            core.editMeta(intent.chatId) { it.copy(folder = folder) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IllegalArgumentException) {
            return IntentResult.Refused(intent.id, RefusalCode.INVALID, FolderSentences.INSIDE_MIKE)
        }
        if (folder != null) remember(folder)
        refreshFolder(intent.chatId)
        return IntentResult.Accepted(intent.id)
    }

    /** [path] is the newest recent folder; the same folder is not listed twice; the latest [MAX_RECENT_FOLDERS] are kept. */
    private suspend fun remember(path: String) {
        val now = core.clock()
        core.settings.update { saved ->
            val others = saved.recentFolders.filterNot { samePath(it.path, path) }
            saved.copy(recentFolders = (listOf(RecentFolderEntry(path, now)) + others).take(MAX_RECENT_FOLDERS))
        }
    }

    private fun samePath(a: String, b: String): Boolean =
        a == b || runCatching { File(a).toPath().normalize() == File(b).toPath().normalize() }.getOrDefault(false)

    // ---- Rename and delete ----

    private suspend fun rename(intent: RenameChat): IntentResult {
        val title = intent.title.trim()
        if (title.isEmpty()) return IntentResult.Refused(intent.id, RefusalCode.INVALID, "Type a name for the chat.")
        try {
            core.titles.rename(intent.chatId, title)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Saved here but not on the engine's thread (it did not answer in time): the chat shows the name.
            if (session(intent.chatId)?.title != title) throw e
        }
        return IntentResult.Accepted(intent.id)
    }

    private suspend fun delete(intent: DeleteChat): IntentResult {
        val chatId = intent.chatId
        val chat = session(chatId) ?: return IntentResult.Refused(intent.id, RefusalCode.NOT_FOUND, "This chat does not exist.")
        if (familyBusy(chatId)) return busy(intent)
        core.queue.cancelSession(chatId)
        // A turn that started between the check and the cancel keeps the chat.
        if (!core.queue.ifIdle(chatId) {}) return busy(intent)
        remove(chat)
        return IntentResult.Accepted(intent.id)
    }

    private fun busy(intent: DeleteChat) = IntentResult.Refused(intent.id, RefusalCode.BUSY, "Stop the chat before you delete it.")

    /** The chat, a chat of its family or a chat below it in the store runs, or a helper of it has not ended. */
    fun familyBusy(chatId: String): Boolean {
        val family = LinkedHashSet(core.runs.family(chatId))
        val children = platform.sessions.sessions.value.groupBy({ it.parentSessionId }, { it.id })
        val next = ArrayDeque(family)
        while (next.isNotEmpty()) children[next.removeFirst()].orEmpty().forEach { if (family.add(it)) next += it }
        if (family.any { core.runs.stateOf(it) != null }) return true
        return core.helperTasks.value[chatId].orEmpty().any { !it.state.terminal }
    }

    /**
     * Remove [chat]: its queued turns, what the stop hooks keep for it, an idle Claude process,
     * what each of its engines' platforms keeps, its draft, then the chat and its private folder.
     */
    private suspend fun remove(chat: ChatSession) {
        val chatId = chat.id
        core.queue.cancelSession(chatId)
        for (hook in core.stopHooks) runCatching { hook(chatId) }
        core.queue.releaseIfEmpty(chatId)
        val kinds = (listOf(chat.engine) + chat.parked.keys).distinct()
        // Claude keeps one process per chat, working in the chat's folder: end it before the folder goes.
        // Codex keeps one app-server for every chat, so it is never ended for one chat.
        val claudeThreads = listOfNotNull(
            chat.engineThreadId?.takeIf { chat.engine == EngineKind.CLAUDE },
            chat.parked[EngineKind.CLAUDE]?.threadId,
        )
        for (thread in claudeThreads) quietly { core.router.endProcess(thread) }
        for (kind in kinds) platform.engines[kind]?.let { engine -> quietly { engine.forgetChat(chatId) } }
        draftBook.forget(chatId)
        platform.sessions.deleteSession(chatId)
        missingFolders.update { it - chatId }
    }

    // ---- Pins ----

    private suspend fun pin(intent: PinChat): IntentResult {
        val meta = platform.meta.meta.value[intent.chatId]
        if (intent.pinned) {
            if (meta?.pinned == true) return IntentResult.Accepted(intent.id)
            val last = pinned().filter { it.first != intent.chatId }.maxOfOrNull { it.second } ?: 0L
            core.editMeta(intent.chatId) { it.copy(pinned = true, pinOrder = last + PIN_STEP) }
        } else {
            core.editMeta(intent.chatId) { it.copy(pinned = false, pinOrder = 0) }
        }
        return IntentResult.Accepted(intent.id)
    }

    private suspend fun movePin(intent: MovePin): IntentResult {
        val all = pinned()
        if (all.none { it.first == intent.chatId }) return IntentResult.Refused(intent.id, RefusalCode.INVALID, "Only a pinned chat can move.")
        val before = intent.beforeChatId
        if (before != null && all.none { it.first == before }) {
            return IntentResult.Refused(intent.id, RefusalCode.INVALID, "There is no pinned chat to move before.")
        }
        if (before == intent.chatId) return IntentResult.Accepted(intent.id)
        val others = all.filter { it.first != intent.chatId }
        val at = if (before == null) others.size else others.indexOfFirst { it.first == before }
        val low = if (at > 0) others[at - 1].second else 0L
        val high = if (at < others.size) others[at].second else null
        val unique = others.map { it.second }.toSet().size == others.size && others.all { it.second >= 1 }
        val order = when {
            !unique -> null
            high == null -> low + PIN_STEP
            high - low >= 2 -> low + (high - low) / 2
            else -> null
        }
        if (order != null) {
            core.editMeta(intent.chatId) { it.copy(pinOrder = order) }
        } else {
            // No room between the two: every pinned chat in the new order, a step apart.
            val ids = others.map { it.first }.toMutableList().apply { add(at, intent.chatId) }
            ids.forEachIndexed { index, id -> core.editMeta(id) { it.copy(pinOrder = (index + 1) * PIN_STEP) } }
        }
        return IntentResult.Accepted(intent.id)
    }

    /** The pinned chats that exist, with their orders, lowest first (ties by id). */
    private fun pinned(): List<Pair<String, Long>> {
        val chats = platform.sessions.sessions.value.mapTo(HashSet()) { it.id }
        return platform.meta.meta.value.filter { (id, meta) -> meta.pinned && id in chats }
            .map { (id, meta) -> id to meta.pinOrder }
            .sortedWith(compareBy({ it.second }, { it.first }))
    }

    // ---- Plan mode and permission ----

    private suspend fun setPlanMode(intent: SetPlanMode): IntentResult {
        val chat = session(intent.chatId) ?: return IntentResult.Refused(intent.id, RefusalCode.NOT_FOUND, "This chat does not exist.")
        val canPlan = (core.engineIntents.capabilities.value[chat.engine] ?: chat.engine.capabilities).supportsPlanMode
        // Turning it off is always allowed, so a chat moved to an engine with no plan mode can leave it.
        if (intent.on && !canPlan) return IntentResult.Refused(intent.id, RefusalCode.UNSUPPORTED, "This chat's engine has no plan mode.")
        core.editMeta(intent.chatId) { it.copy(planMode = intent.on) }
        return IntentResult.Accepted(intent.id)
    }

    private suspend fun setPermission(intent: SetPermission): IntentResult {
        if (core.seal.keyWasLost) {
            try {
                core.seal.replaceLostKey()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return IntentResult.Refused(intent.id, RefusalCode.FAILED, "Mike could not make a new permission key, so this chat still asks before it acts.")
            }
        }
        core.editMeta(intent.chatId) { it.copy(permission = core.seal.sign(intent.chatId, intent.level)) }
        // The engine learns the level now when the chat is idle; while it runs, at its next turn.
        // In the node's scope and bounded, not in the gate: an engine that hangs must not hold the
        // intents behind this one, and the next turn opens with the new level anyway.
        val chatId = intent.chatId
        // Not before the terms are accepted (they may have been withdrawn): no engine is asked then.
        if (core.consented()) core.scope.launch { withTimeoutOrNull(REOPEN_WAIT_MILLIS) { quietly { core.reopenThread(chatId) } } }
        return IntentResult.Accepted(intent.id)
    }

    // ---- Helpers ----

    private fun session(chatId: String): ChatSession? = platform.sessions.sessions.value.firstOrNull { it.id == chatId }

    /** Run [block]; a failure other than cancellation is let go: what it served is done another way or not needed. */
    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    internal companion object {
        const val MAX_RECENT_FOLDERS = 10
        /** How long a level change waits for the engine to open the chat's thread again. */
        const val REOPEN_WAIT_MILLIS = 60_000L

        /** The distance between neighbouring pin orders after a renumbering, and after a pin at the end. */
        const val PIN_STEP = 1024L

        /** Random ids drawn before a create gives up; a clash is already one in 2^122. */
        const val ID_ATTEMPTS = 3
    }
}
