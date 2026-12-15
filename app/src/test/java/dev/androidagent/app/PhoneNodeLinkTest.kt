/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app

import dev.androidagent.core.NodeGrant
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.LocalNodeStatusSnapshot
import dev.androidagent.remote.PeerGrantStore
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A phone that never set up live control makes no peer call, in front or not. */
class PhoneNodeLinkTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plain = object : SecretBox {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }

    private fun link(grants: PeerGrantStore, lookups: AtomicInteger, forgotten: MutableList<String> = mutableListOf()) =
        PhoneNodeLink(
            grants = grants,
            identity = { PeerIdentity(grants.localDeviceId, "Mobile", PeerDeviceKind.PHONE, "test") },
            targets = { lookups.incrementAndGet(); emptyList() },
            remote = null,
            status = { LocalNodeStatusSnapshot(PeerIdentity(grants.localDeviceId, "Mobile", PeerDeviceKind.PHONE, "test")) },
            forgetSync = { forgotten += it },
        )

    private fun store() = PeerGrantStore(SealedLinkFile(File(tmp.root, "${UUID.randomUUID()}.bin"), plain), UUID.randomUUID().toString(), maxPeers = 1)

    @Test
    fun aStandalonePhoneNeverLooksUpAComputer() {
        val lookups = AtomicInteger()
        val link = link(store(), lookups)
        link.foreground(true)
        Thread.sleep(600)
        link.foreground(false)
        assertEquals(0, lookups.get())
        assertTrue(link.states.value.isEmpty())
    }

    @Test
    fun aSyncOnlyPairingStaysOffline() {
        val grants = store()
        val pc = UUID.randomUUID().toString()
        grants.recordSyncOnlyPairing(pc, "Pc", PeerDeviceKind.DESKTOP, tlsPin = ChatLink.token(), syncKey = ChatLink.token())
        val lookups = AtomicInteger()
        val link = link(grants, lookups)
        link.foreground(true)
        Thread.sleep(600)
        link.foreground(false)
        assertEquals("no confirmed peer, so no connection attempt", 0, lookups.get())
        assertNull(link.session(pc))
    }

    @Test
    fun unpairingDropsBothCredentialsAndTheSyncPairing() = runBlocking {
        val grants = store()
        val pc = UUID.randomUUID().toString()
        val pin = ChatLink.token()
        grants.recordSyncOnlyPairing(pc, "Pc", PeerDeviceKind.DESKTOP, tlsPin = pin, syncKey = ChatLink.token())
        grants.confirmInboundControl(pc, setOf(NodeGrant.READ_DEVICE_STATUS))
        grants.bindOutboundControl(pc, ChatLink.token())
        val forgotten = mutableListOf<String>()
        val link = link(grants, AtomicInteger(), forgotten)
        link.unpairPin(pin)
        assertNull(grants.peer(pc))
        assertEquals(listOf(pin), forgotten)
    }
}
