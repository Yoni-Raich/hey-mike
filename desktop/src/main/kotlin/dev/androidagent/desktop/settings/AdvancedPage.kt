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

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.ToastModel
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.problems.ProblemEntry
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Advanced (DESIGN §4.6, plan 2E), after About: what the product around the UI does for it
 * (`AppEnvironment.control`).
 *
 * - Logs: where the logs are, left to right, and `Open folder`; `—` and no button when there are none.
 * - Diagnostics file: `Make the file` writes the bundle; a toast with where it was saved and
 *   `Show in folder`, or the failure under the button.
 * - Problems: the newest ones in words, `Copy report` and `Clear the list`.
 * - First-run steps: `Show again` opens first run at its first step. The consent stays as it is:
 *   nothing is sent; first run's consent step shows the terms again with `I agree`.
 */
@Composable
internal fun AdvancedPage(ctx: SettingsContext) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.settings
    val control = ctx.env.control
    val scope = rememberCoroutineScope()
    var writing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    SettingCard {
        Text(s.logsTitle, style = MikeType.listTitle, color = colors.text)
        val logs = control.logsFolder
        // A path reads left to right in either language (DESIGN §5.10).
        Label(logs?.let { Bidi.ltr(it) } ?: "—", MikeType.code, colors.text2, Modifier.testTag(SettingsTags.logsPath), maxLines = 3)
        if (logs != null) {
            SecondaryButton(s.openFolder, { control.openLogsFolder() }, Modifier.testTag(SettingsTags.openLogs), icon = MikeIcons.folder, small = true)
        }
    }

    SettingCard {
        Text(s.diagnosticsTitle, style = MikeType.listTitle, color = colors.text)
        Text(s.diagnosticsNote, style = MikeType.note, color = colors.text3)
        SecondaryButton(
            s.makeDiagnostics,
            {
                writing = true
                failed = false
                scope.launch {
                    val path = try {
                        control.writeDiagnostics()
                    } finally {
                        writing = false
                    }
                    if (path == null) {
                        failed = true
                    } else {
                        ctx.ui.toast(ToastModel(ctx.id(), s.diagnosticsSaved(path), s.showInFolder) { ctx.env.platform.showInFolder(path) })
                    }
                }
            },
            Modifier.testTag(SettingsTags.makeDiagnostics),
            enabled = !writing,
            icon = MikeIcons.file,
            small = true,
        )
        if (failed) Label(s.diagnosticsFailed, MikeType.caption, colors.failed, Modifier.testTag(SettingsTags.diagnosticsFailed), maxLines = 3)
    }

    ProblemsCard(ctx)

    SettingCard {
        Text(s.firstRunSteps, style = MikeType.listTitle, color = colors.text)
        SecondaryButton(
            s.showAgain,
            {
                ctx.model.openSelect = null
                ctx.ui.screen = Screen.FirstRun()
            },
            Modifier.testTag(SettingsTags.showFirstRun),
            small = true,
        )
    }
}

/** How many problems the page lists; the report holds them all. */
private const val PROBLEMS_SHOWN = 8

@Composable
private fun ProblemsCard(ctx: SettingsContext) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val copied = LocalStrings.current.core.copied
    val control = ctx.env.control
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf(emptyList<ProblemEntry>()) }
    LaunchedEffect(version) { entries = withContext(Dispatchers.IO) { control.problems() } }
    val time = remember { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT) }

    SettingCard(Modifier.testTag(SettingsTags.problems)) {
        Text(s.problemsTitle, style = MikeType.listTitle, color = colors.text)
        Text(s.problemsNote, style = MikeType.note, color = colors.text3)
        if (entries.isEmpty()) Text(s.noProblems, style = MikeType.body, color = colors.text2)
        for (entry in entries.take(PROBLEMS_SHOWN)) {
            val problem = entry.problem
            val at = time.format(Instant.ofEpochMilli(entry.at).atZone(ctx.env.zone))
            Label(problem.title, MikeType.body, colors.text, maxLines = 2)
            Label(
                listOfNotNull(at, entry.engine, s.problemTimes(entry.times).takeIf { entry.times > 1 }).joinToString(" · ") + "\n" + problem.next,
                MikeType.note, colors.text3, maxLines = 4,
            )
        }
        if (entries.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            SecondaryButton(
                s.copyReport,
                { scope.launch { ctx.env.platform.copyText(withContext(Dispatchers.IO) { control.problemReport() }); ctx.ui.toast(ToastModel(ctx.id(), copied)) } },
                Modifier.testTag(SettingsTags.copyReport), icon = MikeIcons.copy, small = true,
            )
            SecondaryButton(
                s.clearProblems,
                { scope.launch { withContext(Dispatchers.IO) { control.clearProblems() }; version++ } },
                Modifier.testTag(SettingsTags.clearProblems), small = true,
            )
        }
    }
}
