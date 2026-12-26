/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import dev.androidagent.core.SyncCbor.Fields
import dev.androidagent.core.SyncCbor.id
import dev.androidagent.core.SyncCbor.text
import dev.androidagent.core.SyncDatabase.Sql
import dev.androidagent.core.SyncFrames.Position
import dev.androidagent.core.SyncFrames.Range
import dev.androidagent.core.SyncRefused.Why
import java.security.PrivateKey

/** An edit before it is signed. [bases] names what the editor showed, never what arrived since. */
class SyncEdit(
    val kind: SyncKind, val key: List<String>, val operation: SyncOperation,
    val fields: Map<String, SyncCbor.Value>, val bases: Map<String, List<SyncVersion>> = emptyMap(),
)

/**
 * The changes of one shared library on this device. A change counts once everything it depends
 * on is here; until then it waits. What counts depends only on the set of changes received, not
 * on their order, so two devices with equal [positions] have equal state.
 *
 * Tables are made on first use. Nothing here touches the tables the apps show today.
 */
class SyncLedger(private val db: SyncDatabase, private val library: String, private val rosters: SyncRosterStore) {
    class Problem(val version: SyncVersion, val why: Why)
    /** [positions] is what this device may acknowledge. [problems] stop their replica until a repair. */
    class Receipt(val positions: List<Position>, val problems: List<Problem>)

    private class Opened(val change: SyncChange, val sealed: SyncSealed)
    private sealed interface Verdict
    private class Ready(val height: Long, val prefix: String) : Verdict
    private object Waits : Verdict
    private class Refused(val why: Why) : Verdict

    private companion object {
        val TABLES = listOf(
            """CREATE TABLE IF NOT EXISTS sync_log_v2(replica TEXT NOT NULL, seq INTEGER NOT NULL, height INTEGER NOT NULL,
                kind TEXT NOT NULL, record TEXT NOT NULL, operation TEXT NOT NULL, digest TEXT NOT NULL, prefix TEXT NOT NULL,
                body BLOB NOT NULL, proof BLOB NOT NULL, PRIMARY KEY(replica,seq))""",
            "CREATE INDEX IF NOT EXISTS sync_log_v2_record ON sync_log_v2(kind,record)",
            """CREATE TABLE IF NOT EXISTS sync_heads_v2(kind TEXT NOT NULL, record TEXT NOT NULL, field TEXT NOT NULL,
                replica TEXT NOT NULL, seq INTEGER NOT NULL, PRIMARY KEY(kind,record,field,replica,seq))""",
            """CREATE TABLE IF NOT EXISTS sync_waiting_v2(replica TEXT NOT NULL, seq INTEGER NOT NULL, digest TEXT NOT NULL,
                why TEXT, body BLOB NOT NULL, proof BLOB NOT NULL, PRIMARY KEY(replica,seq,digest))""",
            "CREATE TABLE IF NOT EXISTS sync_forks_v2(replica TEXT PRIMARY KEY NOT NULL, seq INTEGER NOT NULL)",
        )
        /** More than this waits at the sender, which offers it again. */
        const val MAX_WAITING = 1024L
        const val INSERT = "INSERT INTO sync_log_v2(replica,seq,height,kind,record,operation,digest,prefix,body,proof) VALUES(?,?,?,?,?,?,?,?,?,?)"
        val SyncChange.record get() = key.joinToString("/")
    }

    // --- Writing ---

    suspend fun write(author: JoinIdentity.Member, key: PrivateKey, edit: SyncEdit): SyncVersion = db.atomic { write(this, author, key, edit) }

    /** Signs and saves an edit of this device, in the transaction that also saves what caused it. */
    fun write(sql: Sql, author: JoinIdentity.Member, key: PrivateKey, edit: SyncEdit): SyncVersion = sql.run {
        val history = prepare()
        val roster = history.lastOrNull()
        if (roster == null || author !in roster.active) throw SyncRefused(Why.PROOF, "Not a member now")
        val covered = covered()
        val last = covered[author.replica] ?: 0
        // Our own later changes came back from another device: this database is an old copy.
        if (rows("SELECT 1 FROM sync_waiting_v2 WHERE replica=? LIMIT 1", author.replica).isNotEmpty())
            throw SyncRefused(Why.FORK, "This replica wrote more than this database knows")
        val bases = edit.fields.keys.associateWith { edit.bases[it].orEmpty().sorted() }
        val needed = bases.values.flatten() + needs(edit.kind, edit.key, edit.fields["created"], author.device).map { it.firstOrNull() ?: rule("A record is missing") } +
            listOfNotNull(((edit.fields["move"] as? Fields)?.values?.get("pinChangeId"))?.let { SyncVersion.of(it) }) +
            // The order of pins depends on what the person saw in that list.
            (if (edit.kind == SyncKind.PIN) versions("SELECT replica,MAX(seq) FROM sync_log_v2 WHERE kind='pin' AND record LIKE ? GROUP BY replica", edit.key[0] + "/%") else emptyList())
        val parents = needed.filter { it.replica != author.replica }.groupBy { it.replica }.map { (_, all) -> all.max() } +
            (if (last > 0) listOf(SyncVersion(author.replica, last)) else emptyList())
        val change = SyncChange(library, roster.scopeVersion, roster.version, author.member, SyncVersion(author.replica, last + 1),
            parents.sorted(), edit.kind, edit.key, edit.operation, edit.fields, bases)
        if (change.bytes.size > SyncChange.MAX_BYTES) rule("Too large for one change")
        val sealed = SyncSealed.of(change.bytes, author.key, key)
        val opened = Opened(change, sealed)
        when (val verdict = judge(opened, history, covered)) {
            is Ready -> apply(opened, verdict)
            is Refused -> throw SyncRefused(verdict.why, "This edit is not allowed")
            Waits -> throw SyncRefused(Why.GAP, "This edit depends on something that is not here")
        }
        change.version
    }

    // --- Receiving ---

    /**
     * Saves changes of any author, in any order. A wrong signature or an unknown author throws
     * and saves nothing. A change that breaks a rule stops only its own replica and what
     * depends on it.
     */
    suspend fun receive(changes: List<SyncSealed>): Receipt {
        // A member keeps its key for ever, so a signature checked here is still good below.
        val known = db.atomic { rosters.history(this) }
        val opened = changes.map { open(it, known) }
        return db.atomic {
            val history = prepare()
            val covered = covered()
            opened.forEach { take(it, history, covered) }
            settle(history, covered)
            receipt()
        }
    }

    /** Call this after the member list changed: a retired replica counts up to its last change. */
    suspend fun review(): Receipt = db.atomic {
        val history = prepare()
        settle(history, covered())
        receipt()
    }

    private fun open(sealed: SyncSealed, history: List<SyncRoster>): Opened {
        val change = SyncChange.decode(sealed.body)
        if (change.library != library) throw SyncRefused(Why.PROOF, "Change of another library")
        if (change.rosterVersion > history.size) throw SyncRefused(Why.GAP, "Roster version missing")
        val roster = history[(change.rosterVersion - 1).toInt()]
        val author = roster.active.find { it.member == change.member && it.replica == change.version.replica }
        if (author == null || !sealed.by(author.key)) throw SyncRefused(Why.PROOF, "Not signed by a member")
        if (change.scopeVersion != roster.scopeVersion) throw SyncRefused(Why.RULE, "Wrong scope")
        return Opened(change, sealed)
    }

    private fun Sql.take(item: Opened, history: List<SyncRoster>, covered: MutableMap<String, Long>) {
        val (replica, seq) = item.change.version
        val digest = item.sealed.digest
        val saved = column("SELECT digest FROM sync_log_v2 WHERE replica=? AND seq=CAST(? AS INTEGER)", replica, "$seq") +
            column("SELECT digest FROM sync_waiting_v2 WHERE replica=? AND seq=CAST(? AS INTEGER)", replica, "$seq")
        if (digest in saved) return
        if (saved.isNotEmpty()) {
            // Two contents under one ID. Neither counts, whichever came first.
            fork(item.change.version, covered)
            if (room()) hold(item, null)
            return
        }
        when (val verdict = judge(item, history, covered)) {
            is Ready -> { apply(item, verdict); covered[replica] = seq }
            is Refused -> if (room()) hold(item, verdict.why)
            Waits -> if (room()) hold(item, null)
        }
    }

    private fun Sql.room() = (rows("SELECT COUNT(*) FROM sync_waiting_v2").single()[0] as Long) < MAX_WAITING

    private fun Sql.hold(item: Opened, why: Why?) = execute(
        "INSERT INTO sync_waiting_v2(replica,seq,digest,why,body,proof) VALUES(?,?,?,?,?,?)",
        item.change.version.replica, item.change.version.seq, item.sealed.digest, why?.name, item.sealed.body, item.sealed.proof)

    /** Whatever can count now does. One change can free others, also of other replicas. */
    private fun Sql.settle(history: List<SyncRoster>, covered: MutableMap<String, Long>) {
        history.lastOrNull()?.retired?.filter { (covered[it.member.replica] ?: 0) > it.last }
            ?.associate { it.member.replica to it.last + 1 }?.takeIf { it.isNotEmpty() }?.let { retract(it, covered) }
        do {
            var moved = false
            for (row in rows("""SELECT w.body,w.proof FROM sync_waiting_v2 w WHERE w.why IS NULL AND
                w.seq=1+COALESCE((SELECT MAX(l.seq) FROM sync_log_v2 l WHERE l.replica=w.replica),0) ORDER BY w.replica,w.digest""")) {
                val item = saved(row)
                val (replica, seq) = item.change.version
                when (val verdict = judge(item, history, covered)) {
                    is Ready -> {
                        execute("DELETE FROM sync_waiting_v2 WHERE replica=? AND seq=? AND digest=?", replica, seq, item.sealed.digest)
                        apply(item, verdict)
                        covered[replica] = seq
                        moved = true
                    }
                    is Refused -> execute("UPDATE sync_waiting_v2 SET why=? WHERE replica=? AND seq=? AND digest=?", verdict.why.name, replica, seq, item.sealed.digest)
                    Waits -> {}
                }
            }
        } while (moved)
    }

    // --- The rules ---

    /** Depends only on [item] and on changes it names as dependencies, so every device agrees. */
    private fun Sql.judge(item: Opened, history: List<SyncRoster>, covered: Map<String, Long>): Verdict {
        val change = item.change
        val (replica, seq) = change.version
        val end = history.last().retired.find { it.member.replica == replica }
        if (end != null && seq > end.last) return Refused(Why.PROOF)
        if (forked(replica)?.let { seq >= it } == true) return Waits
        if (seq != (covered[replica] ?: 0) + 1 || change.parents.any { (covered[it.replica] ?: 0) < it.seq }) return Waits

        val device = history.flatMap { it.active }.first { it.replica == replica }.device
        if (needs(change.kind, change.key, change.fields["created"], device).any { found -> found.none(change::after) }) return Refused(Why.RULE)
        val replaced = change.bases.mapValues { (_, bases) -> bases.map { find(it) } }
        if (replaced.any { (field, all) -> all.any { it.kind != change.kind || it.key != change.key || field !in it.fields } }) return Refused(Why.RULE)
        if (!allowed(change, device, replaced.mapValues { (field, all) -> all.map { it.fields.getValue(field) } })) return Refused(Why.RULE)
        change.moved?.let { find(it) }?.let { pin ->
            if (pin.kind != change.kind || pin.key != change.key || pin.fields["pinned"] != SyncCbor.Flag(true)) return Refused(Why.RULE)
        }
        val before = if (seq == 1L) SyncPrefix.start(library, replica) else
            column("SELECT prefix FROM sync_log_v2 WHERE replica=? AND seq=CAST(? AS INTEGER)", replica, "${seq - 1}").single()
        val prefix = SyncPrefix.next(before, seq, item.sealed.digest)
        if (end?.last == seq && end.prefix != prefix) return Refused(Why.FORK)
        val height = 1 + (change.parents.maxOfOrNull { parent ->
            rows("SELECT height FROM sync_log_v2 WHERE replica=? AND seq=CAST(? AS INTEGER)", parent.replica, "${parent.seq}").single()[0] as Long
        } ?: 0)
        return Ready(height, prefix)
    }

    private fun allowed(change: SyncChange, device: String, replaced: Map<String, List<SyncCbor.Value>>): Boolean = change.fields.all { (field, value) ->
        val old = replaced.getValue(field)
        when {
            change.kind.fields.getValue(field).rule == SyncRule.TITLE ->
                old.all { SyncChange.TITLES.indexOf(source(value)) <= SyncChange.TITLES.indexOf(source(it)) }
            change.kind.fields.getValue(field).rule == SyncRule.FURTHEST -> old.all { SyncPosition.of(it) <= SyncPosition.of(value) }
            // A device binds only itself. Someone who reviewed competing claims may pick one of them.
            change.kind == SyncKind.HOME -> value.id() == device || value in old
            else -> true
        }
    }

    private fun source(title: SyncCbor.Value) = (title as Fields).values.getValue("source").text()

    /** For each thing that must exist first: the changes that made it. */
    private fun Sql.needs(kind: SyncKind, key: List<String>, created: SyncCbor.Value?, device: String): List<List<SyncVersion>> {
        fun made(kind: String, id: String) = versions("SELECT replica,seq FROM sync_log_v2 WHERE kind=? AND record=? AND operation='create' ORDER BY replica,seq", kind, id)
        return when (kind) {
            SyncKind.MESSAGE, SyncKind.RUN -> if (created == null) listOf(made(kind.word, key[0])) else {
                // Only a device that hosts the chat adds to its history.
                val chat = (created as Fields).values.getValue("chatId").id()
                listOf(made("chat", chat), claims(chat, device))
            }
            SyncKind.PROJECT, SyncKind.CHAT, SyncKind.ATTACHMENT -> if (created == null) listOf(made(kind.word, key[0])) else emptyList()
            SyncKind.PIN, SyncKind.DELETION -> listOf(made(key[0], key[1]))
            SyncKind.HOME, SyncKind.CHOICES, SyncKind.DRAFT, SyncKind.READ, SyncKind.UNREAD -> listOf(made("chat", key[0]))
            SyncKind.PARENT -> listOf(made("chat", key[0]), claims(key[0], device))
            SyncKind.MEMORY, SyncKind.DEFAULT_ENGINE, SyncKind.ENGINE_DEFAULT -> emptyList()
        }
    }

    private fun Sql.claims(chat: String, device: String) = rows("SELECT body,proof FROM sync_log_v2 WHERE kind='home' AND record=? ORDER BY replica,seq", chat)
        .map { saved(it).change }.filter { it.fields.getValue("homeDeviceId").id() == device }.map { it.version }

    // --- Effects ---

    private fun Sql.apply(item: Opened, verdict: Ready) {
        val change = item.change
        execute(INSERT, change.version.replica, change.version.seq, verdict.height, change.kind.word, change.record,
            change.operation.word, item.sealed.digest, verdict.prefix, item.sealed.body, item.sealed.proof)
        heads(change)
    }

    private fun Sql.heads(change: SyncChange) {
        if (change.operation == SyncOperation.MOVE) return
        for ((field, bases) in change.bases) {
            for (base in bases) change("DELETE FROM sync_heads_v2 WHERE kind=? AND record=? AND field=? AND replica=? AND seq=?",
                change.kind.word, change.record, field, base.replica, base.seq)
            execute("INSERT INTO sync_heads_v2(kind,record,field,replica,seq) VALUES(?,?,?,?,?)",
                change.kind.word, change.record, field, change.version.replica, change.version.seq)
        }
    }

    private fun Sql.fork(at: SyncVersion, covered: MutableMap<String, Long>) {
        val first = minOf(forked(at.replica) ?: Long.MAX_VALUE, at.seq)
        execute("INSERT OR REPLACE INTO sync_forks_v2(replica,seq) VALUES(?,?)", at.replica, first)
        if ((covered[at.replica] ?: 0) >= first) retract(mapOf(at.replica to first), covered)
    }

    /**
     * Takes back changes from the given number on, with all that depend on them. They wait
     * again, unchanged. Views are made again from what is left.
     */
    private fun Sql.retract(from: Map<String, Long>, covered: MutableMap<String, Long>) {
        val cuts = from.toMutableMap()
        // Parents have a smaller height, so each is decided before what depends on it.
        for (row in rows("SELECT body,proof FROM sync_log_v2 ORDER BY height,replica,seq")) {
            val item = saved(row)
            val (replica, seq) = item.change.version
            fun gone(it: SyncVersion) = cuts[it.replica]?.let { cut -> it.seq >= cut } == true
            if (!gone(item.change.version)) {
                if (item.change.parents.none(::gone)) continue
                cuts[replica] = seq
            }
            hold(item, null)
            execute("DELETE FROM sync_log_v2 WHERE replica=? AND seq=?", replica, seq)
        }
        change("DELETE FROM sync_heads_v2")
        rows("SELECT body,proof FROM sync_log_v2 ORDER BY height,replica,seq").forEach { heads(saved(it).change) }
        covered.clear()
        covered += covered()
    }

    // --- Reading ---

    suspend fun positions(): List<Position> = db.atomic { prepare(); receipt().positions }

    /**
     * What to ask a peer for that offers [peer]. A replica that a problem stopped is left out,
     * so the same change is not fetched again and again. Throws [Why.FORK] when both have a different
     * history of one replica; then neither may go on before a repair.
     */
    suspend fun wants(peer: List<Position>): List<Range> = db.atomic {
        prepare()
        val covered = covered()
        val stopped = receipt().problems.map { it.version }.toSet()
        peer.mapNotNull { offer ->
            val mine = covered[offer.origin] ?: 0
            if (offer.seq <= mine) {
                if (column("SELECT prefix FROM sync_log_v2 WHERE replica=? AND seq=CAST(? AS INTEGER)", offer.origin, "${offer.seq}").single() != offer.prefix)
                    throw SyncRefused(Why.FORK, "Two histories of one replica")
                null
            } else if (SyncVersion(offer.origin, mine + 1) in stopped) null
            else Range(offer.origin, mine + 1, offer.seq)
        }
    }

    /** The changes of [range] that fit into one batch, as their authors signed them. */
    suspend fun read(range: Range, bytes: Int = SyncChange.MAX_BYTES): List<SyncSealed> = db.atomic {
        prepare()
        var left = bytes
        val last = minOf(range.last, range.first + SyncFrames.MAX_CHANGES - 1)
        // Sizes first, so a batch of large changes is not read only to be dropped.
        val fit = rows("SELECT LENGTH(body)+LENGTH(proof)+16 FROM sync_log_v2 WHERE replica=? AND seq BETWEEN CAST(? AS INTEGER) AND CAST(? AS INTEGER) ORDER BY seq",
            range.origin, "${range.first}", "$last").takeWhile { left -= (it[0] as Long).toInt(); left >= 0 }.size.coerceAtLeast(1)
        rows("SELECT body,proof FROM sync_log_v2 WHERE replica=? AND seq BETWEEN CAST(? AS INTEGER) AND CAST(? AS INTEGER) ORDER BY seq LIMIT $fit",
            range.origin, "${range.first}", "$last").map { SyncSealed(it[0] as ByteArray, it[1] as ByteArray) }
    }

    suspend fun view(): SyncView = db.atomic { view(this) }

    /** The shared state now, from the saved heads. */
    fun view(sql: Sql): SyncView = sql.run {
        val history = prepare()
        val heads = rows("""SELECT h.field,l.height,l.body FROM sync_heads_v2 h JOIN sync_log_v2 l ON l.replica=h.replica AND l.seq=h.seq""")
        val moves = rows("SELECT 'move',height,body FROM sync_log_v2 WHERE operation='move'")
        view(history, (heads + moves).map { it[0] as String to version(it) })
    }

    /** The shared state at an agreed [cut], also when later changes are here already. */
    suspend fun view(cut: List<Position>): SyncView = db.atomic {
        val history = prepare()
        val covered = covered()
        if (cut.any { (covered[it.origin] ?: 0) < it.seq }) throw SyncRefused(Why.GAP, "The cut is not complete here")
        val last = cut.associate { it.origin to it.seq }
        val all = rows("SELECT '',height,body FROM sync_log_v2").map(::version).filter { it.change.version.seq <= (last[it.change.version.replica] ?: 0) }
        if (all.any { version -> version.change.parents.any { it.seq > (last[it.replica] ?: 0) } }) throw SyncRefused(Why.GAP, "The cut leaves out a dependency")
        view(history, SyncView.heads(all))
    }

    private fun Sql.view(history: List<SyncRoster>, heads: List<Pair<String, SyncView.Version>>) =
        SyncView(library, history.lastOrNull()?.scopeVersion ?: 0, heads) { id ->
            version(rows("SELECT '',height,body FROM sync_log_v2 WHERE replica=? AND seq=CAST(? AS INTEGER)", id.replica, "${id.seq}").single())
        }

    private fun version(row: List<Any?>) = SyncView.Version(row[1] as Long, SyncChange.decode(row[2] as ByteArray))

    // --- Rows ---

    private fun Sql.prepare(): List<SyncRoster> { TABLES.forEach { change(it) }; return rosters.history(this) }

    private fun Sql.covered(): MutableMap<String, Long> =
        rows("SELECT replica,MAX(seq) FROM sync_log_v2 GROUP BY replica").associateTo(mutableMapOf()) { it[0] as String to it[1] as Long }

    private fun Sql.receipt() = Receipt(
        rows("SELECT l.replica,l.seq,l.prefix FROM sync_log_v2 l JOIN (SELECT replica r,MAX(seq) s FROM sync_log_v2 GROUP BY replica) ON l.replica=r AND l.seq=s ORDER BY l.replica")
            .map { Position(it[0] as String, it[1] as Long, it[2] as String) },
        rows("SELECT replica,seq,'FORK' FROM sync_forks_v2 UNION SELECT replica,seq,why FROM sync_waiting_v2 WHERE why IS NOT NULL ORDER BY 1,2")
            .map { Problem(SyncVersion(it[0] as String, it[1] as Long), Why.valueOf(it[2] as String)) })

    private fun Sql.forked(replica: String) = rows("SELECT seq FROM sync_forks_v2 WHERE replica=?", replica).singleOrNull()?.get(0) as Long?
    private fun Sql.versions(sql: String, vararg args: String) = rows(sql, *args).map { SyncVersion(it[0] as String, it[1] as Long) }
    private fun Sql.find(version: SyncVersion) =
        saved(rows("SELECT body,proof FROM sync_log_v2 WHERE replica=? AND seq=CAST(? AS INTEGER)", version.replica, "${version.seq}").single()).change
    private fun saved(row: List<Any?>) = (row[0] as ByteArray).let { Opened(SyncChange.decode(it), SyncSealed(it, row[1] as ByteArray)) }
    private fun rule(message: String): Nothing = throw SyncRefused(Why.RULE, message)
}
