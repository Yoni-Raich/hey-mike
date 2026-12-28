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

import android.app.Application
import dev.androidagent.core.EngineKind
import dev.androidagent.core.OnboardingProgress
import dev.androidagent.uilogic.ModelChoice
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
// Keep the JVM TLS provider for the desktop pairing tests in this process.
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [35], application = Application::class, manifest = Config.NONE)
class ChatSettingsTest {
    private val prefs get() = RuntimeEnvironment.getApplication().getSharedPreferences("ui", 0)

    @Test fun oldChoicesLoadAndClearingClaudeLeavesCodexAlone() {
        prefs.edit().putString("model", "one").putString("claudeModel", "two")
            .putString("claudeReasoningEffort", "high").apply()
        val settings = ChatSettings(prefs)
        val choices = settings.readChoices()
        assertEquals("two", choices.of(EngineKind.CLAUDE).model)
        settings.persistChoice(EngineKind.CLAUDE, choices.update(EngineKind.CLAUDE) { ModelChoice() })
        val restored = ChatSettings(prefs).readChoices()
        assertEquals(ModelChoice(), restored.of(EngineKind.CLAUDE))
        assertEquals("one", restored.of(EngineKind.CODEX).model)
    }

    @Test fun withdrawingConsentKeepsWelcomeAndChatSettings() {
        val settings = ChatSettings(prefs)
        settings.session = "chat"
        settings.pins = setOf("chat")
        settings.defaultEngine = EngineKind.CLAUDE
        val accepted = OnboardingProgress(true, 1, 123L, true)
        settings.saveOnboarding(accepted)
        assertEquals(accepted, ChatSettings(prefs).readOnboarding())
        settings.saveOnboarding(OnboardingProgress(welcomed = true))
        val restored = ChatSettings(prefs)
        assertEquals(OnboardingProgress(welcomed = true), restored.readOnboarding())
        assertEquals("chat", restored.session)
        assertEquals(setOf("chat"), restored.pins)
        assertEquals(EngineKind.CLAUDE, restored.defaultEngine)
    }
}
