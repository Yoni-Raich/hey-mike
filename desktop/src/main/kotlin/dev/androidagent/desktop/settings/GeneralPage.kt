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



package dev.androidagent.desktop.settings

import androidx.compose.runtime.Composable
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.env.NotificationPrefs
import dev.androidagent.desktop.env.ThemeChoice
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeType
import kotlin.math.roundToInt

/**
 * General (DESIGN §4.6, mockup 12-B): preferences only, nothing is sent to the node. Each
 * control writes `AppState.prefs`; the shell saves them half a second later. Start with Windows
 * is only stored (plan 2E acts on it).
 */
@Composable
internal fun GeneralPage(ctx: SettingsContext) {
    val strings = LocalStrings.current
    val s = strings.settings
    val prefs = ctx.ui.prefs

    val languages = listOf(null, Language.ENGLISH, Language.HEBREW)
    SelectLine(
        ctx, s.language, s.languageNote, SettingsTags.language, SettingsTags.languageMenu,
        options = listOf(s.followSystem, ENGLISH_NAME, HEBREW_NAME),
        selected = languages.indexOf(prefs.language),
    ) { i -> ctx.prefs { it.copy(language = languages[i]) } }

    ChoiceLine(s.theme, s.themeNote, SettingsTags.theme, listOf(s.followSystem, s.dark, s.light), prefs.theme.ordinal) { i ->
        ctx.prefs { it.copy(theme = ThemeChoice.entries[i]) }
    }

    val zoom = (prefs.zoom * 100).roundToInt()
    val keys = ctx.ui.keyMap
    SelectLine(
        ctx, s.textSize, s.textSizeNote(keys.chord(Command.ZOOM_IN).text, keys.chord(Command.ZOOM_OUT).text),
        SettingsTags.textSize, SettingsTags.textSizeMenu,
        options = TEXT_SIZES.map { s.percent(it) },
        selected = TEXT_SIZES.indexOf(TEXT_SIZES.minByOrNull { kotlin.math.abs(it - zoom) }),
    ) { i -> ctx.prefs { it.copy(zoom = TEXT_SIZES[i] / 100f) } }

    val sizes = MikeType.messageSizes.toList()
    ChoiceLine(s.messageSize, null, SettingsTags.messageSize, sizes.map { it.toString() }, sizes.indexOf(prefs.messageTextSize)) { i ->
        ctx.prefs { it.copy(messageTextSize = sizes[i]) }
    }

    ChoiceLine(s.closeButton, s.closeButtonNote, SettingsTags.closeButton, listOf(s.keepInTray, strings.core.quit), if (prefs.closeToTray) 0 else 1) { i ->
        ctx.prefs { it.copy(closeToTray = i == 0) }
    }

    ToggleLine(s.startWithWindows, s.startWithWindowsNote, SettingsTags.startWithWindows, prefs.startWithWindows) { on ->
        ctx.prefs { it.copy(startWithWindows = on) }
    }

    PageSection(s.notifications, s.notificationsNote)
    val notes = prefs.notifications
    fun notify(change: (NotificationPrefs) -> NotificationPrefs) = ctx.prefs { it.copy(notifications = change(it.notifications)) }
    ToggleLine(strings.core.needsYou, s.needsYouNote, SettingsTags.notifyNeedsYou, notes.needsYou) { on -> notify { it.copy(needsYou = on) } }
    ToggleLine(s.finished, null, SettingsTags.notifyFinished, notes.finished) { on -> notify { it.copy(finished = on) } }
    ToggleLine(strings.core.failed, null, SettingsTags.notifyFailed, notes.failed) { on -> notify { it.copy(failed = on) } }
}
