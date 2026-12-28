/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import com.authlete.cbor.CBORByteArray
import com.authlete.cbor.CBORItemList
import com.authlete.cbor.CBORLong
import com.authlete.cbor.CBORString
import com.authlete.cose.COSEProtectedHeaderBuilder
import com.authlete.cose.COSESign1
import com.authlete.cose.COSEUnprotectedHeaderBuilder
import com.authlete.cose.SigStructure
import kotlinx.serialization.Serializable
import org.bouncycastle.crypto.signers.PlainDSAEncoding
import org.bouncycastle.crypto.signers.StandardDSAEncoding
import java.nio.ByteBuffer
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.UUID

/** Local records use canonical base64. The signed contents use fixed-position CBOR arrays. */
object JoinIdentity {
    private val random = SecureRandom()
    private val curve by lazy {
        AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
            .getParameterSpec(ECParameterSpec::class.java)
    }
    internal fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
    internal fun decode(value: String, size: Int): ByteArray {
        require(value.length == ((size + 2) / 3) * 4)
        return Base64.getDecoder().decode(value).also { require(it.size == size && encode(it) == value) }
    }
    internal fun hash(value: ByteArray) = MessageDigest.getInstance("SHA-256").digest(value)
    fun fresh() = encode(ByteArray(32).also(random::nextBytes))
    fun digest(value: ByteArray) = encode(hash(value))
    internal fun ticketHash(ticket: String) = digest(decode(ticket, 32))
    internal fun matchesTicket(ticket: String?, expected: String?) = valid {
        ticket != null && expected != null &&
            MessageDigest.isEqual(hash(decode(ticket, 32)), decode(expected, 32))
    }
    fun publicKey(key: PublicKey): String = encode(key.encoded).also { parseKey(it) }

    // Only canonical, uncompressed named-curve P-256 SPKI. The provider performs point validation.
    private fun parseKey(encoded: String): ECPublicKey {
        val bytes = decode(encoded, 91)
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes)) as ECPublicKey
        require(key.encoded.contentEquals(bytes) && key.params.run {
            curve == JoinIdentity.curve.curve && generator == JoinIdentity.curve.generator &&
                order == JoinIdentity.curve.order && cofactor == JoinIdentity.curve.cofactor
        })
        return key
    }

    private fun id(value: String): CBORByteArray {
        val uuid = UUID.fromString(value)
        require(uuid.toString() == value)
        return CBORByteArray(ByteBuffer.allocate(16).putLong(uuid.mostSignificantBits)
            .putLong(uuid.leastSignificantBits).array())
    }
    private fun bytes(value: String) = CBORByteArray(decode(value, 32))

    @Serializable
    data class Member(val device: String, val member: String, val replica: String, val key: String) {
        internal fun fields() = CBORItemList(id(device), id(member), id(replica), CBORByteArray(decode(key, 91)))
    }

    /** The roster digest covers the full proposed membership, including any earlier PCs. */
    @Serializable
    data class Proposal(
        val invitation: String, val join: String, val library: String, val link: String,
        val phone: Member, val pc: Member, val rosterKey: String,
        val rosterVersion: Long, val rosterDigest: String, val scopeVersion: Long, val scopeDigest: String,
        val pcPin: String, val phoneNonce: String, val pcNonce: String,
    ) {
        init {
            require(rosterVersion > 0 && scopeVersion > 0 && phoneNonce != pcNonce)
            require(phone.device != pc.device && phone.member != pc.member && phone.replica != pc.replica)
            val signingKeys = setOf(phone.key, pc.key, rosterKey)
            require(signingKeys.size == 3 && signingKeys.none { digest(decode(it, 91)) == pcPin })
        }

        internal fun payload(): ByteArray = CBORItemList(
            CBORString("mike-sync/2/join"), id(invitation), id(join), id(library), id(link),
            phone.fields(), pc.fields(), CBORByteArray(decode(rosterKey, 91)),
            CBORLong(rosterVersion), bytes(rosterDigest), CBORLong(scopeVersion), bytes(scopeDigest),
            bytes(pcPin), bytes(phoneNonce), bytes(pcNonce),
        ).encode()

        fun binding(): SyncJoin.Binding {
            val digest = hash(payload()).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
            return SyncJoin.Binding(invitation, join, digest, rosterVersion)
        }

        internal fun proof(role: Role) = CBORItemList(
            CBORString("mike-sync/2/join/" + role.name), CBORByteArray(hash(payload()))
        ).encode()

        internal fun key(role: Role) = when (role) {
            Role.PHONE -> phone.key
            Role.PC -> pc.key
            Role.ROSTER -> rosterKey
        }

        /** Each device signs only its locally checked proposal, with its own key handle. */
        fun sign(role: Role, privateKey: PrivateKey): String = Sign1(key(role), proof(role)).sign(privateKey)
    }

    enum class Role { PHONE, PC, ROSTER }

    @Serializable
    data class Signed(val proposal: Proposal, val phone: String, val pc: String, val roster: String) {
        fun verify(expected: Proposal): Boolean = valid {
            proposal == expected && Sign1(expected.phone.key, expected.proof(Role.PHONE)).verify(phone) &&
                Sign1(expected.pc.key, expected.proof(Role.PC)).verify(pc) &&
                Sign1(expected.rosterKey, expected.proof(Role.ROSTER)).verify(roster)
        }
    }

    /** The receiver issues the challenge. Re-sign a duplicate decision for a new challenge. */
    fun signMessage(message: SyncJoin.Message, challenge: String, proposal: Proposal, key: PrivateKey): String =
        messageProof(message, challenge, proposal).sign(key)

    internal fun verifyMessage(message: SyncJoin.Message, challenge: String, proposal: Proposal, proof: String) =
        valid { messageProof(message, challenge, proposal).verify(proof) }

    fun signNoticeReceipt(entry: SyncJoinStore.Entry, key: PrivateKey) = noticeProof(entry).sign(key)

    internal fun verifyNotice(entry: SyncJoinStore.Entry, proof: String) =
        valid { entry.noticePending && noticeProof(entry).verify(proof) }

    private fun noticeProof(entry: SyncJoinStore.Entry): Sign1 {
        val proposal = entry.signed.proposal
        val peer = if (entry.state is SyncJoin.Phone) proposal.pc else proposal.phone
        return Sign1(peer.key, CBORItemList(CBORString("mike-sync/2/join/notice/" + entry.lastWrite.name),
            CBORByteArray(hash(proposal.payload())), bytes(entry.challenge)).encode())
    }

    private fun messageProof(message: SyncJoin.Message, challenge: String, proposal: Proposal): Sign1 {
        require(message.binding == proposal.binding())
        val (key, purpose) = when (message) {
            is SyncJoin.Request -> proposal.phone.key to "request/" + message.command.name
            is SyncJoin.Reply -> proposal.pc.key to
                (if (message.status) "status/" else "receipt/") + message.receipt.name
        }
        return Sign1(key, CBORItemList(CBORString("mike-sync/2/join/$purpose"),
            CBORByteArray(hash(proposal.payload())), bytes(challenge)).encode())
    }

    internal inline fun valid(block: () -> Boolean) = try {
        block()
    } catch (_: java.security.GeneralSecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: java.io.IOException) {
        false
    }

    // ESP256 (-9). Authlete builds the COSE structures. JCA handles signing with opaque keys.
    // BC converts between the provider's DER and COSE's fixed-width r || s.
    internal class Sign1(encodedKey: String, content: ByteArray) {
        private val key = parseKey(encodedKey)
        private val headers = COSEProtectedHeaderBuilder().alg(-9).kid(hash(key.encoded)).build()
        private val payload = CBORByteArray(content)
        private val input = SigStructure(headers, CBORByteArray(byteArrayOf()), payload).encode()
        private fun envelope(signature: ByteArray) = COSESign1(headers, COSEUnprotectedHeaderBuilder().build(),
            payload, CBORByteArray(signature)).encode()

        fun sign(handle: PrivateKey): String = encode(envelope(signature(handle)))

        /** The 64 bytes the envelope adds. The key and the content determine all the others. */
        fun signature(handle: PrivateKey): ByteArray {
            val der = Signature.getInstance("SHA256withECDSA").run {
                initSign(handle)
                update(input)
                sign()
            }
            val (r, s) = StandardDSAEncoding.INSTANCE.decode(curve.order, der)
            return PlainDSAEncoding.INSTANCE.encode(curve.order, r, s)
        }

        fun verify(proof: String): Boolean {
            // Reconstruct the only allowed envelope. Never parse arbitrary nested data from a peer.
            val expected = envelope(ByteArray(64))
            val wire = decode(proof, expected.size)
            val raw = wire.copyOfRange(wire.size - 64, wire.size)
            return wire.contentEquals(envelope(raw)) && matches(raw)
        }

        fun matches(raw: ByteArray): Boolean {
            if (raw.size != 64) return false
            val (r, s) = PlainDSAEncoding.INSTANCE.decode(curve.order, raw)
            if (r.signum() == 0 || s.signum() == 0) return false
            return Signature.getInstance("SHA256withECDSA").run {
                initVerify(key)
                update(input)
                verify(StandardDSAEncoding.INSTANCE.encode(curve.order, r, s))
            }
        }
    }
}
