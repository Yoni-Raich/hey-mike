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
    @Volatile private var checked: SyncRoster? = null

    /** The current member list, or null before the first one. Throws when the saved chain is damaged. */
    suspend fun current(): SyncRoster? = db.atomic { head() }

    /** What a device that knows [after] still needs, oldest first. */
    suspend fun since(after: Long): List<SyncSealed> = db.atomic {
        head()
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
            var head = head()
            for ((sealed, roster) in opened) {
                val last = head?.version ?: 0
                if (roster.version <= last) {
                    if (saved(roster.version) != roster.digest) throw SyncRefused(Why.FORK, "Two rosters with one version")
                    continue
                }
                if (head == null) { if (roster.version != 1L) throw SyncRefused(Why.GAP, "Roster version missing") }
                else roster.checkAfter(head)
                execute("INSERT INTO sync_roster_v2(version,body,proof) VALUES(?,?,?)", roster.version, sealed.body, sealed.proof)
                head = roster
            }
            head
        }
        checked = now
        return now
    }

    private fun Sql.head(): SyncRoster? {
        change(TABLE)
        val last = rows("SELECT MAX(version) FROM sync_roster_v2").single()[0] as Long?
        checked?.let { if (last == it.version && saved(last) == it.digest) return it }
        var head: SyncRoster? = null
        for (sealed in rows(0)) head = try {
            SyncRoster.open(sealed, library, rosterKey).also { next ->
                head?.let(next::checkAfter) ?: check(next.version == 1L)
            }
        } catch (error: IllegalStateException) { throw SyncRefused(Why.DAMAGED, "The saved roster is damaged", error) }
        return head
    }

    private fun Sql.saved(version: Long): String? =
        rows("SELECT body FROM sync_roster_v2 WHERE version=?", version.toString()).singleOrNull()?.let { JoinIdentity.digest(it[0] as ByteArray) }

    private fun Sql.rows(after: Long) =
        rows("SELECT body,proof FROM sync_roster_v2 WHERE version>CAST(? AS INTEGER) ORDER BY version", after.toString())
            .map { SyncSealed(it[0] as ByteArray, it[1] as ByteArray) }
}
