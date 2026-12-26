/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.ChatHostBindingStore
import dev.androidagent.core.EngineKind
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.PeerRouteKind
import dev.androidagent.core.RequestLedger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** What a watched chat shows about a Stop that the other device has not confirmed. */
class RemoteNodeClientTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A link that is already gone: every request on it fails at once. */
    private val gone = NodeMuxSession(
        localIdentity = PeerIdentity("pc-1", "Pc", PeerDeviceKind.DESKTOP, "1.0.0"),
        peerIdentity = PeerIdentity("phone-1", "Mobile", PeerDeviceKind.PHONE, "1.0.0"),
        route = PeerRouteKind.DIRECT, callerAuthorizedOnPeer = true, peerAuthorizedLocally = true,
        initialPeerGrants = emptySet(), initialPeerAllowedProjects = emptySet(),
        input = DataInputStream(ByteArrayInputStream(ByteArray(0))), output = DataOutputStream(ByteArrayOutputStream()),
        closeUnderlying = {},
    ).also { it.close() }

    private fun client() = RemoteNodeClient("pc-1", RequestLedger(tmp.newFile()), ChatHostBindingStore(tmp.newFile(), "pc-1"))
    private suspend fun RemoteNodeClient.snapshot(chat: String, status: String, seq: Long) = onIncomingEnvelope(gone, NodeWireEnvelope(seq,
        message = NodeWireMessage.ChatSnapshot(hostDeviceId = "phone-1", chatId = chat, title = "Chat", engine = EngineKind.CODEX, runId = "run", runStatus = status, runSeq = seq)))
    private suspend fun RemoteNodeClient.delta(chat: String, status: String, seq: Long) = onIncomingEnvelope(gone, NodeWireEnvelope(seq,
        message = NodeWireMessage.ChatDelta(hostDeviceId = "phone-1", chatId = chat, runId = "run", runSeq = seq, runStatus = status)))

    @Test(timeout = 60_000)
    fun aStopStaysUnconfirmedWhileTheRunStillReportsWork() = runBlocking {
        client().use { client ->
            var lost = 0
            repeat(ROUNDS) { round ->
                val chat = "chat-$round"
                client.snapshot(chat, "WORKING", 1)
                val updates = launch(Dispatchers.Default) {
                    for (seq in 2L..30L) if (round % 2 == 0) client.delta(chat, "WORKING", seq) else client.snapshot(chat, "WORKING", seq)
                }
                assertFalse(client.stopRun(gone, "phone-1", chat, "run").confirmed)
                updates.join()
                if (client.watchedChats.value.getValue(chat).stopUnconfirmed.not()) lost++
            }
            assertEquals("rounds of $ROUNDS where an update wiped the unconfirmed Stop", 0, lost)
        }
    }

    @Test(timeout = 15_000)
    fun theEndOfTheRunConfirmsAStop() = runBlocking {
        client().use { client ->
            client.snapshot("chat", "WORKING", 1)
            client.stopRun(gone, "phone-1", "chat", "run")
            assertTrue(client.watchedChats.value.getValue("chat").stopUnconfirmed)
            client.delta("chat", "STOPPED", 2)
            assertFalse(client.watchedChats.value.getValue("chat").stopUnconfirmed)
        }
    }

    private companion object { const val ROUNDS = 1_000 }
}
