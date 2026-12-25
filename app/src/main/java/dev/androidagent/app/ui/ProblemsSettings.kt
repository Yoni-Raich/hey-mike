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

package dev.androidagent.app.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.androidagent.app.AgentApplication
import dev.androidagent.app.BuildConfig
import dev.androidagent.problems.ProblemEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What went wrong lately, in words, with a report the user can copy or share. Nothing is sent by itself. */
@Composable
internal fun ColumnScope.ProblemsSettings(onShare: (String) -> Unit) {
    val log = (LocalContext.current.applicationContext as AgentApplication).problems
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf<List<ProblemEntry>?>(null) }
    LaunchedEffect(version) { entries = withContext(Dispatchers.IO) { log.entries() } }
    fun withReport(use: (String) -> Unit) {
        scope.launch { use(withContext(Dispatchers.IO) { log.report(aboutThisPhone()) }) }
    }

    Explanation("What went wrong in Mike lately. The list stays on this phone.")
    val shown = entries
    when {
        shown == null -> CircularProgressIndicator()
        shown.isEmpty() -> Text("No problems recorded", fontWeight = FontWeight.Medium)
        else -> {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { withReport(onShare) }) { Text("Share report") }
                OutlinedButton(onClick = { withReport { clipboard.setText(AnnotatedString(it)) } }) { Text("Copy report") }
            }
            Explanation("The report holds times, versions, kinds of errors and places in Mike's code. It holds no chat text, file names or sign-ins.")
            shown.forEach { entry ->
                val at = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.ENGLISH).format(Date(entry.at))
                ProblemLine(
                    title = entry.problem.title + (if (entry.times > 1) " (${entry.times} times)" else "") + "\n" + at,
                    detail = listOf(entry.problem.done + " " + entry.problem.next, entry.detail).filter { it.isNotBlank() }.joinToString("\n\n"),
                    key = entry.id,
                )
            }
            TextButton(onClick = { scope.launch { withContext(Dispatchers.IO) { log.clear() }; version++ } }) {
                Text("Clear the list", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private fun aboutThisPhone(): List<String> = listOf(
    "Mike ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
    "Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT}",
    "${Build.MANUFACTURER} ${Build.MODEL}, ${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}",
)
