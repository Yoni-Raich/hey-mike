/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.store.testkit

import dev.androidagent.core.JoinIdentity
import dev.androidagent.core.SyncCbor
import dev.androidagent.core.SyncCbor.Fields
import dev.androidagent.core.SyncCbor.Flag
import dev.androidagent.core.SyncCbor.Items
import dev.androidagent.core.SyncCbor.None
import dev.androidagent.core.SyncCbor.Num
import dev.androidagent.core.SyncCbor.Text
import dev.androidagent.core.SyncCbor.Value
import dev.androidagent.core.SyncChange
import dev.androidagent.core.SyncEdit
import dev.androidagent.core.SyncFrames.Position
import dev.androidagent.core.SyncFrames.Range
import dev.androidagent.core.SyncKind
import dev.androidagent.core.SyncLedger
import dev.androidagent.core.SyncOperation
import dev.androidagent.core.SyncPosition
import dev.androidagent.core.SyncRefused
import dev.androidagent.core.SyncRoster
import dev.androidagent.core.SyncRosterStore
import dev.androidagent.core.SyncSealed
import dev.androidagent.core.SyncVersion
import dev.androidagent.core.SyncView
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** The rules of Part 2 of docs/design/FULL_SYNC.md, on a real store. */
abstract class SyncLedgerContract : SyncStoreContract() {
    private val library = id()
    private val coordinator = keys()
    private val rosterKey = JoinIdentity.publicKey(coordinator.public)
    private val phone = Device()
    private val pc = Device()
    private val first = SyncRoster(library, 1, null, rosterKey, phone.member.member, 1, JoinIdentity.fresh(), listOf(phone.member))
    private val second = first.admit(pc.member)
    private var chain = listOf(first, second)

    /** One device with its own database. */
    private inner class Node(val name: String, val device: Device) {
        var db = open(name)
        var rosters = SyncRosterStore(db, library, rosterKey)
        var ledger = SyncLedger(db, library, rosters)
        fun restart() { close(name); db = open(name); rosters = SyncRosterStore(db, library, rosterKey); ledger = SyncLedger(db, library, rosters) }

        suspend fun write(kind: SyncKind, key: List<String>, field: String, value: Value, bases: List<SyncVersion>? = null) =
            ledger.write(device.member, device.key, SyncEdit(kind, key, SyncOperation.PATCH, mapOf(field to value), mapOf(field to (bases ?: seen(kind, key, field)))))
        suspend fun create(kind: SyncKind, id: String, vararg fields: Pair<String, Value>) =
            ledger.write(device.member, device.key, SyncEdit(kind, listOf(id), SyncOperation.CREATE, fields.toMap()))
        /** What a person who looks at this device now would replace. */
        suspend fun seen(kind: SyncKind, key: List<String>, field: String) = ledger.view().pick(kind, field, *key.toTypedArray())?.heads.orEmpty()

        suspend fun project(name: String) = id().also { create(SyncKind.PROJECT, it, "created" to fields("createdAt" to Num(1)), "name" to Text(name)) }
        suspend fun chat(title: String = "Chat") = id().also {
            create(SyncKind.CHAT, it, "created" to fields("createdAt" to Num(1), "continuedFromChatId" to None), "title" to title(title))
            write(SyncKind.HOME, listOf(it), "homeDeviceId", SyncCbor.id(device.member.device))
        }
        suspend fun message(chat: String, ordinal: Long, text: String, message: String = id()) = message.also {
            create(SyncKind.MESSAGE, it, "created" to fields("chatId" to SyncCbor.id(chat), "position" to SyncPosition(1, ordinal).value,
                "role" to Text("assistant"), "createdAt" to Num(5), "attachmentIds" to Items(emptyList()), "runId" to None,
                "requestId" to None, "steering" to Flag(false)), "text" to Text(text))
        }
        suspend fun rename(chat: String, to: String, source: String = "manual", bases: List<SyncVersion>? = null) =
            write(SyncKind.CHAT, listOf(chat), "title", title(to, source), bases)
        suspend fun pin(chat: String, pinned: Boolean = true) = write(SyncKind.PIN, listOf("chat", chat), "pinned", Flag(pinned))
        suspend fun move(chat: String, before: String?) = ledger.write(device.member, device.key, SyncEdit(SyncKind.PIN, listOf("chat", chat), SyncOperation.MOVE,
            mapOf("move" to fields("pinChangeId" to seen(SyncKind.PIN, listOf("chat", chat), "pinned").last().let { SyncCbor.list(SyncCbor.id(it.replica), Num(it.seq)) },
                "beforeTargetId" to (before?.let(SyncCbor::id) ?: None)))))
        suspend fun delete(chat: String) = ledger.write(device.member, device.key,
            SyncEdit(SyncKind.DELETION, listOf("chat", chat), SyncOperation.REMOVE, mapOf("deleted" to fields("deletedAt" to Num(9)))))

        suspend fun all(): List<SyncSealed> = ledger.positions().flatMap { ledger.read(Range(it.origin, 1, it.seq)) }
        suspend fun from(other: Node) = ledger.wants(other.ledger.positions()).forEach { range -> ledger.receive(other.ledger.read(range)) }
        suspend fun titleOf(chat: String) = ledger.view().pick(SyncKind.CHAT, "title", chat)?.let { title(it.value!!) }
    }

    private fun fields(vararg all: Pair<String, Value>) = Fields(all.toMap())
    private fun title(text: String, source: String = "manual") = fields("text" to Text(text), "source" to Text(source))
    private fun title(value: Value) = ((value as Fields).values.getValue("text") as Text).value
    private fun text(value: Value?) = (value as Text?)?.value

    private suspend fun node(name: String, device: Device) = Node(name, device).also { it.rosters.accept(chain.map { roster -> roster.seal(coordinator.private) }) }
    private fun two(block: suspend (Node, Node) -> Unit) = runBlocking { block(node("phone", phone), node("pc", pc)) }
    private suspend fun meet(a: Node, b: Node) {
        a.from(b); b.from(a)
        assertEquals(a.ledger.positions(), b.ledger.positions())
        assertEquals(a.ledger.view().digest, b.ledger.view().digest)
    }
    private fun refused(why: SyncRefused.Why, block: suspend () -> Unit) =
        assertEquals(why, assertThrows(SyncRefused::class.java) { runBlocking { block() } }.why)

    // --- The examples of the design ---

    @Test fun aRenameAndAMoveAreBothKept() = two { android, windows ->
        val chat = android.chat()
        meet(android, windows)
        val project = windows.project("Q")
        android.rename(chat, "Garden")
        windows.write(SyncKind.CHAT, listOf(chat), "projectId", SyncCbor.id(project))
        meet(android, windows)
        for (node in listOf(android, windows)) {
            assertEquals("Garden", node.titleOf(chat))
            assertEquals(project, node.ledger.view().project(chat))
            assertEquals(phone.member.device, node.ledger.view().home(chat))
        }
    }

    @Test fun editsOfOneReplyAreBothKeptUntilSomeoneChooses() = two { android, windows ->
        val chat = android.chat()
        val message = android.message(chat, 1, "original")
        meet(android, windows)
        val key = listOf(message)
        android.write(SyncKind.MESSAGE, key, "text", Text("android 1"))
        android.write(SyncKind.MESSAGE, key, "text", Text("android 2"))
        windows.write(SyncKind.MESSAGE, key, "text", Text("windows"))
        meet(android, windows)
        val dispute = windows.ledger.view().pick(SyncKind.MESSAGE, "text", message)!!
        assertTrue(dispute.disputed)
        assertEquals("original", text(dispute.value))
        assertEquals(setOf("android 2", "windows"), dispute.candidates.map(::text).toSet())
        windows.write(SyncKind.MESSAGE, key, "text", Text("both"), dispute.heads)
        meet(android, windows)
        val settled = android.ledger.view().pick(SyncKind.MESSAGE, "text", message)!!
        assertFalse(settled.disputed)
        assertEquals("both", text(settled.value))
        assertEquals(listOf(message), android.ledger.view().messages(chat))
    }

    @Test fun aMoveBeforeAnUnpinnedChatGoesToTheEnd() = two { android, windows ->
        val (a, b, c) = List(3) { android.chat().also { chat -> android.pin(chat) } }
        meet(android, windows)
        assertEquals(listOf(a, b, c), windows.ledger.view().pins(SyncKind.CHAT))
        android.move(c, a)
        assertEquals(listOf(c, a, b), android.ledger.view().pins(SyncKind.CHAT))
        windows.pin(a, false)
        meet(android, windows)
        assertEquals(listOf(b, c), android.ledger.view().pins(SyncKind.CHAT))
    }

    @Test fun anOldMoveDoesNotMoveANewPin() = two { android, windows ->
        val (a, b, c) = List(3) { android.chat().also { chat -> android.pin(chat) } }
        meet(android, windows)
        android.move(a, c)
        windows.pin(a, false)
        windows.pin(a)
        meet(android, windows)
        assertEquals(listOf(b, c, a), android.ledger.view().pins(SyncKind.CHAT))
        android.move(b, null)
        assertEquals(listOf(c, a, b), android.ledger.view().pins(SyncKind.CHAT))
        // A move after both have seen everything works on the new pin.
        android.move(a, c)
        meet(android, windows)
        assertEquals(listOf(a, c, b), windows.ledger.view().pins(SyncKind.CHAT))
    }

    /** What was done after seeing the other side comes after it, whatever the IDs are. */
    @Test fun movesFollowEachOtherAcrossDevices() = two { android, windows ->
        val (a, b, c) = List(3) { android.chat().also { chat -> android.pin(chat) } }
        meet(android, windows)
        android.move(a, null); meet(android, windows)
        windows.move(b, null); meet(android, windows)
        android.move(c, null); meet(android, windows)
        assertEquals(listOf(a, b, c), windows.ledger.view().pins(SyncKind.CHAT))
    }

    @Test fun aManualUnreadMarkSurvivesAReadThatDidNotSeeIt() = two { android, windows ->
        val chat = android.chat()
        repeat(7) { android.message(chat, it + 1L, "m$it") }
        meet(android, windows)
        android.write(SyncKind.UNREAD, listOf(chat), "markedUnread", Flag(true))
        windows.write(SyncKind.READ, listOf(chat, pc.member.member), "throughPosition", SyncPosition(1, 7).value)
        meet(android, windows)
        assertEquals(SyncPosition(1, 7), android.ledger.view().readThrough(chat))
        assertTrue(android.ledger.view().markedUnread(chat))
        windows.write(SyncKind.UNREAD, listOf(chat), "markedUnread", Flag(false))
        meet(android, windows)
        assertFalse(android.ledger.view().markedUnread(chat))
        refused(SyncRefused.Why.RULE) { windows.write(SyncKind.READ, listOf(chat, pc.member.member), "throughPosition", SyncPosition(1, 3).value) }
    }

    @Test fun sendingClearsOnlyTheDraftThatWasSent() = two { android, windows ->
        val chat = android.chat()
        fun draft(text: String) = fields("text" to Text(text), "attachmentIds" to Items(emptyList()))
        val mine = listOf(chat, phone.member.member)
        val sent = android.write(SyncKind.DRAFT, mine, "draft", draft("sent"))
        meet(android, windows)
        windows.write(SyncKind.DRAFT, listOf(chat, pc.member.member), "draft", draft("on the PC"))
        // Typed after Send, before the host said yes.
        android.write(SyncKind.DRAFT, mine, "draft", draft("typed later"))
        android.write(SyncKind.DRAFT, mine, "draft", None, listOf(sent))
        meet(android, windows)
        val view = android.ledger.view()
        assertEquals(draft("typed later"), view.pick(SyncKind.DRAFT, "draft", *mine.toTypedArray())!!.value)
        assertEquals(draft("on the PC"), view.pick(SyncKind.DRAFT, "draft", chat, pc.member.member)!!.value)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { windows.write(SyncKind.DRAFT, mine, "draft", None, emptyList()) } }
    }

    @Test fun aDeletionWinsAndTheLateReplyIsKept() = two { android, windows ->
        val chat = android.chat()
        android.pin(chat)
        meet(android, windows)
        windows.delete(chat)
        val reply = android.message(chat, 1, "finished offline")
        android.rename(chat, "Later")
        meet(android, windows)
        val view = windows.ledger.view()
        assertEquals(emptyList<String>(), view.chats + view.messages(chat) + view.pins(SyncKind.CHAT))
        assertEquals("finished offline", text(view.pick(SyncKind.MESSAGE, "text", reply)!!.value))
        // The hidden content has no part in the comparison, the deletion has.
        val before = view.digest
        android.message(chat, 2, "more")
        meet(android, windows)
        assertEquals(before, windows.ledger.view().digest)
    }

    @Test fun aRepeatedChangeCountsOnceAndAMissingOneIsWaitedFor() = two { android, windows ->
        val chat = android.chat()
        android.rename(chat, "One")
        android.rename(chat, "Two")
        val all = android.all()
        assertEquals(emptyList<Position>(), windows.ledger.receive(all.drop(1)).positions)
        assertEquals(emptyList<String>(), windows.ledger.view().chats)
        windows.restart()
        assertEquals(android.ledger.positions(), windows.ledger.receive(all.take(1)).positions)
        repeat(2) { assertEquals(android.ledger.positions(), windows.ledger.receive(all.reversed()).positions) }
        assertEquals("Two", windows.titleOf(chat))
    }

    // --- The other rules ---

    @Test fun aGeneratedTitleNeverReplacesOneAPersonChose() = two { android, windows ->
        val chat = android.chat("Mine")
        meet(android, windows)
        refused(SyncRefused.Why.RULE) { android.rename(chat, "Generated", "final") }
        // Without a base it stands beside the manual one, and loses.
        android.rename(chat, "Generated", "final", emptyList())
        meet(android, windows)
        assertEquals("Mine", windows.titleOf(chat))
        android.rename(chat, "A"); windows.rename(chat, "B")
        meet(android, windows)
        assertTrue(windows.titleOf(chat) in listOf("A", "B"))
        assertEquals(android.titleOf(chat), windows.titleOf(chat))
    }

    @Test fun concurrentChoicesWaitForAPerson() = two { android, windows ->
        android.write(SyncKind.MEMORY, emptyList(), "profileText", Text("likes tea"))
        windows.write(SyncKind.MEMORY, emptyList(), "profileText", Text("likes coffee"))
        windows.write(SyncKind.DEFAULT_ENGINE, emptyList(), "engine", Text("claude"))
        android.write(SyncKind.DEFAULT_ENGINE, emptyList(), "engine", Text("claude"))
        meet(android, windows)
        val view = android.ledger.view()
        assertNull(view.pick(SyncKind.MEMORY, "profileText")!!.value)
        assertEquals(2, view.pick(SyncKind.MEMORY, "profileText")!!.candidates.size)
        // The same content twice is no dispute.
        val engine = view.pick(SyncKind.DEFAULT_ENGINE, "engine")!!
        assertEquals(Text("claude") to 2, engine.value to engine.heads.size)
    }

    @Test fun archivingWinsUntilSomeoneSawIt() = two { android, windows ->
        val chat = android.chat()
        android.write(SyncKind.CHAT, listOf(chat), "archived", Flag(false))
        meet(android, windows)
        android.write(SyncKind.CHAT, listOf(chat), "archived", Flag(true))
        windows.write(SyncKind.CHAT, listOf(chat), "archived", Flag(false))
        meet(android, windows)
        assertTrue(windows.ledger.view().archived(SyncKind.CHAT, chat))
        windows.write(SyncKind.CHAT, listOf(chat), "archived", Flag(false))
        meet(android, windows)
        assertFalse(android.ledger.view().archived(SyncKind.CHAT, chat))
    }

    @Test fun chatsInACircleAreShownAtTheTop() = two { android, windows ->
        val (a, b, c, d) = List(4) { android.chat() }
        suspend fun under(child: String, parent: String) = android.write(SyncKind.PARENT, listOf(child), "parentChatId", SyncCbor.id(parent))
        under(a, b); under(b, c); under(d, a)
        assertEquals(b, android.ledger.view().parent(a))
        under(c, a)
        meet(android, windows)
        val view = windows.ledger.view()
        assertEquals(listOf(null, null, null, a), listOf(a, b, c, d).map(view::parent))
        // A parent that is not here yet, or is deleted, leaves the child at the top.
        val lost = android.chat()
        under(lost, id())
        assertNull(android.ledger.view().parent(lost))
        // Only the host says where its chat belongs.
        refused(SyncRefused.Why.RULE) { windows.write(SyncKind.PARENT, listOf(lost), "parentChatId", SyncCbor.id(a)) }
    }

    @Test fun onlyTheHomeAddsToAChat() = two { android, windows ->
        val chat = android.chat()
        meet(android, windows)
        refused(SyncRefused.Why.RULE) { windows.message(chat, 1, "not mine") }
        refused(SyncRefused.Why.RULE) { windows.write(SyncKind.HOME, listOf(chat), "homeDeviceId", SyncCbor.id(phone.member.device), emptyList()) }
        // Two claims stop the chat until a person picks one.
        windows.write(SyncKind.HOME, listOf(chat), "homeDeviceId", SyncCbor.id(pc.member.device), emptyList())
        meet(android, windows)
        assertNull(android.ledger.view().home(chat))
        android.message(chat, 1, "from the phone"); windows.message(chat, 1, "from the PC")
        windows.write(SyncKind.HOME, listOf(chat), "homeDeviceId", SyncCbor.id(phone.member.device))
        meet(android, windows)
        assertEquals(phone.member.device, windows.ledger.view().home(chat))
        assertEquals(setOf(SyncPosition(1, 1)), android.ledger.view().clashes(chat))
        assertEquals(android.ledger.view().messages(chat), windows.ledger.view().messages(chat))
    }

    @Test fun twoContentsUnderOneIdStopThatReplica() = two { android, windows ->
        val chat = android.chat()
        android.rename(chat, "One")
        val other = open("copy")
        SyncRosterStore(other, library, rosterKey).accept(chain.map { it.seal(coordinator.private) })
        // The same replica goes on from an old copy of its database.
        val copy = SyncLedger(other, library, SyncRosterStore(other, library, rosterKey))
        copy.receive(android.all().dropLast(1))
        val twin = copy.write(phone.member, phone.key, SyncEdit(SyncKind.CHAT, listOf(chat), SyncOperation.PATCH, mapOf("title" to title("Two")),
            mapOf("title" to copy.view().pick(SyncKind.CHAT, "title", chat)!!.heads)))
        val conflict = copy.read(Range(twin.replica, twin.seq, twin.seq))
        windows.from(android)
        // Depends on the disputed change, and the next one only on this.
        windows.rename(chat, "After One")
        windows.write(SyncKind.MEMORY, emptyList(), "profileText", Text("unrelated, but later"))
        val mine = windows.all()

        val receipt = windows.ledger.receive(conflict)
        assertEquals(listOf(twin to SyncRefused.Why.FORK), receipt.problems.map { it.version to it.why })
        assertEquals(listOf(phone.member.replica to twin.seq - 1), receipt.positions.map { it.origin to it.seq })
        assertEquals("Chat", windows.titleOf(chat))
        assertNull(windows.ledger.view().pick(SyncKind.MEMORY, "profileText"))
        // The phone's other content is not asked for again and again.
        assertEquals(emptyList<Range>(), windows.ledger.wants(android.ledger.positions()))

        // The other order ends in the same place.
        val third = SyncLedger(open("third"), library, SyncRosterStore(open("third"), library, rosterKey).also { it.accept(chain.map { r -> r.seal(coordinator.private) }) })
        third.receive(conflict)
        val same = third.receive(mine.reversed())
        assertEquals(receipt.positions, same.positions)
        assertEquals(windows.ledger.view().digest, third.view().digest)
    }

    @Test fun strangersAndChangedBytesAreRefused() = two { android, windows ->
        val chat = android.chat()
        val good = android.all()
        val empty = windows.ledger.view().digest
        val bytes = good[0].body.clone().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertThrows(SyncRefused::class.java) { runBlocking { windows.ledger.receive(listOf(SyncSealed(bytes, good[0].proof))) } }
        refused(SyncRefused.Why.PROOF) { windows.ledger.receive(listOf(good[1], SyncSealed(good[0].body, good[1].proof))) }
        val stranger = Device()
        val forged = SyncChange.decode(good[0].body).copy(member = stranger.member.member, version = SyncVersion(stranger.member.replica, 1))
        refused(SyncRefused.Why.PROOF) { windows.ledger.receive(listOf(SyncSealed.of(forged.bytes, stranger.member.key, stranger.key))) }
        // A member may not write as another one either.
        val posing = SyncChange.decode(good[0].body)
        refused(SyncRefused.Why.PROOF) { windows.ledger.receive(listOf(SyncSealed.of(posing.bytes, pc.member.key, pc.key))) }
        assertEquals(empty, windows.ledger.view().digest)
        assertEquals(emptyList<Position>(), windows.ledger.positions())
        assertThrows(IllegalStateException::class.java) { runBlocking { windows.rename(chat, "not here") } }
    }

    /** A member with a good signature can still send nonsense. It stops that member only. */
    @Test fun aBrokenRuleStopsOnlyItsReplica() = two { android, windows ->
        val chat = android.chat()
        meet(android, windows)
        val home = windows.ledger.view().pick(SyncKind.HOME, "homeDeviceId", chat)!!.heads
        val bad = SyncChange(library, 1, 2, pc.member.member, SyncVersion(pc.member.replica, 1), home, SyncKind.CHAT, listOf(chat),
            SyncOperation.PATCH, mapOf("title" to title("weak", "final")), mapOf("title" to listOf(SyncVersion(phone.member.replica, 1))))
        val receipt = android.ledger.receive(listOf(SyncSealed.of(bad.bytes, pc.member.key, pc.key)))
        assertEquals(listOf(bad.version to SyncRefused.Why.RULE), receipt.problems.map { it.version to it.why })
        assertEquals(emptyList<Range>(), android.ledger.wants(listOf(Position(pc.member.replica, 1, JoinIdentity.fresh()))))
        android.rename(chat, "Still works")
        assertEquals("Still works", android.titleOf(chat))
    }

    @Test fun aRemovedMemberCountsUpToItsLastChange() = two { android, windows ->
        val chat = android.chat()
        meet(android, windows)
        windows.rename(chat, "Before")
        meet(android, windows)
        val end = android.ledger.positions().single { it.origin == pc.member.replica }
        // Written offline, and seen by a third device that did not know yet.
        windows.rename(chat, "Too late")
        val third = node("third", phone)
        third.from(windows)
        assertEquals("Too late", third.titleOf(chat))

        val removal = second.retire(pc.member, end.seq, end.prefix)
        for (node in listOf(android, windows, third)) { node.rosters.accept(listOf(removal.seal(coordinator.private))); node.ledger.review() }
        for (node in listOf(android, windows, third)) assertEquals("Before", node.titleOf(chat))
        assertEquals(android.ledger.view().digest, third.ledger.view().digest)
        assertEquals("Before", android.also { it.ledger.receive(windows.all()) }.titleOf(chat))
        refused(SyncRefused.Why.PROOF) { windows.rename(chat, "Again") }
    }

    @Test fun aCrashSavesNothing() = two { android, windows ->
        val chat = android.chat()
        val all = android.all()
        val crashing = SyncLedger(crashing(windows.db), library, windows.rosters)
        assertThrows(Crash::class.java) { runBlocking { crashing.receive(all) } }
        assertEquals(emptyList<Position>(), windows.ledger.positions())
        windows.ledger.receive(all)
        assertThrows(Crash::class.java) { runBlocking { crashing.write(pc.member, pc.key, SyncEdit(SyncKind.CHAT, listOf(chat), SyncOperation.PATCH, mapOf("archived" to Flag(true)))) } }
        assertFalse(windows.ledger.view().archived(SyncKind.CHAT, chat))
        meet(android, windows)
    }

    @Test fun aBatchStaysWithinItsLimits() = two { android, windows ->
        val chat = android.chat()
        repeat(140) { android.write(SyncKind.CHAT, listOf(chat), "archived", Flag(it % 2 == 0)) }
        val replica = phone.member.replica
        assertEquals(128, android.ledger.read(Range(replica, 1, 142)).size)
        repeat(3) { android.message(chat, it + 1L, "x".repeat(500_000)) }
        assertEquals(2, android.ledger.read(Range(replica, 143, 145)).size)
        refused(SyncRefused.Why.RULE) { android.message(chat, 4, "x".repeat(1 shl 20)) }
        var rounds = 0
        while (windows.ledger.wants(android.ledger.positions()).onEach { windows.ledger.receive(android.ledger.read(it)) }.isNotEmpty()) rounds++
        assertEquals(3, rounds)
        meet(android, windows)
        assertEquals(3, windows.ledger.view().messages(chat).size)
    }

    // --- Any order gives one result ---

    /** Two devices edit at random, meet now and then, and a third one gets it all in random orders. */
    @Test fun everyOrderOfDeliveryGivesTheSameState() = runBlocking {
        for (seed in 1L..4L) {
            val random = Random(seed)
            val nodes = listOf(node("phone$seed", phone), node("pc$seed", pc))
            repeat(2) { nodes[0].chat(); nodes[1].chat(); nodes[random.nextInt(2)].project("P$it") }
            meet(nodes[0], nodes[1])
            val cuts = mutableListOf<Pair<List<Position>, String>>()
            repeat(60) { step ->
                val node = nodes[random.nextInt(2)]
                edit(node, random, step)
                if (random.nextInt(12) == 0) { meet(nodes[0], nodes[1]); node.ledger.let { cuts += it.positions() to it.view().digest } }
                else if (random.nextInt(8) == 0) node.from(nodes.first { it !== node })
                if (random.nextInt(20) == 0) node.restart()
            }
            meet(nodes[0], nodes[1])
            val end = nodes[0].ledger.view().digest
            assertEquals(end, nodes[0].ledger.view(nodes[0].ledger.positions()).digest)
            val all = nodes[0].all()
            repeat(3) { round ->
                val fresh = node("fresh$seed-$round", phone)
                // Every change, some twice, in small batches.
                (all + all.filter { random.nextInt(4) == 0 }).shuffled(random).chunked(1 + random.nextInt(9)).forEach {
                    fresh.ledger.receive(it)
                    if (random.nextInt(30) == 0) fresh.restart()
                }
                assertEquals("seed $seed", nodes[0].ledger.positions(), fresh.ledger.positions())
                assertEquals("seed $seed", end, fresh.ledger.view().digest)
                // The state at an earlier meeting can still be told.
                for ((cut, digest) in cuts) assertEquals("seed $seed", digest, fresh.ledger.view(cut).digest)
            }
        }
    }

    private suspend fun edit(node: Node, random: Random, step: Int) {
        val view: SyncView = node.ledger.view()
        fun <T> any(list: List<T>) = list[random.nextInt(list.size)]
        val chat = view.chats.ifEmpty { listOf(node.chat()) }.let(::any)
        val me = node.device.member
        // Sometimes the editor was opened before the latest change arrived.
        suspend fun patch(kind: SyncKind, key: List<String>, field: String, value: Value) = node.seen(kind, key, field).let { heads ->
            node.write(kind, key, field, value, if (heads.size > 1 && random.nextBoolean()) listOf(any(heads)) else heads)
        }
        when (random.nextInt(16)) {
            0 -> node.rename(chat, "T$step")
            // A generated title that did not see what is there now.
            1 -> node.rename(chat, "T$step", if (random.nextBoolean()) "final" else "provisional", emptyList())
            2 -> patch(SyncKind.CHAT, listOf(chat), "projectId", if (random.nextInt(3) == 0) None else SyncCbor.id(any(view.projects + id())))
            3 -> patch(SyncKind.CHAT, listOf(chat), "archived", Flag(random.nextInt(3) == 0))
            4, 5 -> node.pin(chat, random.nextInt(3) != 0)
            6, 7 -> view.pins(SyncKind.CHAT).takeIf { it.isNotEmpty() }?.let { pins -> node.move(any(pins), if (random.nextInt(3) == 0) null else any(view.chats)) }
            8 -> node.chat("C$step").also { if (random.nextBoolean()) node.write(SyncKind.PARENT, listOf(it), "parentChatId", SyncCbor.id(chat)) }
            9, 10 -> view.chats.find { view.home(it) == me.device }?.let { node.message(it, view.messages(it).size + 1L, "M$step") }
            11 -> view.messages(chat).takeIf { it.isNotEmpty() }?.let { patch(SyncKind.MESSAGE, listOf(any(it)), "text", Text("E$step")) }
            12 -> patch(SyncKind.DRAFT, listOf(chat, me.member), "draft", if (random.nextBoolean()) None else
                fields("text" to Text("D$step"), "attachmentIds" to SyncCbor.list(SyncCbor.id(id()))))
            13 -> patch(SyncKind.UNREAD, listOf(chat), "markedUnread", Flag(random.nextBoolean()))
            14 -> if (view.chats.size > 2) node.delete(chat)
            15 -> patch(SyncKind.MEMORY, emptyList(), "profileText", Text("Memory $step"))
        }
    }
}
