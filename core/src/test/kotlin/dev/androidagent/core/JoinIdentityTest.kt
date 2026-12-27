/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class JoinIdentityTest {
    private val generator = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
    private val phone = generator.generateKeyPair()
    private val pc = generator.generateKeyPair()
    private val roster = generator.generateKeyPair()
    private fun id() = java.util.UUID.randomUUID().toString()
    private fun member(key: java.security.PublicKey) = JoinIdentity.Member(id(), id(), id(), JoinIdentity.publicKey(key))
    private val p = JoinIdentity.Proposal(
        id(), id(), id(), id(), member(phone.public), member(pc.public), JoinIdentity.publicKey(roster.public),
        1, JoinIdentity.fresh(), 1, JoinIdentity.fresh(), JoinIdentity.fresh(), JoinIdentity.fresh(), JoinIdentity.fresh()
    )
    private val signed = JoinIdentity.Signed(p, p.sign(JoinIdentity.Role.PHONE, phone.private),
        p.sign(JoinIdentity.Role.PC, pc.private), p.sign(JoinIdentity.Role.ROSTER, roster.private))

    @Test fun signaturesCoverLocalExpectationsAndEveryField() {
        assertTrue(signed.verify(p))
        for (changed in listOf(p.copy(invitation = id()), p.copy(join = id()), p.copy(link = id()),
            p.copy(library = id()), p.copy(rosterVersion = 2), p.copy(scopeVersion = 2),
            p.copy(phone = p.phone.copy(device = id())), p.copy(pc = p.pc.copy(member = id())),
            p.copy(phone = p.phone.copy(replica = id())), p.copy(pcPin = JoinIdentity.fresh()),
            p.copy(rosterDigest = JoinIdentity.fresh()), p.copy(scopeDigest = JoinIdentity.fresh()),
            p.copy(phoneNonce = JoinIdentity.fresh()), p.copy(pcNonce = JoinIdentity.fresh()),
            p.copy(rosterKey = JoinIdentity.publicKey(generator.generateKeyPair().public)))) {
            assertNotEquals(p.binding(), changed.binding())
            assertFalse(signed.verify(changed))
            assertFalse(signed.copy(proposal = changed).verify(changed))
        }
    }

    @Test fun wrongKeysRolesAndCurvesFail() {
        assertFalse(signed.copy(pc = p.sign(JoinIdentity.Role.PC, phone.private)).verify(p))
        assertFalse(signed.copy(phone = signed.pc).verify(p))
        assertFalse(signed.copy(roster = signed.phone).verify(p))
        assertThrows(IllegalArgumentException::class.java) { p.copy(rosterKey = p.pc.key) }
        assertThrows(IllegalArgumentException::class.java) { p.copy(pcPin = JoinIdentity.digest(pc.public.encoded)) }
        generator.initialize(ECGenParameterSpec("secp384r1"))
        assertThrows(IllegalArgumentException::class.java) { JoinIdentity.publicKey(generator.generateKeyPair().public) }
    }

    @Test fun onlyTheExactProtectedEnvelopeIsAccepted() {
        val wire = Base64.getDecoder().decode(signed.pc)
        // Sign1 array, protected {alg: -9, kid: 32 bytes}.
        assertArrayEquals(byteArrayOf(0x84.toByte(), 0x58, 0x26, 0xa2.toByte(), 1, 0x28, 4, 0x58, 0x20),
            wire.copyOf(9))
        for (i in listOf(0, 5, 9, 41, 48, wire.lastIndex)) {
            val changed = wire.clone()
            changed[i] = (changed[i].toInt() xor 1).toByte()
            assertFalse(signed.copy(pc = Base64.getEncoder().encodeToString(changed)).verify(p))
        }
        wire.fill(0, wire.size - 64)
        assertFalse(signed.copy(pc = Base64.getEncoder().encodeToString(wire)).verify(p))
        assertFalse(signed.copy(pc = signed.pc + "AAAA").verify(p))
        assertFalse(signed.copy(pc = "!").verify(p))
    }

    @Test fun independentJcaVerifierAcceptsTheSign1Structure() {
        val wire = Base64.getDecoder().decode(signed.pc)
        // Build ["Signature1", protected, empty external AAD, payload] directly from the wire.
        val input = byteArrayOf(0x84.toByte(), 0x6a) + "Signature1".toByteArray() +
            wire.copyOfRange(1, 41) + byteArrayOf(0x40) + wire.copyOfRange(42, wire.size - 66)
        val verifier = java.security.Signature.getInstance("SHA256withECDSAinP1363Format")
        verifier.initVerify(pc.public)
        verifier.update(input)
        assertTrue(verifier.verify(wire, wire.size - 64, 64))
    }

    @Test fun proofIsSpecificToTheChallengeCommandAndReplyKind() {
        val c = JoinIdentity.fresh()
        val msg = SyncJoin.Request(p.binding(), SyncJoin.Command.PREPARE)
        val proof = JoinIdentity.signMessage(msg, c, p, phone.private)
        assertTrue(JoinIdentity.verifyMessage(msg, c, p, proof))
        assertFalse(JoinIdentity.verifyMessage(msg, JoinIdentity.fresh(), p, proof))
        assertFalse(JoinIdentity.verifyMessage(msg.copy(command = SyncJoin.Command.ACTIVATE), c, p, proof))
        val reply = SyncJoin.Reply(p.binding(), SyncJoin.Receipt.PREPARED)
        val receipt = JoinIdentity.signMessage(reply, c, p, pc.private)
        assertFalse(JoinIdentity.verifyMessage(reply.copy(status = true), c, p, receipt))
        assertFalse(JoinIdentity.verifyMessage(reply, c, p, proof))
    }
}
