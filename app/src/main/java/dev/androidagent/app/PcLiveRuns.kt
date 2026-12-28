/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app

import dev.androidagent.core.EngineEvent
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.core.UserQuestion
import dev.androidagent.remote.ACTIVE_RUN_STATUSES
import dev.androidagent.remote.NodeMuxSession
import dev.androidagent.remote.RemoteChatView
import dev.androidagent.remote.RemoteNodeClient
import dev.androidagent.remote.RemoteStopResult
import dev.androidagent.remote.RemoteSubmitResult
import dev.androidagent.uilogic.PAIRED_COMPUTER_APPROVAL
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A run of Mike Desktop on a paired computer, in a chat this phone has too. */
internal data class PcRun(
    val peerId: String,
    val hostName: String,
    val chatId: String,
    /** Empty until the computer named the run. */
    val runId: String = "",
    val state: RunState,
)

/**
 * The runs of the paired computers as this phone sees them over the live link: which chats run there, and the
 * open chat word by word, with a way to add a message to its run and to stop it.
 *
 * All of it is only as good as the link. When the link is down nothing here says that a chat runs, so a run
 * is never shown, or stopped, from an old picture. A message that was not confirmed is never sent again by itself.
 */
internal class PcLiveRuns(
    private val client: RemoteNodeClient,
    private val session: (peerId: String) -> NodeMuxSession?,
    private val links: StateFlow<Map<String, PeerLinkState>>,
    private val status: suspend (peerId: String) -> NodeWireMessage.StatusResponse?,
    private val openChat: StateFlow<String?>,
    scope: CoroutineScope,
    private val pollMs: Long = 3_000L,
    private val retryMs: Long = 10_000L,
) {
    /** The watch that stands now, over the very session that carries it. */
    private data class Attached(val chatId: String, val peerId: String, val link: NodeMuxSession)

    // Match pushes even while the first watch request is in flight.
    @Volatile private var watching: Attached? = null
    private val readable = MutableStateFlow<Set<String>>(emptySet())
    private val attached = MutableStateFlow<Attached?>(null)
    private val listed = MutableStateFlow<Map<String, PcRun>>(emptyMap())
    private val stopping = MutableStateFlow<Set<String>>(emptySet())
    private val connected = links.map { all -> all.filterValues { it.connected }.keys }.distinctUntilChanged()

    /** The open chat as a paired computer has it now; null when none has it or the link is down. */
    val view: StateFlow<RemoteChatView?> = combine(client.watchedChats, attached, readable) { chats, at, peers ->
        at?.let { chats[it.chatId] }?.takeIf { it.hostDeviceId == at.peerId && at.peerId in peers && !it.gone }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /** Every chat that runs on a paired computer, by chat. */
    val runs: StateFlow<Map<String, PcRun>> = combine(listed, view, stopping) { list, open, ending ->
        // An idle copy on one computer cannot end a run on another.
        val all = when {
            open == null -> list
            list[open.chatId]?.peerId?.let { it != open.hostDeviceId } == true -> list
            open.active -> list + (open.chatId to open.toRun())
            else -> list - open.chatId
        }
        all.mapValues { (id, run) -> if (id in ending) run.copy(state = run.state.copy(phase = RunPhase.STOPPING)) else run }
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    init {
        scope.launch {
            // Grant-only changes do not close the transport. Stop watching and polling on revocation.
            connected.collectLatest { peers ->
                val grants = peers.mapNotNull { id ->
                    session(id)?.peerGrants?.map { if (NodeGrant.VIEW_CHATS in it) id else null }
                }
                if (grants.isEmpty()) readable.value = emptySet()
                else combine(grants) { ids -> ids.filterNotNull().toSet() }.collect { readable.value = it }
            }
        }
        scope.launch { readable.collectLatest { peers -> if (peers.isEmpty()) listed.value = emptyMap() else poll(peers) } }
        scope.launch {
            combine(openChat, readable, listed) { chat, peers, active ->
                val owner = active[chat]?.peerId
                chat to if (owner != null && owner in peers) listOf(owner) else peers.toList()
            }.distinctUntilChanged().collectLatest { (chat, peers) ->
                if (chat != null && peers.isNotEmpty()) follow(chat, peers)
            }
        }
        scope.launch {
            connected.collectLatest { peers ->
                // What was sent just before the link broke: ask what became of it. Nothing is sent again.
                for (peer in peers) session(peer)?.let { link -> quietly { client.reconcilePending(link, peer) } }
            }
        }
    }

    suspend fun onMessage(link: NodeMuxSession, envelope: NodeWireEnvelope) {
        val at = watching ?: return
        if (at.link !== link || NodeGrant.VIEW_CHATS !in link.peerGrants.value) return
        val chat = when (val msg = envelope.message) {
            is NodeWireMessage.ChatSnapshot -> msg.chatId
            is NodeWireMessage.ChatDelta -> msg.chatId
            else -> return
        }
        if (at.chatId == chat) client.onIncomingEnvelope(link, envelope)
    }

    fun of(chatId: String): PcRun? = runs.value[chatId]

    /** Hands [text] to the run of [run]'s chat: it joins the run, answers its question, or with [queue] waits for its end. */
    suspend fun send(run: PcRun, text: String, queue: Boolean = false): RemoteSubmitResult =
        client.submitTurn(linkOf(run), run.peerId, run.chatId, text, queue = queue, expectedRunId = run.runId)

    suspend fun stop(run: PcRun): RemoteStopResult {
        stopping.update { it + run.chatId }
        return try {
            client.stopRun(linkOf(run), run.peerId, run.chatId, run.runId).also { answer ->
                if (answer.confirmed) listed.update { it - run.chatId }
            }
        } finally {
            stopping.update { it - run.chatId }
        }
    }

    /** Answers the approval card of [requestId]; false when it is not one of a paired computer. */
    suspend fun approve(requestId: String, allow: Boolean): Boolean {
        if (!requestId.startsWith(APPROVAL_PREFIX)) return false
        val now = view.value
        val card = now?.pendingApproval?.takeIf { APPROVAL_PREFIX + it.approvalId == requestId }
            ?: throw IOException("This request is no longer waiting on the computer.")
        val link = session(now.hostDeviceId) ?: throw IOException("Not connected to ${now.hostDisplayName}. Answer on the computer.")
        val reply = client.answerApproval(link, now.hostDeviceId, card, allow)
        if (reply is NodeWireMessage.ErrorFrame) throw IOException("${now.hostDisplayName}: ${reply.message}")
        return true
    }

    private fun linkOf(run: PcRun): NodeMuxSession {
        if (run.runId.isBlank()) throw IOException("Still connecting to the run on ${run.hostName}. Try again in a moment.")
        val link = session(run.peerId) ?: throw IOException("Not connected to ${run.hostName}.")
        if (NodeGrant.VIEW_CHATS !in link.peerGrants.value) throw IOException("Chat access ended on ${run.hostName}.")
        return link
    }

    private suspend fun poll(peers: Set<String>) {
        listed.update { old -> old.filterValues { it.peerId in peers } }
        while (true) {
            for (peer in peers) {
                val answer = status(peer) ?: continue
                val name = answer.identity.displayName.ifBlank { "your computer" }
                val fresh = answer.activeChats.filter { it.status in ACTIVE_RUN_STATUSES }.associate { chat ->
                    chat.chatId to PcRun(peer, name, chat.chatId, state = runStateOf(chat.chatId, name, chat.status, chat.detail, null, chat.startedAtMs))
                }
                // If both copies are busy, keep the current owner until it stops reporting the run.
                listed.update { old -> fresh + old.filterValues { it.peerId != peer } }
            }
            delay(pollMs)
        }
    }

    /** Watch the active host, or look for a copy while no host reports a run. */
    private suspend fun follow(chat: String, peers: List<String>) {
        while (true) {
            for (peer in peers) {
                val link = session(peer) ?: continue
                val target = Attached(chat, peer, link)
                watching = target
                try {
                    val found = quietly { client.watchChat(link, peer, chat) }
                    if (found == null || found.gone) continue
                    attached.value = target
                    // A chat deleted there is looked for again: it may be on another computer.
                    while (!link.isClosed && client.watchedChats.value[chat]?.gone != true) delay(LINK_CHECK_MS)
                } finally {
                    watching = null
                    attached.value = null
                    // Before the next watch goes out: a late "unwatch" would end that one.
                    withContext(NonCancellable) { if (!link.isClosed) withTimeoutOrNull(1_000) { client.unwatchChat(link, peer, chat) } }
                }
            }
            // The chat may reach the computer, or start to run there, while it is open here.
            withTimeoutOrNull(retryMs) { while (listed.value[chat] == null) delay(LINK_CHECK_MS); delay(1_000) }
        }
    }

    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val LINK_CHECK_MS = 250L
    }
}

internal const val APPROVAL_PREFIX = "paired-computer:"

internal fun RemoteChatView.toRun(): PcRun {
    val name = hostDisplayName.ifBlank { "your computer" }
    val asked = pendingApproval?.let { card ->
        EngineEvent.Approval(
            APPROVAL_PREFIX + card.approvalId, PAIRED_COMPUTER_APPROVAL,
            buildJsonObject { put("title", card.title); put("detail", card.detail); put("targetDevice", card.targetDisplayName) },
        ).takeUnless { card.localOnly }
    }
    return PcRun(hostDeviceId, name, chatId, runId.orEmpty(), runStateOf(chatId, name, runStatus, runDetail, runId, startedAtMs, asked))
}

/** A run on the computer in the words the phone's own runs use, so the chat, its composer and its row draw it alike. */
internal fun runStateOf(
    chatId: String, host: String, status: String, detail: String?, runId: String?, startedAt: Long?,
    approval: EngineEvent.Approval? = null,
): RunState = RunState(
    phase = when (status) {
        "STARTING" -> RunPhase.STARTING
        "STOPPING" -> RunPhase.STOPPING
        in ACTIVE_RUN_STATUSES -> RunPhase.THINKING
        else -> RunPhase.IDLE
    },
    sessionId = chatId,
    status = when (status) {
        "NEEDS_PANEL" -> "Waiting for your answer on $host"
        "NEEDS_APPROVAL" -> if (approval == null) "Waiting for your approval on $host" else "Waiting for your approval"
        "NEEDS_ANSWER" -> "Waiting for your answer"
        "WAITING_FOR_RESET" -> "Waiting for the usage limit to reset on $host"
        else -> "Working on $host"
    },
    approval = approval,
    question = if (status == "NEEDS_ANSWER") UserQuestion("$APPROVAL_PREFIX$chatId", detail ?: "Mike on $host asks you something.") else null,
    runId = runId,
    startedAt = startedAt,
)
