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

package dev.androidagent.desktop.list

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.DialogKind
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.Chip
import dev.androidagent.desktop.components.ChipStyle
import dev.androidagent.desktop.components.MenuEntry
import dev.androidagent.desktop.components.MenuItem
import dev.androidagent.desktop.components.overlayAnchor
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatSummary

/**
 * The projects menu under the `Projects ▾` chip: one entry per folder with its count, and
 * `General chats`. A menu, opened as a dialog kind of this group because `Surface` is sealed in
 * the shell's file; [ListSurfaces] draws it beside its chip, as a menu.
 */
data object ProjectsMenu : DialogKind

/**
 * The filter chips under the search button (DESIGN §4.1, mockup 04): `All`, `Projects ▾` (or the
 * chosen folder's name), `Pinned`; 28 high, 6 apart. The chip that is on has the `selected`
 * fill. A second click on the chip that is on goes back to All.
 */
@Composable
internal fun FilterChips(ui: AppState, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    val view = ui.listView
    val filter = view.filter
    Row(
        modifier.padding(start = MikeDimens.space12, end = MikeDimens.space12, bottom = MikeDimens.space4),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4 + MikeDimens.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Chip(
            strings.list.all,
            onClick = { view.filter = ListFilter.All },
            modifier = Modifier.testTag(ListTags.filterAll),
            selected = filter == ListFilter.All,
            style = ChipStyle.FILTER,
        )
        val project = filter as? ListFilter.Project
        Chip(
            project?.let { projectName(it, strings) } ?: strings.list.projects,
            onClick = { ui.open(Surface.Dialog(ProjectsMenu)) },
            modifier = Modifier.overlayAnchor(ListTags.filterProjects),
            selected = project != null || (ui.surface as? Surface.Dialog)?.kind == ProjectsMenu,
            trailing = MikeIcons.expand,
            style = ChipStyle.FILTER,
        )
        Chip(
            strings.core.pinned,
            onClick = { view.filter = if (filter == ListFilter.Pinned) ListFilter.All else ListFilter.Pinned },
            modifier = Modifier.testTag(ListTags.filterPinned),
            selected = filter == ListFilter.Pinned,
            style = ChipStyle.FILTER,
        )
    }
}

/** `2 more need you in other filters`, in the `needs` colour, when the filter hides chats that need the user. */
@Composable
internal fun MoreNeedYou(count: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    Text(
        LocalStrings.current.list.moreNeedYou(count),
        modifier = modifier
            .testTag(ListTags.moreNeedYou)
            .padding(start = MikeDimens.space20, end = MikeDimens.space12, top = MikeDimens.space4),
        style = MikeType.caption,
        color = LocalMikeColors.current.needs,
        maxLines = 1,
    )
}

/**
 * The entries of the projects menu: each folder the chats use, the one with the latest activity
 * first, with its count; then `General chats` with its count. The entry of the filter that is
 * on is checked. Counts are of top-level chats.
 */
internal fun projectsMenuItems(chats: List<ChatSummary>, filter: ListFilter, strings: MikeStrings, choose: (ListFilter) -> Unit): List<MenuEntry> {
    val top = chats.filter { it.parentChatId == null }.sortedByDescending { it.lastActivityAt }
    val folders = top.filter { it.folder != null }.groupBy { it.folder!!.path }
    val items = folders.map { (path, list) ->
        val project = ListFilter.Project(path)
        MenuItem(
            list.first().folder!!.name,
            onClick = { choose(project) },
            checked = filter == project,
            note = list.size.toString(),
        )
    }
    val general = top.count { it.folder == null }
    val generalItem = MenuItem(
        strings.list.generalChats,
        onClick = { choose(ListFilter.Project(null)) },
        checked = filter == ListFilter.Project(null),
        note = general.toString(),
        enabled = general > 0,
    )
    return items + generalItem
}

/** The chip's words for a project filter: the folder's name, or `General chats`. */
private fun projectName(filter: ListFilter.Project, strings: MikeStrings): String {
    val path = filter.path ?: return strings.list.generalChats
    // The last part of the path: the folder's name, even when its chats are gone.
    return Bidi.middle(path.trimEnd('\\', '/').substringAfterLast('\\').substringAfterLast('/'), PROJECT_CHIP_CHARS)
}

private const val PROJECT_CHIP_CHARS = 24
