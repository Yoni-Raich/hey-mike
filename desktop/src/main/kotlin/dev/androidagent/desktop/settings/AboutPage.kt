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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.CheckForUpdate
import dev.androidagent.node.DownloadUpdate
import dev.androidagent.node.InstallUpdate
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.overlays.RestartToUpdateDialog
import dev.androidagent.node.Intent
import dev.androidagent.node.UpdatePhase
import kotlin.math.roundToInt

/** The file that holds the full licence texts (DESIGN §4.6). */
internal const val NOTICES_FILE = "THIRD_PARTY_NOTICES"

/** A third-party part and its licence: names, not translated (data, like a key cap). */
internal class Notice(val name: String, val licence: String)

/** The bundled fonts (ruling 10, DESIGN §10.2). */
internal val fontNotices = listOf(
    Notice("Heebo", "SIL Open Font License 1.1"),
    Notice("JetBrains Mono", "SIL Open Font License 1.1"),
)

/** The libraries of `desktop/build.gradle.kts`. */
internal val libraryNotices = listOf(
    Notice("Compose Multiplatform", "Apache License 2.0"),
    Notice("Material Icons Extended", "Apache License 2.0"),
    Notice("JetBrains Markdown", "Apache License 2.0"),
    Notice("Kotlin", "Apache License 2.0"),
    Notice("kotlinx.coroutines", "Apache License 2.0"),
    Notice("kotlinx.serialization", "Apache License 2.0"),
    Notice("Skiko", "Apache License 2.0"),
)

/**
 * About and updates (DESIGN §4.6, §8): the version, the update state in each phase with its one
 * button (`Check for updates`, `Download`, `Restart to update`, `Try again`), and the
 * third-party notices. An unknown phase shows the version only.
 */
@Composable
internal fun AboutPage(ctx: SettingsContext) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.settings
    SettingCard {
        Text(s.version, style = MikeType.caption, color = colors.text3)
        Label("${strings.core.appName} ${ctx.info.appVersion}", MikeType.title, colors.text, Modifier.testTag(SettingsTags.appVersion))
        UpdateState(ctx)
    }
    PageSection(s.notices, s.noticesNote(NOTICES_FILE))
    Column(Modifier.fillMaxWidth().testTag(SettingsTags.notices)) {
        Text(s.fonts, style = MikeType.caption, color = colors.text3, modifier = Modifier.padding(top = MikeDimens.space8, bottom = MikeDimens.space4))
        for (notice in fontNotices) NoticeRow(notice)
        Text(s.libraries, style = MikeType.caption, color = colors.text3, modifier = Modifier.padding(top = MikeDimens.space12, bottom = MikeDimens.space4))
        for (notice in libraryNotices) NoticeRow(notice)
    }
}

@Composable
private fun UpdateState(ctx: SettingsContext) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val update = ctx.node.update
    val version = update.version
    val percent = update.progress?.let { (it * 100).roundToInt().coerceIn(0, 100) }
    val status: String
    val action: Pair<String, () -> Intent>?
    when (update.phase) {
        UpdatePhase.IDLE -> { status = s.updateIdle; action = s.checkForUpdates to { CheckForUpdate(ctx.id()) } }
        UpdatePhase.CHECKING -> { status = s.updateChecking; action = null }
        UpdatePhase.AVAILABLE -> { status = version?.let(s::updateAvailable) ?: s.updateAvailableAny; action = s.download to { DownloadUpdate(ctx.id()) } }
        UpdatePhase.DOWNLOADING -> {
            status = if (version != null && percent != null) s.downloading(version, percent) else s.downloadingAny
            action = null
        }
        UpdatePhase.READY -> { status = version?.let(s::updateReady) ?: s.updateReadyAny; action = s.restartToUpdate to { InstallUpdate(ctx.id()) } }
        UpdatePhase.FAILED -> { status = s.updateFailed; action = s.tryAgain to { CheckForUpdate(ctx.id()) } }
        UpdatePhase.UNKNOWN -> return
    }
    Column(Modifier.fillMaxWidth().padding(top = MikeDimens.space8), verticalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
        Label(status, MikeType.body, if (update.phase == UpdatePhase.FAILED) colors.failed else colors.text, Modifier.testTag(SettingsTags.updateStatus), maxLines = 2)
        if (update.phase == UpdatePhase.FAILED) update.message?.let { NodeMessage(it, SettingsTags.refusal(SettingsTags.updateStatus)) }
        if (update.phase == UpdatePhase.DOWNLOADING) Meter((percent ?: 0) / 100f, colors.accent)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            if (action != null) {
                val (text, intent) = action
                val onClick = {
                    if (update.phase == UpdatePhase.READY && ctx.node.chats.any { it.inProgress }) {
                        // While chats work, the one restart dialog asks first, as the update pill does (task W, A9).
                        ctx.ui.open(Surface.Dialog(RestartToUpdateDialog))
                    } else {
                        ctx.send(SettingsTags.updateAction, intent())
                    }
                }
                if (update.phase == UpdatePhase.IDLE) {
                    SecondaryButton(text, onClick, Modifier.testTag(SettingsTags.updateAction), icon = MikeIcons.refresh, small = true)
                } else {
                    PrimaryButton(text, onClick, Modifier.testTag(SettingsTags.updateAction), icon = if (update.phase == UpdatePhase.AVAILABLE) MikeIcons.download else null, small = true)
                }
            }
            val notes = update.notesUrl
            if (notes != null && (update.phase == UpdatePhase.AVAILABLE || update.phase == UpdatePhase.READY)) {
                QuietButton(s.releaseNotes, { ctx.env.platform.openLink(notes) }, Modifier.testTag(SettingsTags.releaseNotes), icon = MikeIcons.openExternal, small = true)
            }
        }
        RefusalLine(ctx, SettingsTags.updateAction)
    }
}

@Composable
private fun NoticeRow(notice: Notice) {
    val colors = LocalMikeColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = MikeDimens.space4), horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12)) {
        Text(Bidi.ltr(notice.name, LocalStrings.current.language), style = MikeType.body, color = colors.text, modifier = Modifier.weight(1f))
        Text(Bidi.ltr(notice.licence, LocalStrings.current.language), style = MikeType.caption, color = colors.text3)
    }
}
