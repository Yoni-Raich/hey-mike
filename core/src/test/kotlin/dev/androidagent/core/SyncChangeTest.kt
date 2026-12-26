/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import dev.androidagent.core.SyncCbor.Fields
import dev.androidagent.core.SyncCbor.Flag
import dev.androidagent.core.SyncCbor.Items
import dev.androidagent.core.SyncCbor.None
import dev.androidagent.core.SyncCbor.Num
import dev.androidagent.core.SyncCbor.Text
import dev.androidagent.core.SyncCbor.Value
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Random

class SyncChangeTest {
    private fun id(n: Int) = "00000000-0000-4000-8000-%012d".format(n)
    private fun fields(vararg all: Pair<String, Value>) = Fields(all.toMap())
    private fun at(replica: Int, seq: Long) = SyncVersion(id(replica), seq)
    private fun change(kind: SyncKind, key: List<String>, operation: SyncOperation, fields: Map<String, Value>,
                       bases: Map<String, List<SyncVersion>> = fields.mapValues { emptyList() },
                       parents: List<SyncVersion> = listOf(at(2, 4), at(3, 6)), version: SyncVersion = at(3, 7)) =
        SyncChange(id(1), 1, 2, id(9), version, parents, kind, key, operation, fields, bases)
    private fun title(text: String) = fields("text" to Text(text), "source" to Text("manual"))
    private val rename = change(SyncKind.CHAT, listOf(id(5)), SyncOperation.PATCH, mapOf("title" to title("גינה 🌱")), mapOf("title" to listOf(at(2, 3), at(3, 1))))
    private val message = change(SyncKind.MESSAGE, listOf(id(6)), SyncOperation.CREATE, mapOf("text" to Text("Hi"), "created" to fields(
        "chatId" to SyncCbor.id(id(5)), "position" to SyncPosition(1, 300).value, "role" to Text("user"), "createdAt" to Num(1_800_000_000_000),
        "attachmentIds" to Items(listOf(SyncCbor.id(id(8)))), "runId" to None, "requestId" to SyncCbor.id(id(7)), "steering" to Flag(false))))
    private fun malformed(block: () -> Unit) { assertThrows(SyncFormatException::class.java) { block() } }
    private fun refused(why: SyncRefused.Why, body: ByteArray) = assertEquals(why, assertThrows(SyncRefused::class.java) { SyncChange.decode(body) }.why)

    /** Changing one of these digests breaks every library that exists. */
    @Test fun theBytesNeverChange() {
        assertEquals("Ixaou++nUMqT1Rb0TgpR0sfdyrZdfgSK/CzuOTZQwHY=", JoinIdentity.digest(rename.bytes))
        assertEquals("XxnS0gjQHSVBL2JJRFEQhojCjw237mvvDlsr5IWfS7A=", JoinIdentity.digest(message.bytes))
        for (it in listOf(rename, message)) assertEquals(it, SyncChange.decode(it.bytes))
    }

    @Test fun aChangeThatContradictsItselfCannotBeMade() {
        malformed { rename.copy(parents = listOf(at(2, 4))) }                           // Not after its own last change.
        malformed { rename.copy(parents = listOf(at(2, 4), at(3, 5))) }
        malformed { rename.copy(parents = listOf(at(3, 6), at(2, 4))) }
        malformed { rename.copy(parents = listOf(at(2, 2), at(3, 6))) }                 // A base that is no dependency.
        malformed { rename.copy(bases = mapOf("title" to listOf(at(3, 1), at(2, 3)))) }
        malformed { rename.copy(bases = emptyMap()) }
        malformed { rename.copy(fields = mapOf("title" to Text("x"))) }
        malformed { rename.copy(operation = SyncOperation.CREATE) }
        malformed { rename.copy(operation = SyncOperation.REMOVE) }
        malformed { rename.copy(key = listOf("../chat")) }
        malformed { rename.copy(key = emptyList()) }
        malformed { message.copy(operation = SyncOperation.PATCH) }
        malformed { message.copy(fields = message.fields - "text", bases = message.bases - "text") }
        malformed { change(SyncKind.READ, listOf(id(5), id(8)), SyncOperation.PATCH, mapOf("throughPosition" to SyncPosition(1, 1).value)) }
        malformed { change(SyncKind.READ, listOf(id(5), id(9)), SyncOperation.PATCH, mapOf("throughPosition" to SyncCbor.list(Num(1), Num(0)))) }
        malformed { change(SyncKind.PARENT, listOf(id(5)), SyncOperation.PATCH, mapOf("parentChatId" to SyncCbor.id(id(5)))) }
        malformed { rename.copy(fields = mapOf("title" to title("\uD83C"))).bytes }      // Half a character.
        for (name in listOf("..", "a/b", "a\\b", "", "a\u0000")) malformed {
            change(SyncKind.ATTACHMENT, listOf(id(8)), SyncOperation.CREATE, mapOf("created" to fields("displayName" to Text(name),
                "mediaType" to Text("text/plain"), "byteCount" to Num(1), "sha256" to SyncCbor.Bytes(ByteArray(32)))))
        }
    }

    /** What a newer version wrote is not damage: this device waits for its own update. */
    @Test fun aNewerChangeIsToldFromABrokenOne() {
        fun with(name: String, value: Value): ByteArray {
            val outer = (SyncCbor.decode(rename.bytes, SyncCbor.LOCAL) as Items).values
            return SyncCbor.encode(SyncCbor.list(outer[0], Fields((outer[1] as Fields).values + (name to value))))
        }
        refused(SyncRefused.Why.VERSION, with("schemaVersion", Num(2)))
        refused(SyncRefused.Why.VERSION, with("kind", Text("calendar")))
        refused(SyncRefused.Why.VERSION, with("operation", Text("merge")))
        refused(SyncRefused.Why.VERSION, with("fields", fields("colour" to Text("red"))))
        refused(SyncRefused.Why.RULE, with("extra", Num(1)))
        refused(SyncRefused.Why.RULE, with("seq", Num(0)))
        refused(SyncRefused.Why.RULE, with("fields", Num(0)))
        refused(SyncRefused.Why.RULE, ByteArray(SyncChange.MAX_BYTES + 1))
    }

    @Test fun damagedChangesNeverCrash() {
        val random = Random(5)
        repeat(20_000) {
            val bytes = (if (it % 2 == 0) rename else message).bytes.clone()
            repeat(1 + random.nextInt(3)) { bytes[random.nextInt(bytes.size)] = random.nextInt().toByte() }
            try { SyncChange.decode(bytes) } catch (_: SyncRefused) {}
        }
    }
}
