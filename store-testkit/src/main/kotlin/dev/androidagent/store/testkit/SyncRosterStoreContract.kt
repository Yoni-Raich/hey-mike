/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.store.testkit

import dev.androidagent.core.JoinIdentity
import dev.androidagent.core.SyncPrefix
import dev.androidagent.core.SyncRefused
import dev.androidagent.core.SyncRefused.Why
import dev.androidagent.core.SyncRoster
import dev.androidagent.core.SyncRosterStore
import dev.androidagent.core.SyncSealed
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** The signed member list on both stores: only the phone's own, unbroken chain is ever saved. */
abstract class SyncRosterStoreContract : SyncStoreContract() {
    private val library = id()
    private val signer = keys()
    private val rosterKey = JoinIdentity.publicKey(signer.public)
    private val phone = Device()
    private val a = Device()
    private val b = Device()
    private val scope = JoinIdentity.fresh()
    private val some = JoinIdentity.fresh()

    private fun first(library: String = this.library) =
        SyncRoster(library, 1, null, rosterKey, phone.member.member, 1, scope, listOf(phone.member))
    private fun SyncRoster.sealed() = seal(signer.private)
    private fun start(of: Device) = SyncPrefix.start(library, of.member.replica)
    private fun store(name: String) = SyncRosterStore(open(name), library, rosterKey)

    private inline fun refused(why: Why, block: () -> Unit) {
        try { block() } catch (error: SyncRefused) { assertEquals(error.message, why, error.why); return }
        fail("Not refused, expected $why")
    }
    private suspend fun SyncRosterStore.refuses(why: Why, vararg chain: SyncSealed) {
        val before = current()
        refused(why) { accept(chain.asList()) }
        assertEquals(before, current())
    }

    @Test fun aComputerThatWasAwayCatchesUp() = runBlocking {
        val mobile = store("phone")
        assertNull(mobile.current())
        val r1 = first()
        val r2 = r1.admit(a.member)
        val r3 = r2.admit(b.member)
        val r4 = r3.retire(b.member, 7, some)
        for (roster in listOf(r1, r2)) mobile.accept(listOf(roster.sealed()))
        val pc = store("pc")
        assertEquals(r2, pc.accept(mobile.since(0)))
        for (roster in listOf(r3, r4)) mobile.accept(listOf(roster.sealed()))
        close("pc")
        val later = store("pc")
        assertEquals(r2, later.current())
        assertEquals(2, mobile.since(2).size)
        // A longer chain than needed is the same as the missing part, and so is a repeat.
        repeat(2) { assertEquals(r4, later.accept(mobile.since(if (it == 0) 0 else 3))) }
        assertEquals(mobile.since(0).map { it.digest }, later.since(0).map { it.digest })
        assertEquals(listOf(phone.member, a.member).sortedBy { it.member }, later.current()!!.active)
        // Two signatures of one body differ. The version is the same.
        assertEquals(r4, later.accept(listOf(r4.sealed())))
    }

    @Test fun oneVersionHasOneContent() = runBlocking {
        val pc = store("pc")
        val r1 = first()
        val r2 = r1.admit(a.member)
        pc.refuses(Why.GAP, r2.sealed())
        pc.accept(listOf(r1.sealed(), r2.sealed()))
        val other = r1.admit(b.member)
        pc.refuses(Why.FORK, other.sealed())
        pc.refuses(Why.FORK, other.admit(a.member).sealed())
        pc.refuses(Why.GAP, r2.admit(b.member).retire(b.member, 0, start(b)).sealed())
        // An older list is not an error and never comes back into force.
        assertEquals(r2, pc.accept(listOf(r1.sealed())))
        // A good version in front of a bad one is not kept on its own.
        val r3 = r2.admit(b.member)
        pc.refuses(Why.RULE, r3.sealed(), r3.copy(version = 4, before = r3.digest, active = r2.active).sealed())
    }

    @Test fun onlyTheKeyOfThisLibraryCounts() = runBlocking {
        val pc = store("pc")
        val r1 = first()
        val stranger = keys()
        pc.refuses(Why.PROOF, r1.seal(stranger.private))
        pc.refuses(Why.PROOF, r1.copy(rosterKey = JoinIdentity.publicKey(stranger.public)).seal(stranger.private))
        pc.refuses(Why.PROOF, first(id()).sealed())
        val good = r1.sealed()
        pc.refuses(Why.PROOF, SyncSealed(r1.admit(a.member).sealed().body, good.proof))
        pc.refuses(Why.PROOF, SyncSealed(good.body, byteArrayOf(1)))
        val junk = byteArrayOf(1, 2, 3)
        pc.refuses(Why.PROOF, SyncSealed(junk, good.proof))
        assertEquals(r1, pc.accept(listOf(good)))
    }

    @Test fun aRemovedMemberComesBackOnlyAsANewOne() = runBlocking {
        val pc = store("pc")
        val r2 = first().admit(a.member)
        val r3 = r2.retire(a.member, 9, some)
        pc.accept(listOf(first().sealed(), r2.sealed(), r3.sealed()))
        pc.refuses(Why.RULE, r3.admit(a.member.copy(replica = id())).sealed())
        assertThrows(IllegalArgumentException::class.java) { r3.admit(a.member.copy(member = id())) }
        val again = r3.admit(a.again().member)
        assertEquals(again, pc.accept(listOf(again.sealed())))
        // What the first membership wrote stays valid up to the same place.
        assertEquals(9L, again.retired.single().last)
        val last = again.copy(version = 5, before = again.digest)
        pc.refuses(Why.RULE, last.copy(retired = emptyList()).sealed())
        pc.refuses(Why.RULE, last.copy(retired = listOf(again.retired.single().copy(last = 10))).sealed())
    }

    @Test fun aMemberKeepsItsIdentityAndEndsAtAKnownPlace() = runBlocking {
        val pc = store("pc")
        val r2 = first().admit(a.member)
        pc.accept(listOf(first().sealed(), r2.sealed()))
        val next = r2.copy(version = 3, before = r2.digest)
        fun with(member: JoinIdentity.Member) = next.copy(active = next.active.map { if (it == a.member) member else it }).sealed()
        pc.refuses(Why.RULE, next.copy(active = listOf(phone.member)).sealed())
        pc.refuses(Why.RULE, with(a.member.copy(replica = id())))
        pc.refuses(Why.RULE, with(a.member.copy(key = b.member.key)))
        pc.refuses(Why.RULE, next.copy(scopeDigest = some).sealed())
        pc.refuses(Why.RULE, next.copy(scopeVersion = 2, retired = listOf(SyncRoster.Retired(b.member, 3, some))).sealed())
        assertThrows(IllegalArgumentException::class.java) { r2.retire(phone.member, 1, some) }
        assertThrows(IllegalArgumentException::class.java) { r2.retire(a.member, 0, some) }
        // A restored database is a new generation of the same member.
        val fresh = id()
        val r3 = r2.rotate(a.member, fresh, 4, some)
        assertEquals(fresh, pc.accept(listOf(r3.sealed()))!!.active.single { it.member == a.member.member }.replica)
        pc.refuses(Why.RULE, r3.rotate(a.member.copy(replica = fresh), id(), 1, some).let { it.copy(retired = r3.retired) }.sealed())
        // A join that was cancelled before it took effect leaves a closed membership.
        val r4 = r3.retire(b.member, 0, start(b))
        assertEquals(r4, pc.accept(listOf(r4.sealed())))
        pc.refuses(Why.RULE, r4.admit(b.member.copy(replica = id())).sealed())
        assertEquals(2L, pc.accept(listOf(r4.copy(version = 5, before = r4.digest, scopeVersion = 2, scopeDigest = some).sealed()))!!.scopeVersion)
    }

    @Test fun theJoinProposalNamesTheListItLeadsTo() = runBlocking {
        val r1 = first()
        val r2 = r1.admit(a.member)
        val proposal = JoinIdentity.Proposal(id(), id(), library, id(), phone.member, a.member, rosterKey, r1.version,
            r2.digest, 1, scope, JoinIdentity.fresh(), JoinIdentity.fresh(), JoinIdentity.fresh())
        val pc = store("pc")
        assertTrue(pc.accept(listOf(r1.sealed(), r2.sealed()))!!.admits(proposal))
        assertFalse(r1.admits(proposal))
        assertFalse(r1.admit(b.member).admits(proposal))
        assertFalse(r2.admits(proposal.copy(scopeDigest = some)))
        assertFalse(r2.admits(proposal.copy(rosterVersion = 2)))
    }

    @Test fun aCrashAddsNothingAndDamageIsNotTrusted() = runBlocking {
        val db = open("pc")
        val r1 = first()
        val r2 = r1.admit(a.member)
        val r3 = r2.admit(b.member)
        val chain = listOf(r1, r2, r3).map { it.sealed() }
        val crashed = SyncRosterStore(crashing(db), library, rosterKey)
        assertThrows(Crash::class.java) { runBlocking { crashed.accept(chain) } }
        val store = SyncRosterStore(db, library, rosterKey)
        assertNull(store.current())
        store.accept(chain)
        for (damage in listOf(
            "UPDATE sync_roster_v2 SET body=x'0102' WHERE version=2",
            "UPDATE sync_roster_v2 SET proof=(SELECT proof FROM sync_roster_v2 WHERE version=1) WHERE version=3",
            "DELETE FROM sync_roster_v2 WHERE version=2",
            "DELETE FROM sync_roster_v2 WHERE version=1",
        )) {
            close("pc")
            execute("pc", "CREATE TABLE kept AS SELECT * FROM sync_roster_v2")
            execute("pc", damage)
            val broken = store("pc")
            refused(Why.DAMAGED) { broken.current() }
            refused(Why.DAMAGED) { broken.accept(chain) }
            refused(Why.DAMAGED) { broken.since(0) }
            close("pc")
            execute("pc", "DELETE FROM sync_roster_v2")
            execute("pc", "INSERT INTO sync_roster_v2 SELECT * FROM kept")
            execute("pc", "DROP TABLE kept")
            assertEquals(r3, store("pc").current())
        }
        // Another library's store on this database trusts nothing in it.
        refused(Why.DAMAGED) { SyncRosterStore(open("pc2"), library, rosterKey).run { accept(chain) }; close("pc2")
            SyncRosterStore(open("pc2"), id(), rosterKey).current() }
    }
}
