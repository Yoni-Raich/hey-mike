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

package dev.androidagent.desktopapp.shell

import dev.androidagent.desktop.env.Notification
import dev.androidagent.desktop.env.Notifier
import dev.androidagent.desktop.env.Platform
import dev.androidagent.desktop.env.SystemLook
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.env.UiPrefsStore
import dev.androidagent.desktop.text.Language
import java.util.Collections
import kotlinx.coroutines.flow.MutableStateFlow

/** The shell tests' own fakes of `:desktop`'s seams (that module's test fakes are not visible here). */
class ShellPlatform : Platform {
    val shown: MutableList<String> = Collections.synchronizedList(mutableListOf())
    override suspend fun pickFolder(start: String?): String? = null
    override suspend fun pickFiles(): List<String> = emptyList()
    override fun showInFolder(path: String) {
        shown += path
    }
    override fun openLink(url: String): Boolean = false
    override fun copyText(text: String) = Unit
}

class ShellLook(dark: Boolean = true, override val language: Language = Language.ENGLISH) : SystemLook {
    override val dark = MutableStateFlow(dark)
    override val textScale = MutableStateFlow(1f)
    override val reducedMotion = MutableStateFlow(true)
}

class ShellNotifier : Notifier {
    val shown: MutableList<Notification> = Collections.synchronizedList(mutableListOf())
    override fun show(note: Notification) {
        shown += note
    }
    override fun clear(chatId: String) = Unit
}

/** Preferences in memory; each save is also told to [onSave]. */
class ShellPrefs(@Volatile var prefs: UiPrefs = UiPrefs(), private val onSave: () -> Unit = {}) : UiPrefsStore {
    override fun load(): UiPrefs = prefs
    override fun save(prefs: UiPrefs) {
        this.prefs = prefs
        onSave()
    }
}
