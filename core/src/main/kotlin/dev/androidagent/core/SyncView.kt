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
import dev.androidagent.core.SyncCbor.id
import dev.androidagent.core.SyncCbor.items
import dev.androidagent.core.SyncCbor.text

/**
 * The shared state: what both devices show for the same set of changes. It is made only from
 * the versions of each value that no edit replaced, the moves of pins and the stable order
 * `(height, replica, seq)`. No clock, arrival order or row number has a part in it.
 *
 * [entries] pairs each current version with the field it is current for. [find] gives an older
 * version, which only a conflict in a text needs.
 */
class SyncView(
    private val library: String, private val scopeVersion: Long,
    entries: List<Pair<String, Version>>, private val find: (SyncVersion) -> Version,
) {
    class Version(val height: Long, val change: SyncChange) : Comparable<Version> {
        val id get() = change.version
        override fun compareTo(other: Version) = compareValuesBy(this, other, { it.height }, { it.id })
    }

    private data class Slot(val kind: SyncKind, val key: List<String>, val field: String)

    /**
     * [value] is what to show, or null when a person has to choose first. [candidates] are the
     * different contents, the strongest first. [heads] are the versions an edit has to name
     * that was made while this was on the screen.
     */
    class Pick(val value: Value?, val candidates: List<Value>, val heads: List<SyncVersion>) {
        val disputed get() = candidates.size > 1
    }

    private val slots: Map<Slot, List<Version>> = entries.filter { it.first != "move" }
        .groupBy({ (field, version) -> Slot(version.change.kind, version.change.key, field) }, { it.second }).mapValues { it.value.sorted() }
    private val moves = entries.filter { it.first == "move" }.map { it.second }.sorted()

    fun pick(kind: SyncKind, field: String, vararg key: String): Pick? = Slot(kind, key.asList(), field).let { slot -> slots[slot]?.let { pick(slot, it) } }

    private fun pick(slot: Slot, heads: List<Version>): Pick {
        fun value(it: Version) = it.change.fields.getValue(slot.field)
        // The strongest first, each content once.
        var candidates = heads.asReversed().map(::value).distinct()
        val shown = when (slot.kind.fields.getValue(slot.field).rule) {
            SyncRule.GREATEST -> candidates.first()
            SyncRule.TITLE -> candidates.sortedBy { SyncChange.TITLES.indexOf((it as Fields).values.getValue("source").text()) }.also { candidates = it }.first()
            SyncRule.ANY -> Flag(Flag(true) in candidates)
            SyncRule.ALL -> Flag(Flag(false) !in candidates)
            SyncRule.FURTHEST -> candidates.maxOf { SyncPosition.of(it) }.value
            SyncRule.DRAFT -> { if (candidates.size > 1) candidates = candidates - None; candidates.singleOrNull() }
            SyncRule.TEXT -> candidates.singleOrNull() ?: shared(slot.field, heads)?.let(::value)
            SyncRule.CHOOSE, SyncRule.FACT, SyncRule.MOVE -> candidates.singleOrNull()
        }
        return Pick(shown, candidates, heads.map { it.id }.sorted())
    }

    /** The latest version that all of [heads] go back to. */
    private fun shared(field: String, heads: List<Version>): Version? = heads.map { head ->
        val seen = LinkedHashMap<SyncVersion, Version>()
        val open = ArrayDeque(listOf(head))
        while (open.isNotEmpty()) for (base in open.removeFirst().change.bases.getValue(field)) if (base !in seen) find(base).let { seen[base] = it; open += it }
        seen
    }.reduce { common, next -> common.apply { keys.retainAll(next.keys) } }.values.maxOrNull()

    // --- What exists ---

    private fun slots(kind: SyncKind, field: String) = slots.filterKeys { it.kind == kind && it.field == field }
    private fun fact(kind: SyncKind, id: String) = slots[Slot(kind, listOf(id), "created")]?.let { it.last().change.fields.getValue("created") as Fields }?.values
    private val deleted: Set<List<String>> = slots(SyncKind.DELETION, "deleted").keys.map { it.key }.toSet()

    val projects: List<String> = slots(SyncKind.PROJECT, "created").keys.map { it.key[0] }.filter { listOf("project", it) !in deleted }.sorted()
    val chats: List<String> = slots(SyncKind.CHAT, "created").keys.map { it.key[0] }.filter { listOf("chat", it) !in deleted }.sorted()
    private val existing = (projects.map { listOf("project", it) } + chats.map { listOf("chat", it) }).toSet()

    private fun truth(kind: SyncKind, field: String, vararg key: String) = pick(kind, field, *key)?.value == Flag(true)
    fun archived(kind: SyncKind, id: String) = truth(kind, "archived", id)
    fun markedUnread(chat: String) = truth(SyncKind.UNREAD, "markedUnread", chat)

    /** The project a chat is shown in. A deleted one, or one that is not here yet, counts as none. */
    fun project(chat: String): String? = pick(SyncKind.CHAT, "projectId", chat)?.value?.takeIf { it != None }?.id()?.takeIf { listOf("project", it) in existing }

    /** The one device that runs this chat. Null while that is unknown or disputed: then nothing may run. */
    fun home(chat: String): String? = pick(SyncKind.HOME, "homeDeviceId", chat)?.value?.id()

    // A child with two parents, and every chat of a circle, is shown at the top level.
    private val claimed: Map<String, String> = chats.mapNotNull { chat -> pick(SyncKind.PARENT, "parentChatId", chat)?.value?.id()?.let { chat to it } }.toMap()
    private val circles: Set<String> = claimed.keys.filterTo(mutableSetOf()) { start ->
        val path = mutableSetOf<String>()
        var at = claimed[start]
        while (at != null && at != start && path.add(at)) at = claimed[at]
        at == start
    }
    fun parent(chat: String): String? = claimed[chat]?.takeIf { chat !in circles && listOf("chat", it) in existing }

    /** How far any device read this chat. */
    fun readThrough(chat: String): SyncPosition? = slots(SyncKind.READ, "throughPosition").filterKeys { it.key[0] == chat }
        .maxOfOrNull { (slot, heads) -> SyncPosition.of(pick(slot, heads).value!!) }

    private val history: Map<String, List<Pair<SyncPosition, String>>> = slots(SyncKind.MESSAGE, "created").keys
        .map { slot -> val made = fact(SyncKind.MESSAGE, slot.key[0])!!; Triple(made.getValue("chatId").id(), SyncPosition.of(made.getValue("position")), slot.key[0]) }
        .groupBy({ it.first }, { it.second to it.third }).mapValues { (_, all) -> all.sortedWith(compareBy({ it.first }, { it.second })) }

    /** The messages of a chat in their agreed order. */
    fun messages(chat: String): List<String> = if (listOf("chat", chat) in existing) history[chat].orEmpty().map { it.second } else emptyList()

    /** Places that two different messages claim. The host has to repair them. */
    fun clashes(chat: String): Set<SyncPosition> = history[chat].orEmpty().groupBy { it.first }.filterValues { it.size > 1 }.keys

    /** The pinned chats or projects, in order. A pin that was set again is a new one, at the end. */
    fun pins(target: SyncKind): List<String> {
        val order = mutableListOf<String>()
        val active = slots(SyncKind.PIN, "pinned").filter { (slot, heads) -> slot.key[0] == target.word && pick(slot, heads).value == Flag(true) }
            .map { (slot, heads) -> heads.last() to slot.key[1] }.sortedBy { it.first }
        active.mapTo(order) { it.second }
        val instances = active.map { it.first.id }.toSet()
        for (move in moves) {
            if (move.change.key[0] != target.word || move.change.moved !in instances) continue
            val id = move.change.key[1]
            val before = (move.change.fields.getValue("move") as Fields).values.getValue("beforeTargetId").takeIf { it != None }?.id()
            if (before == id) continue
            order -= id
            order.indexOf(before).let { if (it < 0) order += id else order.add(it, id) }
        }
        return order.filter { listOf(target.word, it) in existing && !archived(target, it) }
    }

    // --- Comparing two devices ---

    /** The chat or project whose deletion hides this record. Null for what stands alone. */
    private fun owner(slot: Slot): List<String>? = when (slot.kind) {
        SyncKind.PROJECT -> listOf("project", slot.key[0])
        SyncKind.PIN -> slot.key
        SyncKind.MESSAGE, SyncKind.RUN -> listOf("chat", fact(slot.kind, slot.key[0])!!.getValue("chatId").id())
        SyncKind.CHAT, SyncKind.HOME, SyncKind.PARENT, SyncKind.CHOICES, SyncKind.DRAFT, SyncKind.READ, SyncKind.UNREAD -> listOf("chat", slot.key[0])
        SyncKind.ATTACHMENT, SyncKind.MEMORY, SyncKind.DEFAULT_ENGINE, SyncKind.ENGINE_DEFAULT, SyncKind.DELETION -> null
    }

    /**
     * Equal on two devices exactly when they show the same. It covers every visible value with
     * its versions and candidates, the resolved links, the order of messages and pins, and what
     * was deleted, but not the hidden content of deleted chats.
     */
    val digest: String by lazy {
        val visible = slots.filterKeys { slot -> owner(slot)?.let { it in existing } ?: true }
        val files = visible.filterKeys { it.kind == SyncKind.MESSAGE && it.field == "created" || it.kind == SyncKind.DRAFT }.values.flatten()
            .mapNotNull { version -> version.change.fields["created"] ?: version.change.fields["draft"] as? Fields }
            .flatMap { (it as Fields).values.getValue("attachmentIds").items().map { id -> id.id() } }.toSet()
        fun sum(value: Value?) = value?.let { SyncCbor.list(SyncPrefix.digest(JoinIdentity.digest(SyncCbor.encode(it)))) } ?: None
        val records = visible.filterKeys { it.kind != SyncKind.ATTACHMENT || it.key[0] in files }.entries
            .sortedWith(compareBy({ it.key.kind.word }, { it.key.key.joinToString("/") }, { it.key.field })).map { (slot, heads) ->
                val pick = pick(slot, heads)
                SyncCbor.list(Text(slot.kind.word), slot.kind.keyValue(slot.key), Text(slot.field),
                    Items(heads.map { SyncCbor.list(it.id.value, sum(it.change.fields.getValue(slot.field))) }), sum(pick.value), Items(pick.candidates.map(::sum)))
            }
        fun ids(list: List<String>) = Items(list.map(SyncCbor::id))
        fun optional(id: String?) = id?.let(SyncCbor::id) ?: None
        JoinIdentity.digest(SyncCbor.encode(SyncCbor.list(Text("mike-sync/2/state"), SyncCbor.id(library), Num(SyncChange.SCHEMA), Num(scopeVersion),
            Items(records), ids(pins(SyncKind.CHAT)), ids(pins(SyncKind.PROJECT)),
            Items(chats.map { SyncCbor.list(SyncCbor.id(it), optional(project(it)), optional(parent(it)), ids(messages(it))) }))))
    }

    companion object {
        /** The current versions within a complete set of changes, in any order. */
        fun heads(all: List<Version>): List<Pair<String, Version>> {
            val replaced = all.flatMapTo(mutableSetOf()) { version -> version.change.bases.flatMap { (field, bases) -> bases.map { field to it } } }
            return all.flatMap { version -> version.change.fields.keys.map { it to version } }.filter { (field, version) -> field to version.id !in replaced }
        }
    }
}
