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

import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeShapes
import dev.androidagent.app.ui.theme.MikeType
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.androidagent.uilogic.FileKind
import dev.androidagent.uilogic.displayName
import dev.androidagent.uilogic.isAgentFile
import dev.androidagent.uilogic.kindOf

// The chat folder's files, as a sheet: what the user attached and what the
// agent saved come first, newest on top; the instructions and app cards the
// app plants in every folder wait folded at the bottom. A tap opens a file in
// another app and the share button hands it on.

internal data class FileEntry(val item: WorkspaceFileItem, val name: String, val folder: String, val kind: FileKind)

internal data class WorkspaceListing(val yours: List<FileEntry>, val agent: List<FileEntry>)

internal fun workspaceListing(items: List<WorkspaceFileItem>): WorkspaceListing {
    val entries = items.filterNot { it.isDirectory }.map { item ->
        val path = item.path.replace('\\', '/')
        val file = path.substringAfterLast('/')
        FileEntry(item, displayName(file), path.substringBeforeLast('/', ""), kindOf(file))
    }
    val (agent, yours) = entries.partition { isAgentFile(it.item.path) }
    return WorkspaceListing(
        yours = yours.sortedByDescending { it.item.modifiedAt ?: 0L },
        agent = agent.sortedBy { it.item.path.lowercase() },
    )
}

private val FilesSheetFill = MikeColors.surface
private val FilesMuted = MikeColors.text3
private val AgentTileFill = MikeColors.raised
private val AgentTileInk = MikeColors.text2

private fun FileKind.icon(): ImageVector = when (this) {
    FileKind.IMAGE -> Icons.Outlined.Image
    FileKind.PDF -> Icons.Outlined.PictureAsPdf
    FileKind.TEXT -> Icons.Outlined.Description
    FileKind.AUDIO -> Icons.Outlined.AudioFile
    FileKind.VIDEO -> Icons.Outlined.VideoFile
    FileKind.ARCHIVE -> Icons.Outlined.FolderZip
    FileKind.OTHER -> Icons.AutoMirrored.Outlined.InsertDriveFile
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkspaceFilesSheet(state: AgentUiState, actions: AgentUiActions) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listing = remember(state.workspaceFiles) { workspaceListing(state.workspaceFiles) }
    val now = remember(state.workspaceFiles) { System.currentTimeMillis() }
    var showAgent by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = actions.onCloseWorkspaceFiles, sheetState = sheet, containerColor = FilesSheetFill) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Files", style = MikeType.titleLg, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                    Text("Everything in this chat's folder", style = MikeType.body, color = FilesMuted)
                }
                if (state.isLoadingWorkspace) {
                    CircularProgressIndicator(modifier = Modifier.padding(14.dp).size(20.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = actions.onOpenWorkspaceFiles) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Refresh files", tint = FilesMuted)
                    }
                }
            }
            state.workspaceError?.let { message ->
                Text(message, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MikeType.body, color = MaterialTheme.colorScheme.error)
            }
            if (!state.isLoadingWorkspace && state.workspaceError == null && listing.yours.isEmpty()) {
                Text(
                    "No files yet. What you attach and what the agent saves in this chat shows up here.",
                    Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                    style = MikeType.body,
                    color = FilesMuted,
                )
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
                items(listing.yours, key = { it.item.path }) { entry -> FileRow(entry, now, actions) }
                if (listing.agent.isNotEmpty()) {
                    item(key = "agent-files") { AgentFilesToggle(listing.agent.size, showAgent) { showAgent = !showAgent } }
                    if (showAgent) items(listing.agent, key = { "agent:${it.item.path}" }) { entry -> FileRow(entry, now, actions) }
                }
            }
        }
    }
}

@Composable
private fun FileRow(entry: FileEntry, now: Long, actions: AgentUiActions) {
    val details = listOfNotNull(
        entry.folder.ifBlank { null },
        entry.item.sizeBytes?.let(::formatBytes),
        entry.item.modifiedAt?.takeIf { it > 0L }?.let {
            DateUtils.getRelativeTimeSpanString(it, now, DateUtils.MINUTE_IN_MILLIS).toString()
        },
    ).joinToString(" · ")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable { actions.onOpenWorkspaceFile(entry.item) }
            .padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(40.dp).background(AgentTileFill, MikeShapes.medium),
            contentAlignment = Alignment.Center,
        ) {
            Icon(entry.kind.icon(), contentDescription = null, modifier = Modifier.size(20.dp), tint = AgentTileInk)
        }
        Column(Modifier.weight(1f)) {
            Text(entry.name, style = MikeType.bodyLg, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (details.isNotEmpty()) {
                Text(details, style = MikeType.caption, color = FilesMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(onClick = { actions.onShareWorkspaceFile(entry.item) }) {
            Icon(Icons.Outlined.Share, contentDescription = "Share ${entry.name}", modifier = Modifier.size(20.dp), tint = FilesMuted)
        }
    }
}

@Composable
private fun AgentFilesToggle(count: Int, open: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).background(AgentTileFill, MikeShapes.medium), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Folder, contentDescription = null, modifier = Modifier.size(20.dp), tint = AgentTileInk)
        }
        Column(Modifier.weight(1f)) {
            Text("Agent files · $count", style = MikeType.bodyLg, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "Instructions, app cards and preferences the agent reads",
                style = MikeType.caption,
                color = FilesMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            Icons.Outlined.ExpandMore,
            contentDescription = if (open) "Hide agent files" else "Show agent files",
            tint = FilesMuted,
            modifier = Modifier.rotate(if (open) 180f else 0f),
        )
    }
}
