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

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.components.MenuEntry
import dev.androidagent.desktop.components.MenuItem
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatSummary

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
internal fun projectsMenuItems(chats: List<ChatSummary>, filter: ListFilter, strings: MikeStrings,
    shared: List<dev.androidagent.node.SharedProject> = emptyList(),
    recent: List<dev.androidagent.node.RecentFolder> = emptyList(),
    choose: (ListFilter) -> Unit,
): List<MenuEntry> {
    val sections = projectSections(chats, ListFilter.Projects, shared = shared, recent = recent)
    val items = sections.mapNotNull { section ->
        val folder = section.key as? SectionKey.Folder ?: return@mapNotNull null
        val project = ListFilter.Project(folder.path)
        MenuItem(folder.name, onClick = { choose(project) }, checked = filter == project, note = section.count.toString())
    }
    val general = sections.firstOrNull { it.key == SectionKey.General }?.count ?: 0
    val generalItem = MenuItem(
        strings.list.generalChats,
        onClick = { choose(ListFilter.Project(null)) },
        checked = filter == ListFilter.Project(null),
        note = general.toString(),
        enabled = general > 0,
    )
    return items + generalItem
}

/** The heading's words for a project filter: the folder's name, or `General chats`. */
internal fun projectName(filter: ListFilter.Project, strings: MikeStrings): String {
    val path = filter.path ?: return strings.list.generalChats
    // The last part of the path: the folder's name, even when its chats are gone.
    return Bidi.middle(path.trimEnd('\\', '/').substringAfterLast('\\').substringAfterLast('/'), PROJECT_NAME_CHARS)
}

private const val PROJECT_NAME_CHARS = 24
