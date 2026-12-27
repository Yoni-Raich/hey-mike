/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.desktopapp.shell

import dev.androidagent.core.NodeGrant
import dev.androidagent.core.PeerControlRecord
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.PeerRouteKind
import dev.androidagent.core.RequestLedger
import dev.androidagent.node.NodeKind
import dev.androidagent.node.PairedNode
import dev.androidagent.node.local.LocalMikeNode
import dev.androidagent.remote.ConnectedPeerLink
import dev.androidagent.remote.EnrollmentDecision
import dev.androidagent.remote.EnrollmentPrompt
import dev.androidagent.remote.NodeEnrollmentServer
import dev.androidagent.remote.NodeGrantText
import dev.androidagent.remote.NodeLinkServer
import dev.androidagent.remote.PeerGrantStore
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The live link between this computer and its paired phone (one phone, as for chat sync).
 *
 * Made before the node so [pairedNodes] can be handed to it; [attach] adds the remote host once the node exists.
 * The phone always dials in, over the chat-sync listener. Nothing here listens on its own, and nothing is
 * granted until a person accepts a request in [ask].
 */
class DesktopDeviceLink(
    folder: File,
    box: SecretBox,
    val nodeId: String,
    private val version: String,
    private val nodeName: () -> String,
    private val ask: (EnrollmentPrompt) -> EnrollmentDecision?,
    private val changeAccessDialog: (peerName: String, current: EnrollmentDecision) -> EnrollmentDecision? = { _, _ -> null },
    private val confirmUnpair: (peerName: String) -> Boolean = { true },
) : AutoCloseable {
    val grants = PeerGrantStore(SealedLinkFile(File(folder, "node-grants.bin"), box), nodeId, maxPeers = 1)
    private val ledgerFile = File(folder, "node-requests.json")
    private val mutablePaired = MutableStateFlow<List<PairedNode>>(emptyList())
    val pairedNodes: StateFlow<List<PairedNode>> = mutablePaired.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile private var host: DesktopNodeHost? = null
    @Volatile var server: NodeLinkServer? = null
        private set

    /** Clears the chat-sync pairing too when the phone is unpaired here; set once the sync server exists. */
    @Volatile var forgetSyncPairing: () -> Unit = {}

    fun identity(): PeerIdentity = PeerIdentity(
        deviceId = nodeId,
        displayName = nodeName().ifBlank { "Pc" },
        kind = PeerDeviceKind.DESKTOP,
        appVersion = version,
    )

    /** Hosts remote chats on [node] and starts answering live links. Call once, after the node is built. */
    fun attach(node: LocalMikeNode): NodeLinkServer {
        local = node
        check(server == null) { "attached twice" }
        val nodeHost = DesktopNodeHost(::identity, node, grants, RequestLedger(ledgerFile))
        val linkServer = NodeLinkServer(
            localIdentity = ::identity,
            grantStore = grants,
            statusProvider = nodeHost::statusSnapshot,
            onSessionClosed = { session, _ -> nodeHost.onSessionClosed(session.peerIdentity.deviceId) },
            onMessage = { session, envelope -> nodeHost.handleMessage(session, envelope) },
        )
        host = nodeHost
        server = linkServer
        scope.launch {
            combine(grants.state, linkServer.connectedPeers) { state, connected -> state.peers to connected }
                .collect { (peers, connected) -> publish(peers, connected) }
        }
        // Active remote work changes without a grant or link event; refresh it while anything is connected.
        scope.launch {
            while (isActive) {
                delay(2_000)
                if (linkServer.connectedPeers.value.isNotEmpty()) publish(grants.peers(), linkServer.connectedPeers.value)
            }
        }
        return linkServer
    }

    /** The enrollment handler for the chat-sync listener; [syncKeyMatches] checks the phone's sync key there. */
    fun enrollment(syncKeyMatches: (String) -> Boolean): NodeEnrollmentServer =
        NodeEnrollmentServer(::identity, grants, syncKeyMatches, ask)

    /** The phone answered no. [reason] is its own short sentence, null from a phone that gives none. */
    private class PhoneSaidNo(said: String) : Exception() {
        val reason = said.filterNot(Char::isISOControl).trim().take(200).ifEmpty { null }
    }

    private val requesting = java.util.concurrent.atomic.AtomicBoolean()
    internal var codex: dev.androidagent.node.local.CodexPair? = null
    private var local: LocalMikeNode? = null

    suspend fun usePhone(peerId: String): String {
        val pair = codex ?: return "Codex is unavailable."
        val node = local ?: return "Desktop is starting."
        val session = server?.session(peerId) ?: return "Open Mike on your phone."
        if (session.peerIdentity.kind != PeerDeviceKind.PHONE) return "Select a phone."
        if ("codex-consent-1" !in session.peerIdentity.capabilities) return "Update Mike on the phone first."
        if (!requesting.compareAndSet(false, true)) return "A request is already active."
        val key = java.util.UUID.randomUUID().toString()
        fun linked() = !session.isClosed && server?.session(peerId) === session &&
            session.callerAuthorizedOnPeer && session.peerAuthorizedLocally &&
            grants.liveChannelEnabled() && grants.peer(peerId)?.let { it.liveEnabled && it.confirmed } == true
        suspend fun request(checkOnly: Boolean): dev.androidagent.core.NodeWireMessage.CodexReply {
            check(linked())
            val reply = session.request(
                dev.androidagent.core.NodeWireMessage.CodexRequest(peerId, key, checkOnly),
                timeoutMs = if (checkOnly) 5000L else 65000L,
            ) as dev.androidagent.core.NodeWireMessage.CodexReply
            if (!reply.allowed) throw PhoneSaidNo(reply.reason)
            check(linked())
            return reply
        }
        suspend fun refresh() {
            node.perform(dev.androidagent.node.RefreshAccount(java.util.UUID.randomUUID().toString(), dev.androidagent.node.Engine.CODEX))
        }
        try {
            val reply = request(false)
            check(reply.access.isNotBlank() && reply.account.isNotBlank())
            val tokens = dev.androidagent.enginecodex.ExternalChatgptTokens(reply.access, reply.account, reply.plan)
            pair.usePhone(key) {
                request(true)
                tokens
            }
            scope.launch {
                try {
                    while (pair.usingPhone && linked()) {
                        delay(3000)
                        if (pair.usingPhone) request(true)
                    }
                } catch (_: Exception) {
                    // Lost link, account change or expired consent.
                } finally {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                        try {
                            pair.releasePhone(key)
                            runCatching {
                                session.send(dev.androidagent.core.NodeWireMessage.CodexRequest(peerId, key, checkOnly = true, end = true))
                            }
                            refresh()
                        } finally {
                            requesting.set(false)
                        }
                    }
                }
            }
            refresh()
            node.perform(dev.androidagent.node.RefreshModels(java.util.UUID.randomUUID().toString()))
            return ""
        } catch (e: Exception) {
            if (!pair.usingPhone) {
                requesting.set(false)
                runCatching {
                    session.send(dev.androidagent.core.NodeWireMessage.CodexRequest(peerId, key, checkOnly = true, end = true))
                }
            }
            return (e as? PhoneSaidNo)?.reason ?: "Phone access was declined or unavailable. Check the connection and try again."
        }
    }

    fun setLive(peerId: String, enabled: Boolean) {
        if (grants.peer(peerId) != null) grants.setPeerLiveEnabled(peerId, enabled)
    }

    fun stopRemoteWork(peerId: String) {
        host?.stopRemoteWork(peerId)
    }

    /** Asks, then drops the phone's live-control keys and the chat-sync pairing on this computer. */
    fun unpair(peerId: String) {
        val record = grants.peer(peerId) ?: return
        if (!confirmUnpair(record.displayName)) return
        grants.unpair(peerId)
        runCatching { forgetSyncPairing() }
    }

    /** Lets the person on this computer change what the phone may use here. Removing access applies at once. */
    fun changeAccess(peerId: String) {
        val record = grants.peer(peerId) ?: return
        val next = changeAccessDialog(record.displayName, EnrollmentDecision(record.grants, record.allowedProjects)) ?: return
        grants.updateGrants(peerId, next.grants, next.allowedProjects)
    }

    /** Called when chat sync is disconnected from its own dialog: live control cannot outlive the pairing. */
    fun dropAllPeers() {
        grants.peers().forEach { grants.unpair(it.peerDeviceId) }
    }

    private fun publish(peers: List<PeerControlRecord>, connected: Map<String, ConnectedPeerLink>) {
        mutablePaired.value = peers.map { record -> pairedNode(record, connected[record.peerDeviceId]) }
    }

    private fun pairedNode(record: PeerControlRecord, link: ConnectedPeerLink?): PairedNode {
        val route = when (link?.route) {
            PeerRouteKind.DIRECT -> "Direct"
            PeerRouteKind.SSH_TUNNEL -> "SSH"
            else -> ""
        }
        val note = when {
            !record.confirmed -> "History sync only"
            !record.liveEnabled -> "Live control off"
            link == null && record.kind == PeerDeviceKind.PHONE -> "Open Mike on your phone"
            else -> ""
        }
        return PairedNode(
            id = record.peerDeviceId,
            name = record.displayName,
            kind = when (record.kind) {
                PeerDeviceKind.PHONE -> NodeKind.PHONE
                PeerDeviceKind.DESKTOP -> NodeKind.DESKTOP
                else -> NodeKind.UNKNOWN
            },
            reachable = link != null,
            route = route,
            statusNote = note,
            liveEnabled = record.liveEnabled,
            sharedByThisDevice = record.grants.sortedBy { it.ordinal }.map(NodeGrantText::label),
            usableOnPeer = record.peerGrants.sortedBy { it.ordinal }.map(NodeGrantText::label),
            allowedProjects = record.allowedProjects.sorted(),
            activeRemoteWork = host?.activeWorkFor(record.peerDeviceId).orEmpty(),
        )
    }

    override fun close() {
        scope.cancel()
        runCatching { server?.close() }
        runCatching { host?.close() }
    }

    companion object {
        /**
         * Access the person can give the phone on this computer, in the order of the request dialog. Only what
         * this computer's link actually serves today: files, commands and preview join the list in the change
         * that attaches their endpoints, so nobody grants something that later starts working unasked.
         */
        val offered: List<NodeGrant> = listOf(
            NodeGrant.VIEW_CHATS,
            NodeGrant.START_RUNS,
            NodeGrant.ANSWER_APPROVALS,
            NodeGrant.READ_DEVICE_STATUS,
        )
    }
}
