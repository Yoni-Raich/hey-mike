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

import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule

/**
 * Reads an unknown kind of the sealed types of the state, of [UiRequest], of [QueryResult] and
 * of [IntentResult] as their `Unrecognized`. Unknown fields of that kind are skipped.
 */
private val contractModule = SerializersModule {
    polymorphicDefaultDeserializer(SignIn::class) { SignIn.Unrecognized.serializer() }
    polymorphicDefaultDeserializer(UiRequest::class) { UiRequest.Unrecognized.serializer() }
    polymorphicDefaultDeserializer(QueryResult::class) { QueryResult.Unrecognized.serializer() }
    polymorphicDefaultDeserializer(IntentResult::class) { IntentResult.Unrecognized.serializer() }
}

/**
 * The JSON of the contract: unknown fields are ignored, defaults are left out, and an unknown
 * value of an enum or of a sealed type in the state reads as its `UNKNOWN` or `Unrecognized`.
 *
 * The rules of the wire, so that two versions of the app can read each other:
 * - a field's type never changes;
 * - a new field always has a default;
 * - a default never changes once shipped;
 * - a new enum value is added before `UNKNOWN`;
 * - a sealed type that is part of the state, or of an answer, has an `Unrecognized`;
 * - a check in an `init` block is part of the wire: once shipped it never becomes looser or
 *   stricter, because it runs while a state is read (`FileRef`'s shape check does).
 *
 * Several unknown names of an enum all read as its one `UNKNOWN`, so in a set or as a map key
 * they collapse into one entry; a reader ignores an `UNKNOWN` entry. An enum entry never gets a
 * `@SerialName`: its name is the wire value.
 */
val ContractJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    serializersModule = contractModule
}
