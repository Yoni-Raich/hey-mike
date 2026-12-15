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

import android.content.SharedPreferences
import dev.androidagent.core.EngineKind
import dev.androidagent.core.OnboardingProgress
import dev.androidagent.core.capabilities
import dev.androidagent.uilogic.ChatEngines
import dev.androidagent.uilogic.EngineChoices
import dev.androidagent.uilogic.ModelChoice

internal class ChatSettings(private val preferences: SharedPreferences) {
    var session: String?
        get() = preferences.getString("session", null)
        set(value) { preferences.edit().putString("session", value).apply() }

    var defaultEngine: EngineKind
        get() = ChatEngines.parse(preferences.getString(KEY_DEFAULT_ENGINE, null))
        set(value) { preferences.edit().putString(KEY_DEFAULT_ENGINE, value.name).apply() }

    var pins: Set<String>
        get() = preferences.getStringSet(KEY_PINS, null).orEmpty().toSet()
        set(value) { preferences.edit().putStringSet(KEY_PINS, value).apply() }

    fun readChoices() = EngineChoices()
        .update(EngineKind.CODEX) { ModelChoice(model = preferences.getString(KEY_MODEL, null), effort = preferences.getString(KEY_EFFORT, null)) }
        .update(EngineKind.CLAUDE) { ModelChoice(model = preferences.getString(KEY_CLAUDE_MODEL, null), effort = preferences.getString(KEY_CLAUDE_EFFORT, null)) }

    /** Each engine's pick under its own keys; Codex keeps the keys the assistant panel reads. */
    fun persistChoice(kind: EngineKind, engines: EngineChoices) {
        if (!kind.capabilities.supportsPersistedChoice) return
        val choice = engines.of(kind)
        val (modelKey, effortKey) = if (kind == EngineKind.CLAUDE) KEY_CLAUDE_MODEL to KEY_CLAUDE_EFFORT else KEY_MODEL to KEY_EFFORT
        preferences.edit().apply {
            if (choice.model.isNullOrBlank()) remove(modelKey) else putString(modelKey, choice.model)
            if (choice.effort.isNullOrBlank()) remove(effortKey) else putString(effortKey, choice.effort)
        }.apply()
    }

    // First launch and consent live in the same "ui" preferences as the model
    // choice: on this phone only, never sent anywhere.
    fun readOnboarding() = OnboardingProgress(
        welcomed = preferences.getBoolean(KEY_WELCOMED, false),
        consentVersion = preferences.getInt(KEY_CONSENT_VERSION, 0).takeIf { it > 0 },
        consentAt = preferences.getLong(KEY_CONSENT_AT, 0L).takeIf { it > 0L },
        finished = preferences.getBoolean(KEY_ONBOARDED, false),
    )

    fun saveOnboarding(next: OnboardingProgress) {
        preferences.edit()
            .putBoolean(KEY_WELCOMED, next.welcomed)
            .putInt(KEY_CONSENT_VERSION, next.consentVersion ?: 0)
            .putLong(KEY_CONSENT_AT, next.consentAt ?: 0L)
            .putBoolean(KEY_ONBOARDED, next.finished)
            .apply()
    }
}

private const val KEY_WELCOMED = "onboardingWelcomed"
private const val KEY_CONSENT_VERSION = "consentVersion"
private const val KEY_CONSENT_AT = "consentAt"
private const val KEY_ONBOARDED = "onboardingFinished"
private const val KEY_MODEL = "model"
private const val KEY_EFFORT = "reasoningEffort"
private const val KEY_CLAUDE_MODEL = "claudeModel"
private const val KEY_CLAUDE_EFFORT = "claudeReasoningEffort"
private const val KEY_DEFAULT_ENGINE = "defaultEngine"
private const val KEY_PINS = "pins"
