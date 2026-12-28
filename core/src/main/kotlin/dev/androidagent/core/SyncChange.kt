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
import dev.androidagent.core.SyncCbor.Record
import dev.androidagent.core.SyncCbor.Text
import dev.androidagent.core.SyncCbor.Value
import dev.androidagent.core.SyncCbor.bytes
import dev.androidagent.core.SyncCbor.id
import dev.androidagent.core.SyncCbor.items
import dev.androidagent.core.SyncCbor.num
import dev.androidagent.core.SyncCbor.text
import dev.androidagent.core.SyncRefused.Why

/** The [seq]th change of one replica. It is also the version of every value the change wrote. */
data class SyncVersion(val replica: String, val seq: Long) : Comparable<SyncVersion> {
    override fun compareTo(other: SyncVersion) = compareValuesBy(this, other, { it.replica }, { it.seq })
    internal val value: Value get() = SyncCbor.list(SyncCbor.id(replica), Num(seq))

    companion object {
        internal fun of(value: Value): SyncVersion {
            val row = value.items()
            if (row.size != 2 || row[1].num() < 1) throw SyncFormatException("Not a version")
            return SyncVersion(row[0].id(), row[1].num())
        }
    }
}

/** How several current versions of one value are shown. See Part 2 of docs/design/FULL_SYNC.md. */
enum class SyncRule {
    /** Written once. Two different ones need a repair. */
    FACT,
    GREATEST,
    /** As [GREATEST], after the source: manual, protected, final, provisional. */
    TITLE,
    /** True wins until a later false that saw it. */
    ANY,
    /** False wins until a later true that saw it. */
    ALL,
    FURTHEST,
    /** A person has to choose. */
    CHOOSE,
    /** A person has to choose. Until then the last text both sides had is shown. */
    TEXT,
    /** As [CHOOSE], but a clear never competes with text. */
    DRAFT,
    /** Not a value: it moves one pin. */
    MOVE,
}

internal fun interface Shape { fun check(value: Value) }

private fun wrong(): Nothing = throw SyncFormatException("Not a legal value")
private val ID = Shape { it.id() }
private val TIME = Shape { if (it.num() < 0) wrong() }
private val FLAG = Shape { if (it !is Flag) wrong() }
private val WORD = Shape { word -> if (word.text().length !in 1..256 || word.text().any { it.isISOControl() }) wrong() }
private val NAME = Shape { if (it.text().length > 1024) wrong() }
private val ANY_TEXT = Shape { it.text() }
private val IDS = Shape { list -> if (list.items().map { it.id() }.let { it.toSet().size != it.size }) wrong() }
/** `(0, n)` for the history agreed at the first join, `(1, n)` for what the home added later. */
private val POSITION = Shape { SyncPosition.of(it) }
private val FILE_NAME = Shape { name ->
    if (name.text().length !in 1..255 || name.text().any { it == '/' || it == '\\' || it.isISOControl() } || name.text() in setOf(".", "..")) wrong()
}
private fun oneOf(vararg words: String) = Shape { if (it.text() !in words) wrong() }
private fun optional(shape: Shape) = Shape { if (it != None) shape.check(it) }
private fun record(vararg fields: Pair<String, Shape>): Shape {
    val names = fields.map { it.first }.toSet()
    return Shape { value -> Record(value, names).let { row -> fields.forEach { (name, shape) -> shape.check(row[name]) } } }
}
private val TARGET = oneOf("chat", "project")
private val CHOICE = arrayOf("model" to optional(WORD), "effort" to optional(WORD))

data class SyncPosition(val part: Long, val ordinal: Long) : Comparable<SyncPosition> {
    override fun compareTo(other: SyncPosition) = compareValuesBy(this, other, { it.part }, { it.ordinal })
    val value: Value get() = SyncCbor.list(Num(part), Num(ordinal))

    companion object {
        fun of(value: Value): SyncPosition {
            val row = value.items().map { it.num() }
            if (row.size != 2 || row[0] !in 0..1 || row[1] < 1) wrong()
            return SyncPosition(row[0], row[1])
        }
    }
}

/** Every record that a shared library has, with its key and values. Nothing else may travel. */
enum class SyncKind(val word: String, private val key: List<Shape>, vararg fields: Pair<String, SyncField>) {
    PROJECT("project", listOf(ID), "created" to fact(record("createdAt" to TIME)),
        "name" to SyncField(NAME, SyncRule.GREATEST), "archived" to SyncField(FLAG, SyncRule.ANY)),
    CHAT("chat", listOf(ID), "created" to fact(record("createdAt" to TIME, "continuedFromChatId" to optional(ID))),
        "title" to SyncField(record("text" to NAME, "source" to oneOf(*SyncChange.TITLES)), SyncRule.TITLE),
        "projectId" to SyncField(optional(ID), SyncRule.GREATEST), "archived" to SyncField(FLAG, SyncRule.ANY)),
    HOME("home", listOf(ID), "homeDeviceId" to SyncField(ID, SyncRule.CHOOSE)),
    PARENT("parent", listOf(ID), "parentChatId" to SyncField(ID, SyncRule.CHOOSE)),
    CHOICES("choices", listOf(ID), "choice" to SyncField(record("engine" to WORD, *CHOICE), SyncRule.CHOOSE),
        "planMode" to SyncField(FLAG, SyncRule.CHOOSE)),
    MESSAGE("message", listOf(ID), "created" to fact(record("chatId" to ID, "position" to POSITION,
        "role" to oneOf("user", "assistant"), "createdAt" to TIME, "attachmentIds" to IDS, "runId" to optional(ID),
        "requestId" to optional(ID), "steering" to FLAG)), "text" to SyncField(ANY_TEXT, SyncRule.TEXT)),
    RUN("run", listOf(ID), "created" to fact(record("chatId" to ID, "requestId" to ID, "engine" to WORD, *CHOICE,
        "startedAt" to TIME, "endedAt" to TIME, "outcome" to oneOf("completed", "failed", "stopped")))),
    PIN("pin", listOf(TARGET, ID), "pinned" to SyncField(FLAG, SyncRule.ALL),
        "move" to SyncField(record("pinChangeId" to Shape { SyncVersion.of(it) }, "beforeTargetId" to optional(ID)), SyncRule.MOVE)),
    DRAFT("draft", listOf(ID, ID), "draft" to SyncField(optional(record("text" to ANY_TEXT, "attachmentIds" to IDS)), SyncRule.DRAFT)),
    READ("read", listOf(ID, ID), "throughPosition" to SyncField(POSITION, SyncRule.FURTHEST)),
    UNREAD("unread", listOf(ID), "markedUnread" to SyncField(FLAG, SyncRule.ANY)),
    ATTACHMENT("attachment", listOf(ID), "created" to fact(record("displayName" to FILE_NAME, "mediaType" to WORD,
        "byteCount" to TIME, "sha256" to Shape { it.bytes(32) }))),
    MEMORY("memory", emptyList(), "profileText" to SyncField(ANY_TEXT, SyncRule.CHOOSE)),
    DEFAULT_ENGINE("defaultEngine", emptyList(), "engine" to SyncField(WORD, SyncRule.CHOOSE)),
    ENGINE_DEFAULT("engineDefault", listOf(WORD), "choice" to SyncField(record(*CHOICE), SyncRule.CHOOSE)),
    DELETION("deletion", listOf(TARGET, ID), "deleted" to SyncField(record("deletedAt" to TIME), SyncRule.FACT));

    val fields: Map<String, SyncField> = fields.toMap()

    /** The record has to be made before anything else can be said about it. */
    val made: Boolean = "created" in this.fields

    internal fun keyValue(parts: List<String>): Items {
        if (parts.size != key.size) throw SyncFormatException("Wrong key")
        return Items(parts.mapIndexed { i, part -> (if (key[i] === ID) SyncCbor.id(part) else Text(part)).also(key[i]::check) })
    }

    internal fun key(value: Value): List<String> {
        val parts = value.items()
        if (parts.size != key.size) throw SyncFormatException("Wrong key")
        return parts.mapIndexed { i, part -> key[i].check(part); if (key[i] === ID) part.id() else part.text() }
    }
}

class SyncField internal constructor(internal val shape: Shape, val rule: SyncRule)
private fun fact(shape: Shape) = SyncField(shape, SyncRule.FACT)

enum class SyncOperation(val word: String) { CREATE("create"), PATCH("patch"), MOVE("move"), REMOVE("remove") }

/**
 * One signed edit of one record. [fields] holds the new values and [bases], for each of them,
 * the exact versions the person or the program saw and replaces. [parents] are the changes that
 * have to be here first: at most one per replica, which stands for all before it.
 */
data class SyncChange(
    val library: String, val scopeVersion: Long, val rosterVersion: Long,
    val member: String, val version: SyncVersion, val parents: List<SyncVersion>,
    val kind: SyncKind, val key: List<String>, val operation: SyncOperation,
    val fields: Map<String, Value>, val bases: Map<String, List<SyncVersion>>,
) {
    init {
        fun rule(holds: Boolean, message: String) { if (!holds) throw SyncFormatException(message) }
        rule(version.seq > 0 && scopeVersion > 0 && rosterVersion > 0, "Not a version")
        kind.keyValue(key)
        rule(fields.isNotEmpty() && fields.keys == bases.keys, "Fields and bases differ")
        for ((name, value) in fields) (kind.fields[name] ?: throw SyncFormatException("Unknown field")).shape.check(value)
        rule(parents.zipWithNext().all { (a, b) -> a.replica < b.replica }, "Parents out of order")
        rule(parents.find { it.replica == version.replica }?.seq == (version.seq - 1).takeIf { it > 0 }, "Not after the change before it")
        for (list in bases.values) {
            rule(list.zipWithNext().all { (a, b) -> a < b }, "Bases out of order")
            rule(list.all(::after), "A base is not a dependency")
        }
        val rules = fields.keys.map { kind.fields.getValue(it).rule }
        rule(when (operation) {
            SyncOperation.CREATE -> kind.made && "created" in fields && (kind != SyncKind.MESSAGE || "text" in fields) && bases.values.all { it.isEmpty() }
            SyncOperation.PATCH -> rules.none { it == SyncRule.FACT || it == SyncRule.MOVE }
            SyncOperation.MOVE -> rules == listOf(SyncRule.MOVE) && bases.values.all { it.isEmpty() }
            SyncOperation.REMOVE -> kind == SyncKind.DELETION && bases.values.all { it.isEmpty() }
        }, "Wrong operation")
        // Each device has its own draft and its own place in a chat.
        if (kind == SyncKind.DRAFT || kind == SyncKind.READ) rule(key[1] == member, "Record of another member")
        if (kind == SyncKind.PARENT) rule(fields.getValue("parentChatId").id() != key[0], "A chat is its own parent")
        moved?.let { rule(after(it), "The pin is not a dependency") }
    }

    /** True when this change names [other], or a later change of the same replica, as a parent. */
    fun after(other: SyncVersion) = parents.any { it.replica == other.replica && it.seq >= other.seq }

    /** The pin that a move is about. */
    val moved: SyncVersion? get() = fields["move"]?.let { SyncVersion.of((it as Fields).values.getValue("pinChangeId")) }

    val bytes: ByteArray by lazy {
        SyncCbor.encode(SyncCbor.list(Text(PURPOSE), Fields(mapOf(
            "libraryId" to SyncCbor.id(library), "schemaVersion" to Num(SCHEMA),
            "scopeVersion" to Num(scopeVersion), "rosterVersion" to Num(rosterVersion),
            "memberId" to SyncCbor.id(member), "replicaId" to SyncCbor.id(version.replica), "seq" to Num(version.seq),
            "parents" to Items(parents.map { it.value }),
            "kind" to Text(kind.word), "recordKey" to kind.keyValue(key), "operation" to Text(operation.word),
            "fields" to Fields(fields), "bases" to Fields(bases.mapValues { (_, list) -> Items(list.map { it.value }) }),
        ))))
    }

    companion object {
        const val SCHEMA = 1L
        /** A change must fit into one frame. A larger one needs the transfer of objects. */
        const val MAX_BYTES = (1 shl 20) - 4096
        /** From the strongest. A weaker title never replaces a stronger one. */
        internal val TITLES = arrayOf("manual", "protected", "final", "provisional")
        private const val PURPOSE = "mike-sync/2/change"
        private val names = setOf("libraryId", "schemaVersion", "scopeVersion", "rosterVersion", "memberId", "replicaId",
            "seq", "parents", "kind", "recordKey", "operation", "fields", "bases")

        /**
         * Reads a change without trusting it. The caller still checks the signature. A change
         * of a newer Mike is refused as [Why.VERSION], so it is never taken for damage.
         */
        fun decode(body: ByteArray): SyncChange = try {
            if (body.size > MAX_BYTES) throw SyncFormatException("Too large")
            val outer = SyncCbor.decode(body, SyncCbor.Limits(MAX_BYTES)).items()
            if (outer.size != 2 || outer[0] != Text(PURPOSE)) throw SyncFormatException("Not a change")
            val schema = ((outer[1] as? Fields)?.values?.get("schemaVersion") as? Num)?.value ?: throw SyncFormatException("No schema")
            if (schema > SCHEMA) newer()
            Record(outer[1], names).run {
                val kind = SyncKind.values().find { it.word == text("kind") } ?: newer()
                val fields = (get("fields") as? Fields)?.values ?: throw SyncFormatException("Not a record")
                if (!kind.fields.keys.containsAll(fields.keys)) newer()
                val bases = (get("bases") as? Fields)?.values ?: throw SyncFormatException("Not a record")
                SyncChange(id("libraryId"), num("scopeVersion"), num("rosterVersion"), id("memberId"),
                    SyncVersion(id("replicaId"), num("seq")), items("parents").map(SyncVersion::of), kind, kind.key(get("recordKey")),
                    SyncOperation.values().find { it.word == text("operation") } ?: newer(),
                    fields, bases.mapValues { (_, list) -> list.items().map(SyncVersion::of) })
            }
        } catch (error: SyncFormatException) {
            throw SyncRefused(Why.RULE, "Malformed change", error)
        }

        private fun newer(): Nothing = throw SyncRefused(Why.VERSION, "Written by a newer Mike")
    }
}
