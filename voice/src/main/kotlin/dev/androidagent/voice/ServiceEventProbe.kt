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

package dev.androidagent.voice

import org.json.JSONObject

/**
 * Experiment (exp/gpt-live-1-2): what the realtime service says about itself
 * on the oai-events data channel, so a test call can tell which model really
 * answered instead of only which one was requested.
 *
 * Keeps only event type names, the first model ID and whether a session
 * object mentions video. Never keeps transcripts, audio or the raw events.
 */
internal class ServiceEventProbe {
    private val types = LinkedHashSet<String>()
    @Volatile private var model: String? = null
    @Volatile private var mentionsVideo = false
    @Volatile private var seen = 0

    @Synchronized
    fun record(text: String) {
        if (seen >= MAX_EVENTS) return
        seen++
        val event = runCatching { JSONObject(text) }.getOrNull() ?: return
        event.optString("type").takeIf { it.isNotBlank() }?.let { if (types.size < MAX_TYPES) types += it }
        val session = event.optJSONObject("session") ?: event.optJSONObject("response")
        val found = session?.optString("model")?.takeIf { it.isNotBlank() }
            ?: event.optString("model").takeIf { it.isNotBlank() }
        if (model == null && found != null) model = found
        if (session != null && session.toString().contains("video", ignoreCase = true)) mentionsVideo = true
    }

    @Synchronized
    fun summary(): String = when {
        seen == 0 -> "no events on oai-events"
        else -> buildString {
            append("service model: ").append(model ?: "not reported")
            if (mentionsVideo) append("; session mentions video")
            append("; events: ").append(types.joinToString(", ").ifEmpty { "unnamed" })
        }
    }

    private companion object {
        const val MAX_EVENTS = 40
        const val MAX_TYPES = 8
    }
}
