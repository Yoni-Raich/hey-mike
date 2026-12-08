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

package dev.androidagent.store

import dev.androidagent.core.ChatMeta
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

// A newer build may add fields; the ones this build knows still read.
private val metaJson = Json { ignoreUnknownKeys = true }

/**
 * A stored [ChatMeta] payload, read so that one field this build cannot read
 * (an engine from a newer build, a value of the wrong type) loses only that
 * field: each top-level field that decodes on its own is kept, each one that
 * does not reads as its default. Only a payload that is not a JSON object
 * reads as `ChatMeta()`.
 */
internal fun readChatMeta(payload: String): ChatMeta {
    runCatching { return metaJson.decodeFromString<ChatMeta>(payload) }
    val fields = runCatching { metaJson.parseToJsonElement(payload) }.getOrNull() as? JsonObject ?: return ChatMeta()
    val readable = fields.filter { (name, value) ->
        runCatching { metaJson.decodeFromJsonElement<ChatMeta>(JsonObject(mapOf(name to value))) }.isSuccess
    }
    return runCatching { metaJson.decodeFromJsonElement<ChatMeta>(JsonObject(readable)) }.getOrDefault(ChatMeta())
}

// Every known field written, also at its default, so a field set back to its
// default replaces what is saved instead of leaving it.
private val writeJson = Json { encodeDefaults = true }

/**
 * The payload to save when [current] (as read from [saved]) becomes [next].
 * It is [saved] with [next]'s fields laid over it, so what this build does
 * not know stays: a key it has no field for, a key inside an object it has a
 * field for, and a value it could not read. A field the change left alone
 * keeps its saved value as it is. A [saved] that is not a JSON object is
 * replaced.
 */
internal fun mergeChatMeta(saved: String?, current: ChatMeta, next: ChatMeta): String {
    val stored = saved?.let { runCatching { metaJson.parseToJsonElement(it) }.getOrNull() } as? JsonObject ?: JsonObject(emptyMap())
    val before = writeJson.encodeToJsonElement(ChatMeta.serializer(), current).jsonObject
    val after = writeJson.encodeToJsonElement(ChatMeta.serializer(), next).jsonObject
    val merged = stored.toMutableMap()
    after.forEach { (key, value) ->
        if (key in stored && before[key] == value) return@forEach
        merged[key] = overlay(stored[key], value)
    }
    return JsonObject(merged).toString()
}

/** [value] over [saved]: inside objects key by key, so a nested key only [saved] has stays. */
private fun overlay(saved: JsonElement?, value: JsonElement): JsonElement =
    if (saved is JsonObject && value is JsonObject) JsonObject(saved + value.mapValues { (key, inner) -> overlay(saved[key], inner) })
    else value
