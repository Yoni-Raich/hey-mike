/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import dev.androidagent.core.SyncCbor.Fields
import dev.androidagent.core.SyncCbor.Num
import dev.androidagent.core.SyncCbor.Text
import dev.androidagent.core.SyncFrames.Applied
import dev.androidagent.core.SyncFrames.Barrier
import dev.androidagent.core.SyncFrames.Batch
import dev.androidagent.core.SyncFrames.Body
import dev.androidagent.core.SyncFrames.Changed
import dev.androidagent.core.SyncFrames.Context
import dev.androidagent.core.SyncFrames.Credit
import dev.androidagent.core.SyncFrames.Match
import dev.androidagent.core.SyncFrames.NeedBase
import dev.androidagent.core.SyncFrames.Position
import dev.androidagent.core.SyncFrames.Range
import dev.androidagent.core.SyncFrames.Session
import dev.androidagent.core.SyncFrames.Summary
import dev.androidagent.core.SyncFrames.Want
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.util.Random
import java.util.UUID

class SyncFramesTest {
    private fun id() = UUID.randomUUID().toString()
    private val digest = JoinIdentity.fresh()
    private val a = "00000000-0000-4000-8000-000000000001"
    private val b = "f0000000-0000-4000-8000-000000000002"
    private val context = Context(id(), id(), id(), 1, 3, a, b)
    private fun Context.other() = copy(mine = peer, peer = mine)
    private val phone = Session(context)
    private val pc = Session(context.other())
    private fun batch(size: Int, count: Int = 1) = Batch(id(), id(), List(count) { SyncSealed(ByteArray(size), ByteArray(64)) })
    private fun format(block: () -> Unit) { assertThrows(SyncFormatException::class.java) { block() } }
    private fun refused(why: SyncRefused.Why, block: () -> Unit) =
        assertEquals(why, assertThrows(SyncRefused::class.java) { block() }.why)

    @Test fun everyFrameArrivesAsItWasSent() {
        val exchange = id()
        val positions = listOf(Position(a, 8, digest), Position(b, Long.MAX_VALUE, digest))
        val bodies = listOf<Body>(
            Summary(exchange, null, positions, digest), Summary(exchange, id(), emptyList(), digest),
            Want(exchange, listOf(Range(a, 7, 8), Range(a, 10, 10))), Changed(positions),
            Applied(exchange, positions), NeedBase(Range(b, 1, 5), "pruned"), Barrier(exchange, null, positions, digest),
            Match(exchange, null, positions, digest), SyncFrames.Error("disk_full", null, SyncFrames.Retry.LATER),
            SyncFrames.Error("bad_digest", id(), SyncFrames.Retry.AFTER_REPAIR),
        )
        val wire = ByteArrayOutputStream()
        bodies.forEach { SyncFrames.write(wire, phone.send(it)!!, SyncFrames.AUTHENTICATED) }
        // One byte at a time, as a slow link may deliver it.
        val slow = object : InputStream() {
            val from = ByteArrayInputStream(wire.toByteArray())
            override fun read() = from.read()
            override fun read(into: ByteArray, at: Int, length: Int) = from.read(into, at, minOf(1, length))
        }
        bodies.forEachIndexed { i, body ->
            val frame = pc.receive(SyncFrames.read(slow, SyncFrames.AUTHENTICATED)!!)
            assertEquals(body, frame.body)
            assertEquals(i + 1L, frame.number)
        }
        assertNull(SyncFrames.read(slow, SyncFrames.AUTHENTICATED))
        val changes = pc.receive(phone.send(batch(300, 128), replyTo = null)!!).body as Batch
        assertEquals(128, changes.changes.size)
        assertArrayEquals(ByteArray(300), changes.changes[127].body)
        assertEquals(11L, phone.receive(pc.send(Credit(11), replyTo = 11)!!).replyTo)
    }

    @Test fun theLengthIsCheckedBeforeTheBytes() {
        fun read(vararg bytes: Int, limits: SyncCbor.Limits = SyncFrames.AUTHENTICATED) =
            SyncFrames.read(ByteArrayInputStream(bytes.map { it.toByte() }.toByteArray()), limits)
        format { read(0, 0, 0, 0) }
        format { read(0, 0x10, 0, 1) }
        format { read(0xff, 0xff, 0xff, 0xff) }
        format { read(0, 0, 0x40, 1, limits = SyncFrames.HANDSHAKE) }
        assertThrows(EOFException::class.java) { read(0, 0) }
        assertThrows(EOFException::class.java) { read(0, 0, 0, 3, 1, 2) }
        assertNull(read())
        format { SyncFrames.write(ByteArrayOutputStream(), ByteArray(SyncFrames.HANDSHAKE.bytes + 1), SyncFrames.HANDSHAKE) }
        format { phone.send(batch(1 shl 20)) }
    }

    @Test fun aFrameBelongsToOneSessionDirectionAndPlace() {
        val frame = phone.send(Changed(emptyList()))!!
        for (wrong in listOf(context, context.other().copy(session = id()), context.other().copy(library = id()),
            context.other().copy(link = id()), context.other().copy(scopeVersion = 2), context.other().copy(rosterVersion = 4),
            context.other().copy(mine = id()))) refused(SyncRefused.Why.PROOF) { Session(wrong).receive(frame) }
        pc.receive(frame)
        refused(SyncRefused.Why.GAP) { pc.receive(frame) }
        phone.send(Changed(emptyList()))
        refused(SyncRefused.Why.GAP) { pc.receive(phone.send(Changed(emptyList()))!!) }
    }

    @Test fun dataWaitsForRoomAndReceiptsDoNot() {
        val sent = List(4) { phone.send(batch(10))!! }
        assertNull(phone.send(batch(10)))
        assertNotNull(phone.send(Applied(id(), emptyList())))
        sent.forEach { pc.receive(it) }
        phone.receive(pc.send(Credit(2))!!)
        // The number was not used by the frame that had to wait.
        val fifth = phone.send(batch(10))!!
        assertNull(phone.send(batch(10)))
        assertThrows(IllegalArgumentException::class.java) { pc.send(Credit(2)) }
        refused(SyncRefused.Why.GAP) { pc.receive(fifth) }

        val large = Session(context)
        val peer = Session(context.other())
        repeat(2) { peer.receive(large.send(batch(900_000))!!) }
        assertNull(large.send(batch(400_000)))
        peer.receive(large.send(batch(200_000))!!)
        // A peer that ignores the agreement is cut off, not buffered.
        val greedy = Session(context.copy(inFlight = 9))
        val strict = Session(context.other())
        repeat(4) { strict.receive(greedy.send(batch(1))!!) }
        refused(SyncRefused.Why.RULE) { strict.receive(greedy.send(batch(1))!!) }
    }

    @Test fun aRepeatedCreditFreesNothing() {
        repeat(4) { assertNotNull(phone.send(batch(10))) }
        fun credit(number: Long, frame: Long) = raw("CREDIT", Fields(mapOf("frameNo" to Num(frame)))) {
            it["frameNo"] = Num(number); it["fromReplica"] = SyncCbor.id(b); it["toReplica"] = SyncCbor.id(a)
        }
        phone.receive(credit(1, 3))
        assertNotNull(phone.send(batch(10)))
        phone.receive(credit(2, 3))
        assertNull(phone.send(batch(10)))
        format { phone.receive(credit(3, 6)) }
    }

    /** A frame built by hand, to say what our own encoder would not. */
    private fun raw(type: String, body: SyncCbor.Value, change: (MutableMap<String, SyncCbor.Value>) -> Unit = {}): ByteArray {
        val good = SyncCbor.decode(Session(context).send(Changed(emptyList()))!!, SyncFrames.AUTHENTICATED) as Fields
        return SyncCbor.encode(Fields(LinkedHashMap(good.values).also { it["type"] = Text(type); it["body"] = body; change(it) }))
    }

    @Test fun aFrameWithAnythingUnexpectedIsRefused() {
        val origin = SyncCbor.id(a)
        fun items(vararg values: SyncCbor.Value) = SyncCbor.list(*values)
        fun bad(type: String, body: SyncCbor.Value, change: (MutableMap<String, SyncCbor.Value>) -> Unit = {}) =
            format { Session(context.other()).receive(raw(type, body, change)) }
        val none = Fields(mapOf("positions" to items()))
        assertNotNull(Session(context.other()).receive(raw("CHANGED", none)))
        bad("CHANGED", none) { it["version"] = Num(3) }
        bad("CHANGED", none) { it["extra"] = Num(3) }
        bad("CHANGED", none) { it.remove("linkId") }
        bad("CHANGED", none) { it["replyTo"] = Num(1) }
        bad("RUN", none); bad("changed", none)
        bad("CHANGED", items())
        val digest = SyncPrefix.digest(digest)
        bad("CHANGED", Fields(mapOf("positions" to items(items(origin, Num(0), digest)))))
        bad("CHANGED", Fields(mapOf("positions" to items(items(origin, Num(-1), digest)))))
        bad("CHANGED", Fields(mapOf("positions" to items(items(origin, Num(1), digest), items(origin, Num(2), digest)))))
        bad("CHANGED", Fields(mapOf("positions" to items(items(origin, Num(1))))))
        bad("WANT", Fields(mapOf("exchangeId" to origin, "ranges" to items(items(origin, Num(3), Num(2))))))
        bad("BATCH", Fields(mapOf("exchangeId" to origin, "batchId" to origin, "changes" to items())))
        val change = items(SyncCbor.Bytes(ByteArray(1)), SyncCbor.Bytes(ByteArray(64)))
        bad("BATCH", Fields(mapOf("exchangeId" to origin, "batchId" to origin, "changes" to items(*Array(129) { change }))))
        bad("BATCH", Fields(mapOf("exchangeId" to origin, "batchId" to origin,
            "changes" to items(items(SyncCbor.Bytes(ByteArray(1)), SyncCbor.Bytes(ByteArray(63)))))))
        bad("CREDIT", Fields(mapOf("frameNo" to Num(1))))
        bad("ERROR", Fields(mapOf("code" to Text("C:\\Users"), "about" to SyncCbor.None, "retry" to Text("LATER"))))
        bad("ERROR", Fields(mapOf("code" to Text("x"), "about" to SyncCbor.None, "retry" to Text("NOW"))))
        format { phone.send(SyncFrames.Error("Shalom!", null, SyncFrames.Retry.LATER)) }
    }

    /** Damage on the way ends in one of the two expected errors, never in another one. */
    @Test fun damagedFramesNeverCrash() {
        val random = Random(11)
        val good = Session(context).send(Summary(id(), null, listOf(Position(a, 8, digest), Position(b, 3, digest)), digest))!!
        repeat(20_000) {
            val bytes = good.copyOf(if (it % 3 == 0) random.nextInt(good.size) + 1 else good.size)
            repeat(1 + random.nextInt(3)) { bytes[random.nextInt(bytes.size)] = random.nextInt().toByte() }
            try { Session(context.other()).receive(bytes) } catch (_: SyncFormatException) {} catch (_: SyncRefused) {}
        }
    }
}
