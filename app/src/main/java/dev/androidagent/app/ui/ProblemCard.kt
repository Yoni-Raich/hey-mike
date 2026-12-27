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

import dev.androidagent.app.ui.theme.MikeShapes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.androidagent.problems.Problem
import dev.androidagent.uilogic.ChatWords

/**
 * The run this chat stands at failed: what failed, what Mike did about it and what to do next. The raw
 * text is one tap away. [onUseAgain] puts the message back into the composer; it never sends by itself,
 * because a step of the failed run may already have happened. A voice message has no words to put back:
 * [onSendAgain] sends the recording once more, only when it is tapped.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProblemCard(problem: Problem, key: String, onUseAgain: (() -> Unit)?, modifier: Modifier = Modifier, onSendAgain: (() -> Unit)? = null) {
    var open by rememberSaveable(key) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    Surface(
        modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = MikeShapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.ErrorOutline, null, Modifier.padding(top = 2.dp).size(20.dp), tint = MaterialTheme.colorScheme.error)
                Text(problem.title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            }
            problem.said?.takeIf { it != problem.title }?.let {
                SelectionContainer { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            Text(problem.done, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(problem.next, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onUseAgain != null) TextButton(onClick = onUseAgain) { Text(ChatWords.USE_AGAIN) }
                if (onSendAgain != null) TextButton(onClick = onSendAgain) { Text(ChatWords.SEND_AGAIN) }
                if (problem.detail.isNotBlank()) TextButton(onClick = { open = !open }) { Text(if (open) ChatWords.HIDE_DETAILS else ChatWords.DETAILS) }
                if (open) TextButton(onClick = { clipboard.setText(AnnotatedString(problem.detail)) }) { Text(ChatWords.COPY_DETAILS) }
            }
            if (open) Detail(problem.detail)
        }
    }
}

/** A failure the chat has moved on from, or a step that failed while its run went on: one line. */
@Composable
internal fun ProblemLine(title: String, detail: String, key: String) {
    var open by rememberSaveable(key) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(enabled = detail.isNotBlank(), onClickLabel = if (open) "Hide details" else "Show details") { open = !open },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (detail.isNotBlank()) Icon(
                if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (open) Detail(detail)
    }
}

@Composable
private fun Detail(text: String) {
    SelectionContainer {
        Text(text, Modifier.padding(bottom = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
