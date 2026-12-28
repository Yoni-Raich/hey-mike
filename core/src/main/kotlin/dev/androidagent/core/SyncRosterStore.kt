/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import dev.androidagent.core.SyncDatabase.Sql
import dev.androidagent.core.SyncRefused.Why

/**
 * Every version of one library's member list, on any member. [library] and [rosterKey] come from
 * the verified join, never from a roster itself.
 *
 * The table is made on first use, so a device that never joins keeps its database as it was.
 */
class SyncRosterStore(private val db: SyncDatabase, private val library: String, private val rosterKey: String) {
    private companion object {
        const val TABLE = """CREATE TABLE IF NOT EXISTS sync_roster_v2(
            version INTEGER PRIMARY KEY NOT NULL, body BLOB NOT NULL, proof BLOB NOT NULL)"""
    }

    // The saved chain is checked once per process, then only what is added to it.
    @Volatile private var checked: List<SyncRoster> = emptyList()

    /** The current member list, or null before the first one. Throws when the saved chain is damaged. */
    suspend fun current(): SyncRoster? = db.atomic { history(this).lastOrNull() }

    /** What a device that knows [after] still needs, oldest first. */
    suspend fun since(after: Long): List<SyncSealed> = db.atomic {
        history(this)
        rows(after)
    }

    /**
     * Adds a chain the phone signed. A version already here changes nothing. All of it is added
     * or none: a wrong signature, a gap, a second version with one number or a broken rule throws
     * [SyncRefused] and leaves the list as it was.
     */
    suspend fun accept(chain: List<SyncSealed>): SyncRoster? {
        // Signatures are checked before the write lock is taken.
        val opened = chain.map { it to SyncRoster.open(it, library, rosterKey) }
        val now = db.atomic {
            val known = history(this).toMutableList()
            for ((sealed, roster) in opened) {
                val last = known.size.toLong()
                if (roster.version <= last) {
                    if (saved(roster.version) != roster.digest) throw SyncRefused(Why.FORK, "Two rosters with one version")
                    continue
                }
                follow(known, roster)
                execute("INSERT INTO sync_roster_v2(version,body,proof) VALUES(?,?,?)", roster.version, sealed.body, sealed.proof)
                known += roster
            }
            known
        }
        checked = now
        return now.lastOrNull()
    }

    /** Every version from the first to the current one, inside a transaction of the caller. */
    internal fun history(sql: Sql): List<SyncRoster> {
        sql.change(TABLE)
        val last = sql.rows("SELECT MAX(version) FROM sync_roster_v2").single()[0] as Long? ?: 0
        checked.let { if (last == it.size.toLong() && (last == 0L || sql.saved(last) == it.last().digest)) return it }
        val chain = mutableListOf<SyncRoster>()
        for (sealed in sql.rows(0)) try {
            chain += SyncRoster.open(sealed, library, rosterKey).also { follow(chain, it) }
        } catch (error: IllegalStateException) { throw SyncRefused(Why.DAMAGED, "The saved roster is damaged", error) }
        // Safe to keep even if this transaction fails: the digest of the last one binds the rest.
        checked = chain
        return chain
    }

    private fun follow(chain: List<SyncRoster>, next: SyncRoster) {
        val head = chain.lastOrNull()
        if (head != null) next.checkAfter(head)
        else if (next.version != 1L) throw SyncRefused(Why.GAP, "Roster version missing")
    }

    private fun Sql.saved(version: Long): String? =
        rows("SELECT body FROM sync_roster_v2 WHERE version=?", version.toString()).singleOrNull()?.let { JoinIdentity.digest(it[0] as ByteArray) }

    private fun Sql.rows(after: Long) =
        rows("SELECT body,proof FROM sync_roster_v2 WHERE version>CAST(? AS INTEGER) ORDER BY version", after.toString())
            .map { SyncSealed(it[0] as ByteArray, it[1] as ByteArray) }
}
