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


package dev.androidagent.desktop.side

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.components.FieldIcon
import dev.androidagent.desktop.components.LazyScrollArea
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.control
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatState
import dev.androidagent.node.FileChange
import dev.androidagent.node.FileEntry
import dev.androidagent.node.FileRoot
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult

/**
 * One row of the Files tab's tree: an entry at [path] (relative to the chat's root), its last
 * segment as [name], [depth] folders deep. A folder the listing only implies (it holds a listed
 * entry but is not listed itself) has no [entry]. [change] is how this chat changed the file.
 */
data class TreeRow(
    val path: String,
    val name: String,
    val depth: Int,
    val isDirectory: Boolean,
    val change: FileChange?,
    val entry: FileEntry?,
)

/**
 * The tree of [entries] (pure): each folder followed by what it holds, one level deeper; in each
 * folder the folders first, then the files, each group by name without regard to case. A
 * non-blank [filter] keeps the files whose name holds it (without regard to case) and the folders
 * on their way; a folder with no such file goes.
 */
fun fileTree(entries: List<FileEntry>, filter: String): List<TreeRow> {
    class Node(val path: String, val name: String, var directory: Boolean) {
        var entry: FileEntry? = null
        val children = LinkedHashMap<String, Node>()
    }
    val root = Node("", "", directory = true)
    for (entry in entries) {
        val parts = entry.ref.path.split('/')
        var at = root
        parts.forEachIndexed { i, part ->
            val last = i == parts.lastIndex
            val child = at.children.getOrPut(part) { Node(parts.subList(0, i + 1).joinToString("/"), part, directory = !last) }
            if (last) {
                child.entry = entry
                if (entry.isDirectory) child.directory = true
            } else {
                child.directory = true
            }
            at = child
        }
    }
    val needle = filter.trim().lowercase()
    fun keeps(node: Node): Boolean =
        if (node.directory) node.children.values.any(::keeps) else needle in node.name.lowercase()
    val rows = mutableListOf<TreeRow>()
    fun walk(node: Node, depth: Int) {
        val order = node.children.values.sortedWith(compareBy<Node>({ !it.directory }, { it.name.lowercase() }, { it.name }))
        for (child in order) {
            if (needle.isNotEmpty() && !keeps(child)) continue
            rows += TreeRow(child.path, child.name, depth, child.directory, child.entry?.change, child.entry)
            if (child.directory) walk(child, depth + 1)
        }
    }
    walk(root, 0)
    return rows
}

/** The mark of a change (DESIGN §4.3): `A`, `M`, `D`; none for a change no build knows, or none at all. */
fun changeMark(change: FileChange?): String? = when (change) {
    FileChange.ADDED -> "A"
    FileChange.MODIFIED -> "M"
    FileChange.DELETED -> "D"
    FileChange.UNKNOWN, null -> null
}

private fun markColor(change: FileChange?, colors: MikeColors): Color = when (change) {
    FileChange.ADDED -> colors.done
    FileChange.MODIFIED -> colors.working
    FileChange.DELETED -> colors.failed
    FileChange.UNKNOWN, null -> colors.text3
}

/** How deep the listing goes, and how many folders it asks for at most. */
private const val MAX_DEPTH = 8
private const val MAX_FOLDERS = 200

/**
 * Every entry of the chat's [root] and its sub-folders, one `Query.Files` per folder, breadth
 * first, at most [MAX_FOLDERS] folders and [MAX_DEPTH] deep (the rest makes the result
 * `truncated`). A failure of the root is the answer; a sub-folder that fails is left out.
 */
internal suspend fun listFiles(client: NodeClient, chatId: String, root: FileRoot): FilesResult {
    val all = LinkedHashMap<String, FileEntry>()
    var truncated = false
    val folders = ArrayDeque(listOf("" to 0))
    var asked = 0
    while (folders.isNotEmpty()) {
        val (folder, depth) = folders.removeFirst()
        val query = runCatching { Query.Files(chatId, root, folder) }.getOrNull() ?: continue
        asked++
        when (val answer = client.ask(query)) {
            is QueryResult.Files -> {
                truncated = truncated || answer.truncated
                for (entry in answer.entries) {
                    all[entry.ref.path] = entry
                    if (!entry.isDirectory) continue
                    if (depth < MAX_DEPTH && asked + folders.size < MAX_FOLDERS) folders += entry.ref.path to depth + 1 else truncated = true
                }
            }
            is QueryResult.Failed -> if (folder.isEmpty()) return FilesResult.Failed(answer.message)
            else -> if (folder.isEmpty()) return FilesResult.Failed(null)
        }
    }
    return FilesResult.Listed(all.values.toList(), truncated)
}

/**
 * The Files tab (DESIGN §4.3): the chat's folder (the project folder of a project chat, the chat's
 * own for a general chat) as a tree with the change marks, a filter field and a count. It asks
 * the node when it opens and again when the chat's run ends, never on other changes. A click on a
 * file shows it in its folder when the node is this computer. Empty: `No files changed`; a failed
 * listing: one line and `Try again`.
 */
@Composable
internal fun FilesTab(chat: ChatState?, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    val colors = LocalMikeColors.current
    if (chat == null) {
        EmptyNote(strings.side.noFilesChanged, modifier, tag = SideTags.files)
        return
    }
    val chatId = chat.chatId
    val model = remember(chatId) { ui.sideScreen.filesOf(chatId) }
    val root = if (chat.summary?.folder != null) FileRoot.PROJECT else FileRoot.CHAT
    LaunchedEffect(chatId, root, model.asks) {
        model.loading = true
        model.result = listFiles(client, chatId, root)
        model.loading = false
    }
    // The end of a run changes files: ask again then, and only then.
    val active = chat.run.active
    var wasActive by remember(chatId) { mutableStateOf(active) }
    LaunchedEffect(chatId, active) {
        if (wasActive && !active) model.asks++
        wasActive = active
    }

    Column(modifier.testTag(SideTags.files)) {
        MikeTextField(
            model.filter,
            { model.filter = it },
            placeholder = strings.side.filterFiles,
            modifier = Modifier
                .testTag(SideTags.filesFilter)
                .fillMaxWidth()
                .padding(start = MikeDimens.space12, end = MikeDimens.space12, top = MikeDimens.space12, bottom = MikeDimens.space8),
            leading = { FieldIcon(MikeIcons.search) },
        )
        when (val result = model.result) {
            null -> EmptyNote(strings.side.readingFiles)
            is FilesResult.Failed -> EmptyNote(result.message ?: strings.side.filesFailed) {
                SecondaryButton(
                    strings.side.tryAgain, { model.asks++ }, Modifier.testTag(SideTags.filesRetry),
                    icon = MikeIcons.refresh, small = true,
                )
            }
            is FilesResult.Listed -> {
                val filter = model.filter.text
                val rows = remember(result.entries, filter) { fileTree(result.entries, filter) }
                val total = result.entries.count { !it.isDirectory }
                if (total == 0) {
                    EmptyNote(strings.side.noFilesChanged)
                    return@Column
                }
                val changed = result.entries.count { changeMark(it.change) != null }
                Row(
                    Modifier.testTag(SideTags.filesCount).fillMaxWidth().padding(horizontal = MikeDimens.space16).padding(bottom = MikeDimens.space4),
                    horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
                ) {
                    val shown = rows.count { !it.isDirectory }
                    Text(if (filter.isBlank()) strings.side.files(total) else strings.side.filesOf(shown, total), style = MikeType.caption, color = colors.text3)
                    if (changed > 0) Text("·", style = MikeType.caption, color = colors.text3)
                    if (changed > 0) Text(strings.side.changed(changed), style = MikeType.caption, color = colors.text3)
                }
                if (result.truncated) {
                    Text(
                        strings.side.someFilesNotListed,
                        Modifier.padding(horizontal = MikeDimens.space16).padding(bottom = MikeDimens.space4),
                        style = MikeType.caption,
                        color = colors.text3,
                    )
                }
                if (rows.isEmpty()) {
                    EmptyNote(strings.side.noFileMatches)
                } else {
                    LazyScrollArea(
                        Modifier.weight(1f),
                        contentPadding = PaddingValues(start = MikeDimens.space8, end = MikeDimens.space8, bottom = MikeDimens.space12),
                    ) {
                        items(rows, key = { it.path }) { row -> FileRow(row, client, env) }
                    }
                }
            }
        }
    }
}

/**
 * A row of the tree: 28 high, 16 deeper per level, the folder or file icon, the name shortened in
 * the middle, and the change mark at the end edge in its colour (`A` done, `M` working, `D`
 * failed). A deleted file's name is struck through. A file that is on this computer shows in its
 * folder on a click.
 */
@Composable
private fun FileRow(row: TreeRow, client: NodeClient, env: AppEnvironment) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val shape = RoundedCornerShape(MikeDimens.radius8)
    val source = remember { MutableInteractionSource() }
    val wash by washColor(source, base = Color.Transparent)
    val deleted = row.change == FileChange.DELETED
    val local = remember(row.entry) { row.entry?.takeIf { !row.isDirectory && !deleted }?.let { client.localFile(it.ref) } }
    val mark = changeMark(row.change)
    Row(
        Modifier
            .testTag(SideTags.fileRow(row.path))
            .fillMaxWidth()
            .height(MikeDimens.buttonSmall)
            .then(
                if (local != null) {
                    Modifier.control(
                        shape, enabled = true,
                        Modifier.clickable(source, indication = null, role = Role.Button) { env.platform.showInFolder(local.absolutePath) },
                        tooltip = strings.side.showInFolder,
                    )
                } else {
                    Modifier
                },
            )
            .background(wash, shape)
            .padding(start = MikeDimens.space8 + MikeDimens.space16 * row.depth, end = MikeDimens.space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
    ) {
        MikeIcon(
            if (row.isDirectory) MikeIcons.folder else MikeIcons.file,
            contentDescription = null,
            tint = colors.text3,
            modifier = Modifier.size(MikeDimens.iconRow),
        )
        MiddleText(
            row.name,
            if (row.isDirectory) MikeType.label else MikeType.note,
            when {
                deleted -> colors.text3
                row.isDirectory -> colors.text
                else -> colors.text2
            },
            Modifier.weight(1f),
            // A file name is read left to right, as a path is: `רשימת משימות.md` keeps its `.md` at the end.
            ltr = true,
            decoration = if (deleted) TextDecoration.LineThrough else null,
        )
        if (mark != null) {
            val said = when (row.change) {
                FileChange.ADDED -> strings.side.added
                FileChange.MODIFIED -> strings.side.modified
                else -> strings.side.deleted
            }
            Text(
                mark,
                modifier = Modifier.testTag(SideTags.fileMark(row.path)).semantics { contentDescription = said },
                style = MikeType.codeSm,
                color = markColor(row.change, colors),
            )
        }
    }
}
