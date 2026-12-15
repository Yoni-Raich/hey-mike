/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.desktopapp.shell

import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.EnrollmentDecision
import dev.androidagent.remote.EnrollmentPrompt
import dev.androidagent.remote.NodeEnrollmentClient
import dev.androidagent.remote.NodeEnrollmentServer
import dev.androidagent.remote.NodeLinkClient
import dev.androidagent.remote.NodeLinkRejectedException
import dev.androidagent.remote.NodeLinkServer
import dev.androidagent.remote.PeerGrantStore
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Setting up live control over a chat-sync pairing: the sync key proves the pairing, each device confirms
 * what it shares, and nothing is stored on either side unless the computer's person accepts.
 */
class NodeEnrollmentTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plainBox = object : SecretBox {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }

    private inner class Pc(answer: (EnrollmentPrompt) -> EnrollmentDecision?) : AutoCloseable {
        val id = UUID.randomUUID().toString()
        val identity = PeerIdentity(id, "Pc", PeerDeviceKind.DESKTOP, "0.17.0")
        val grants = PeerGrantStore(SealedLinkFile(File(tmp.root, "pc-$id.bin"), plainBox), id, maxPeers = 1)
        val prompts = CopyOnWriteArrayList<EnrollmentPrompt>()
        private val live = NodeLinkServer(localIdentity = { identity }, grantStore = grants)
        val sync = ChatSyncServer(
            tmp.newFolder(),
            plainBox,
            JvmSessionStore(tmp.newFolder()),
            port = 0,
            liveNodeServer = live,
            enrollment = { matches ->
                NodeEnrollmentServer({ identity }, grants, matches) { prompt -> prompts += prompt; answer(prompt) }
            },
        )
        val pin: String
        val syncKey = ChatLink.token()

        init {
            val invite = sync.invite("127.0.0.1").split(':')
            pin = invite[3]
            ChatLink.connect("127.0.0.1", pin, sync.boundPort) { input, output, _ ->
                output.writeUTF("pair"); output.writeUTF(invite[4]); output.writeUTF(syncKey); output.flush()
                input.readUTF()
            }
        }

        override fun close() {
            live.close()
            sync.close()
        }
    }

    private inner class Phone(name: String = "Mobile") {
        val id = UUID.randomUUID().toString()
        val identity = PeerIdentity(id, name, PeerDeviceKind.PHONE, "0.17.0")
        val grants = PeerGrantStore(SealedLinkFile(File(tmp.root, "phone-$id.bin"), plainBox), id)

        fun enroll(pc: Pc, shares: Set<NodeGrant>, key: String = pc.syncKey) = NodeEnrollmentClient.enroll(
            open = { ChatLink.openPinned("127.0.0.1", pc.pin, pc.sync.boundPort) },
            localIdentity = identity,
            syncKey = key,
            tlsPin = pc.pin,
            sharedGrants = shares,
            grantStore = grants,
        )
    }

    @Test(timeout = 30_000)
    fun acceptedSetupStoresBothCredentialsAndOpensALiveLink(): Unit = runBlocking {
        Pc { EnrollmentDecision(setOf(NodeGrant.READ_DEVICE_STATUS)) }.use { pc ->
            val phone = Phone()
            val outcome = phone.enroll(pc, shares = setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.VIEW_CHATS))
            assertTrue(outcome.detail, outcome.accepted)
            assertEquals(pc.id, outcome.peer?.deviceId)
            assertEquals(setOf(NodeGrant.READ_DEVICE_STATUS), outcome.grantedToCaller)

            // The computer's person saw who asks and what the phone already shares.
            val prompt = pc.prompts.single()
            assertEquals(phone.id, prompt.caller.deviceId)
            assertEquals(setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.VIEW_CHATS), prompt.callerShares)

            val onPc = checkNotNull(pc.grants.peer(phone.id))
            val onPhone = checkNotNull(phone.grants.peer(pc.id))
            assertTrue(onPc.confirmed && onPhone.confirmed)
            assertEquals(setOf(NodeGrant.READ_DEVICE_STATUS), onPc.grants)
            assertEquals(setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.VIEW_CHATS), onPhone.grants)
            // Each side checks the token the other one holds; neither equals the sync key.
            assertEquals(onPc.inboundControlToken, onPhone.outboundControlToken)
            assertEquals(onPhone.inboundControlToken, onPc.outboundControlToken)
            assertFalse(onPc.inboundControlToken == pc.syncKey || onPhone.inboundControlToken == pc.syncKey)
            assertEquals(pc.pin, onPhone.tlsPin)

            val session = NodeLinkClient.connectDirect(
                host = "127.0.0.1",
                port = pc.sync.boundPort,
                pinnedCert = pc.pin,
                localIdentity = phone.identity,
                authToken = checkNotNull(onPhone.outboundControlToken),
                grantStore = phone.grants,
            )
            try {
                assertTrue("the PC proved it holds the phone's credential", session.peerAuthorizedLocally)
                val status = session.request(NodeWireMessage.StatusRequest(UUID.randomUUID().toString(), pc.id))
                assertTrue("status is allowed: $status", status is NodeWireMessage.StatusResponse)
            } finally {
                session.close("test-end")
            }

            // The sync key alone still cannot open live control.
            try {
                NodeLinkClient.connectDirect("127.0.0.1", pc.sync.boundPort, pc.pin, phone.identity, pc.syncKey, phone.grants)
                    .close("unexpected")
                fail("a sync key opened a live link")
            } catch (refused: NodeLinkRejectedException) {
                assertEquals(GrantDenialReason.SYNC_KEY_ONLY, refused.reason)
            }
        }
    }

    @Test(timeout = 30_000)
    fun declinedSetupStoresNothingOnEitherSide() {
        Pc { null }.use { pc ->
            val phone = Phone()
            val outcome = phone.enroll(pc, shares = setOf(NodeGrant.READ_DEVICE_STATUS))
            assertFalse(outcome.accepted)
            assertTrue(outcome.detail, outcome.detail.contains("Declined"))
            assertEquals(1, pc.prompts.size)
            assertTrue(pc.grants.peers().isEmpty())
            assertTrue(phone.grants.peers().isEmpty())
        }
    }

    @Test(timeout = 30_000)
    fun aWrongSyncKeyIsRefusedBeforeAnyoneIsAsked() {
        Pc { EnrollmentDecision(NodeGrant.entries.toSet()) }.use { pc ->
            val phone = Phone()
            val outcome = phone.enroll(pc, shares = emptySet(), key = ChatLink.token())
            assertFalse(outcome.accepted)
            assertTrue(pc.prompts.isEmpty())
            assertTrue(pc.grants.peers().isEmpty())
            assertNull(phone.grants.peer(pc.id))
        }
    }

    @Test(timeout = 30_000)
    fun aSecondPhoneCannotTakeOverTheSinglePairing() {
        Pc { EnrollmentDecision(setOf(NodeGrant.READ_DEVICE_STATUS)) }.use { pc ->
            assertTrue(Phone("Mobile").enroll(pc, emptySet()).accepted)
            val second = Phone("Other phone")
            val outcome = second.enroll(pc, emptySet())
            assertFalse(outcome.accepted)
            assertTrue(outcome.detail, outcome.detail.contains("already has live control"))
            assertEquals("only the first request reached a person", 1, pc.prompts.size)
            assertNull(pc.grants.peer(second.id))
            assertTrue(second.grants.peers().isEmpty())
        }
    }

    @Test(timeout = 30_000)
    fun onePhoneSetsUpLiveControlWithTwoComputers() {
        Pc { EnrollmentDecision(setOf(NodeGrant.READ_DEVICE_STATUS)) }.use { home ->
            Pc { EnrollmentDecision(setOf(NodeGrant.VIEW_CHATS)) }.use { office ->
                val phone = Phone()
                assertTrue(phone.enroll(home, emptySet()).accepted)
                assertTrue(phone.enroll(office, emptySet()).accepted)
                assertEquals(setOf(home.id, office.id), phone.grants.peers().map { it.peerDeviceId }.toSet())
                assertEquals(setOf(NodeGrant.VIEW_CHATS), phone.grants.peer(office.id)?.peerGrants)
            }
        }
    }

    @Test(timeout = 30_000)
    fun aLocalLimitRefusesBeforeTheComputerIsAsked() {
        Pc { EnrollmentDecision(setOf(NodeGrant.READ_DEVICE_STATUS)) }.use { first ->
            Pc { EnrollmentDecision(setOf(NodeGrant.READ_DEVICE_STATUS)) }.use { second ->
                val id = UUID.randomUUID().toString()
                val limited = PeerGrantStore(SealedLinkFile(File(tmp.root, "limited-$id.bin"), plainBox), id, maxPeers = 1)
                fun enroll(pc: Pc) = NodeEnrollmentClient.enroll(
                    open = { ChatLink.openPinned("127.0.0.1", pc.pin, pc.sync.boundPort) },
                    localIdentity = PeerIdentity(id, "Mobile", PeerDeviceKind.PHONE, "0.17.0"),
                    syncKey = pc.syncKey,
                    tlsPin = pc.pin,
                    sharedGrants = emptySet(),
                    grantStore = limited,
                )
                assertTrue(enroll(first).accepted)
                val refused = enroll(second)
                assertFalse(refused.accepted)
                assertTrue("the second computer never asked its person", second.prompts.isEmpty())
                assertTrue(second.grants.peers().isEmpty())
            }
        }
    }
}
