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

package dev.androidagent.app

import android.content.Context

/**
 * Experiment (exp/gpt-live-1-2), dev builds only: ask Codex realtime for a
 * newer voice model and offer the back camera with the call.
 *
 * Codex 0.177.3 to 0.180.0-alpha.8 default WebRTC (v3) voice to
 * `gpt-live-1.1-codex` and accept a `model` override on
 * `thread/realtime/start`. Whether the ChatGPT backend accepts the newer
 * IDs, or a video track in the offer, is what this experiment finds out.
 */
object VoiceExperiment {
    /** Model choices shown in Settings. An empty ID means Codex picks. */
    val models: List<Pair<String, String>> = listOf(
        "" to "Codex default (gpt-live-1.1-codex)",
        "gpt-live-1.2-codex" to "gpt-live-1.2-codex",
        "gpt-live-1.2" to "gpt-live-1.2",
    )

    private const val PREFS = "voice_experiment"
    private const val KEY_MODEL = "model"
    private const val KEY_CAMERA = "camera"

    val enabled: Boolean get() = BuildConfig.FLAVOR == "dev"

    fun model(context: Context): String? =
        if (!enabled) null else prefs(context).getString(KEY_MODEL, "")?.takeIf { it.isNotBlank() }

    fun setModel(context: Context, id: String) = prefs(context).edit().putString(KEY_MODEL, id).apply()

    fun camera(context: Context): Boolean = enabled && prefs(context).getBoolean(KEY_CAMERA, false)

    fun setCamera(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_CAMERA, on).apply()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
