/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * One full-sync admission. The adapter checks signatures, identity and scope before calling these
 * reducers. Digests bind the whole signed proposal. No secret, socket or live grant belongs here.
 *
 * Commit [Step.next] and [Step.write] together against the expected journal and roster before
 * delivering [Step.send]. Recheck the local worker epoch at commit and send. A stale worker must
 * never install its own snapshot. Active only permits a new authenticated handshake.
 */
object SyncJoin {
    @Serializable
    data class Binding(
        val invitationId: String,
        val joinId: String,
        val proposalDigest: String,
        val rosterVersion: Long,
    ) {
        init {
            require(UUID.fromString(invitationId).toString() == invitationId)
            require(UUID.fromString(joinId).toString() == joinId)
            require(proposalDigest.matches(Regex("[0-9a-f]{64}")))
            require(rosterVersion > 0)
        }
    }

    // Local instructions for the adapter, never a wire encoding.
    enum class Write {
        NONE, RESERVE_ROSTER, CONSUME_TICKET, COMMIT_PENDING, RECORD_ACTIVATION,
        ENABLE_HANDSHAKE, CANCEL_RESERVATION, REMOVE_MEMBER, INVALIDATE_TICKET, LEAVE,
    }
    enum class Command { PREPARE, COMMIT, ACTIVATE, STATUS }
    enum class Receipt { PREPARED, COMMITTED, ACTIVE, ABSENT, CLOSED }
    sealed interface Message { val binding: Binding }
    data class Request(override val binding: Binding, val command: Command) : Message
    /** The adapter correlates status replies with a fresh local query before delivery. */
    data class Reply(override val binding: Binding, val receipt: Receipt, val status: Boolean = false) : Message

    data class Step<out S>(
        val next: S,
        val write: Write = Write.NONE,
        val send: Message? = null,
    )

    @Serializable
    sealed interface State {
        val binding: Binding?
        val epoch: Long
        val invitationId: String
    }

    enum class PhonePhase { CHECKING, PREPARED, COMMITTED, ACTIVATING, ACTIVE, CLOSED }

    /** Created on verified scan. Epoch is a local callback token, never supplied by the peer. */
    @Serializable
    @SerialName("phone")
    data class Phone(
        override val binding: Binding,
        val phase: PhonePhase = PhonePhase.CHECKING,
        override val epoch: Long = 0,
        val needsRepair: Boolean = false,
        val awaitingStatus: Boolean = false,
    ) : State {
        override val invitationId: String get() = binding.invitationId

        init {
            require(epoch >= 0)
            require(!needsRepair || phase in pending)
            require(!awaitingStatus || (!needsRepair && phase in pending))
        }

        /** The store must also compare the roster version atomically when reserving it. */
        fun consent(worker: Long, currentRoster: Long): Step<Phone> {
            if (worker != epoch || phase != PhonePhase.CHECKING || currentRoster != binding.rosterVersion)
                return Step(this)
            return Step(copy(phase = PhonePhase.PREPARED), Write.RESERVE_ROSTER, Request(binding, Command.PREPARE))
        }

        /** On lost reply, route change or restart, fence old replies and ask for durable status. */
        fun resume(): Step<Phone> {
            if (phase == PhonePhase.CLOSED || needsRepair) return Step(this)
            val next = copy(epoch = epoch + 1, awaitingStatus = phase in pending)
            return Step(next, send = if (next.awaitingStatus) Request(binding, Command.STATUS) else null)
        }

        fun receive(worker: Long, reply: Reply): Step<Phone> {
            if (worker != epoch || needsRepair || phase !in pending || reply.binding.joinId != binding.joinId)
                return Step(this)
            if (reply.status != awaitingStatus) return Step(this)
            if (reply.binding != binding) return repair()
            if (reply.receipt == Receipt.CLOSED) return close()
            // Consume one status reply per query, even if the peer was one step behind.
            // A duplicate must not look like rollback after the next receipt arrives.
            val answered = if (awaitingStatus) copy(awaitingStatus = false) else this
            return answered.advance(reply)
        }

        private fun advance(reply: Reply): Step<Phone> {
            return when (phase) {
                PhonePhase.PREPARED -> when (reply.receipt) {
                    Receipt.PREPARED -> Step(copy(phase = PhonePhase.COMMITTED), Write.COMMIT_PENDING,
                        Request(binding, Command.COMMIT))
                    Receipt.ABSENT -> if (reply.status) close() else repair()
                    else -> repair()
                }
                PhonePhase.COMMITTED -> when (reply.receipt) {
                    Receipt.PREPARED -> retry(reply, Command.COMMIT)
                    Receipt.COMMITTED -> Step(copy(phase = PhonePhase.ACTIVATING), Write.RECORD_ACTIVATION,
                        Request(binding, Command.ACTIVATE))
                    else -> repair()
                }
                PhonePhase.ACTIVATING -> when (reply.receipt) {
                    Receipt.PREPARED -> if (reply.status) repair() else Step(this)
                    Receipt.COMMITTED -> retry(reply, Command.ACTIVATE)
                    Receipt.ACTIVE -> Step(copy(phase = PhonePhase.ACTIVE), Write.ENABLE_HANDSHAKE)
                    else -> repair()
                }
                else -> Step(this)
            }
        }

        private fun repair() = Step(copy(needsRepair = true, awaitingStatus = false))

        private fun retry(reply: Reply, command: Command): Step<Phone> =
            if (reply.status) Step(this, send = Request(binding, command)) else Step(this)

        /** Keep a tombstone. The write includes a durable notice when the other side is bound. */
        fun close(): Step<Phone> {
            val write = when (phase) {
                PhonePhase.CHECKING -> Write.NONE
                PhonePhase.PREPARED -> if (needsRepair) Write.REMOVE_MEMBER else Write.CANCEL_RESERVATION
                PhonePhase.COMMITTED, PhonePhase.ACTIVATING, PhonePhase.ACTIVE -> Write.REMOVE_MEMBER
                PhonePhase.CLOSED -> return Step(this)
            }
            return Step(copy(phase = PhonePhase.CLOSED, needsRepair = false, awaitingStatus = false), write)
        }
    }

    private val pending = setOf(PhonePhase.PREPARED, PhonePhase.COMMITTED, PhonePhase.ACTIVATING)

    enum class DesktopPhase { OFFERED, PREPARED, COMMITTED, ACTIVE, CLOSED }

    /** Created when Windows issues the QR. Only the first prepare can bind this invitation. */
    @Serializable
    @SerialName("desktop")
    data class Desktop(
        override val invitationId: String,
        val expiresAtMs: Long,
        val phase: DesktopPhase = DesktopPhase.OFFERED,
        override val binding: Binding? = null,
        override val epoch: Long = 0,
    ) : State {
        init {
            require(UUID.fromString(invitationId).toString() == invitationId)
            require(expiresAtMs > 0 && epoch >= 0)
            require(binding == null || binding.invitationId == invitationId)
            when (phase) {
                DesktopPhase.OFFERED -> require(binding == null)
                DesktopPhase.CLOSED -> Unit
                else -> require(binding != null)
            }
        }

        fun resume(restarted: Boolean): Step<Desktop> = when {
            phase == DesktopPhase.CLOSED -> Step(this)
            restarted && phase == DesktopPhase.OFFERED -> close()
            else -> Step(copy(epoch = epoch + 1))
        }

        fun expire(worker: Long, nowMs: Long): Step<Desktop> =
            if (worker == epoch && phase == DesktopPhase.OFFERED && nowMs >= expiresAtMs) close()
            else Step(this)

        fun receive(worker: Long, request: Request, nowMs: Long, ticketVerified: Boolean = false): Step<Desktop> {
            val key = request.binding
            if (worker != epoch || key.invitationId != invitationId || (binding != null && binding != key))
                return Step(this)

            // Require fresh proof of the original signed proposal even when no journal was bound.
            // Fence a delayed first prepare before reporting absence. Never consume another ticket.
            if (request.command == Command.STATUS && binding == null)
                return close().copy(send = Reply(key, Receipt.ABSENT, status = true))

            if (phase == DesktopPhase.OFFERED) {
                if (nowMs >= expiresAtMs) return close()
                if (request.command != Command.PREPARE || !ticketVerified) return Step(this)
                return Step(copy(phase = DesktopPhase.PREPARED, binding = key), Write.CONSUME_TICKET,
                    Reply(key, Receipt.PREPARED))
            }
            if (binding == null) return Step(this)
            if (phase == DesktopPhase.CLOSED)
                return Step(this, send = Reply(key, Receipt.CLOSED, status = request.command == Command.STATUS))
            if (phase == DesktopPhase.PREPARED && request.command == Command.ACTIVATE) return Step(this)

            // A duplicate or a status query gets the latest durable receipt. No second write.
            if (phase == DesktopPhase.PREPARED && request.command == Command.COMMIT)
                return Step(copy(phase = DesktopPhase.COMMITTED), Write.COMMIT_PENDING, Reply(key, Receipt.COMMITTED))
            if (phase == DesktopPhase.COMMITTED && request.command == Command.ACTIVATE)
                return Step(copy(phase = DesktopPhase.ACTIVE), Write.ENABLE_HANDSHAKE, Reply(key, Receipt.ACTIVE))
            val saved = when (phase) {
                DesktopPhase.PREPARED -> Receipt.PREPARED
                DesktopPhase.COMMITTED -> Receipt.COMMITTED
                DesktopPhase.ACTIVE -> Receipt.ACTIVE
                else -> error("No saved admission")
            }
            return Step(this, send = Reply(key, saved, status = request.command == Command.STATUS))
        }

        fun close(): Step<Desktop> {
            if (phase == DesktopPhase.CLOSED) return Step(this)
            return Step(copy(phase = DesktopPhase.CLOSED), if (binding == null) Write.INVALIDATE_TICKET else Write.LEAVE)
        }
    }
}
