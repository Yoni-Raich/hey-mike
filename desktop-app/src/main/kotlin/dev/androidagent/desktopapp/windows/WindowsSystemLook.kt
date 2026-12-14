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
package dev.androidagent.desktopapp.windows

import dev.androidagent.desktop.env.SystemLook
import dev.androidagent.desktop.text.Language
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * How Windows is set up to look (facts §7), read at construction and then every [pollMillis] on [scope]: the app
 * theme, the taskbar theme, the text scale and "Animation effects". The display language is read once. A read that
 * throws keeps the last value (at construction: light, scale 1, motion on, a dark taskbar, English).
 *
 * The polls run one after another on [scope], so only that coroutine writes the flows after construction. The reads
 * are short blocking registry calls; give a scope off the UI thread when that matters.
 */
class WindowsSystemLook(
    private val registry: UserRegistry,
    scope: CoroutineScope,
    private val animationsOn: () -> Boolean = WinApi::clientAreaAnimation,
    private val uiLanguageId: () -> Int = WinApi::userDefaultUiLanguage,
    private val pollMillis: Long = 2_000,
) : SystemLook {
    private val darkFlow = MutableStateFlow(false)
    private val textScaleFlow = MutableStateFlow(1f)
    private val reducedMotionFlow = MutableStateFlow(false)
    private val lightTaskbarFlow = MutableStateFlow(false)

    override val dark: StateFlow<Boolean> = darkFlow.asStateFlow()
    override val textScale: StateFlow<Float> = textScaleFlow.asStateFlow()
    override val reducedMotion: StateFlow<Boolean> = reducedMotionFlow.asStateFlow()

    /** The taskbar is light (SystemUsesLightTheme = 1): the tray icon is drawn dark. */
    val lightTaskbar: StateFlow<Boolean> = lightTaskbarFlow.asStateFlow()

    override val language: Language = keep(Language.ENGLISH) {
        if (uiLanguageId() and 0x3FF == HEBREW_PRIMARY) Language.HEBREW else Language.ENGLISH
    }

    init {
        refresh()
    }

    private val polling = scope.launch {
        while (true) {
            delay(pollMillis)
            refresh()
        }
    }

    /** Stops the polling; the flows keep their last values. */
    fun close() {
        polling.cancel()
    }

    private fun refresh() {
        darkFlow.value = keep(darkFlow.value) { registry.readInt(THEMES, "AppsUseLightTheme") == 0 }
        lightTaskbarFlow.value = keep(lightTaskbarFlow.value) { registry.readInt(THEMES, "SystemUsesLightTheme") == 1 }
        textScaleFlow.value = keep(textScaleFlow.value) {
            val percent = registry.readInt(ACCESSIBILITY, "TextScaleFactor") ?: 100
            (percent / 100f).coerceIn(1f, 2.25f)
        }
        reducedMotionFlow.value = keep(reducedMotionFlow.value) { !animationsOn() }
    }

    /** [read], or [last] when it throws (a cancellation still cancels). */
    private inline fun <T> keep(last: T, read: () -> T): T = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        last
    }

    private companion object {
        const val THEMES = "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize"
        const val ACCESSIBILITY = "Software\\Microsoft\\Accessibility"
        const val HEBREW_PRIMARY = 0x0D
    }
}
