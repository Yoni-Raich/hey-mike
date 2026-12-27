/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.desktopapp.shell

import dev.androidagent.core.ChatHostBindingStore
import dev.androidagent.core.ChatSyncStore
import dev.androidagent.core.EngineKind
import dev.androidagent.core.NodePendingApprovalWire
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.RequestLedger
import dev.androidagent.remote.NodeLinkServer
import dev.androidagent.remote.NodeMuxSession
import dev.androidagent.remote.RemoteChatView
import dev.androidagent.remote.RemoteNodeClient
import dev.androidagent.remote.RemoteStopResult
import dev.androidagent.remote.RemoteSubmitResult
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException
import java.util.UUID

/**
 * Desktop-side client that follows and controls allowed runs hosted on the paired phone
 * over the reverse direction of the phone's outbound `mike-node/1` connection.
 *
 * Never moves phone chats or starts a second engine on Windows. When the phone live link
 * is closed (e.g. Mike closed on Android), reports [OPEN_MIKE_ON_PHONE] rather than
 * claiming live reachability from background chat sync.
 */
class DesktopPhonePeerClient(
    desktopDeviceId: String,
    private val server: NodeLinkServer,
    ledger: RequestLedger,
    hostBindings: ChatHostBindingStore,
    syncStore: ChatSyncStore? = null,
) : AutoCloseable {
    val remoteClient = RemoteNodeClient(
        localDeviceId = desktopDeviceId,
        ledger = ledger,
        hostBindings = hostBindings,
        syncStore = syncStore,
    )

    val watchedChats: StateFlow<Map<String, RemoteChatView>> = remoteClient.watchedChats

    fun phoneSession(phoneDeviceId: String): NodeMuxSession? =
        server.session(phoneDeviceId)?.takeIf { !it.isClosed }

    fun reachabilityNotice(phoneDeviceId: String): String =
        if (phoneSession(phoneDeviceId) != null) "Connected" else OPEN_MIKE_ON_PHONE

    suspend fun onIncomingEnvelope(session: NodeMuxSession, envelope: NodeWireEnvelope) {
        remoteClient.onIncomingEnvelope(session, envelope)
    }

    suspend fun watchPhoneChat(phoneDeviceId: String, chatId: String): RemoteChatView {
        val session = requireSession(phoneDeviceId)
        return remoteClient.watchChat(session, phoneDeviceId, chatId)
    }

    suspend fun submitPhoneTurn(
        phoneDeviceId: String,
        chatId: String?,
        prompt: String,
        engine: EngineKind? = null,
        requestId: String = UUID.randomUUID().toString(),
    ): RemoteSubmitResult {
        val session = phoneSession(phoneDeviceId)
            ?: return RemoteSubmitResult.Unconfirmed(requestId, OPEN_MIKE_ON_PHONE)
        return remoteClient.submitTurn(
            session = session,
            hostDeviceId = phoneDeviceId,
            chatId = chatId,
            prompt = prompt,
            engine = engine,
            requestId = requestId,
        )
    }

    suspend fun stopPhoneRun(phoneDeviceId: String, chatId: String, runId: String): RemoteStopResult {
        val session = phoneSession(phoneDeviceId)
            ?: return RemoteStopResult(false, "STOP_NOT_CONFIRMED", "$OPEN_MIKE_ON_PHONE · Stop not confirmed")
        return remoteClient.stopRun(session, phoneDeviceId, chatId, runId)
    }

    suspend fun answerPhoneApproval(
        phoneDeviceId: String,
        approval: NodePendingApprovalWire,
        approved: Boolean,
    ): NodeWireMessage {
        val session = requireSession(phoneDeviceId)
        return remoteClient.answerApproval(session, phoneDeviceId, approval, approved)
    }

    private fun requireSession(phoneDeviceId: String): NodeMuxSession =
        phoneSession(phoneDeviceId) ?: throw IOException(OPEN_MIKE_ON_PHONE)

    override fun close() {
        remoteClient.close()
    }

    companion object {
        const val OPEN_MIKE_ON_PHONE = "Open Mike on your phone"
    }
}
