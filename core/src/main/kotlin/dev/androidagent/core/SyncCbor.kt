/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.UUID

/** A peer's bytes, or a value of ours, break the encoding rules. Never carries the content. */
class SyncFormatException(message: String) : IllegalArgumentException(message)

/**
 * The one encoding of everything full sync signs, hashes and sends: deterministic CBOR
 * (RFC 8949, 4.2.1) over a closed set of types. A value has exactly one encoding, and
 * [decode] accepts only that one, so equal digests mean equal values.
 *
 * Every length and count is checked against the bytes that are left before anything is
 * allocated for it.
 */
object SyncCbor {
    sealed interface Value
    data class Num(val value: Long) : Value
    data class Text(val value: String) : Value
    data class Flag(val value: Boolean) : Value
    data object None : Value
    data class Items(val values: List<Value>) : Value
    data class Fields(val values: Map<String, Value>) : Value
    class Bytes(val value: ByteArray) : Value {
        override fun equals(other: Any?) = other is Bytes && value.contentEquals(other.value)
        override fun hashCode() = value.contentHashCode()
        override fun toString() = "Bytes(${value.size})"
    }

    /** [values] counts every item of a frame. A map's keys come with their values. */
    data class Limits(val bytes: Int, val depth: Int = 32, val values: Int = 4096)

    /** For what this device wrote itself: a saved row is checked, never bounded like a peer's frame. */
    val LOCAL = Limits(Int.MAX_VALUE, values = Int.MAX_VALUE)

    fun id(value: String): Bytes {
        val uuid = try { UUID.fromString(value) } catch (_: IllegalArgumentException) { null }
        if (uuid == null || uuid.toString() != value) throw SyncFormatException("Not a canonical ID")
        return Bytes(ByteBuffer.allocate(16).putLong(uuid.mostSignificantBits).putLong(uuid.leastSignificantBits).array())
    }

    fun list(vararg values: Value) = Items(values.asList())

    // Shorter keys first, then their UTF-8 bytes: the order of the encoded keys.
    private val keyOrder = Comparator<ByteArray> { a, b ->
        if (a.size != b.size) return@Comparator a.size.compareTo(b.size)
        for (i in a.indices) {
            val step = (a[i].toInt() and 255).compareTo(b[i].toInt() and 255)
            if (step != 0) return@Comparator step
        }
        0
    }

    fun encode(value: Value): ByteArray = ByteArrayOutputStream().also { write(it, value, 0) }.toByteArray()

    private fun write(out: ByteArrayOutputStream, value: Value, depth: Int) {
        when (value) {
            is Num -> if (value.value >= 0) head(out, 0, value.value) else head(out, 1, -1 - value.value)
            is Bytes -> { head(out, 2, value.value.size.toLong()); out.write(value.value, 0, value.value.size) }
            is Text -> utf8(value.value).let { head(out, 3, it.size.toLong()); out.write(it, 0, it.size) }
            is Items -> {
                nest(depth)
                head(out, 4, value.values.size.toLong())
                value.values.forEach { write(out, it, depth + 1) }
            }
            is Fields -> {
                nest(depth)
                head(out, 5, value.values.size.toLong())
                value.values.entries.map { utf8(it.key) to it.value }.sortedWith(compareBy(keyOrder) { it.first })
                    .forEach { (key, item) ->
                        head(out, 3, key.size.toLong())
                        out.write(key, 0, key.size)
                        write(out, item, depth + 1)
                    }
            }
            is Flag -> out.write(if (value.value) 0xf5 else 0xf4)
            None -> out.write(0xf6)
        }
    }

    // Also our own values: nothing leaves this device that a peer would have to refuse.
    private fun nest(depth: Int) { if (depth >= 32) throw SyncFormatException("Nested too deep") }

    private fun head(out: ByteArrayOutputStream, major: Int, value: Long) {
        val type = major shl 5
        val width = when {
            value < 24 -> { out.write(type or value.toInt()); return }
            value < 0x100 -> { out.write(type or 24); 1 }
            value < 0x10000 -> { out.write(type or 25); 2 }
            value < 0x100000000 -> { out.write(type or 26); 4 }
            else -> { out.write(type or 27); 8 }
        }
        for (i in width - 1 downTo 0) out.write((value ushr (8 * i)).toInt() and 255)
    }

    private fun utf8(value: String): ByteArray = try {
        // String.getBytes would quietly turn half a surrogate pair into a question mark.
        val coded = Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(value))
        ByteArray(coded.remaining()).also { coded.get(it) }
    } catch (_: CharacterCodingException) { throw SyncFormatException("Text is not valid Unicode") }

    fun decode(bytes: ByteArray, limits: Limits): Value {
        if (bytes.isEmpty() || bytes.size > limits.bytes) throw SyncFormatException("Wrong size")
        return Reader(bytes, limits).run {
            item(0).also { if (left() != 0) throw SyncFormatException("Bytes after the value") }
        }
    }

    private class Reader(private val bytes: ByteArray, private val limits: Limits) {
        private var at = 0
        private var values = 0

        fun left() = bytes.size - at

        fun item(depth: Int): Value {
            if (++values > limits.values) throw SyncFormatException("Too many values")
            val first = byte()
            return when (val major = first shr 5) {
                0 -> Num(length(first))
                1 -> Num(-1 - length(first))
                2 -> Bytes(take(length(first)))
                3 -> Text(text(first))
                4 -> {
                    val count = count(first, depth, 1)
                    Items(List(count) { item(depth + 1) })
                }
                5 -> {
                    val count = count(first, depth, 2)
                    val fields = LinkedHashMap<String, Value>()
                    var last: ByteArray? = null
                    repeat(count) {
                        val head = byte()
                        if (head shr 5 != 3) throw SyncFormatException("A key is not text")
                        val key = take(length(head))
                        // Strictly rising, so a repeated key is refused with a misplaced one.
                        if (last?.let { keyOrder.compare(it, key) >= 0 } == true) throw SyncFormatException("Keys out of order")
                        last = key
                        fields[string(key)] = item(depth + 1)
                    }
                    Fields(fields)
                }
                7 -> when (first) {
                    0xf4 -> Flag(false)
                    0xf5 -> Flag(true)
                    0xf6 -> None
                    else -> throw SyncFormatException("Unsupported simple value")
                }
                else -> throw SyncFormatException("Unsupported type $major")
            }
        }

        private fun byte(): Int {
            if (left() < 1) throw SyncFormatException("Cut short")
            return bytes[at++].toInt() and 255
        }

        private fun length(first: Int): Long {
            val short = first and 31
            if (short < 24) return short.toLong()
            // 28 to 30 are reserved, 31 is an indefinite length.
            if (short > 27) throw SyncFormatException("Unsupported length")
            val width = 1 shl (short - 24)
            if (left() < width) throw SyncFormatException("Cut short")
            var value = 0L
            repeat(width) { value = (value shl 8) or byte().toLong() }
            val least = when (width) { 1 -> 24L; 2 -> 0x100L; 4 -> 0x10000L; else -> 0x100000000L }
            // Negative here is an unsigned number over the signed 64-bit range.
            if (value < least) throw SyncFormatException("Not the shortest number")
            return value
        }

        private fun take(length: Long): ByteArray {
            if (length > left()) throw SyncFormatException("Cut short")
            return bytes.copyOfRange(at, at + length.toInt()).also { at += length.toInt() }
        }

        private fun count(first: Int, depth: Int, each: Int): Int {
            if (depth >= limits.depth) throw SyncFormatException("Nested too deep")
            val count = length(first)
            if (count > left() / each) throw SyncFormatException("Cut short")
            if (count > limits.values - values) throw SyncFormatException("Too many values")
            return count.toInt()
        }

        private fun text(first: Int) = string(take(length(first)))

        private fun string(raw: ByteArray): String = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString()
        } catch (_: CharacterCodingException) { throw SyncFormatException("Text is not valid UTF-8") }
    }

    /** Reads a map whose fields are all known: a missing, extra or wrongly typed one is refused. */
    class Record(value: Value?, private val names: Set<String>) {
        private val fields = (value as? Fields)?.values ?: throw SyncFormatException("Not a record")

        init { if (fields.keys != names) throw SyncFormatException("Unknown or missing fields") }

        operator fun get(name: String): Value = fields.getValue(name)
        fun num(name: String) = get(name).num()
        fun text(name: String) = get(name).text()
        fun id(name: String) = get(name).id()
        fun bytes(name: String, size: Int) = get(name).bytes(size)
        fun items(name: String) = get(name).items()
    }

    fun Value.num() = (this as? Num)?.value ?: throw SyncFormatException("Not a number")
    fun Value.text() = (this as? Text)?.value ?: throw SyncFormatException("Not text")
    fun Value.items() = (this as? Items)?.values ?: throw SyncFormatException("Not a list")
    fun Value.bytes(size: Int): ByteArray = (this as? Bytes)?.value?.takeIf { it.size == size }
        ?: throw SyncFormatException("Not $size bytes")
    fun Value.id(): String = ByteBuffer.wrap(bytes(16)).let { UUID(it.long, it.long).toString() }
}
