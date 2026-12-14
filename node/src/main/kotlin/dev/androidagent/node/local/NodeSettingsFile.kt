/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 *
 * This file is part of Hey Mike, which is dual-licensed. You may use it under
 * the terms of the GNU Affero General Public License, version 3, as published
 * by the Free Software Foundation, or under a commercial license from the
 * copyright holder. See LICENSE, LICENSE-COMMERCIAL.md and NOTICE.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package dev.androidagent.node.local

import dev.androidagent.node.Engine
import dev.androidagent.node.EngineDefault
import dev.androidagent.node.NodeSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** A project folder used lately: its absolute path on the node, and when, epoch milliseconds. */
@Serializable
data class RecentFolderEntry(val path: String, val lastUsedAt: Long)

/**
 * What `settings.json` holds. [defaultPermission] is signed by [PermissionSeal.signDefault] and
 * read by [PermissionSeal.readDefault], never by a chat's `sign`/`read`; null means none was chosen yet. [consentVersion] and [consentAt] (epoch
 * milliseconds) are the consent the user gave. [memoryNightlyOff] turns the nightly memory review
 * off here, leaving `UserMemoryStore`'s hour as it is.
 */
@Serializable
data class SavedSettings(
    val nodeName: String = "",
    val defaultEngine: Engine = Engine.CODEX,
    val engineDefaults: Map<Engine, EngineDefault> = emptyMap(),
    val longContext: Boolean = false,
    val defaultPermission: String? = null,
    val consentVersion: Int? = null,
    val consentAt: Long? = null,
    val memoryNightlyOff: Boolean = false,
    val recentFolders: List<RecentFolderEntry> = emptyList(),
) {
    companion object {
        /** The platform's first values. Its default permission is not signed here: a null [defaultPermission] is read as ASK. */
        fun from(defaults: NodeSettings): SavedSettings = SavedSettings(
            nodeName = defaults.nodeName,
            defaultEngine = defaults.defaultEngine,
            engineDefaults = defaults.engineDefaults,
            longContext = defaults.longContext,
        )
    }
}

/**
 * The node's settings in one file, [file] (`<dataRoot>/settings.json`), written whole through a
 * temporary file beside it and a move.
 *
 * A file that is not a JSON object cannot be read: it is moved aside as
 * `settings.json.bad-<clock()>`, and the platform's [defaults] are used. A field this build cannot
 * read loses only that field. A key this build does not know, written by a newer build, is kept
 * through every update, and so is a value it could not read that the update left alone.
 */
class NodeSettingsFile(private val file: File, private val defaults: NodeSettings, private val clock: () -> Long) {
    private val lock = Mutex()
    /** The file's last JSON as written, with the keys this build does not know. */
    private var stored: JsonObject
    private val mutableState: MutableStateFlow<SavedSettings>
    val state: StateFlow<SavedSettings>

    /** The file could not be read; it was moved aside and the defaults are in use. */
    val wasReset: Boolean

    init {
        var reset = false
        val read: Pair<JsonObject, SavedSettings>? = if (file.exists()) {
            runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
                ?.let { text -> runCatching { readJson.parseToJsonElement(text) }.getOrNull() as? JsonObject }
                ?.let { it to fields(it) }
                .also { if (it == null) { reset = true; moveAside() } }
        } else {
            null
        }
        stored = read?.first ?: JsonObject(emptyMap())
        mutableState = MutableStateFlow(read?.second ?: SavedSettings.from(defaults))
        state = mutableState.asStateFlow()
        wasReset = reset
    }

    suspend fun update(change: (SavedSettings) -> SavedSettings): SavedSettings = lock.withLock {
        val current = mutableState.value
        val next = change(current)
        val merged = merge(stored, current, next)
        write(merged)
        stored = merged
        mutableState.value = next
        next
    }

    /** Each top-level field that reads on its own is kept; each one that does not takes its first value. */
    private fun fields(saved: JsonObject): SavedSettings {
        val base = writeJson.encodeToJsonElement(SavedSettings.serializer(), SavedSettings.from(defaults)).jsonObject
        val readable = saved.filter { (name, value) ->
            name in base && runCatching { readJson.decodeFromJsonElement<SavedSettings>(JsonObject(base + (name to value))) }.isSuccess
        }
        return runCatching { readJson.decodeFromJsonElement<SavedSettings>(JsonObject(base + readable)) }.getOrDefault(SavedSettings.from(defaults))
    }

    private fun moveAside() {
        val aside = File(file.absoluteFile.parentFile, "${file.name}.bad-${clock()}")
        runCatching { Files.move(file.toPath(), aside.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            .onFailure { runCatching { file.delete() } }
    }

    private fun write(json: JsonObject) {
        val folder = file.absoluteFile.parentFile
        folder.mkdirs()
        val temporary = File.createTempFile("${file.name}.", ".tmp", folder)
        try {
            temporary.writeText(prettyJson.encodeToString(JsonObject.serializer(), json), Charsets.UTF_8)
            try {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }

    private companion object {
        val readJson = Json { ignoreUnknownKeys = true }
        // Every known field written, also at its default, so one set back to its default replaces what is saved.
        val writeJson = Json { encodeDefaults = true }
        val prettyJson = Json { prettyPrint = true }

        /**
         * The JSON to save when [current] becomes [next]: the keys of [saved] this build does not
         * know stay; a field the change left alone keeps its saved value as it is; a field it
         * set is written whole, and null removes it.
         */
        fun merge(saved: JsonObject, current: SavedSettings, next: SavedSettings): JsonObject {
            val before = writeJson.encodeToJsonElement(SavedSettings.serializer(), current).jsonObject
            val after = writeJson.encodeToJsonElement(SavedSettings.serializer(), next).jsonObject
            val merged = saved.toMutableMap()
            after.forEach { (key, value) ->
                if (key in saved && before[key] == value) return@forEach
                if (value is JsonNull) merged.remove(key) else merged[key] = value
            }
            return JsonObject(merged)
        }
    }
}
