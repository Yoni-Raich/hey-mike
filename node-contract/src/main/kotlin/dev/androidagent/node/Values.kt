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

package dev.androidagent.node

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * The serializer of a contract enum: it writes the value's name and reads a name it does not
 * know as [fallback], so a value added by a newer node never makes a state unreadable. As a
 * string it works for a field, a list or set element and a map key.
 */
abstract class LenientEnumSerializer<E : Enum<E>>(
    serialName: String,
    entries: List<E>,
    private val fallback: E,
) : KSerializer<E> {
    private val byName: Map<String, E> = entries.associateBy { it.name }

    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor(serialName, PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: E) = encoder.encodeString(value.name)

    override fun deserialize(decoder: Decoder): E = byName[decoder.decodeString()] ?: fallback
}

/** An engine a chat can run on. */
@Serializable(with = EngineSerializer::class)
enum class Engine {
    CODEX,
    CLAUDE,
    ANTIGRAVITY,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object EngineSerializer : LenientEnumSerializer<Engine>("dev.androidagent.node.Engine", Engine.entries, Engine.UNKNOWN)

/** A reasoning effort a model offers. [value] is what a pick names. */
@Serializable
data class EffortOption(val value: String, val description: String = "")

/** A model, as the engine's catalog gives it. Null [defaultEffort] leaves the choice to the engine. */
@Serializable
data class ModelView(
    val id: String,
    val engine: Engine,
    val displayName: String = id,
    val efforts: List<EffortOption> = emptyList(),
    val defaultEffort: String? = null,
    val description: String = "",
)
