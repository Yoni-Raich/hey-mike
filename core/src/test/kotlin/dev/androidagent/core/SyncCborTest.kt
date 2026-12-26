/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import dev.androidagent.core.SyncCbor.Bytes
import dev.androidagent.core.SyncCbor.Fields
import dev.androidagent.core.SyncCbor.Flag
import dev.androidagent.core.SyncCbor.Items
import dev.androidagent.core.SyncCbor.None
import dev.androidagent.core.SyncCbor.Num
import dev.androidagent.core.SyncCbor.Text
import dev.androidagent.core.SyncCbor.Value
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Random

class SyncCborTest {
    private fun hex(value: String) = value.filter { it != ' ' }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val limits = SyncCbor.Limits(1 shl 20)
    private fun refused(wire: String, limits: SyncCbor.Limits = this.limits) {
        assertThrows(wire, SyncFormatException::class.java) { SyncCbor.decode(hex(wire), limits) }
    }

    @Test fun theExamplesOfRfc8949() {
        // RFC 8949, appendix A.
        for ((wire, value) in listOf(
            "00" to Num(0), "17" to Num(23), "1818" to Num(24), "1864" to Num(100), "1903e8" to Num(1000),
            "1a000f4240" to Num(1000000), "1b000000e8d4a51000" to Num(1000000000000),
            "20" to Num(-1), "3863" to Num(-100), "3903e7" to Num(-1000),
            "f4" to Flag(false), "f5" to Flag(true), "f6" to None,
            "40" to Bytes(byteArrayOf()), "4401020304" to Bytes(byteArrayOf(1, 2, 3, 4)),
            "60" to Text(""), "6449455446" to Text("IETF"), "62c3bc" to Text("ü"), "64f0908591" to Text("\ud800\udd51"),
            "80" to Items(emptyList()), "8301820203820405" to
                Items(listOf(Num(1), Items(listOf(Num(2), Num(3))), Items(listOf(Num(4), Num(5))))),
            "a0" to Fields(emptyMap()), "a26161016162820203" to
                Fields(mapOf("b" to Items(listOf(Num(2), Num(3))), "a" to Num(1))),
        )) {
            assertArrayEquals(wire, hex(wire), SyncCbor.encode(value))
            assertEquals(wire, value, SyncCbor.decode(hex(wire), limits))
        }
        for (edge in listOf(Long.MAX_VALUE, Long.MIN_VALUE, 0xffffffffL, 0x100000000L, 0xffffL, 0x10000L, 255, 256))
            assertEquals(Num(edge), SyncCbor.decode(SyncCbor.encode(Num(edge)), limits))
    }

    @Test fun aValueHasOneEncodingOnly() {
        refused("1817"); refused("190018"); refused("1a0000ffff"); refused("1b00000000ffffffff") // a longer number
        refused("5801ff") // a longer length
        refused("5f42010243030405ff"); refused("9fff"); refused("bfff"); refused("7f6161ff") // indefinite
        refused("a2616201616101") // keys out of order
        refused("a2616101616102") // a repeated key
        refused("a201010202") // keys that are not text
        refused("f97e00"); refused("fb3ff199999999999a"); refused("f7"); refused("f820") // floats, undefined, simple
        refused("c074323031332d30332d32315432303a30343a30305a"); refused("1bffffffffffffffff") // a tag, over 63 bits
        refused("0000"); refused("") // bytes after the value, no value
    }

    @Test fun textMustBeValidUnicode() {
        refused("61ff"); refused("62c0af"); refused("63eda080")
        assertThrows(SyncFormatException::class.java) { SyncCbor.encode(Text("\ud800")) }
    }

    @Test fun limitsHoldBeforeAnythingIsAllocated() {
        refused("5a7fffffff"); refused("9a7fffffff"); refused("ba7fffffff"); refused("7b7fffffffffffffff"); refused("1c")
        val deep = SyncCbor.Limits(100, depth = 3, values = 5)
        assertEquals(1, (SyncCbor.decode(hex("81818100"), deep) as Items).values.size)
        refused("8181818100", deep)
        refused("850000000000", deep)
        assertEquals(4, (SyncCbor.decode(hex("8400000000"), deep) as Items).values.size)
        assertThrows(SyncFormatException::class.java) { SyncCbor.decode(ByteArray(101), deep) }
        var nested: Value = Num(1)
        repeat(33) { nested = Items(listOf(nested)) }
        assertThrows(SyncFormatException::class.java) { SyncCbor.encode(nested) }
    }

    @Test fun anIdIsSixteenBytes() {
        val id = "0f8fad5b-d9cb-469f-a165-70867728950e"
        assertEquals(id, with(SyncCbor) { SyncCbor.id(id).id() })
        assertThrows(SyncFormatException::class.java) { SyncCbor.id(id.uppercase()) }
        assertThrows(SyncFormatException::class.java) { SyncCbor.id("1-1-1-1-1") }
    }

    /** Whatever arrives is either refused in the one expected way, or is the only encoding of its value. */
    @Test fun damagedBytesNeverGetThrough() {
        val random = Random(7)
        val good = SyncCbor.encode(Fields(mapOf("text" to Text("שלום"), "n" to Num(70000), "list" to
            Items(List(30) { Items(listOf(Num(it.toLong()), Flag(it % 2 == 0), None, Bytes(ByteArray(it)))) }))))
        var accepted = 0
        repeat(20_000) {
            val bytes = if (it % 2 == 0) good.copyOf(if (it % 4 == 0) good.size else random.nextInt(good.size) + 1)
            else ByteArray(random.nextInt(40) + 1).also(random::nextBytes)
            repeat(random.nextInt(3)) { bytes[random.nextInt(bytes.size)] = random.nextInt().toByte() }
            val value = try { SyncCbor.decode(bytes, limits) } catch (_: SyncFormatException) { return@repeat }
            accepted++
            assertArrayEquals(bytes, SyncCbor.encode(value))
        }
        assert(accepted > 100) { "Only $accepted were readable" }
    }
}
